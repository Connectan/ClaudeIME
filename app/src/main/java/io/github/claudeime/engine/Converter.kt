package io.github.claudeime.engine

import java.util.PriorityQueue

enum class CandKind { CONVERSION, PREDICTION, LEARNED, EXACT, EMOJI, RAW, NEXT, ENGLISH, CLIP }

data class Candidate(
    val surface: String,
    val reading: String,
    val lid: Int = -1,
    val rid: Int = -1,
    val kind: CandKind = CandKind.CONVERSION,
)

class Segment(var reading: String, var candidates: List<Candidate>, var selected: Int = 0) {
    val current: Candidate get() = candidates.getOrElse(selected) { Candidate(reading, reading, kind = CandKind.RAW) }
}

private class Node(
    @JvmField val start: Int, @JvmField val end: Int, @JvmField val surface: String,
    @JvmField val lid: Int, @JvmField val rid: Int, @JvmField val cost: Int, @JvmField val learned: Boolean = false,
) {
    @JvmField var total = Int.MAX_VALUE
    @JvmField var prev: Node? = null
}

private data class Word(val reading: String, val surface: String, val lid: Int, val rid: Int, val learned: Boolean)

/**
 * Kana-kanji converter: Viterbi search over a lattice of dictionary words with the Mozc
 * connection-cost matrix, user learning folded into word costs, bunsetsu segmentation from POS,
 * per-segment candidates, segment resizing, and prediction.
 */
