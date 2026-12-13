package io.github.claudeime.engine

import android.content.Context
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** Memory-mapped pinyin dictionary built by tools/ZhDictBuilder.java. */
class PinyinDict(private val buf: ByteBuffer) {
    constructor(ctx: Context) : this(ctx.assets.openFd("zh.dic").let { fd ->
        FileInputStream(fd.fileDescriptor).use { it.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length) }
    })

    val size: Int
    val syllables: Set<String>
    private val recBase: Int
    private val keyBase: Int
    private val wordBase: Int

    init {
        require(buf.getInt(0) == 0x5A485031) { "bad zh.dic" }
        size = buf.getInt(4)
        val keyBytes = buf.getInt(8)
        val sylLen = buf.getInt(16)
        val sb = StringBuilder(sylLen)
        for (i in 0 until sylLen) sb.append((buf.get(20 + i).toInt() and 0xFF).toChar())
        syllables = sb.split('\n').filter { it.isNotEmpty() }.toHashSet()
        recBase = 20 + ((sylLen + 3) and 3.inv())
        keyBase = recBase + 12 * size
        wordBase = keyBase + keyBytes
    }

    fun keyLen(i: Int) = buf.get(recBase + 12 * i + 8).toInt() and 0xFF
    fun cost(i: Int) = buf.getShort(recBase + 12 * i + 10).toInt() and 0xFFFF
    private fun keyByte(i: Int, k: Int) = (buf.get(keyBase + buf.getInt(recBase + 12 * i) + k).toInt() and 0xFF).toChar()

    fun key(i: Int): String {
        val n = keyLen(i); val sb = StringBuilder(n)
        for (k in 0 until n) sb.append(keyByte(i, k))
        return sb.toString()
    }

    fun word(i: Int): String {
        val p = recBase + 12 * i
        val off = buf.getInt(p + 4); val n = buf.get(p + 9).toInt() and 0xFF
        return String(CharArray(n) { buf.getChar(wordBase + 2 * (off + it)) })
    }

    /** Compares the abbreviation (first letter of each syllable) of record [i] with [abbr]. */
    private fun cmpAbbr(i: Int, abbr: String): Int {
        val n = keyLen(i)
        var k = 0; var j = 0
        var start = true
        while (k < n) {
            val c = keyByte(i, k)
            if (start) {
                if (j >= abbr.length) return 1
                if (c != abbr[j]) return c.compareTo(abbr[j])
                j++; start = false
            }
            if (c == '\'') start = true
            k++
        }
        return if (j == abbr.length) 0 else -1
    }

    /** Record index range whose abbreviation equals [abbr] (records are sorted by abbreviation, then cost). */
    fun range(abbr: String): IntRange {
        var lo = 0; var hi = size
        while (lo < hi) { val m = (lo + hi) ushr 1; if (cmpAbbr(m, abbr) < 0) lo = m + 1 else hi = m }
        val start = lo
        hi = size
        while (lo < hi) { val m = (lo + hi) ushr 1; if (cmpAbbr(m, abbr) <= 0) lo = m + 1 else hi = m }
        return start until lo
    }

    /** True when record [i]'s syllables match [tokens] (full syllables exactly, partial ones as prefixes). */
    fun matches(i: Int, tokens: List<Pinyin.Token>): Boolean {
        val key = key(i)
        var p = 0
        for ((ti, t) in tokens.withIndex()) {
            val end = key.indexOf('\'', p).let { if (it < 0) key.length else it }
            val syl = key.substring(p, end)
            if (t.full) { if (syl != t.text) return false } else if (!syl.startsWith(t.text)) return false
            p = end + 1
            if (ti == tokens.size - 1 && end != key.length) return false
        }
        return true
    }
}

/**
 * Pinyin → Chinese conversion: splits the typed letters into syllables (a trailing or abbreviated
 * syllable may be partial: "nih", "zgr"), then offers learned words, a best whole-sentence
 * conversion, exact-length words and finally shorter prefixes (picking one keeps the rest composing).
 */
class Pinyin(private val dict: PinyinDict, private val learn: LearnSource?) {
    data class Token(val text: String, val full: Boolean, val start: Int, val end: Int)

    private val sylList = dict.syllables
    private val prefixes: Set<String> = HashSet<String>().also { s -> for (y in sylList) for (k in 1..y.length) s.add(y.substring(0, k)) }

