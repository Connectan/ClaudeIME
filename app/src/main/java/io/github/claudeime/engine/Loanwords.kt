package io.github.claudeime.engine

/**
 * English spellings for katakana words ("こんぴゅーたー" → computer), from assets/loan.txt. The
 * system dictionary only turns those readings into katakana.
 */
class Loanwords(lines: List<String>) {
    /** (katakana, English spellings) */
    private val words = ArrayList<Pair<String, List<String>>>()
    private val exact = HashMap<String, List<String>>()

    init {
        for (line in lines) {
            if (line.startsWith("#")) continue
            for (entry in line.split(' ')) {
                val eq = entry.indexOf('=')
                if (eq <= 0) continue
                val kana = entry.substring(0, eq)
                val english = entry.substring(eq + 1).split(',').map { it.replace('_', ' ') }
                words.add(kana to english)
                exact.merge(normal(kana), english) { a, b -> (a + b).distinct() }
            }
        }
        words.sortBy { it.first.length }
    }

    /** コンピュータ and コンピューター are the same word. */
    private fun normal(kana: String) = kana.trimEnd('ー')

    fun of(reading: String): List<String> = exact[normal(Kana.toKatakana(reading))].orEmpty()

    /** Words still being typed: (hiragana reading of the whole word, English). Shortest first. */
    fun startingWith(reading: String, limit: Int): List<Pair<String, String>> {
        if (reading.length < 3) return emptyList()
        val kana = Kana.toKatakana(reading)
        return words.asSequence().filter { it.first.length > kana.length && it.first.startsWith(kana) }
            .take(limit).map { (k, english) -> hiragana(k) to english.first() }.toList()
    }

    private fun hiragana(s: String) = String(CharArray(s.length) { i -> s[i].let { if (it in 'ァ'..'ヶ') it - 0x60 else it } })
}
