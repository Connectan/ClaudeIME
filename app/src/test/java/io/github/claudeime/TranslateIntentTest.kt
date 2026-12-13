package io.github.claudeime

import io.github.claudeime.ai.TranslateIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TranslateIntentTest {
    private fun run(instruction: String, body: String = "") =
        TranslateIntent.parse(instruction, body)?.let { it.lang.code to it.text }

    @Test fun textInsideTheInstruction() {
        assertEquals("zh-Hans" to "こんにちは", run("こんにちは、を中国語に翻訳して"))
        assertEquals("ko" to "ありがとう", run("「ありがとう」を韓国語に訳してください"))
    }

    @Test fun textInTheBox() {
        assertEquals("zh-Hans" to "おはよう", run("中国語に翻訳して", "おはよう"))
        assertEquals("zh-Hant" to "おはよう", run("これを繁体字中国語にして", "おはよう"))
    }

    @Test fun otherInstructionsStayWithTheAssistant() {
        assertNull(run("中国語の挨拶を教えて"))
        assertNull(run("丁寧にして", "やあ"))
        assertNull(run("英語に翻訳して丁寧にして", "やあ"))
        assertNull(run("中国語に翻訳して"))
    }
}