    /** Splits raw input ('-separated chunks of a-z) into syllable tokens. */
    fun tokenize(raw: String): List<Token> {
        val out = ArrayList<Token>()
        var base = 0
        for (chunk in raw.split('\'')) {
            if (chunk.isNotEmpty()) out.addAll(splitChunk(chunk, base))
            base += chunk.length + 1
        }
        return out
    }

    private fun splitChunk(s: String, base: Int): List<Token> {
        val n = s.length
        // best[i] = (cost, prev, full) for s[0, i)
        val cost = IntArray(n + 1) { Int.MAX_VALUE }
        val prev = IntArray(n + 1) { -1 }
        val full = BooleanArray(n + 1)
        cost[0] = 0
        for (i in 0 until n) {
            if (cost[i] == Int.MAX_VALUE) continue
            for (len in 1..minOf(6, n - i)) {
                val sub = s.substring(i, i + len)
                val isFull = sub in sylList
                val isPrefix = sub in prefixes
                if (!isFull && !isPrefix) continue
                // full syllables are cheap (fewer, longer syllables win: "xian" over "xi'an"); partial ones
                // (abbreviations such as "zgr") are allowed but costly. Type ' to force a split.
                val c = cost[i] + if (isFull) 10 - len else 30
                val j = i + len
                if (c < cost[j]) { cost[j] = c; prev[j] = i; full[j] = isFull }
            }
            // letters that cannot start any syllable (e.g. a stray 'v' or 'i') become their own token
            if (cost[i + 1] == Int.MAX_VALUE) { cost[i + 1] = cost[i] + 50; prev[i + 1] = i; full[i + 1] = false }
        }
        val toks = ArrayList<Token>()
        var j = n
        while (j > 0) { val i = prev[j]; toks.add(Token(s.substring(i, j), full[j], base + i, base + j)); j = i }
        toks.reverse()
        return toks
    }

    fun display(raw: String): String = tokenize(raw).joinToString("'") { it.text }

    private fun keyOf(tokens: List<Token>) = tokens.joinToString("'") { it.text }

    /** Best few dictionary records for exactly [tokens]. */
    private fun lookup(tokens: List<Token>, limit: Int): List<Int> {
        val abbr = tokens.joinToString("") { it.text.substring(0, 1) }
        val r = dict.range(abbr)
        val res = ArrayList<Int>()
        var scanned = 0
        for (i in r) {
            if (dict.matches(i, tokens)) { res.add(i); if (res.size >= limit) break }
            if (++scanned > 20000) break
        }
        return res
    }

    private class Path(val text: String, val cost: Int, val words: List<Triple<Int, Int, String>>)

    /** Whole-input conversion by word unigram costs (Viterbi over the tokens). */
    fun sentence(tokens: List<Token>): String? = bestPath(tokens, emptySet())?.text

    /** Best path plus alternatives that avoid one multi-character word of it (within [margin]). */
    private fun sentences(tokens: List<Token>, max: Int = 3, margin: Int = 400): List<String> {
        val best = bestPath(tokens, emptySet()) ?: return emptyList()
        val alts = best.words.filter { it.third.length >= 2 }.mapNotNull { bestPath(tokens, setOf(it)) }
            .filter { it.cost - best.cost <= margin }.sortedBy { it.cost }
        return (listOf(best.text) + alts.map { it.text }).distinct().take(max)
    }

    private fun bestPath(tokens: List<Token>, banned: Set<Triple<Int, Int, String>>): Path? {
        val n = tokens.size
        if (n == 0) return null
        val best = IntArray(n + 1) { Int.MAX_VALUE }
        val back = IntArray(n + 1); val word = arrayOfNulls<String>(n + 1)
        best[0] = 0
        for (i in 0 until n) {
            if (best[i] == Int.MAX_VALUE) continue
            for (j in i + 1..minOf(n, i + 8)) {
                val sub = tokens.subList(i, j)
                val learned = if (sub.all { it.full }) learn?.learnedFor(keyOf(sub))?.firstOrNull()?.surface
                    ?.takeIf { Triple(i, j, it) !in banned } else null
                val hit = if (learned != null) null else lookup(sub, 3).firstOrNull { Triple(i, j, dict.word(it)) !in banned }
                val (w, c) = when {
                    learned != null -> learned to 600 * (j - i)
                    hit != null -> dict.word(hit) to dict.cost(hit) + 60    // small per-word penalty favours longer words
                    else -> continue
                }
                if (best[i] + c < best[j]) { best[j] = best[i] + c; back[j] = i; word[j] = w }
            }
        }
        if (best[n] == Int.MAX_VALUE) return null
        val parts = ArrayList<Triple<Int, Int, String>>()
        var j = n
        while (j > 0) { parts.add(Triple(back[j], j, word[j]!!)); j = back[j] }
        parts.reverse()
        return Path(parts.joinToString("") { it.third }, best[n], parts)
    }

