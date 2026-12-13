package io.github.claudeime.engine

import android.content.Context
import android.graphics.PointF
import kotlin.math.hypot
import kotlin.math.ln

/** English word list with completion, spelling correction and gesture (glide) decoding. */
class EnglishEngine(lines: List<String>, private val userWords: () -> Map<String, Int>) {
    constructor(ctx: Context, user: UserStore) :
        this(ctx.assets.open("en.txt").bufferedReader().readLines(), { user.enWords })

    private val words: Array<String>          // sorted lowercase
    private val freq: IntArray                // parallel to words
    private val display: Array<String>        // original casing (e.g. "I")
    private val index = HashMap<String, Int>()
    private val byFirstLast = HashMap<Int, MutableList<Int>>()

    init {
        val raw = ArrayList<Pair<String, Int>>()
        for (l in lines) {
            val t = l.indexOf('\t'); if (t < 0) continue
            raw.add(l.substring(0, t) to l.substring(t + 1).trim().toInt())
        }
        raw.sortBy { it.first.lowercase() }
        words = Array(raw.size) { raw[it].first.lowercase() }
        display = Array(raw.size) { raw[it].first }
        freq = IntArray(raw.size) { raw[it].second }
        for (i in words.indices) {
            index.putIfAbsent(words[i], i)
            val w = words[i].replace("'", "")
            if (w.length >= 2) byFirstLast.getOrPut(key(w.first(), w.last())) { ArrayList() }.add(i)
        }
    }

    private fun key(a: Char, b: Char) = (a.code shl 16) or b.code

    private fun score(i: Int): Double {
        val u = userWords()[words[i]] ?: userWords()[display[i]] ?: 0
        return ln(freq[i].toDouble() + 1) + u * 1.5
    }

    fun isWord(w: String): Boolean {
        val lw = w.lowercase()
        return index.containsKey(lw) || userWords().containsKey(w) || userWords().containsKey(lw)
    }

    private fun applyCase(typed: String, idx: Int): String {
        val d = display[idx]
        if (d != words[idx]) return d // proper casing like "I", "I'm"
        return matchCase(typed, d)
    }

    fun matchCase(typed: String, w: String): String = when {
        typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> w.uppercase()
        typed.firstOrNull()?.isUpperCase() == true -> w.replaceFirstChar { it.uppercase() }
        else -> w
    }

    fun completions(prefix: String, limit: Int): List<String> {
        val p = prefix.lowercase()
        if (p.isEmpty()) return emptyList()
        var lo = 0; var hi = words.size
        while (lo < hi) { val m = (lo + hi) ushr 1; if (words[m] < p) lo = m + 1 else hi = m }
        val found = ArrayList<Int>()
        var i = lo
        while (i < words.size && words[i].startsWith(p) && found.size < 3000) { if (words[i] != p) found.add(i); i++ }
        val userExtra = userWords().keys.filter { it.lowercase().startsWith(p) && it.lowercase() != p && !index.containsKey(it.lowercase()) }
        val ranked = found.sortedByDescending { score(it) - 0.25 * (words[it].length - p.length) }.take(limit).map { applyCase(prefix, it) }
        return (userExtra.take(2).map { matchCase(prefix, it) } + ranked).take(limit)
    }

    private val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    private fun keyPos(c: Char): Pair<Float, Float>? {
        for ((r, row) in rows.withIndex()) { val i = row.indexOf(c); if (i >= 0) return (i + r * 0.5f) to r.toFloat() }
        return null
    }
    private fun keyDist(a: Char, b: Char): Float {
        val pa = keyPos(a) ?: return 3f; val pb = keyPos(b) ?: return 3f
        return hypot(pa.first - pb.first, pa.second - pb.second)
    }

    private val alphabet = "abcdefghijklmnopqrstuvwxyz'"

    private fun edits1(w: String): Map<String, Double> {
        val out = HashMap<String, Double>()
        for (i in 0..w.length) {
            if (i < w.length) out.merge(w.removeRange(i, i + 1), 1.2, ::minOf)                       // deletion
            if (i < w.length - 1) out.merge(w.substring(0, i) + w[i + 1] + w[i] + w.substring(i + 2), 1.0, ::minOf) // transposition
            for (c in alphabet) {
                if (i < w.length && c != w[i]) {
                    val penalty = if (keyDist(c, w[i]) <= 1.2f) 0.6 else 1.4                          // substitution (adjacent keys are cheap)
                    out.merge(w.substring(0, i) + c + w.substring(i + 1), penalty, ::minOf)
                }
                out.merge(w.substring(0, i) + c + w.substring(i), 1.1, ::minOf)                        // insertion
            }
        }
        return out
    }

