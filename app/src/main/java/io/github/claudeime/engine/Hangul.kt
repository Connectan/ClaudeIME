package io.github.claudeime.engine

/**
 * Korean 2-beolsik (두벌식) composition: turns a sequence of compatibility jamo (ㄱ, ㅏ, …) as typed
 * into precomposed syllables (가, 각, 갃 …). Pure function of the typed sequence, so backspace
 * simply drops the last jamo and recomposes.
 */
object Hangul {
    private const val CHO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
    private const val JUNG = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
    // index 0 = no final consonant
    private const val JONG = "\u0000ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"

    private val vowelPairs = mapOf(
        "ㅗㅏ" to 'ㅘ', "ㅗㅐ" to 'ㅙ', "ㅗㅣ" to 'ㅚ', "ㅜㅓ" to 'ㅝ', "ㅜㅔ" to 'ㅞ', "ㅜㅣ" to 'ㅟ', "ㅡㅣ" to 'ㅢ'
    )
    private val finalPairs = mapOf(
        "ㄱㅅ" to 'ㄳ', "ㄴㅈ" to 'ㄵ', "ㄴㅎ" to 'ㄶ', "ㄹㄱ" to 'ㄺ', "ㄹㅁ" to 'ㄻ', "ㄹㅂ" to 'ㄼ',
        "ㄹㅅ" to 'ㄽ', "ㄹㅌ" to 'ㄾ', "ㄹㅍ" to 'ㄿ', "ㄹㅎ" to 'ㅀ', "ㅂㅅ" to 'ㅄ'
    )
    private val finalSplit = finalPairs.entries.associate { (k, v) -> v to (k[0] to k[1]) }

    fun isConsonant(c: Char) = CHO.indexOf(c) >= 0 || (c != '\u0000' && JONG.indexOf(c) > 0)
    fun isVowel(c: Char) = JUNG.indexOf(c) >= 0
    fun isJamo(c: Char) = isConsonant(c) || isVowel(c)

    fun compose(jamo: CharSequence): String {
        val out = StringBuilder()
        var cho: Char? = null
        var jung: Char? = null
        var jong: Char? = null

        fun flush() {
            val ci = cho?.let { CHO.indexOf(it) } ?: -1
            val vi = jung?.let { JUNG.indexOf(it) } ?: -1
            if (ci >= 0 && vi >= 0) {
                val ti = jong?.let { JONG.indexOf(it) } ?: 0
                out.append((0xAC00 + (ci * 21 + vi) * 28 + ti.coerceAtLeast(0)).toChar())
            } else {
                cho?.let { out.append(it) }; jung?.let { out.append(it) }; jong?.let { out.append(it) }
            }
            cho = null; jung = null; jong = null
        }

        for (c in jamo) {
            when {
                isConsonant(c) -> when {
                    cho == null && jung == null -> cho = c
                    jung == null -> { flush(); cho = c }                       // consonant after a lone consonant
                    cho == null -> { flush(); cho = c }                        // after a lone vowel
                    jong == null -> if (JONG.indexOf(c) > 0) jong = c else { flush(); cho = c }  // ㄸㅃㅉ can't be finals
                    else -> {
                        val pair = finalPairs["$jong$c"]
                        if (pair != null) jong = pair else { flush(); cho = c }
                    }
                }
                isVowel(c) -> when {
                    cho == null && jung == null -> jung = c
                    jung == null -> jung = c
                    jong == null -> {
                        val pair = vowelPairs["$jung$c"]
                        if (pair != null) jung = pair else { flush(); jung = c }
                    }
                    else -> {
                        // the final consonant moves to the next syllable: 갑 + ㅏ → 가바, 값 + ㅏ → 갑사
                        val j = jong!!
                        val split = finalSplit[j]
                        val moved: Char
                        if (split != null) { jong = split.first; moved = split.second } else { jong = null; moved = j }
                        flush()
                        cho = moved; jung = c
                    }
                }
                else -> { flush(); out.append(c) }
            }
        }
        flush()
        return out.toString()
    }
}