    /**
     * Candidates for [raw]. Each candidate's reading is the prefix of [raw] it consumes
     * (picking it commits the word and keeps the remaining letters composing).
     */
    fun candidates(raw: String, limit: Int = 60): List<Candidate> {
        val tokens = tokenize(raw)
        if (tokens.isEmpty()) return emptyList()
        val n = tokens.size
        val out = LinkedHashMap<String, Candidate>()
        fun add(surface: String, upto: Int, kind: CandKind) {
            val consumed = raw.substring(0, tokens[upto - 1].end)
            out.putIfAbsent("$surface\u0000$upto", Candidate(surface, consumed, kind = kind))
        }
        if (tokens.all { it.full }) learn?.learnedFor(keyOf(tokens))?.forEach { add(it.surface, n, CandKind.LEARNED) }
        val exact = lookup(tokens, 30)
        if (n >= 2) {
            val ss = sentences(tokens)
            val top = exact.firstOrNull()?.let { dict.word(it) }
            // whole-input sentences go first unless a real dictionary word for the whole input is clearly better
            if (top != null && dict.cost(exact[0]) <= 1500) add(top, n, CandKind.CONVERSION)
            for (s in ss) add(s, n, CandKind.CONVERSION)
        }
        for (i in exact) add(dict.word(i), n, CandKind.CONVERSION)
        for (k in n - 1 downTo 1) {
            val pre = tokens.subList(0, k)
            if (k == 1 || pre.all { it.full }) {
                if (pre.all { it.full }) learn?.learnedFor(keyOf(pre))?.forEach { add(it.surface, k, CandKind.LEARNED) }
                for (i in lookup(pre, if (k == 1) 40 else 8)) add(dict.word(i), k, CandKind.CONVERSION)
            }
            if (out.size >= limit) break
        }
        return out.values.take(limit)
    }

    /** Pinyin key of the syllables [raw] consumes, if they are all complete (used for learning). */
    fun learnKey(consumed: String): String? {
        val t = tokenize(consumed)
        return if (t.isNotEmpty() && t.all { it.full }) keyOf(t) else null
    }
}

/** Keeps one language's learning apart from the others in the shared store ("zh:ni'hao" …). */
class PrefixLearn(private val base: LearnSource, private val prefix: String) : LearnSource {
    override fun learnedFor(reading: String) = base.learnedFor(prefix + reading)
    override fun learnedWithPrefix(prefix: String, limit: Int) = base.learnedWithPrefix(this.prefix + prefix, limit)
    override fun userWords(reading: String) = base.userWords(prefix + reading)
    override fun userWordsWithPrefix(prefix: String, limit: Int) = base.userWordsWithPrefix(this.prefix + prefix, limit)
    override fun nextWords(prev: String, limit: Int) = base.nextWords(prefix + prev, limit)
    override fun learn(reading: String, surface: String, lid: Int, rid: Int) = base.learn(prefix + reading, surface, lid, rid)
    override fun learnBigram(prev: String, next: String, reading: String) = base.learnBigram(prefix + prev, next, reading)
}

/** Simplified → Traditional Chinese (OpenCC data, longest match). */
class ZhTraditional(lines: Sequence<String>) {
    constructor(ctx: Context) : this(ctx.assets.open("zh_t.txt").bufferedReader().readLines().asSequence())

    private val map = HashMap<String, String>()
    private var maxLen = 1

    init {
        for (l in lines) {
            val tab = l.indexOf('\t'); if (tab <= 0) continue
            val s = l.substring(0, tab)
            if (!map.containsKey(s)) { map[s] = l.substring(tab + 1); if (s.length > maxLen) maxLen = s.length }
        }
    }

    fun convert(s: String): String {
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            var done = false
            for (len in minOf(maxLen, s.length - i) downTo 1) {
                val t = map[s.substring(i, i + len)] ?: continue
                out.append(t); i += len; done = true; break
            }
            if (!done) { out.append(s[i]); i++ }
        }
        return out.toString()
    }
}
