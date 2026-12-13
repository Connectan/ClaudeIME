package io.github.claudeime.ai

import io.github.claudeime.keyboard.TranslateLangs

/**
 * Recognises "… を中国語に翻訳して" in the assistant's instruction. A small on-device model handles
 * that badly as a free instruction (Chinese came out as Korean), so it goes to the translator with
 * the language named outright.
 */
object TranslateIntent {
    class Found(val lang: TranslateLangs.Lang, val text: String)

    private val aliases: List<Pair<String, String>> by lazy {
        (TranslateLangs.all.map { it.ja to it.code } + listOf(
            "中国語" to "zh-Hans", "簡体字中国語" to "zh-Hans", "簡体字" to "zh-Hans", "中文" to "zh-Hans",
            "繁体字中国語" to "zh-Hant", "繁体字" to "zh-Hant", "台湾語" to "zh-Hant", "ハングル" to "ko",
        )).sortedByDescending { it.first.length }
    }
    private val tail = Regex("""^(の文章)?\s*(に|へ|で)?\s*(翻訳|訳|直|変換|して|お願い|$)""")

    /** [body] is the text box; with none, the words before the language name are what to translate. */
    fun parse(instruction: String, body: String): Found? {
        val s = instruction.trim()
        for ((name, code) in aliases) {
            val at = s.indexOf(name)
            if (at < 0) continue
            val after = s.substring(at + name.length)
            val match = tail.find(after) ?: continue
            // Anything further ("…翻訳して丁寧に") is a richer instruction: leave it to the assistant.
            val rest = after.substring(match.range.last + 1).trim().trimEnd('。', '！', '!', '.')
            if (rest !in listOf("", "して", "してください", "して下さい", "て", "てください", "す", "する", "してほしい", "ください", "します")) continue
            val before = s.substring(0, at).trim()
                .removeSuffix("って").removeSuffix("を").trim()
                .trimEnd('、', '，', ',', '。', ' ', '　')
                .removeSurrounding("「", "」").removeSurrounding("\"")
            val pointing = before.isEmpty() || before in listOf("これ", "この文", "この文章", "本文", "上の文", "上の文章", "全部")
            val text = if (body.isNotBlank()) { if (pointing) body else return null } else { if (pointing) return null else before }
            val lang = TranslateLangs.byCode(code) ?: continue
            return Found(lang, text)
        }
        return null
    }
}
