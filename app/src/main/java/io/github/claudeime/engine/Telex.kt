package io.github.claudeime.engine

/**
 * Vietnamese Telex input for one word: the raw keystrokes ("vieetj") are turned into the
 * written form ("việt"). Pure function of the keystrokes, so backspace drops a keystroke.
 *
 *  aa→â  aw→ă  ee→ê  oo→ô  ow→ơ  uw→ư  uow→ươ  w→ư  dd→đ
 *  tones: s sắc, f huyền, r hỏi, x ngã, j nặng, z removes; typing the same tone key twice
 *  cancels it and keeps the letter (e.g. "ss" → "s").
 */
object Telex {
    private const val BASES = "aăâeêioôơuưy"
    // tone order: none, huyền(f), sắc(s), hỏi(r), ngã(x), nặng(j)
    private val TABLE = arrayOf(
        "aàáảãạ", "ăằắẳẵặ", "âầấẩẫậ", "eèéẻẽẹ", "êềếểễệ", "iìíỉĩị",
        "oòóỏõọ", "ôồốổỗộ", "ơờớởỡợ", "uùúủũụ", "ưừứửữự", "yỳýỷỹỵ"
    )
    private val toneKeys = mapOf('f' to 1, 's' to 2, 'r' to 3, 'x' to 4, 'j' to 5)

    private fun isVowel(c: Char) = BASES.indexOf(c.lowercaseChar()) >= 0

    fun convert(raw: CharSequence): String {
        val b = StringBuilder()          // letters without tone marks
        var tone = 0
        var lastToneKey: Char? = null
        var lastMod: String? = null      // last modifier sequence applied, for "aaa" → "aa"
        for (ch in raw) {
            val lc = ch.lowercaseChar()
            val upper = ch.isUpperCase()
            val hasVowel = b.any { isVowel(it) }
            // tone keys (only when there is a vowel to carry the mark)
            val t = toneKeys[lc]
            if (t != null && hasVowel) {
                if (lastToneKey == lc) { tone = 0; b.append(ch); lastToneKey = null; continue }
                tone = t; lastToneKey = lc; continue
            }
            if (lc == 'z' && hasVowel && tone != 0) { tone = 0; lastToneKey = null; continue }
            lastToneKey = null
            val last = b.lastOrNull()
            val ll = last?.lowercaseChar()
            fun setLast(c: Char) { b.setCharAt(b.length - 1, if (last!!.isUpperCase()) c.uppercaseChar() else c) }
            when {
                lc == 'd' && ll == 'd' && lastMod != "dd" -> { setLast('đ'); lastMod = "dd"; continue }
                lc == 'd' && ll == 'đ' && lastMod == "dd" -> { setLast('d'); b.append(ch); lastMod = null; continue }
                (lc == 'a' || lc == 'e' || lc == 'o') && ll == lc && lastMod != "$lc$lc" -> {
                    setLast(when (lc) { 'a' -> 'â'; 'e' -> 'ê'; else -> 'ô' }); lastMod = "$lc$lc"; continue
                }
                (lc == 'a' && ll == 'â' || lc == 'e' && ll == 'ê' || lc == 'o' && ll == 'ô') && lastMod == "$lc$lc" -> {
                    setLast(lc); b.append(ch); lastMod = null; continue
                }
                lc == 'w' -> {
                    if (applyW(b)) { lastMod = "w"; continue }
                    if (lastMod == "w") { lastMod = null }  // fall through: literal w after an undo
                    else if (b.isEmpty() || !b.any { isVowel(it) }) { b.append(if (upper) 'Ư' else 'ư'); lastMod = "w"; continue }
                }
            }
            lastMod = null
            b.append(ch)
        }
        return render(b, tone)
    }

    /** ow→ơ, aw→ă, uw→ư, uow/uơ→ươ on the last vowel group. Returns false if nothing changed. */
    private fun applyW(b: StringBuilder): Boolean {
        var i = b.length - 1
        while (i >= 0 && !isVowel(b[i])) i--
        if (i < 0) return false
        var start = i
        while (start > 0 && isVowel(b[start - 1])) start--
        val group = b.substring(start, i + 1).lowercase()
        fun put(idx: Int, c: Char) { b.setCharAt(idx, if (b[idx].isUpperCase()) c.uppercaseChar() else c) }
        val uo = group.indexOf("uo")
        if (uo >= 0) { put(start + uo, 'ư'); put(start + uo + 1, 'ơ'); return true }
        if (group.contains("ươ") || group.contains("uơ") || group.contains("ưo")) {
            val k = group.indexOfFirst { it == 'u' || it == 'ư' }
            put(start + k, 'ư'); put(start + k + 1, 'ơ'); return true
        }
        for (j in i downTo start) {
            when (b[j].lowercaseChar()) {
                'a' -> { put(j, 'ă'); return true }
                'o' -> { put(j, 'ơ'); return true }
                'u' -> { put(j, 'ư'); return true }
            }
        }
        return false
    }

    private fun render(b: StringBuilder, tone: Int): String {
        if (tone == 0) return b.toString()
        val pos = tonePosition(b) ?: return b.toString()
        val c = b[pos]
        val base = BASES.indexOf(c.lowercaseChar())
        val marked = TABLE[base][tone]
        val out = StringBuilder(b)
        out.setCharAt(pos, if (c.isUpperCase()) marked.uppercaseChar() else marked)
        return out.toString()
    }

    /** Index of the vowel that carries the tone mark (modern style). */
    private fun tonePosition(b: CharSequence): Int? {
        val s = b.toString().lowercase()
        var end = s.length - 1
        while (end >= 0 && !isVowel(s[end])) end--
        if (end < 0) return null
        var start = end
        while (start > 0 && isVowel(s[start - 1])) start--
        // "qu" and "gi" belong to the initial consonant
        if (start > 0 && end > start && ((s[start] == 'u' && s[start - 1] == 'q') || (s[start] == 'i' && s[start - 1] == 'g'))) start++
        val group = s.substring(start, end + 1)
        val finalConsonant = end < s.length - 1
        for ((k, c) in group.withIndex()) if (c == 'ơ' || c == 'ê' || c == 'â' || c == 'ă' || c == 'ô') return start + k
        val uw = group.indexOf('ư'); if (uw >= 0 && group.length == 1) return start + uw
        return when {
            group.length == 1 -> start
            finalConsonant -> start + 1
            group.length == 3 -> start + 1
            group in setOf("oa", "oe", "uy") -> start + 1
            else -> start
        }
    }
}
