package io.github.claudeime.engine

/** Romaji → hiragana conversion (Hepburn + common IME extensions). */
object Romaji {
    private val table: Map<String, String> = buildTable()
    private val prefixes: Set<String> = table.keys.flatMap { k -> (1 until k.length).map { k.substring(0, it) } }.toSet()

    private fun buildTable(): Map<String, String> {
        val t = HashMap<String, String>()
        fun row(cons: String, kana: String) {
            val vowels = "aiueo"
            for (i in 0 until 5) if (kana[i] != '_') t[cons + vowels[i]] = kana[i].toString()
        }
        row("", "あいうえお")
        row("k", "かきくけこ"); row("s", "さしすせそ"); row("t", "たちつてと"); row("n", "なにぬねの")
        row("h", "はひふへほ"); row("m", "まみむめも"); row("y", "や_ゆ_よ"); row("r", "らりるれろ")
        row("w", "わ_う_を"); row("g", "がぎぐげご"); row("z", "ざじずぜぞ"); row("d", "だぢづでど")
        row("b", "ばびぶべぼ"); row("p", "ぱぴぷぺぽ"); row("l", "ぁぃぅぇぉ"); row("x", "ぁぃぅぇぉ")
        row("c", "かしくせこ")
        fun yoon(cons: String, base: String, smalls: String = "ゃぃゅぇょ") {
            val vowels = "aiueo"
            for (i in 0 until 5) t[cons + vowels[i]] = base + smalls[i]
        }
        yoon("ky", "き"); yoon("sy", "し"); yoon("sh", "し", "ゃ_ゅぇょ"); yoon("ty", "ち"); yoon("ch", "ち", "ゃ_ゅぇょ")
        yoon("cy", "ち"); yoon("ny", "に"); yoon("hy", "ひ"); yoon("my", "み"); yoon("ry", "り"); yoon("gy", "ぎ")
        yoon("zy", "じ"); yoon("jy", "じ"); yoon("j", "じ", "ゃ_ゅぇょ"); yoon("dy", "ぢ"); yoon("by", "び"); yoon("py", "ぴ")
        yoon("f", "ふ", "ぁぃ_ぇぉ"); yoon("fy", "ふ"); yoon("v", "ゔ", "ぁぃ_ぇぉ"); yoon("vy", "ゔ")
        yoon("th", "て", "ゃぃゅぇょ"); yoon("dh", "で", "ゃぃゅぇょ"); yoon("ts", "つ", "ぁぃ_ぇぉ")
        yoon("wh", "う", "ぁぃ_ぇぉ"); yoon("q", "く", "ぁぃ_ぇぉ"); yoon("gw", "ぐ", "ぁぃぅぇぉ"); yoon("kw", "く", "ぁぃぅぇぉ")
        yoon("tw", "と", "ぁぃぅぇぉ"); yoon("dw", "ど", "ぁぃぅぇぉ")
        // clean up placeholder entries
        t.entries.removeIf { it.value.contains('_') }
        t["shi"] = "し"; t["chi"] = "ち"; t["tsu"] = "つ"; t["fu"] = "ふ"; t["ji"] = "じ"; t["vu"] = "ゔ"; t["qu"] = "く"
        t["wi"] = "うぃ"; t["we"] = "うぇ"; t["whu"] = "う"; t["ye"] = "いぇ"; t["wyi"] = "ゐ"; t["wye"] = "ゑ"
        t["nn"] = "ん"; t["n'"] = "ん"; t["xn"] = "ん"
        t["ltu"] = "っ"; t["xtu"] = "っ"; t["ltsu"] = "っ"; t["xtsu"] = "っ"
        t["lya"] = "ゃ"; t["lyu"] = "ゅ"; t["lyo"] = "ょ"; t["xya"] = "ゃ"; t["xyu"] = "ゅ"; t["xyo"] = "ょ"
        t["lwa"] = "ゎ"; t["xwa"] = "ゎ"; t["lka"] = "ヵ"; t["xka"] = "ヵ"; t["lke"] = "ヶ"; t["xke"] = "ヶ"
        t["-"] = "ー"; t[","] = "、"; t["."] = "。"; t["["] = "「"; t["]"] = "」"; t["/"] = "・"; t["~"] = "〜"
        t["z-"] = "〜"; t["zh"] = "←"; t["zj"] = "↓"; t["zk"] = "↑"; t["zl"] = "→"; t["z."] = "…"; t["z/"] = "・"
        return t
    }

    private fun isConsonant(c: Char) = c in 'a'..'z' && c !in "aiueon"

    /**
     * Converts a run of lowercase romaji. Returns (kana, unconverted tail) where the tail
     * is a prefix of some table key and must stay latin until more letters arrive.
     */
    fun convert(input: String, final: Boolean = false): Pair<String, String> {
        val out = StringBuilder()
        var i = 0
        while (i < input.length) {
            // double consonant → っ
            if (i + 1 < input.length && input[i] == input[i + 1] && isConsonant(input[i])) {
                out.append('っ'); i++; continue
            }
            if (input[i] == 'n' && i + 1 < input.length && input[i + 1] == 'n') {
                if (i + 2 < input.length) {
                    // "nna" → ん + な ; "nnk"/"nnn" → ん + …
                    if (input[i + 2] in "aiueoy") { out.append('ん'); i += 1 } else { out.append('ん'); i += 2 }
                    continue
                }
                if (final) { out.append('ん'); i += 2; continue }
                return out.toString() to "nn"
            }
            // n before a consonant (not y) → ん
            if (input[i] == 'n' && i + 1 < input.length && input[i + 1] !in "aiueoy'") {
                out.append('ん'); i++; continue
            }
            var matched = false
            for (len in minOf(4, input.length - i) downTo 1) {
                val s = input.substring(i, i + len)
                val k = table[s]
                if (k != null) {
                    // "n" alone could still be "na"... keep pending unless final
                    if (s == "n" && !final && i + 1 == input.length) break
                    out.append(k); i += len; matched = true; break
                }
            }
            if (matched) continue
            val rest = input.substring(i)
            if (!final && (rest in prefixes || rest == "n")) return out.toString() to rest
            if (final && rest == "n") { out.append('ん'); return out.toString() to "" }
            // unconvertible character: keep as is
            out.append(input[i]); i++
        }
        return out.toString() to ""
    }

    fun isRomajiChar(c: Char) = c in 'a'..'z' || c == '\''
}