    data class Correction(val word: String, val confidence: Double)

    fun corrections(typed: String, limit: Int, deep: Boolean): List<Correction> {
        val w = typed.lowercase()
        if (w.isEmpty() || w.length > 20) return emptyList()
        val cands = HashMap<Int, Double>()
        val e1 = edits1(w)
        for ((s, pen) in e1) index[s]?.let { idx -> cands.merge(idx, score(idx) - pen * 3.0, ::maxOf) }
        if (deep && cands.isEmpty() && w.length >= 4) {
            for ((s1, p1) in e1) for ((s2, p2) in edits1(s1)) index[s2]?.let { idx -> cands.merge(idx, score(idx) - (p1 + p2) * 3.0, ::maxOf) }
        }
        return cands.entries.sortedByDescending { it.value }.take(limit).map { Correction(applyCase(typed, it.key), it.value) }
    }

    /** The word to auto-correct to when the user hits space, or null to keep what was typed. */
    fun autoCorrect(typed: String): String? {
        if (typed.length < 2 || isWord(typed) || typed.any { !it.isLetter() && it != '\'' }) return null
        if (typed.lowercase() == "im") return "I'm"
        val c = corrections(typed, 2, deep = true)
        val top = c.firstOrNull() ?: return null
        if (top.confidence < 5.5) return null
        if (c.size > 1 && top.confidence - c[1].confidence < 0.4) return null
        return top.word
    }

    // ---------------------------------------------------------------- glide typing
    private fun resample(pts: List<PointF>, n: Int): List<PointF> {
        if (pts.size < 2) return List(n) { pts.firstOrNull() ?: PointF() }
        var total = 0f
        for (i in 1 until pts.size) total += hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
        if (total == 0f) return List(n) { pts[0] }
        val step = total / (n - 1)
        val out = ArrayList<PointF>(n)
        out.add(PointF(pts[0].x, pts[0].y))
        var acc = 0f
        var prev = PointF(pts[0].x, pts[0].y)
        var i = 1
        while (i < pts.size && out.size < n) {
            val cur = pts[i]
            val d = hypot(cur.x - prev.x, cur.y - prev.y)
            if (acc + d >= step && d > 0) {
                val t = (step - acc) / d
                val q = PointF(prev.x + t * (cur.x - prev.x), prev.y + t * (cur.y - prev.y))
                out.add(q); prev = q; acc = 0f
            } else { acc += d; prev = cur; i++ }
        }
        while (out.size < n) out.add(PointF(pts.last().x, pts.last().y))
        return out
    }

    private fun pathLength(p: List<PointF>): Float {
        var t = 0f
        for (i in 1 until p.size) t += hypot(p[i].x - p[i - 1].x, p[i].y - p[i - 1].y)
        return t
    }

    /**
     * Template-matching gesture decoder: compares the finger path with the ideal path through
     * each candidate word's key centres (filtered by start/end keys), combined with word frequency.
     */
    fun decodeGlide(path: List<PointF>, centers: Map<Char, PointF>, keyWidth: Float, limit: Int = 6): List<String> {
        if (path.size < 2 || centers.isEmpty()) return emptyList()
        val n = 48
        val sp = resample(path, n)
        val plen = pathLength(path)
        fun near(p: PointF, radius: Float) = centers.filter { hypot(it.value.x - p.x, it.value.y - p.y) < radius }.keys
        val starts = near(path.first(), keyWidth * 1.1f)
        val ends = near(path.last(), keyWidth * 1.1f)
        val scored = ArrayList<Pair<Double, Int>>()
        for (a in starts) for (b in ends) {
            val list = byFirstLast[key(a, b)] ?: continue
            for (idx in list) {
                val w = words[idx].replace("'", "")
                val tpl = ArrayList<PointF>()
                var last = ' '
                var ok = true
                for (c in w) {
                    if (c == last) continue
                    val p = centers[c]; if (p == null) { ok = false; break }
                    tpl.add(p); last = c
                }
                if (!ok || tpl.isEmpty()) continue
                val tlen = pathLength(tpl)
                if (tpl.size > 1 && (plen < tlen * 0.45f || plen > tlen * 2.4f + keyWidth)) continue
                val rt = resample(tpl, n)
                var d = 0.0
                for (k in 0 until n) d += hypot(sp[k].x - rt[k].x, sp[k].y - rt[k].y)
                d /= n * keyWidth
                val s = d * 6.0 - score(idx) * 0.35
                scored.add(s to idx)
            }
        }
        scored.sortBy { it.first }
        val seen = LinkedHashSet<String>()
        for ((_, idx) in scored) { seen.add(display[idx]); if (seen.size >= limit) break }
        return seen.toList()
    }
}
