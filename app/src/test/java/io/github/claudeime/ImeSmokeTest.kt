package io.github.claudeime

import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.EditText
import io.github.claudeime.engine.*
import io.github.claudeime.keyboard.Code
import io.github.claudeime.keyboard.Key
import io.github.claudeime.keyboard.Layout
import io.github.claudeime.settings.MainActivity
import io.github.claudeime.settings.SettingsActivity
import io.github.claudeime.settings.UserDictActivity
import io.github.claudeime.ui.Glyph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel

open class TestIME : ClaudeIME() {
    var ic: InputConnection? = null
    var info: EditorInfo? = null
    override fun getCurrentInputConnection(): InputConnection? = ic
    override fun getCurrentInputEditorInfo(): EditorInfo? = info
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImeSmokeTest {

    private fun idle() {
        repeat(40) { Thread.sleep(15); shadowOf(Looper.getMainLooper()).idle() }
    }

    private fun setup(inputType: Int = InputType.TYPE_CLASS_TEXT, hint: String? = null): Triple<TestIME, EditText, View> {
        val ime = Robolectric.buildService(TestIME::class.java).create().get()
        idle()
        val map = { n: String -> File("src/main/assets/$n").let { RandomAccessFile(it, "r").channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) } }
        val conv = Converter(SystemDictionary(map("sys.dic")), Connector(map("conn.bin")), PosTable(File("src/main/assets/pos.bin").readBytes()), UserStore.get(ime))
        val emoji = EmojiData(ime)
        conv.emojiLookup = { emoji.forWord(it) }
        ime.setEnginesForTest(conv, EnglishEngine(File("src/main/assets/en.txt").readLines()) { emptyMap() }, emoji)
        val edit = EditText(ime)
        val info = EditorInfo().apply { this.inputType = inputType; imeOptions = EditorInfo.IME_ACTION_SEND; hintText = hint }
        edit.inputType = inputType
        edit.hint = hint
        ime.ic = edit.onCreateInputConnection(info)
        ime.info = info
        val view = ime.onCreateInputView()
        ime.onStartInputView(info, false)
        view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.AT_MOST))
        view.layout(0, 0, 1080, view.measuredHeight)
        idle()
        return Triple(ime, edit, view)
    }

    private fun key(ime: TestIME, label: String): Key = ime.keyboardForTest()!!.keys.first { it.label == label }
    private fun code(ime: TestIME, c: Int): Key = ime.keyboardForTest()!!.keys.first { it.code == c }

    @Test
    fun japaneseFlickTypingConversionAndCommit() {
        val (ime, edit, _) = setup()
        assertEquals(Layout.JA_12, ime.keyboardForTest()!!.id)
        // わ た さ→し (toggle), then 変換
        ime.onTap(key(ime, "わ")); ime.onTap(key(ime, "た")); ime.onTap(key(ime, "さ")); ime.onTap(key(ime, "さ"))
        idle()
        println("composing: '${edit.text}'  predictions=" + ime.candidatesForTest().take(6).map { it.surface })
        assertEquals("わたし", edit.text.toString())
        ime.onTap(code(ime, Code.SPACE))
        println("converted: '${edit.text}' cands=" + ime.candidatesForTest().take(6).map { it.surface })
        assertEquals("私", edit.text.toString())
        ime.onTap(code(ime, Code.ENTER))
        idle()
        assertEquals("私", edit.text.toString())
        println("next-word: " + ime.candidatesForTest().map { it.surface })
        // flick: は → (up) ふ ; then commit via candidate
        ime.onFlick(key(ime, "は"), "は")
        ime.onTap(key(ime, "か")); ime.onTap(key(ime, "か")); ime.onTap(key(ime, "か")) // く
        ime.onTap(code(ime, Code.DAKUTEN)) // く→ぐ
        idle()
        println("after flick/dakuten: '${edit.text}'")
        assertEquals("私はぐ", edit.text.toString())
        ime.onTap(code(ime, Code.DELETE)); ime.onTap(code(ime, Code.DELETE))
        assertEquals("私", edit.text.toString())
        // undo the last commit restores the reading
        ime.onTap(code(ime, Code.UNDO))
        println("after undo: '${edit.text}'")
    }

    @Test
    fun touchFlickAndLongPress() {
        val (ime, edit, _) = setup()
        val kv = ime.keyboardViewForTest()
        val a = key(ime, "あ")
        val x = a.rect.centerX(); val y = a.rect.centerY()
        val t = SystemClock.uptimeMillis()
        kv.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0))
        kv.dispatchTouchEvent(MotionEvent.obtain(t, t + 30, MotionEvent.ACTION_MOVE, x, y - 150, 0))
        kv.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, x, y - 150, 0))
        idle()
        println("flick up on あ: '${edit.text}'")
        assertEquals("う", edit.text.toString())
        // space-bar swipe and delete swipe paths must not crash
        val sp = code(ime, Code.SPACE)
        kv.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, sp.rect.centerX(), sp.rect.centerY(), 0))
        kv.dispatchTouchEvent(MotionEvent.obtain(t, t + 30, MotionEvent.ACTION_MOVE, sp.rect.centerX() - 200, sp.rect.centerY(), 0))
        kv.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, sp.rect.centerX() - 200, sp.rect.centerY(), 0))
        idle()
        // long-press mode key → QWERTY
        val m = code(ime, Code.MODE12)
        ime.onLongChoice(m, "QWERTY")
        assertEquals(Layout.JA_QWERTY, ime.keyboardForTest()!!.id)
        // romaji: k a n j i + space
        ime.onTap(ime.keyboardForTest()!!.keys.first { it.label == "k" }) // commits う first? no: appends
        for (c in "anji") ime.onTap(ime.keyboardForTest()!!.keys.first { it.label == c.toString() })
        idle()
        println("romaji composing: '${edit.text}'")
        assertTrue(edit.text.toString().endsWith("かんじ"))
        ime.onTap(code(ime, Code.SPACE))
        println("romaji converted: '${edit.text}'")
        ime.onTap(code(ime, Code.ENTER))
        assertTrue(edit.text.toString().contains("漢字") || edit.text.toString().contains("感じ"))
    }

    @Test
    fun englishAutocorrectAndPanels() {
        val (ime, edit, _) = setup(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        ime.onLongChoice(code(ime, Code.MODE12), "English")
        assertEquals(Layout.EN_QWERTY, ime.keyboardForTest()!!.id)
        for (c in "teh") ime.onTap(ime.keyboardForTest()!!.keys.first { it.label == c.toString() })
        idle()
        println("en suggestions: " + ime.candidatesForTest().map { it.surface })
        ime.onTap(code(ime, Code.SPACE))
        idle()
        println("after space: '${edit.text}'")
        assertEquals("The ", edit.text.toString())
        ime.onTap(code(ime, Code.DELETE)) // revert autocorrect
        println("after revert: '${edit.text}'")
        assertEquals("Teh", edit.text.toString())
        // panels
        for (g in listOf(Glyph.EMOJI, Glyph.CLIPBOARD, Glyph.CURSOR, Glyph.ONEHAND, Glyph.ONEHAND)) { ime.onToolbar(g); idle() }
        // the assistant has its own input line: typing goes there, at the caret, not into the app
        ime.onToolbar(Glyph.SPARK); idle()
        ime.onEmoji("b"); idle()
        ime.onAiCursor(0)
        ime.onEmoji("a"); idle()
        assertEquals("ab", ime.translateTextForTest())
        assertEquals("Teh", edit.text.toString())
        ime.onToolbar(Glyph.SPARK); idle()
        assertEquals(null, ime.translateTextForTest())
        ime.onToolbar(Glyph.EMOJI); idle()
        ime.onEmoji("😀"); idle()
        assertTrue(edit.text.toString().endsWith("😀"))
        ime.onEmojiSearch()
        ime.onTap(ime.keyboardForTest()!!.keys.first { it.label == "c" })
        ime.onTap(ime.keyboardForTest()!!.keys.first { it.label == "a" })
        ime.onTap(ime.keyboardForTest()!!.keys.first { it.label == "t" })
        idle()
        println("emoji search 'cat': " + ime.candidatesForTest().take(8).map { it.surface })
        assertTrue(ime.candidatesForTest().isNotEmpty())
        ime.onEdit("selectall"); ime.onEdit("left"); ime.onEdit("end")
        ime.onExpand(); idle()
    }

    private fun charKey(ime: TestIME, label: String): Key = ime.keyboardForTest()!!.keys.first { it.code == Code.CHAR && it.label == label }
    private fun typeKeys(ime: TestIME, s: String) { for (c in s) ime.onTap(charKey(ime, c.toString())) }

    @Test
    fun otherLanguagesKoreanRussianVietnamese() {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(org.robolectric.RuntimeEnvironment.getApplication())
            .edit().putStringSet("languages", setOf("ja", "en", "ko", "ru", "vi", "th")).commit()
        val (ime, edit, _) = setup()
        // globe key on the English keyboard cycles ja → en → vi → ru → ko → th (catalog order)
        ime.onLongChoice(code(ime, Code.MODE12), "English")
        ime.onTap(code(ime, Code.LANG))
        assertEquals(Layout.ALPHA, ime.keyboardForTest()!!.id)
        assertEquals("vi", ime.keyboardForTest()!!.langCode)
        ime.onTap(code(ime, Code.LANG))
        assertEquals("ru", ime.keyboardForTest()!!.langCode)
        typeKeys(ime, "привет")
        ime.onTap(code(ime, Code.SPACE))
        assertEquals("привет ", edit.text.toString())
        // Korean: jamo compose into syllables while typing, shift gives double consonants
        ime.switchLanguageForTest("ko")
        assertEquals("ko", ime.keyboardForTest()!!.langCode)
        typeKeys(ime, "ㅎㅏㄴㄱㅡㄹ")
        assertEquals("привет 한글", edit.text.toString())
        ime.onTap(code(ime, Code.DELETE))          // removes the last jamo only
        assertEquals("привет 한그", edit.text.toString())
        typeKeys(ime, "ㄹ")
        ime.onTap(code(ime, Code.SPACE))
        ime.onTap(code(ime, Code.SHIFT))
        ime.onTap(charKey(ime, "ㅂ"))               // shifted → ㅃ
        typeKeys(ime, "ㅏ")
        ime.onTap(code(ime, Code.SPACE))
        println("korean: '${edit.text}'")
        assertEquals("привет 한글 빠 ", edit.text.toString())
        // Vietnamese Telex
        ime.switchLanguageForTest("vi")
        typeKeys(ime, "vieetj")
        assertEquals("привет 한글 빠 việt", edit.text.toString())
        ime.onTap(code(ime, Code.SPACE))
        // Thai has no case: shift switches to the second layer
        ime.switchLanguageForTest("th")
        ime.onTap(charKey(ime, "ก"))
        ime.onTap(code(ime, Code.SHIFT))
        ime.onTap(charKey(ime, "ภ"))                // shifted → ๓
        println("all: '${edit.text}'")
        assertEquals("привет 한글 빠 việt ก๓", edit.text.toString())
        // the language long-press list and the space label follow the setting
        val lang = code(ime, Code.LANG)
        assertTrue(lang.longPress!!.containsAll(listOf("日本語", "English", "한국어", "Русский", "Tiếng Việt", "ไทย")))
        ime.onLongChoice(lang, "日本語")
        assertEquals(Layout.JA_12, ime.keyboardForTest()!!.id)
    }

    @Test
    fun globeKeyOnTwelveKey() {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(org.robolectric.RuntimeEnvironment.getApplication())
            .edit().putStringSet("languages", setOf("ja", "en", "zh-Hans")).commit()
        val (ime, _, _) = setup()
        assertEquals(Layout.JA_12, ime.keyboardForTest()!!.id)
        val globe = code(ime, Code.LANG)                     // the 12-key keyboard has a globe key
        assertEquals(listOf("日本語", "English", "中文(简体)"), globe.longPress)
        ime.onTap(globe)
        assertEquals(Layout.EN_QWERTY, ime.keyboardForTest()!!.id)
        ime.onTap(code(ime, Code.LANG))
        assertEquals("zh-Hans", ime.keyboardForTest()!!.langCode)
        ime.onTap(code(ime, Code.LANG))
        assertEquals(Layout.JA_12, ime.keyboardForTest()!!.id)
        ime.onLongChoice(code(ime, Code.LANG), "中文(简体)")
        assertEquals("zh-Hans", ime.keyboardForTest()!!.langCode)
    }

    @Test
    fun flickGuideOnlyAfterHolding() {
        val (ime, edit, _) = setup()
        val kv = ime.keyboardViewForTest()
        val a = key(ime, "か")
        val x = a.rect.centerX(); val y = a.rect.centerY()
        val t = SystemClock.uptimeMillis()
        // hold still for over a second (guide appears), then flick right → け
        kv.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0))
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(1200))
        kv.dispatchTouchEvent(MotionEvent.obtain(t, t + 1300, MotionEvent.ACTION_MOVE, x + 150, y, 0))
        kv.dispatchTouchEvent(MotionEvent.obtain(t, t + 1350, MotionEvent.ACTION_UP, x + 150, y, 0))
        idle()
        assertEquals("け", edit.text.toString())
    }

    private fun touch(kv: View, action: Int, t: Long, x: Float, y: Float) =
        kv.dispatchTouchEvent(MotionEvent.obtain(t, SystemClock.uptimeMillis(), action, x, y, 0))

    @Test
    fun flickRobustness() {
        val (ime, edit, _) = setup()
        val kv = ime.keyboardViewForTest()
        val t = SystemClock.uptimeMillis()
        // 1) a fast flick whose only event after DOWN is the UP far away still counts as a flick (あ↑ → う)
        val a = key(ime, "あ")
        touch(kv, MotionEvent.ACTION_DOWN, t, a.rect.centerX(), a.rect.centerY())
        touch(kv, MotionEvent.ACTION_UP, t, a.rect.centerX(), a.rect.centerY() - 150)
        assertEquals("う", edit.text.toString())
        // 2) two thumbs overlapping: か pressed, さ pressed, か released, さ released → かさ (no letter lost)
        val ka = key(ime, "か"); val sa = key(ime, "さ")
        touch(kv, MotionEvent.ACTION_DOWN, t, ka.rect.centerX(), ka.rect.centerY())
        kv.dispatchTouchEvent(MotionEvent.obtain(t, SystemClock.uptimeMillis(), MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2,
            arrayOf(MotionEvent.PointerProperties().apply { id = 0 }, MotionEvent.PointerProperties().apply { id = 1 }),
            arrayOf(MotionEvent.PointerCoords().apply { x = ka.rect.centerX(); y = ka.rect.centerY() }, MotionEvent.PointerCoords().apply { x = sa.rect.centerX(); y = sa.rect.centerY() }),
            0, 0, 1f, 1f, 0, 0, 0, 0))
        kv.dispatchTouchEvent(MotionEvent.obtain(t, SystemClock.uptimeMillis(), MotionEvent.ACTION_POINTER_UP or (0 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2,
            arrayOf(MotionEvent.PointerProperties().apply { id = 0 }, MotionEvent.PointerProperties().apply { id = 1 }),
            arrayOf(MotionEvent.PointerCoords().apply { x = ka.rect.centerX(); y = ka.rect.centerY() }, MotionEvent.PointerCoords().apply { x = sa.rect.centerX(); y = sa.rect.centerY() }),
            0, 0, 1f, 1f, 0, 0, 0, 0))
        kv.dispatchTouchEvent(MotionEvent.obtain(t, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, 1,
            arrayOf(MotionEvent.PointerProperties().apply { id = 1 }),
            arrayOf(MotionEvent.PointerCoords().apply { x = sa.rect.centerX(); y = sa.rect.centerY() }),
            0, 0, 1f, 1f, 0, 0, 0, 0))
        idle()
        println("two thumbs: '${edit.text}'")
        assertEquals("うかさ", edit.text.toString())
        // 3) a late selection update from an earlier commit must not cut the current word (toggle still works)
        ime.onTap(code(ime, Code.ENTER))                       // commit うかさ
        ime.onTap(key(ime, "は"))
        ime.onUpdateSelection(0, 0, 3, 3, -1, -1)              // stale: sent for the commit, before は existed
        ime.onTap(key(ime, "は"))                              // toggles は → ひ
        println("after stale update: '${edit.text}'")
        assertEquals("うかさひ", edit.text.toString())
    }

    @Test
    fun securityCodesAreNeverLearned() {
        val us = UserStore.get(org.robolectric.RuntimeEnvironment.getApplication())
        for (s in listOf("123456", "１２３４", "4980 1234 5678 9012", "090-1234-5678", "123", "A7K9Q2", "ab12cd34"))
            assertTrue("$s sensitive", UserStore.isSensitive(s))
        for (s in listOf("記者", "3時", "iPhone", "2人", "hello", "第2回", "明日は10時に駅で"))
            assertTrue("$s ok", !UserStore.isSensitive(s))
        us.learn("123456", "123456", 0, 0)
        us.learn("きしゃ", "記者", 0, 0)
        assertTrue(us.learnedFor("123456").isEmpty())
        assertEquals("記者", us.learnedFor("きしゃ").first().surface)
        assertTrue(UserStore.isSensitiveClip("【LINE】認証番号：482913"))
        assertTrue(UserStore.isSensitiveClip("Your verification code is 482913"))
        assertTrue(UserStore.isSensitiveClip("482913"))
        assertTrue(!UserStore.isSensitiveClip("明日は10時に駅で待ち合わせ"))
        // code / number fields turn learning off entirely
        assertTrue(setup(hint = "認証コード").first.incognitoForTest())
        assertTrue(setup(InputType.TYPE_CLASS_NUMBER).first.incognitoForTest())
        assertTrue(setup(hint = "Security code").first.incognitoForTest())
        assertTrue(!setup(hint = "メッセージを入力").first.incognitoForTest())
        // password-shaped strings are never learned or kept
        for (s in listOf("Passw0rd!", "aB3\$xyz9", "hunter2!X")) assertTrue("$s", UserStore.isSensitive(s))
        assertTrue(!UserStore.isSensitive("Hello!"))
        assertTrue(UserStore.isSensitiveClip("Tr0ub4dor&3"))
        // password field: letters go straight in, nothing is composed, suggested or learned
        val (pw, pwEdit, _) = setup(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        assertTrue(pw.passwordFieldForTest() && pw.incognitoForTest())
        for (c in "secret") pw.onTap(pw.keyboardForTest()!!.keys.first { it.label == c.toString() })
        idle()
        assertEquals("secret", pwEdit.text.toString())
        assertTrue(android.view.inputmethod.BaseInputConnection.getComposingSpanStart(pwEdit.text) < 0)
        assertTrue(pw.candidatesForTest().none { it.surface.contains("secret") })
        assertTrue(us.enWords["secret"] == null)
    }

    /**
     * Sweep: on every keyboard that composes words, each letter key typed into an empty field must stay
     * composing (underlined), not be committed at once.
     */
    @Test
    fun everyLetterKeyKeepsComposing() {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(org.robolectric.RuntimeEnvironment.getApplication())
            .edit().putStringSet("languages", setOf("ja", "en", "zh-Hans", "zh-Hant", "ko", "vi")).commit()
        val bad = ArrayList<String>()
        val f = File("src/main/assets/zh.dic")
        val zh = PinyinDict(RandomAccessFile(f, "r").channel.map(FileChannel.MapMode.READ_ONLY, 0, f.length()))
        fun sweep(name: String, select: (TestIME) -> Unit, composes: (Key) -> Boolean) {
            val (probe, _, _) = setup(); probe.setChineseForTest(zh, null); select(probe)
            val labels = probe.keyboardForTest()!!.keys.filter { it.code == Code.CHAR && composes(it) }.map { it.label }
            for (label in labels) {
                val (ime, edit, _) = setup()
                ime.setChineseForTest(zh, null)
                select(ime)
                val k = ime.keyboardForTest()!!.keys.first { it.code == Code.CHAR && it.label == label }
                ime.onTap(k); idle()
                val composing = android.view.inputmethod.BaseInputConnection.getComposingSpanStart(edit.text) >= 0
                if (!composing) bad.add("$name:'$label'→'${edit.text}'")
            }
        }
        val letter = { k: Key -> k.label.length == 1 && k.label[0] in 'a'..'z' }
        sweep("ja-qwerty", { it.switchLanguageForTest("ja"); it.onLongChoice(code(it, Code.MODE12), "QWERTY") }, letter)
        sweep("en-qwerty", { it.switchLanguageForTest("en") }, letter)
        sweep("ja-12", { it.switchLanguageForTest("ja") }, { it.flick != null })
        sweep("zh-Hans", { it.switchLanguageForTest("zh-Hans") }, letter)
        sweep("vi", { it.switchLanguageForTest("vi") }, letter)
        sweep("ko", { it.switchLanguageForTest("ko") }, { io.github.claudeime.engine.Hangul.isJamo(it.label[0]) })
        println("sweep bad keys: $bad")
        assertTrue("committed immediately: $bad", bad.isEmpty())
    }

    /** Same sweep through real touch events, with a letter typed before each key (like the phone). */
    @Test
    fun everyLetterKeyByTouch() {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(org.robolectric.RuntimeEnvironment.getApplication())
            .edit().putStringSet("languages", setOf("ja", "en", "zh-Hans", "ko", "vi")).commit()
        val bad = ArrayList<String>()
        val f = File("src/main/assets/zh.dic")
        val zh = PinyinDict(RandomAccessFile(f, "r").channel.map(FileChannel.MapMode.READ_ONLY, 0, f.length()))
        fun tapTouch(ime: TestIME, k: Key) {
            val kv = ime.keyboardViewForTest()
            val t = SystemClock.uptimeMillis()
            kv.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, k.rect.centerX(), k.rect.centerY(), 0))
            kv.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, k.rect.centerX(), k.rect.centerY(), 0))
            idle()
        }
        fun sweep(name: String, first: String, select: (TestIME) -> Unit, composes: (Key) -> Boolean) {
            val (ime, edit, _) = setup(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
            ime.setChineseForTest(zh, null)
            select(ime)
            val labels = ime.keyboardForTest()!!.keys.filter { it.code == Code.CHAR && composes(it) }.map { it.label }
            for (label in labels) {
                edit.setText(""); ime.onFinishInput(); ime.onStartInputView(ime.info!!, true); select(ime); idle()
                val kb = ime.keyboardForTest()!!
                tapTouch(ime, kb.keys.first { it.code == Code.CHAR && it.label == first })
                tapTouch(ime, kb.keys.first { it.code == Code.CHAR && it.label == label })
                val cs = android.view.inputmethod.BaseInputConnection.getComposingSpanStart(edit.text)
                if (cs != 0) bad.add("$name:'$first$label'→'${edit.text}'(composing from $cs)")
            }
        }
        val letter = { k: Key -> k.label.length == 1 && k.label[0] in 'a'..'z' }
        sweep("ja-qwerty", "a", { it.switchLanguageForTest("ja"); it.onLongChoice(code(it, Code.MODE12), "QWERTY") }, letter)
        sweep("en-qwerty", "a", { it.switchLanguageForTest("en") }, letter)
        sweep("zh-Hans", "n", { it.switchLanguageForTest("zh-Hans") }, letter)
        sweep("vi", "a", { it.switchLanguageForTest("vi") }, letter)
        sweep("ja-12", "あ", { it.switchLanguageForTest("ja") }, { it.flick != null })
        println("touch sweep bad: $bad")
        assertTrue("committed: $bad", bad.isEmpty())
    }

    /** Every pinyin syllable and some common words stay composing letter by letter and produce Chinese candidates. */
    @Test
    fun everyPinyinSyllable() {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(org.robolectric.RuntimeEnvironment.getApplication())
            .edit().putStringSet("languages", setOf("ja", "en", "zh-Hans")).commit()
        val f = File("src/main/assets/zh.dic")
        val zh = PinyinDict(RandomAccessFile(f, "r").channel.map(FileChannel.MapMode.READ_ONLY, 0, f.length()))
        val (ime, edit, _) = setup()
        ime.setChineseForTest(zh, null)
        ime.switchLanguageForTest("zh-Hans")
        val bad = ArrayList<String>()
        val words = zh.syllables.sorted() + listOf("zhongguo", "gaoxing", "gege", "guangdong", "wogangganggang", "dongxi", "ganggang")
        for (w in words) {
            for ((i, c) in w.withIndex()) {
                ime.onTap(charKey(ime, c.toString()))
                val cs = android.view.inputmethod.BaseInputConnection.getComposingSpanStart(edit.text)
                if (cs != 0) { bad.add("$w@$i→'${edit.text}'"); break }
            }
            idle()
            val cands = ime.candidatesForTest()
            if (cands.isEmpty() || cands.first().kind == CandKind.RAW) bad.add("$w: no chinese candidates ${cands.take(2).map { it.surface }}")
            // clear for the next word
            repeat(w.length + 2) { ime.onTap(code(ime, Code.DELETE)) }
            edit.setText("")
        }
        println("pinyin sweep (${words.size}) bad: ${bad.take(40)}")
        assertTrue("bad: ${bad.take(40)}", bad.isEmpty())
    }

    /** Regression: a slightly long tap typed the key's corner symbol (g → &) and committed the word. */
    @Test
    fun slowTapTypesTheLetter() {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(org.robolectric.RuntimeEnvironment.getApplication())
            .edit().putStringSet("languages", setOf("ja", "en", "zh-Hans")).commit()
        for ((name, sel) in listOf<Pair<String, (TestIME) -> Unit>>(
            "en" to { it.switchLanguageForTest("en") },
            "ja-qwerty" to { it.switchLanguageForTest("ja"); it.onLongChoice(code(it, Code.MODE12), "QWERTY") })) {
            for (hold in listOf(250L, 450L, 900L)) {
                val (ime, edit, _) = setup()
                sel(ime)
                val kv = ime.keyboardViewForTest()
                for (label in listOf("a", "g")) {
                    val k = ime.keyboardForTest()!!.keys.first { it.code == Code.CHAR && it.label == label }
                    val t = SystemClock.uptimeMillis()
                    kv.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, k.rect.centerX(), k.rect.centerY(), 0))
                    shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(hold))
                    kv.dispatchTouchEvent(MotionEvent.obtain(t, t + hold, MotionEvent.ACTION_MOVE, k.rect.centerX() + 3, k.rect.centerY() - 2, 0))  // jitter
                    kv.dispatchTouchEvent(MotionEvent.obtain(t, t + hold, MotionEvent.ACTION_UP, k.rect.centerX() + 3, k.rect.centerY() - 2, 0))
                    idle()
                }
                println("$name hold=$hold → '${edit.text}'")
                assertEquals("$name hold=$hold", if (name == "en") "ag" else "あg", edit.text.toString())
                assertEquals(0, android.view.inputmethod.BaseInputConnection.getComposingSpanStart(edit.text))
            }
        }
        // sliding onto the symbol still types it
        val (ime, edit, _) = setup()
        ime.switchLanguageForTest("en")
        val kv = ime.keyboardViewForTest()
        val g = ime.keyboardForTest()!!.keys.first { it.code == Code.CHAR && it.label == "g" }
        val t = SystemClock.uptimeMillis()
        kv.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, g.rect.centerX(), g.rect.centerY(), 0))
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(600))
        kv.dispatchTouchEvent(MotionEvent.obtain(t, t + 650, MotionEvent.ACTION_MOVE, g.rect.centerX() + g.rect.width(), g.rect.centerY() - 40, 0))
        kv.dispatchTouchEvent(MotionEvent.obtain(t, t + 700, MotionEvent.ACTION_UP, g.rect.centerX() + g.rect.width(), g.rect.centerY() - 40, 0))
        idle()
        assertEquals("&", edit.text.toString())
    }
    /** Regression: English auto-capitalisation left shift on when switching to Chinese, so "nihao" became "N" + junk. */
    @Test
    fun chineseAfterEnglishAutoCaps() {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(org.robolectric.RuntimeEnvironment.getApplication())
            .edit().putStringSet("languages", setOf("ja", "en", "zh-Hans")).commit()
        val (ime, edit, _) = setup(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        val f = File("src/main/assets/zh.dic")
        ime.setChineseForTest(PinyinDict(RandomAccessFile(f, "r").channel.map(FileChannel.MapMode.READ_ONLY, 0, f.length())), null)
        ime.onTap(code(ime, Code.LANG))                        // 日本語 → English (shift turns on: empty field)
        assertEquals(Layout.EN_QWERTY, ime.keyboardForTest()!!.id)
        ime.onTap(code(ime, Code.LANG))                        // English → 中文
        assertEquals("zh-Hans", ime.keyboardForTest()!!.langCode)
        typeKeys(ime, "nihao"); idle()
        println("after autocaps: '${edit.text}' cands=${ime.candidatesForTest().take(3).map { it.surface }}")
        assertEquals("ni'hao", edit.text.toString())
        ime.onTap(code(ime, Code.SPACE))
        assertEquals("你好", edit.text.toString())
    }

    /** Like the phone: nothing injected, the IME loads the pinyin dictionary from its own assets. */
    @Test
    fun chineseLoadsFromAssets() {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(org.robolectric.RuntimeEnvironment.getApplication())
            .edit().putStringSet("languages", setOf("ja", "en", "zh-Hans")).commit()
        val ime = Robolectric.buildService(TestIME::class.java).create().get()
        repeat(200) { Thread.sleep(50); shadowOf(Looper.getMainLooper()).idle() }
        println("toasts: " + org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        val edit = EditText(ime)
        val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        ime.ic = edit.onCreateInputConnection(info); ime.info = info
        val view = ime.onCreateInputView()
        ime.onStartInputView(info, false)
        view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.AT_MOST))
        view.layout(0, 0, 1080, view.measuredHeight)
        idle()
        ime.switchLanguageForTest("zh-Hans")
        typeKeys(ime, "nihao")
        repeat(40) { Thread.sleep(25); shadowOf(Looper.getMainLooper()).idle() }
        println("assets: composing='${edit.text}' cands=${ime.candidatesForTest().take(5).map { it.surface }}")
        assertEquals("你好", ime.candidatesForTest().first().surface)
        ime.onTap(code(ime, Code.SPACE))
        assertEquals("你好", edit.text.toString())
    }

    @Test
    fun chinesePinyin() {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(org.robolectric.RuntimeEnvironment.getApplication())
            .edit().putStringSet("languages", setOf("ja", "en", "zh-Hans", "zh-Hant")).commit()
        val (ime, edit, _) = setup()
        val f = File("src/main/assets/zh.dic")
        val zh = PinyinDict(RandomAccessFile(f, "r").channel.map(FileChannel.MapMode.READ_ONLY, 0, f.length()))
        ime.setChineseForTest(zh, ZhTraditional(File("src/main/assets/zh_t.txt").readLines().asSequence()))
        ime.switchLanguageForTest("zh-Hans")
        assertEquals("zh-Hans", ime.keyboardForTest()!!.langCode)
        typeKeys(ime, "nihao")
        idle()
        println("composing: '${edit.text}' cands=${ime.candidatesForTest().take(6).map { it.surface }}")
        assertEquals("ni'hao", edit.text.toString())
        assertEquals("你好", ime.candidatesForTest().first().surface)
        ime.onTap(code(ime, Code.SPACE))
        assertEquals("你好", edit.text.toString())
        // punctuation converts what is pending first
        typeKeys(ime, "zhongguoren")
        ime.onTap(charKey(ime, "，"))
        assertEquals("你好中国人，", edit.text.toString())
        // picking a shorter candidate keeps the rest composing
        typeKeys(ime, "women")
        idle()
        val wo = ime.candidatesForTest().first { it.surface == "我" }
        ime.onCandidate(ime.candidatesForTest().indexOf(wo), wo)
        idle()
        println("partial: '${edit.text}' cands=${ime.candidatesForTest().take(4).map { it.surface }}")
        assertEquals("你好中国人，我men", edit.text.toString())
        ime.onTap(code(ime, Code.DELETE)); ime.onTap(code(ime, Code.DELETE)); ime.onTap(code(ime, Code.DELETE))
        assertEquals("你好中国人，我", edit.text.toString())
        // Enter types the letters as they are
        typeKeys(ime, "abc"); ime.onTap(code(ime, Code.ENTER))
        assertEquals("你好中国人，我abc", edit.text.toString())
        // traditional characters
        ime.switchLanguageForTest("zh-Hant")
        typeKeys(ime, "taiwan"); idle()
        ime.onTap(code(ime, Code.SPACE))
        println("traditional: '${edit.text}'")
        assertEquals("你好中国人，我abc台灣", edit.text.toString())
        typeKeys(ime, "taifeng"); idle()
        println("traditional 2: ${ime.candidatesForTest().take(4).map { it.surface }}")
        assertEquals("颱風", ime.candidatesForTest().first().surface)
    }

    @Test
    fun translationMode() {
        val (ime, edit, _) = setup()
        val calls = ArrayList<String>()
        ime.translateOverride = { _, target, text, onText, onDone -> calls.add(text); onText("[$target] $text"); onDone(null) }
        ime.onToolbar(Glyph.TRANSLATE)
        // typing goes to the keyboard's own field with full kana conversion; the app's field gets the translation
        ime.onTap(key(ime, "わ")); ime.onTap(key(ime, "た")); ime.onTap(key(ime, "さ")); ime.onTap(key(ime, "さ"))
        idle()
        assertEquals("わたし", ime.translateTextForTest())
        ime.onTap(code(ime, Code.SPACE))           // 変換 inside the translation field
        ime.onTap(code(ime, Code.ENTER))           // confirm 私
        assertEquals("私", ime.translateTextForTest())
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))   // live translation after the pause
        println("live: app='${edit.text}' calls=$calls")
        assertEquals("[English] 私", edit.text.toString())
        ime.onTap(code(ime, Code.ENTER))           // confirm the translation
        assertEquals("", ime.translateTextForTest())
        assertEquals("[English] 私", edit.text.toString())
        // Enter without waiting for the pause translates immediately
        ime.onTap(key(ime, "あ"))
        ime.onTap(code(ime, Code.ENTER)); ime.onTap(code(ime, Code.ENTER))
        println("after 2nd: app='${edit.text}' calls=$calls")
        assertEquals("[English] 私[English] あ", edit.text.toString())
        // closing keeps what was translated and returns to normal typing
        ime.onToolbar(Glyph.TRANSLATE)
        assertEquals(null, ime.translateTextForTest())
        ime.onTap(key(ime, "あ")); ime.onTap(code(ime, Code.ENTER))
        assertEquals("[English] 私[English] ああ", edit.text.toString())
    }

    @Test
    fun photoBackground() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val dir = File(app.filesDir, "bg").apply { mkdirs() }
        val png = File(dir, "keyboard_bg_1.img")
        val bmp = android.graphics.Bitmap.createBitmap(64, 32, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLUE) }
        png.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        val sp = androidx.preference.PreferenceManager.getDefaultSharedPreferences(app)
        sp.edit().putString("bg_type", "image").putString("bg_file", png.path).putLong("bg_version", 1L).putInt("bg_brightness", 40).commit()
        val (ime, _, view) = setup()
        val bg = ime.backgroundForTest()
        assertTrue(bg.hasMedia && bg.visibility == View.VISIBLE)
        // the picture never makes the keyboard taller
        view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.AT_MOST))
        println("height with background: ${view.measuredHeight}")
        assertTrue(view.measuredHeight < 1000)
        // removing it in settings hides it the next time the keyboard opens
        sp.edit().putString("bg_type", "").putString("bg_file", "").commit()
        ime.onStartInputView(ime.info!!, false)
        assertTrue(!bg.hasMedia && bg.visibility == View.GONE)
    }

    /** Regression: the IME view must wrap the keyboard, not fill the screen (keys stuck at the top, blank below). */
    @Test
    fun inputViewDoesNotFillScreen() {
        val (ime, _, view) = setup()
        val screen = 2000
        fun measure(): Int {
            view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(screen, View.MeasureSpec.AT_MOST))
            return view.measuredHeight
        }
        val kb = ime.keyboardViewForTest().measuredHeight
        val h = measure()
        println("ime height=$h keyboard=$kb of $screen")
        assertTrue("IME height $h must be far below screen $screen", h < screen / 2)
        assertTrue(h >= kb)
        for (g in listOf(Glyph.EMOJI, Glyph.CLIPBOARD, Glyph.CURSOR, Glyph.SPARK)) {
            ime.onToolbar(g); idle()
            val ph = measure()
            println("panel $g height=$ph")
            assertTrue("panel $g height $ph", ph < screen / 2)
            ime.onToolbar(g); idle()
        }
    }

    @Test
    fun activitiesStart() {
        Robolectric.buildActivity(MainActivity::class.java).setup()
        Robolectric.buildActivity(SettingsActivity::class.java).setup()
        Robolectric.buildActivity(UserDictActivity::class.java).setup()
        idle()
    }
}