class Converter(
    private val dict: SystemDictionary,
    private val conn: Connector,
    private val pos: PosTable,
    private val user: LearnSource,
) {
    var learningEnabled = true
    var emojiLookup: ((String) -> List<String>)? = null
    var loanwords: Loanwords? = null

    private val maxEntriesPerReading = 40

    // ------------------------------------------------------------------ lattice
    private fun buildLattice(input: String): Array<MutableList<Node>> {
        val n = input.length
        val byStart = Array(n) { ArrayList<Node>() }
        for (i in 0 until n) {
            val maxJ = minOf(n, i + dict.maxReadingLen)
            for (j in i + 1..maxJ) {
                if (!dict.hasPrefix(input, i, j)) break
                val ri = dict.find(input, i, j)
                if (ri < 0) continue
                val reading = input.substring(i, j)
                val learnedHere = if (learningEnabled) user.learnedFor(reading) else emptyList()
                val s = dict.entryStart(ri); val e = minOf(dict.entryEnd(ri), s + maxEntriesPerReading)
                for (ei in s until e) {
                    val surf = dict.surface(ei, reading)
                    var cost = dict.cost(ei)
                    val l = learnedHere.find { it.surface == surf }
                    if (l != null) cost = learnedCost(cost, l)
                    byStart[i].add(Node(i, j, surf, dict.lid(ei), dict.rid(ei), cost, l != null))
                }
            }
        }
        // learned multi-word phrases & user dictionary words (may not exist in the system dictionary)
        for (i in 0 until n) {
            for (j in i + 1..minOf(n, i + 40)) {
                val reading = input.substring(i, j)
                if (learningEnabled) {
                    for (l in user.learnedFor(reading)) {
                        if (byStart[i].none { it.end == j && it.surface == l.surface }) {
                            byStart[i].add(Node(i, j, l.surface, l.lid, l.rid, learnedCost(4500, l), true))
                        }
                    }
                }
                for (w in user.userWords(reading)) {
                    if (byStart[i].none { it.end == j && it.surface == w }) byStart[i].add(Node(i, j, w, pos.nounId, pos.nounId, 2500))
                }
            }
        }
        // unknown words: latin/digit runs and single-character fallbacks keep the lattice connected
        var i = 0
        while (i < n) {
            val c = input[i]
            if (!Kana.isHiragana(c) && !Kana.isKatakana(c)) {
                var j = i
                while (j < n && !Kana.isHiragana(input[j]) && !Kana.isKatakana(input[j])) j++
                val run = input.substring(i, j)
                val id = if (run.all { it.isDigit() }) pos.numberId else pos.nounId
                byStart[i].add(Node(i, j, run, id, id, 1000))
                i = j
            } else i++
        }
        for (k in 0 until n) byStart[k].add(Node(k, k + 1, input.substring(k, k + 1), pos.nounId, pos.nounId, 12000))
        return byStart.map { it as MutableList<Node> }.toTypedArray()
    }

    private fun learnedCost(base: Int, l: Learned): Int {
        val bonus = 2500 + 300 * minOf(l.count, 10)
        return maxOf(0, minOf(base, 6000) - bonus)
    }

    private var lastPathCost = 0

    /** Best path; [banned] ("start:end:surface") removes nodes to obtain alternative paths. */
    private fun viterbi(input: String, banned: Set<String> = emptySet()): List<Word> {
        val n = input.length
        if (n == 0) return emptyList()
        val byStart = buildLattice(input)
        val byEnd = Array(n + 1) { ArrayList<Node>() }
        val bos = Node(0, 0, "", 0, 0, 0).also { it.total = 0 }
        byEnd[0].add(bos)
        for (i in 0 until n) {
            val prevs = byEnd[i]
            if (prevs.isEmpty()) continue
            for (node in byStart[i]) {
                if (banned.isNotEmpty() && node.cost < 12000 && "${node.start}:${node.end}:${node.surface}" in banned) continue
                var best = Int.MAX_VALUE; var bp: Node? = null
                for (p in prevs) {
                    if (p.total == Int.MAX_VALUE) continue
                    val c = p.total + conn.cost(p.rid, node.lid)
                    if (c < best) { best = c; bp = p }
                }
                if (bp == null) continue
                node.total = best + node.cost
                node.prev = bp
                byEnd[node.end].add(node)
            }
        }
        var best = Int.MAX_VALUE; var last: Node? = null
        for (p in byEnd[n]) {
            if (p.total == Int.MAX_VALUE) continue
            val c = p.total + conn.cost(p.rid, 0)
            if (c < best) { best = c; last = p }
        }
        lastPathCost = best
        val words = ArrayList<Word>()
        var cur = last
        while (cur != null && cur !== bos) {
            words.add(Word(input.substring(cur.start, cur.end), cur.surface, cur.lid, cur.rid, cur.learned))
            cur = cur.prev
        }
        words.reverse()
        return words
    }

    /** Groups words into bunsetsu: function words / suffixes attach to the preceding content word. */
    private fun segmentWords(words: List<Word>): List<List<Word>> {
        val segs = ArrayList<MutableList<Word>>()
        for ((idx, w) in words.withIndex()) {
            val prev = if (idx > 0) words[idx - 1] else null
            val attach = prev != null && (
                pos.isFunctional(w.lid) || pos.isPrefix(prev.rid) ||
                (pos.isNumber(w.lid) && pos.isNumber(prev.rid))
            )
            if (attach && segs.isNotEmpty()) segs.last().add(w) else segs.add(arrayListOf(w))
        }
        return segs
    }

    // ------------------------------------------------------------------ public API
    fun convert(input: String): List<Segment> {
        if (input.isEmpty()) return emptyList()
        val words = viterbi(input)
        val groups = segmentWords(words)
        return groups.mapIndexed { gi, g ->
            val next = groups.getOrNull(gi + 1)?.firstOrNull()
            val reading = g.joinToString("") { it.reading }
            Segment(reading, segmentCandidates(reading, g, next?.lid ?: 0))
        }
    }

    /** Whole-input best conversion as a single string. */
    fun convertBest(input: String): Candidate {
        val words = viterbi(input)
        return Candidate(words.joinToString("") { it.surface }, input,
            words.firstOrNull()?.lid ?: -1, words.lastOrNull()?.rid ?: -1, CandKind.CONVERSION)
    }

    private fun segmentCandidates(reading: String, best: List<Word>?, nextLid: Int): List<Candidate> {
        val out = LinkedHashMap<String, Candidate>()
        fun add(c: Candidate) { if (c.surface.isNotEmpty() && !out.containsKey(c.surface)) out[c.surface] = c }

        val words = best ?: viterbi(reading)
        val learnedList = if (learningEnabled) user.learnedFor(reading) else emptyList()
        // the most recently chosen candidate for exactly this reading comes first (学習)
        learnedList.firstOrNull()?.let { add(Candidate(it.surface, reading, it.lid, it.rid, CandKind.LEARNED)) }
        if (words.isNotEmpty()) {
            add(Candidate(words.joinToString("") { it.surface }, reading, words.first().lid, words.last().rid, CandKind.CONVERSION))
        }
        for (l in learnedList) add(Candidate(l.surface, reading, l.lid, l.rid, CandKind.LEARNED))
        // alternative paths: forbid each word of the best path in turn (gives e.g. よろしくお願いします)
        if (reading.length >= 2 && words.isNotEmpty()) {
            viterbi(reading)
            val bestCost = lastPathCost
            var off = 0
            for ((k, w) in words.withIndex()) {
                if (k >= 3) break
                val alt = viterbi(reading, setOf("$off:${off + w.reading.length}:${w.surface}"))
                if (alt.isNotEmpty() && lastPathCost - bestCost < 2500)
                    add(Candidate(alt.joinToString("") { it.surface }, reading, alt.first().lid, alt.last().rid, CandKind.CONVERSION))
                off += w.reading.length
            }
        }
        for (w in user.userWords(reading)) add(Candidate(w, reading, pos.nounId, pos.nounId, CandKind.EXACT))

        // alternatives for the head content word, keeping the inflection/particles
        if (words.size > 1) {
            val head = words[0]
            val tail = words.drop(1).joinToString("") { it.surface }
            val ri = dict.find(head.reading)
            if (ri >= 0) {
                val alts = ArrayList<Pair<Int, Candidate>>()
                val s = dict.entryStart(ri); val e = minOf(dict.entryEnd(ri), s + 60)
                for (ei in s until e) {
                    val score = dict.cost(ei) + conn.cost(dict.rid(ei), words[1].lid)
                    alts.add(score to Candidate(dict.surface(ei, head.reading) + tail, reading, dict.lid(ei), words.last().rid))
                }
                alts.sortBy { it.first }
                for ((_, c) in alts.take(20)) add(c)
            }
        }
        // exact dictionary entries for the whole segment reading
        val ri = dict.find(reading)
        if (ri >= 0) {
            val alts = ArrayList<Pair<Int, Candidate>>()
            val s = dict.entryStart(ri); val e = minOf(dict.entryEnd(ri), s + 80)
            for (ei in s until e) {
                val score = dict.cost(ei) + (if (nextLid > 0) conn.cost(dict.rid(ei), nextLid) / 2 else 0)
                alts.add(score to Candidate(dict.surface(ei, reading), reading, dict.lid(ei), dict.rid(ei), CandKind.EXACT))
            }
            alts.sortBy { it.first }
            for ((_, c) in alts) add(c)
        }
        // emoji suggestions for the top surfaces (inserted after the first few)
        val emoji = emojiCandidates(out.values.take(4).map { it.surface } + reading, reading)

        add(Candidate(reading, reading, kind = CandKind.RAW))
        add(Candidate(Kana.toKatakana(reading), reading, kind = CandKind.RAW))
        val list = ArrayList(out.values)
        if (emoji.isNotEmpty()) list.addAll(minOf(3, list.size), emoji.filter { e -> list.none { it.surface == e.surface } })
        val english = loanwords?.of(reading).orEmpty().filter { w -> list.none { it.surface == w } }
        list.addAll(minOf(2, list.size), english.map { Candidate(it, reading, pos.nounId, pos.nounId, CandKind.EXACT) })
        val extra = mutableListOf(Kana.toHalfKatakana(reading))
        if (reading.any { it in '!'..'~' }) extra.add(Kana.toFullWidthAscii(reading))
        if (reading.any { it in '！'..'～' }) extra.add(Kana.toHalfWidthAscii(reading))
        for (x in extra) if (list.none { it.surface == x }) list.add(Candidate(x, reading, kind = CandKind.RAW))
        return list
    }

    private fun emojiCandidates(words: List<String>, reading: String): List<Candidate> {
        val f = emojiLookup ?: return emptyList()
        val seen = LinkedHashSet<String>()
        for (w in words) for (e in f(w)) { seen.add(e); if (seen.size >= 3) break }
        return seen.map { Candidate(it, reading, kind = CandKind.EMOJI) }
    }

    /** Re-segments after the user shrinks (-1) or extends (+1) the focused segment. */
    fun resize(segments: List<Segment>, focus: Int, delta: Int): List<Segment>? {
        val seg = segments.getOrNull(focus) ?: return null
        val restReading = segments.drop(focus).joinToString("") { it.reading }
        val newLen = seg.reading.length + delta
        if (newLen < 1 || newLen > restReading.length) return null
        val head = restReading.substring(0, newLen)
        val tail = restReading.substring(newLen)
        val out = ArrayList<Segment>(segments.subList(0, focus))
        val tailSegs = if (tail.isNotEmpty()) convert(tail) else emptyList()
        out.add(Segment(head, segmentCandidates(head, null, tailSegs.firstOrNull()?.current?.lid ?: 0)))
        out.addAll(tailSegs)
        return out
    }

    // ------------------------------------------------------------------ prediction
    fun predict(input: String, prevWord: String?, limit: Int = 24): List<Candidate> {
        val out = LinkedHashMap<String, Candidate>()
        fun add(c: Candidate) { if (c.surface.isNotEmpty() && !out.containsKey(c.surface)) out[c.surface] = c }

        val best = convertBest(input)
        add(best)
        if (learningEnabled) {
            if (prevWord != null) {
                for (b in user.nextWords(prevWord, 20)) if (b.reading.startsWith(input) && b.reading != input) add(Candidate(b.next, b.reading, kind = CandKind.LEARNED))
            }
            for (l in user.learnedFor(input)) add(Candidate(l.surface, input, l.lid, l.rid, CandKind.LEARNED))
            for (l in user.learnedWithPrefix(input, 6)) add(Candidate(l.surface, l.reading, l.lid, l.rid, CandKind.LEARNED))
        }
        for ((r, s) in user.userWordsWithPrefix(input, 4)) add(Candidate(s, r, pos.nounId, pos.nounId, CandKind.EXACT))

        // katakana word → its English spelling, right after the katakana itself
        val english = loanwords?.of(input).orEmpty()
        for (w in english) add(Candidate(w, input, pos.nounId, pos.nounId, CandKind.EXACT))
        if (english.isEmpty()) for ((r, w) in loanwords?.startingWith(input, 3).orEmpty()) {
            add(Candidate(w, r, pos.nounId, pos.nounId, CandKind.PREDICTION))
        }

        // exact entries
        val ri = dict.find(input)
        if (ri >= 0) {
            val s = dict.entryStart(ri); val e = minOf(dict.entryEnd(ri), s + 8)
            for (ei in s until e) add(Candidate(dict.surface(ei, input), input, dict.lid(ei), dict.rid(ei), CandKind.EXACT))
        }
        // prefix predictions: lowest cost words whose reading extends the input
        val heap = PriorityQueue<Pair<Int, Candidate>>(compareByDescending { it.first })
        val lb = dict.lowerBound(input)
        var r = lb; var scanned = 0
        val maxScan = 120_000
        val maxExtra = if (input.length <= 1) 3 else if (input.length == 2) 5 else 8
        while (r < dict.readingCount && scanned < maxScan && dict.startsWith(r, input)) {
            val rl = dict.readingLen(r)
            if (rl > input.length && rl <= input.length + maxExtra) {
                val s = dict.entryStart(r); val e = minOf(dict.entryEnd(r), s + 3)
                var reading: String? = null
                for (ei in s until e) {
                    val lid = dict.lid(ei)
                    if (!pos.isContent(lid) || pos.isInflected(lid)) continue
                    var score = dict.cost(ei) + 350 * (rl - input.length)
                    if (dict.isKanaSurface(ei)) score += 2500  // surface == hiragana reading: weaker as a prediction
                    if (heap.size >= 16 && score >= heap.peek()!!.first) continue
                    if (reading == null) reading = dict.reading(r)
                    heap.add(score to Candidate(dict.surface(ei, reading), reading, lid, dict.rid(ei), CandKind.PREDICTION))
                    if (heap.size > 16) heap.poll()
                }
            }
            r++; scanned++
        }
        val preds = heap.toMutableList().sortedBy { it.first }.map { it.second }
        for (p in preds) add(p)

        val emoji = emojiCandidates(out.values.take(3).map { it.surface } + input, input)
        add(Candidate(input, input, kind = CandKind.RAW))
        add(Candidate(Kana.toKatakana(input), input, kind = CandKind.RAW))
        val list = ArrayList(out.values)
        if (emoji.isNotEmpty()) list.addAll(minOf(3, list.size), emoji.filter { e -> list.none { it.surface == e.surface } })
        return list.take(limit)
    }

    private val followUps = listOf("は", "が", "を", "に", "で", "と", "の", "も", "です", "ます", "から", "まで", "へ", "や", "でした", "ました", "ない", "た", "て")

    /** Next-word prediction after a commit: user bigrams first, then grammar-driven follow-ups. */
    fun nextWord(prevSurface: String, prevRid: Int, limit: Int = 12): List<Candidate> {
        val out = LinkedHashMap<String, Candidate>()
        if (learningEnabled) for (b in user.nextWords(prevSurface, 8)) out.putIfAbsent(b.next, Candidate(b.next, b.reading, kind = CandKind.NEXT))
        if (prevRid > 0 && !pos.isFunctional(prevRid)) {
            val scored = ArrayList<Pair<Int, Candidate>>()
            for (f in followUps) {
                val ri = dict.find(f)
                if (ri < 0) continue
                val s = dict.entryStart(ri); val e = minOf(dict.entryEnd(ri), s + 6)
                var bestScore = Int.MAX_VALUE; var bestEi = -1
                for (ei in s until e) {
                    if (dict.surface(ei, f) != f) continue
                    val sc = conn.cost(prevRid, dict.lid(ei)) + dict.cost(ei)
                    if (sc < bestScore) { bestScore = sc; bestEi = ei }
                }
                if (bestEi >= 0) scored.add(bestScore to Candidate(f, f, dict.lid(bestEi), dict.rid(bestEi), CandKind.NEXT))
            }
            scored.sortBy { it.first }
            for ((_, c) in scored.take(6)) out.putIfAbsent(c.surface, c)
        }
        for (p in listOf("。", "、", "！", "？")) out.putIfAbsent(p, Candidate(p, p, kind = CandKind.NEXT))
        return out.values.take(limit)
    }

    fun commitLearn(c: Candidate, prevWord: String?) {
        if (!learningEnabled) return
        if (c.kind == CandKind.EMOJI || c.kind == CandKind.NEXT) {
            if (prevWord != null) user.learnBigram(prevWord, c.surface, c.reading)
            return
        }
        user.learn(c.reading, c.surface, if (c.lid < 0) pos.nounId else c.lid, if (c.rid < 0) pos.nounId else c.rid)
        if (prevWord != null) user.learnBigram(prevWord, c.surface, c.reading)
    }
}
