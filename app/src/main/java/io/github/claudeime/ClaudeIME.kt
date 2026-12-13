package io.github.claudeime

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PointF
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.UnderlineSpan
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import io.github.claudeime.ai.ClaudeAssist
import io.github.claudeime.ai.TranslateBuffer
import io.github.claudeime.ai.LocalAi
import io.github.claudeime.ai.TranslateIntent
import io.github.claudeime.engine.*
import io.github.claudeime.keyboard.*
import io.github.claudeime.settings.MainActivity
import io.github.claudeime.settings.SettingsActivity
import io.github.claudeime.ui.*
import java.text.BreakIterator
import java.util.Locale
import java.util.concurrent.Executors

open class ClaudeIME : InputMethodService(), KeyboardListener, CandidateListener, EmojiListener, ClipListener, EditListener, AiListener, TranslateBarListener {

    // ------------------------------------------------------------------ engines
    private lateinit var prefs: Prefs
    private val user by lazy { UserStore.get(this) }
    @Volatile private var converter: Converter? = null
    @Volatile private var english: EnglishEngine? = null
    @Volatile private var emojiData: EmojiData? = null
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val assist = ClaudeAssist()

    // ------------------------------------------------------------------ views
    private var palette: Palette = Themes.ivory
    private lateinit var root: FrameLayout
    private lateinit var column: LinearLayout
    private lateinit var overlay: Overlay
    private lateinit var bgView: KeyboardBackground
    private lateinit var kbView: KeyboardView
    private lateinit var candBar: CandidateBar
    private lateinit var inlineBar: InlineFieldBar
    private lateinit var body: FrameLayout
    private var panelView: View? = null
    private var aiBar: AiBar? = null
    /** The assistant strip is open: typing goes into [tBuf], not the app's field. */
    private var assisting = false
    /** Either of the keyboard's own input lines is in use. */
    private val buffering get() = translating || assisting
    private var voicePanel: VoicePanel? = null

    // ------------------------------------------------------------------ state
    private var layout = Layout.JA_12
    private var symbolsReturn = Layout.JA_12
    private val keyboards = HashMap<Layout, Keyboard>()

    private class Buf {
        val sb = StringBuilder()
        var cursor = 0
        var toggleKey: Key? = null
        var toggleIdx = 0
        var togglePos = -1
        var toggleTime = 0L
        fun clear() { sb.setLength(0); cursor = 0; resetToggle() }
        fun resetToggle() { toggleKey = null; toggleIdx = 0; togglePos = -1 }
        val isEmpty get() = sb.isEmpty()
        override fun toString() = sb.toString()
    }

    private val comp = Buf()                 // Japanese composing text
    private var compStart = -1
    private var converting = false
    private var segments: List<Segment> = emptyList()
    private var focus = 0
    private var predictGen = 0
    private var prevWord: String? = null
    private var prevRid = 0
    private var lastCommit: Pair<String, String>? = null

    private val word = StringBuilder()       // English composing word
    private var enToggleKey: Key? = null
    private var enToggleIdx = 0
    private var shift = 0
    private var lastAutocorrect: Pair<String, String>? = null
    private var lastSpaceTime = 0L
    private var afterGlide = false
    private var lastGlideWord: String? = null
    private var autoSpaced = false

    private enum class Panel { NONE, EMOJI, CLIP, EDIT, AI, VOICE, GRID, LANG }
    private var panel = Panel.NONE
    private enum class InlineMode { NONE, EMOJI_SEARCH }
    private var inlineMode = InlineMode.NONE
    private val inline = Buf()
    private var selecting = false
    private var incognito = false
    private var passwordField = false   // letters go straight in: no composing, no suggestions showing the password
    private var selStart = 0
    private var selEnd = 0
    private var expectSelUpdate = 0
    private var lastClip: String? = null
    private var lastClipTime = 0L
    private var aiSource: Triple<String, Int, Int>? = null  // what was read from the app: text, selStart, selEnd (-1 = whole field)
    private var aiResult = ""
    private var aiLast: Pair<String, String>? = null         // instruction, text of the last request
    private var aiBody: TranslateBuffer? = null             // the assistant's two boxes; tBuf is the focused one
    private var aiOrder: TranslateBuffer? = null
    private var recognizer: SpeechRecognizer? = null
    private var emojiTab = 0

    // other keyboard languages (Layout.ALPHA)
    private var alphaLang: KbLang = Languages.keyboards.first()
    private val alphaRaw = StringBuilder()   // keystrokes of a Hangul / Telex / pinyin word being composed
    @Volatile private var pinyinDict: PinyinDict? = null
    @Volatile private var zhTrad: ZhTraditional? = null
    private val pinyinEngines = HashMap<String, Pinyin>()

    // translation mode: typing goes into [tBuf]; the app's field shows the translation as composing text
    private lateinit var translateBar: TranslateBar
    private lateinit var aiSlot: FrameLayout
    private val translator = ClaudeAssist()
    private fun translateNeedsKey() = translateOverride == null && !useLocalAi() && prefs.apiKey.isEmpty()

    // on-device model (loaded lazily, only when the local engine is used)
    private var localAiInst: LocalAi? = null
    private fun localAi() = localAiInst ?: LocalAi(this).also { localAiInst = it }
    private fun useLocalAi(): Boolean = when (prefs.aiEngine) {
        "local" -> true
        "claude" -> false
        // on-device first: Claude is only used by "auto" when there is no local model but a key was entered
        else -> LocalAi.isReady(this) || prefs.apiKey.isEmpty()
    }
    private fun aiName() = if (useLocalAi()) "ローカルAI" else "Claude"
    private var translating = false
    private var tBuf: TranslateBuffer? = null
    private var tDone = ""            // source text whose translation is complete in the field
    private var tRequested: String? = null
    private var tInFlight = false
    private var tCommitAfter = false
    private val tDebounce = Runnable { requestTranslation() }
    /** Test hook replacing the network call: (source, target, text, onText, onDone). */
    internal var translateOverride: ((String?, String, String, (String) -> Unit, (String?) -> Unit) -> Unit)? = null

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { onClipChanged() }
    private val sensitiveLabel = Regex("(?i)(password|passwd|パスワード|暗証|secret|otp|one[- ]?time|verification|認証|totp|2fa|pin|credential|密码|비밀번호)")
    private val codeHint = Regex("(?i)(コード|認証|確認番号|暗証|パスワード|パスコード|ワンタイム|セキュリティ|PIN|OTP|CVV|CVC|code|password|passcode|security|verification|one[- ]?time|验证码|驗證碼|密码|인증|비밀번호)")

    // test hooks
    internal fun setEnginesForTest(c: Converter, e: EnglishEngine, d: EmojiData?) { converter = c; english = e; emojiData = d }
    internal fun keyboardForTest(): Keyboard? = kbView.keyboard
    internal fun keyboardViewForTest(): KeyboardView = kbView
    internal fun candidatesForTest(): List<Candidate> = candBar.candidates
    internal fun translateTextForTest(): String? = tBuf?.text
    internal fun incognitoForTest() = incognito
    internal fun passwordFieldForTest() = passwordField
    internal fun backgroundForTest() = bgView
    internal fun switchLanguageForTest(code: String) = switchToLang(code)
    internal fun setChineseForTest(d: PinyinDict, t: ZhTraditional?) { pinyinDict = d; zhTrad = t; pinyinEngines.clear() }

    // ================================================================== lifecycle
    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        user.loadAsync()
        worker.execute {
            try {
                val dict = SystemDictionary(this)
                val conv = Converter(dict, Connector(this), PosTable(this), user)
                conv.loanwords = Loanwords(assets.open("loan.txt").bufferedReader().readLines())
                converter = conv
                val e = EmojiData(this)
                emojiData = e
                conv.emojiLookup = { w -> if (prefs.emojiSuggest) e.forWord(w) else emptyList() }
                english = EnglishEngine(this, user)
                pinyinDict = PinyinDict(this)
            } catch (t: Throwable) {
                main.post { Toast.makeText(this, "辞書の読み込みに失敗しました: ${t.message}", Toast.LENGTH_LONG).show() }
            }
        }
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).addPrimaryClipChangedListener(clipListener)
    }

    /** Full refresh rate while the keyboard is up (key popups, flicks, panels). */
    @Suppress("DEPRECATION")
    override fun onWindowShown() {
        super.onWindowShown()
        val w = window?.window ?: return
        val d = w.windowManager.defaultDisplay
        val best = d.supportedModes
            .filter { it.physicalWidth == d.mode.physicalWidth && it.physicalHeight == d.mode.physicalHeight }
            .maxByOrNull { it.refreshRate } ?: return
        w.attributes = w.attributes.apply { preferredDisplayModeId = best.modeId }
    }

    override fun onDestroy() {
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).removePrimaryClipChangedListener(clipListener)
        recognizer?.destroy()
        assist.cancel()
        localAiInst?.cancel()
        translator.cancel()
        localAiInst?.release()
        if (::bgView.isInitialized) bgView.clear()
        super.onDestroy()
    }

    /** Give the on-device model's memory back when the system is short of RAM. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) localAiInst?.release()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onCreateInputView(): View {
        palette = Themes.resolve(this, prefs.theme, prefs.keyBorders)
        root = FrameLayout(this)
        bgView = KeyboardBackground(this)
        root.addView(bgView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        overlay = Overlay(this)
        kbView = KeyboardView(this, overlay)
        kbView.listener = this
        candBar = CandidateBar(this) { palette }
        candBar.listener = this
        inlineBar = InlineFieldBar(this, { palette }) { closeInline() }
        inlineBar.visibility = View.GONE
        translateBar = TranslateBar(this, { palette }, this)
        translateBar.visibility = View.GONE
        translating = false; tBuf = null
        assisting = false; aiBar = null
        body = FrameLayout(this)
        body.addView(kbView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val dp = resources.displayMetrics.density
        column.addView(translateBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (80 * dp).toInt()))
        aiSlot = FrameLayout(this)
        column.addView(aiSlot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(inlineBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (44 * dp).toInt()))
        column.addView(candBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (46 * dp).toInt()))
        column.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        applySettings()
        return root
    }

    private fun applySettings() {
        val base = Themes.resolve(this, prefs.theme, prefs.keyBorders)
        val bgFile = java.io.File(prefs.bgFile)
        val hasBg = prefs.bgType.isNotEmpty() && prefs.bgFile.isNotEmpty() && bgFile.exists()
        palette = if (hasBg) base.overMedia(prefs.bgKeyOpacity / 100f) else base
        if (hasBg) bgView.show(prefs.bgType, bgFile, prefs.bgVersion, prefs.bgBrightness) else bgView.clear()
        val dp = resources.displayMetrics.density
        overlay.palette = palette
        kbView.palette = palette
        kbView.rowHeightPx = 54 * dp * prefs.keyHeight / 100f
        kbView.showPreview = prefs.keyPopup
        kbView.showFlickHints = prefs.flickHints
        kbView.flickThresholdPx = prefs.flickSensitivity * dp
        kbView.glideTrail = prefs.glideTrail
        kbView.oneHand = prefs.oneHand
        candBar.applyTheme()
        candBar.setOrder(prefs.toolbarOrder, prefs.toolbarHidden)
        candBar.setToolActive(Glyph.ONEHAND, prefs.oneHand != 0)
        candBar.setToolVisible(Glyph.MIC, prefs.voice)
        candBar.setToolActive(Glyph.TRANSLATE, translating)
        translateBar.applyTheme()
        root.setBackgroundColor(base.bg)
        keyboards.clear()
        window?.window?.let { w ->
            w.navigationBarColor = base.bg
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val flags = w.decorView.systemUiVisibility
                w.decorView.systemUiVisibility = if (!palette.dark) flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                else flags and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
            }
        }
    }

    private fun kb(l: Layout): Keyboard = keyboards.getOrPut(l) {
        val ja = isJapanese(symbolsReturn)
        val langs = enabledLangs().map { Languages.nativeName(it) }.takeIf { it.size > 1 } ?: emptyList()
        when (l) {
            Layout.JA_12 -> Layouts.ja12(langs)
            Layout.EN_12 -> Layouts.en12(langs)
            Layout.NUM_12 -> Layouts.num12(langs)
            Layout.JA_QWERTY -> Layouts.qwerty(true, prefs.numberRow, langs)
            Layout.EN_QWERTY -> Layouts.qwerty(false, prefs.numberRow, langs)
            Layout.SYM1 -> Layouts.symbols1(ja)
            Layout.SYM2 -> Layouts.symbols2(ja)
            Layout.PHONE -> Layouts.phone()
            Layout.ALPHA -> Layouts.alpha(alphaLang, prefs.numberRow, langs)
        }
    }

    /** Enabled keyboard languages in a stable order: ja, en, then the catalog order. */
    private fun enabledLangs(): List<String> {
        val set = prefs.languages
        return (listOf("ja", "en") + Languages.keyboards.map { it.code }).filter { it in set }.ifEmpty { listOf("ja") }
    }

    private fun currentLang(l: Layout = layout): String = when {
        isJapanese(l) -> "ja"
        isEnglish(l) -> "en"
        l == Layout.ALPHA -> alphaLang.code
        l == Layout.SYM1 || l == Layout.SYM2 -> currentLang(symbolsReturn)
        else -> "en"
    }

    private fun switchToLang(code: String) {
        commitAll()
        when (code) {
            "ja" -> setLayout(jaPrimary())
            "en" -> setLayout(Layout.EN_QWERTY)
            else -> {
                val lang = Languages.byCode(code) ?: return
                if (lang !== alphaLang) { alphaLang = lang; keyboards.remove(Layout.ALPHA) }
                if (code == "zh-Hant" && zhTrad == null) worker.execute { try { zhTrad = ZhTraditional(this) } catch (_: Exception) {} }
                setLayout(Layout.ALPHA)
            }
        }
    }

    private fun jaPrimary() = if (prefs.jaLayout == "qwerty") Layout.JA_QWERTY else Layout.JA_12
    private fun isJapanese(l: Layout) = l == Layout.JA_12 || l == Layout.JA_QWERTY || l == Layout.NUM_12
    private fun isEnglish(l: Layout) = l == Layout.EN_QWERTY || l == Layout.EN_12

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (translating) stopTranslate()
        stopAi()
        applySettings()
        bgView.resume()
        resetComposingState()
        closeInline(false)
        showPanel(Panel.NONE)
        selStart = info.initialSelStart; selEnd = info.initialSelEnd
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        val password = cls == InputType.TYPE_CLASS_TEXT && (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD) ||
            (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        // never learn in number fields or fields that ask for a code / PIN / password (by type or by their hint)
        val fieldText = listOfNotNull(info.hintText?.toString(), info.label?.toString(), info.fieldName).joinToString(" ")
        val codeField = codeHint.containsMatchIn(fieldText)
        passwordField = password
        incognito = password || codeField || cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE ||
            (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        converter?.learningEnabled = prefs.learning && !incognito
        val target = when {
            cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME -> Layout.PHONE
            password || variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS || variation == InputType.TYPE_TEXT_VARIATION_URI ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> Layout.EN_QWERTY
            else -> {
                val saved = prefs.lastLayout
                val alpha = if (saved.startsWith("ALPHA:")) Languages.byCode(saved.substring(6))?.takeIf { it.code in prefs.languages } else null
                if (alpha != null) {
                    if (alpha !== alphaLang) { alphaLang = alpha; keyboards.remove(Layout.ALPHA) }
                    if (alpha.code == "zh-Hant" && zhTrad == null) worker.execute { try { zhTrad = ZhTraditional(this) } catch (_: Exception) {} }
                    Layout.ALPHA
                } else {
                    val last = try { Layout.valueOf(saved) } catch (_: Exception) { jaPrimary() }
                    if (last == Layout.EN_QWERTY || last == Layout.EN_12 || last == Layout.NUM_12) last else jaPrimary()
                }
            }
        }
        setLayout(target, remember = false)
        updateEnterKey(info)
        updateShift()
        showIdleBar()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        stopVoice()
        assist.cancel()
        localAiInst?.cancel()
        if (translating) stopTranslate()
        stopAi()
        if (::bgView.isInitialized) bgView.pause()
    }

    override fun onFinishInput() {
        super.onFinishInput()
        resetComposingState()
    }

    private fun resetComposingState() {
        comp.clear(); converting = false; segments = emptyList(); focus = 0; compStart = -1
        word.setLength(0); enToggleKey = null; lastAutocorrect = null; afterGlide = false; lastGlideWord = null
        prevWord = null; prevRid = 0; lastCommit = null; selecting = false; autoSpaced = false
        alphaRaw.setLength(0)
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // in translation mode the app's field only holds the translation; the selection we track is the buffer's
        if (buffering) return
        selStart = newSelStart; selEnd = newSelEnd
        val composing = !comp.isEmpty || word.isNotEmpty() || alphaRaw.isNotEmpty()
        if (composing) {
            // Selection updates arrive late: one sent for an earlier commit (no composing region yet) must not
            // finish the word being typed now. Only a cursor clearly outside the composition counts as a move.
            val outside = if (candidatesStart >= 0) newSelStart < candidatesStart || newSelStart > candidatesEnd
                else compStart >= 0 && (newSelStart < compStart || newSelStart > compStart + composingLength())
            if (outside) {
                // the user moved the cursor out of the composition: keep the text as typed
                currentInputConnection?.finishComposingText()
                comp.clear(); converting = false; segments = emptyList(); word.setLength(0); compStart = -1; alphaRaw.setLength(0)
                showIdleBar()
            }
            return
        }
        if (expectSelUpdate > 0) { expectSelUpdate--; return }
        if (oldSelStart != newSelStart || oldSelEnd != newSelEnd) {
            prevWord = null; lastAutocorrect = null; afterGlide = false; lastGlideWord = null; autoSpaced = false
            if (inlineMode == InlineMode.NONE && panel == Panel.NONE) showIdleBar()
            updateShift()
        }
    }

    /** Where typing goes: the translation buffer in translation mode, otherwise the app's field. */
    private fun ic(): InputConnection? = if (buffering) tBuf else currentInputConnection

    /** Sends DEL / arrow keys to wherever typing goes. */
    private fun sendKey(code: Int) {
        val b = tBuf
        if (buffering && b != null) {
            val t = SystemClock.uptimeMillis()
            b.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        } else sendDownUpKeyEvents(code)
    }

    // ================================================================== layout / chrome
    private fun setLayout(l: Layout, remember: Boolean = true) {
        if (l == Layout.SYM1 || l == Layout.SYM2) {
            if (layout != Layout.SYM1 && layout != Layout.SYM2) symbolsReturn = layout
            keyboards.remove(Layout.SYM1); keyboards.remove(Layout.SYM2)
        } else symbolsReturn = l
        // a one-shot shift (e.g. English auto-capitalisation) never carries over to another keyboard
        if (l != layout && shift == 1) shift = 0
        layout = l
        kbView.keyboard = kb(l)
        kbView.spaceLabel = when (l) {
            Layout.JA_12, Layout.NUM_12 -> if (!comp.isEmpty) "変換" else "空白"
            Layout.JA_QWERTY -> if (!comp.isEmpty) "変換" else "日本語"
            Layout.EN_QWERTY -> "English"
            Layout.EN_12 -> "space"
            Layout.ALPHA -> alphaLang.native
            else -> ""
        }
        if (remember && (isJapanese(l) || isEnglish(l))) prefs.lastLayout = l.name
        if (remember && l == Layout.ALPHA) prefs.lastLayout = "ALPHA:${alphaLang.code}"
        updateShift()
        updateEnterKey(currentInputEditorInfo)
    }

    private fun refreshSpaceLabel() {
        if (!::kbView.isInitialized) return
        kbView.spaceLabel = when (layout) {
            Layout.JA_12, Layout.NUM_12 -> if (!comp.isEmpty) (if (converting) "次候補" else "変換") else "空白"
            Layout.JA_QWERTY -> if (!comp.isEmpty) (if (converting) "次候補" else "変換") else "日本語"
            Layout.EN_QWERTY -> "English"
            Layout.EN_12 -> "space"
            Layout.ALPHA -> alphaLang.native
            else -> ""
        }
        updateEnterKey(currentInputEditorInfo)
    }

    private fun updateEnterKey(info: EditorInfo?) {
        if (!::kbView.isInitialized) return
        if (!comp.isEmpty && isJapanese(layout)) { kbView.enterIcon = Icon.NONE; kbView.enterLabel = "確定"; return }
        kbView.enterLabel = null
        val opts = info?.imeOptions ?: 0
        val multi = info != null && (info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        kbView.enterIcon = if ((opts and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0 || multi) Icon.ENTER else when (opts and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> Icon.SEARCH
            EditorInfo.IME_ACTION_SEND -> Icon.SEND
            EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_NEXT -> Icon.NEXT
            EditorInfo.IME_ACTION_DONE -> Icon.DONE
            else -> Icon.ENTER
        }
    }

    private fun updateShift() {
        if (!::kbView.isInitialized) return
        val autoCaps = layout == Layout.EN_QWERTY || (layout == Layout.ALPHA && alphaLang.cased && alphaLang.compose != Compose.PINYIN)
        if (!autoCaps) {
            // scripts without case (Korean, Thai, Hindi) keep a manual shift for their second layer
            if (layout != Layout.ALPHA && shift == 1) shift = 0
            kbView.shiftState = shift; return
        }
        if (shift != 2) {
            val info = currentInputEditorInfo
            val caps = if (prefs.autocap && word.isEmpty() && alphaRaw.isEmpty() && info != null && info.inputType != 0)
                (ic()?.getCursorCapsMode(info.inputType) ?: 0) != 0 else false
            shift = if (caps) 1 else 0
        }
        kbView.shiftState = shift
    }

    private fun showIdleBar() {
        if (!::candBar.isInitialized) return
        candBar.setExpanded(false)
        val clip = lastClip
        if (clip != null && SystemClock.elapsedRealtime() - lastClipTime < 90_000 && prefs.clipboard) candBar.showToolbar(clip)
        else candBar.showToolbar()
    }

    private fun showPanel(p: Panel, view: View? = null) {
        if (!::body.isInitialized) return
        panelView?.let { body.removeView(it) }
        panelView = null; voicePanel = null
        panel = p
        if (p == Panel.NONE || view == null) {
            panel = Panel.NONE
            kbView.visibility = View.VISIBLE
            candBar.visibility = View.VISIBLE
            return
        }
        kbView.visibility = View.INVISIBLE
        // Fixed height = the keyboard's, never MATCH_PARENT (that would stretch the IME window to full screen).
        val h = kbView.height.takeIf { it > 0 } ?: kbView.measuredHeight.takeIf { it > 0 }
            ?: (4 * kbView.rowHeightPx + 6 * resources.displayMetrics.density).toInt()
        body.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h))
        panelView = view
        candBar.visibility = View.VISIBLE  // keep the IME height stable while panels are open
    }

    // ================================================================== haptics
    private val vibrator: Vibrator? by lazy {
        if (Build.VERSION.SDK_INT >= 31) (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        else @Suppress("DEPRECATION") (getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)
    }

    private fun feedback() {
        if (prefs.vibrate) {
            try {
                if (Build.VERSION.SDK_INT >= 29) vibrator?.vibrate(VibrationEffect.createOneShot(prefs.vibrateMs.toLong(), VibrationEffect.DEFAULT_AMPLITUDE))
                else @Suppress("DEPRECATION") vibrator?.vibrate(prefs.vibrateMs.toLong())
            } catch (_: Exception) {}
        }
        if (prefs.sound) (getSystemService(Context.AUDIO_SERVICE) as AudioManager).playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD, 0.5f)
    }

    // ================================================================== KeyboardListener
    override fun onPress(key: Key) = feedback()
    override fun glideEnabled() = prefs.glide && english != null && inlineMode == InlineMode.NONE && !passwordField
    override fun spaceDragEnabled() = prefs.spaceCursor && !converting && inlineMode == InlineMode.NONE

    override fun onTap(key: Key) {
        if (inlineMode != InlineMode.NONE && handleInlineKey(key, null)) return
        when (key.code) {
            Code.CHAR -> onCharKey(key, null)
            Code.DELETE -> onDelete()
            Code.SPACE -> onSpace()
            Code.ENTER -> onEnter()
            Code.SHIFT -> { shift = when (shift) { 0 -> 1; 1 -> 2; else -> 0 }; kbView.shiftState = shift }
            Code.SYMBOLS -> { commitAll(); setLayout(Layout.SYM1) }
            Code.SYM_PAGE -> setLayout(if (layout == Layout.SYM1) Layout.SYM2 else Layout.SYM1)
            Code.LETTERS -> setLayout(symbolsReturn)
            Code.LANG -> cycleLanguage()
            Code.MODE12 -> {
                commitAll()
                setLayout(when (layout) { Layout.JA_12 -> Layout.EN_12; Layout.EN_12 -> Layout.NUM_12; else -> Layout.JA_12 })
            }
            Code.LEFT -> onArrow(-1)
            Code.RIGHT -> onArrow(1)
            Code.DAKUTEN -> onDakuten(null)
            Code.CASE -> onCaseToggle()
            Code.UNDO -> onUndo()
            Code.EMOJI -> openEmoji()
        }
    }

    override fun onFlick(key: Key, text: String) {
        if (inlineMode != InlineMode.NONE && handleInlineKey(key, text)) return
        if (key.code == Code.DAKUTEN) { onDakuten(text); return }
        onCharKey(key, text)
    }

    override fun onLongChoice(key: Key, text: String) {
        if (key.code == Code.SPACE && text == "picker") {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker(); return
        }
        if (key.code == Code.MODE12) {
            commitAll()
            when (text) {
                "QWERTY" -> setLayout(Layout.JA_QWERTY)
                "English" -> setLayout(Layout.EN_QWERTY)
                "12キー" -> setLayout(Layout.JA_12)
                else -> enabledLangs().firstOrNull { Languages.nativeName(it) == text }?.let { switchToLang(it) } ?: setLayout(Layout.JA_12)
            }
            return
        }
        if (key.code == Code.LANG) {
            enabledLangs().firstOrNull { Languages.nativeName(it) == text }?.let { switchToLang(it) }
            return
        }
        if (inlineMode != InlineMode.NONE) { inlineInsert(text); return }
        when {
            isJapanese(layout) -> { bufInsert(comp, text); comp.resetToggle(); updateComposing() }
            isEnglish(layout) -> enInsertText(text)
            layout == Layout.ALPHA -> alphaInsert(text)
            else -> commitText(text)
        }
    }

    override fun onRepeat(key: Key) {
        when (key.code) {
            Code.DELETE -> onDelete()
            Code.LEFT -> onArrow(-1)
            Code.RIGHT -> onArrow(1)
        }
    }

    private fun cycleLanguage() {
        val order = enabledLangs().let { if ("ja" in it || "en" in it) it else listOf("ja") + it }
        val idx = order.indexOf(currentLang())
        switchToLang(order[(idx + 1) % order.size])
    }

    // ------------------------------------------------------------------ character input
    private fun onCharKey(key: Key, flickText: String?) {
        when (layout) {
            Layout.JA_12 -> {
                if (flickText != null) { exitConversionForTyping(); bufInsert(comp, flickText); comp.resetToggle(); updateComposing() }
                else { exitConversionForTyping(); bufToggle(comp, key); updateComposing() }
            }
            Layout.NUM_12 -> {
                val t = flickText ?: key.flick?.firstOrNull() ?: key.label
                exitConversionForTyping(); bufInsert(comp, t); comp.resetToggle(); updateComposing()
            }
            Layout.JA_QWERTY -> {
                val t = key.text ?: key.label
                exitConversionForTyping()
                if (t.length == 1 && t[0] in 'a'..'z') {
                    if (shift > 0) { bufInsert(comp, t.uppercase()); if (shift == 1) { shift = 0; kbView.shiftState = 0 } }
                    else bufRomaji(comp, t[0])
                } else bufInsert(comp, t)
                updateComposing()
            }
            Layout.EN_QWERTY -> {
                var t = key.text ?: key.label
                if (shift > 0) t = t.uppercase()
                enInsertText(t)
                if (shift == 1) { shift = 0; kbView.shiftState = 0 }
            }
            Layout.EN_12 -> {
                if (flickText != null) { enToggleKey = null; enInsertText(flickText) }
                else enToggle(key)
            }
            Layout.ALPHA -> {
                val base = key.text ?: key.label
                val t = if (shift > 0) key.shifted ?: (if (alphaLang.cased) base.uppercase(alphaLang.locale) else base) else base
                if (shift == 1) { shift = 0; kbView.shiftState = 0 }
                alphaInsert(t)
            }
            Layout.SYM1, Layout.SYM2, Layout.PHONE -> {
                val t = key.text ?: key.label
                if (isEnglish(symbolsReturn) && t.length == 1 && isSentencePunct(t[0])) enPunct(t) else { commitAll(); commitText(t) }
            }
        }
    }

    // ------------------------------------------------------------------ other languages (Layout.ALPHA)
    private fun alphaComposes(t: String) = t.length == 1 && when (alphaLang.compose) {
        Compose.HANGUL -> Hangul.isJamo(t[0])
        Compose.TELEX -> t[0].isLetter()
        Compose.PINYIN -> t[0] in 'a'..'z' || (t == "'" && alphaRaw.isNotEmpty())
        Compose.NONE -> false
    }

    private fun alphaText(): String = when (alphaLang.compose) {
        Compose.HANGUL -> Hangul.compose(alphaRaw)
        Compose.TELEX -> Telex.convert(alphaRaw)
        Compose.PINYIN -> pinyinTop()?.takeIf { it.reading.length == alphaRaw.length }?.surface ?: alphaRaw.toString().replace("'", "")
        Compose.NONE -> alphaRaw.toString()
    }

    // ------------------------------------------------------------------ Chinese pinyin
    private val isPinyin get() = layout == Layout.ALPHA && alphaLang.compose == Compose.PINYIN
    private fun zhPrefix() = if (alphaLang.code == "zh-Hant") "zht:" else "zh:"
    private fun zhOut(s: String) = if (alphaLang.code == "zh-Hant") zhTrad?.convert(s) ?: s else s

    private fun pinyin(): Pinyin? {
        val d = pinyinDict ?: return null
        return pinyinEngines.getOrPut(alphaLang.code) { Pinyin(d, PrefixLearn(user, zhPrefix())) }
    }

    /** The first candidate for the letters typed so far (computed synchronously). */
    private fun pinyinTop(): Candidate? {
        val e = pinyin() ?: return null
        return try { e.candidates(alphaRaw.toString(), 3).firstOrNull()?.let { it.copy(surface = zhOut(it.surface)) } } catch (_: Exception) { null }
    }

    private fun requestPinyinCandidates() {
        val raw = alphaRaw.toString()
        val e = pinyin() ?: run { candBar.showCandidates(listOf(Candidate(raw.replace("'", ""), raw, kind = CandKind.RAW)), 0); return }
        val gen = ++predictGen
        val hant = alphaLang.code == "zh-Hant"
        worker.execute {
            val list = try {
                e.candidates(raw).map { if (hant) it.copy(surface = zhOut(it.surface)) else it }.distinctBy { it.surface + "\u0000" + it.reading }
            } catch (_: Exception) { emptyList() }
            val withRaw = list + Candidate(raw.replace("'", ""), raw, kind = CandKind.RAW)
            main.post { if (gen == predictGen && alphaRaw.toString() == raw && isPinyin) candBar.showCandidates(withRaw, 0) }
        }
    }

    /** Commits [c] and keeps the letters it did not consume composing. */
    private fun pinyinPick(c: Candidate) {
        val ic = ic() ?: return
        val raw = alphaRaw.toString()
        val consumed = if (c.reading.isNotEmpty() && raw.startsWith(c.reading)) c.reading.length else raw.length
        ic.commitText(c.surface, 1)
        expectSelUpdate++
        if (c.kind != CandKind.RAW && !incognito && prefs.learning) {
            pinyin()?.learnKey(raw.substring(0, consumed))?.let { k -> user.learn(zhPrefix() + k, c.surface, 0, 0) }
        }
        alphaRaw.delete(0, consumed)
        while (alphaRaw.startsWith("'")) alphaRaw.deleteCharAt(0)
        if (alphaRaw.isNotEmpty()) updateAlpha() else { predictGen++; showIdleBar() }
    }

    private fun alphaInsert(t: String) {
        if (alphaComposes(t)) { alphaRaw.append(t); updateAlpha(); return }
        alphaCommit()
        commitText(t)
    }

    private fun updateAlpha() {
        val ic = ic() ?: return
        if (alphaRaw.isEmpty()) {
            ic.setComposingText("", 1); ic.finishComposingText()
            predictGen++
            showIdleBar()
            updateShift(); return
        }
        val shown = if (alphaLang.compose == Compose.PINYIN) pinyin()?.display(alphaRaw.toString()) ?: alphaRaw.toString() else alphaText()
        val ssb = SpannableStringBuilder(shown)
        ssb.setSpan(UnderlineSpan(), 0, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        ic.setComposingText(ssb, 1)
        if (alphaLang.compose == Compose.PINYIN) requestPinyinCandidates()
    }

    /** Commits the Hangul / Telex word being composed. */
    private fun alphaCommit(space: Boolean = false) {
        if (alphaRaw.isEmpty()) return
        val ic = ic() ?: return
        val out = alphaText()
        alphaRaw.setLength(0)
        ic.commitText(if (space) "$out " else out, 1)
        expectSelUpdate++
    }

    private fun exitConversionForTyping() {
        if (converting) commitSegments(segments.size)
    }

    private fun bufInsert(b: Buf, s: String) {
        b.sb.insert(b.cursor, s); b.cursor += s.length
    }

    private fun bufRomaji(b: Buf, c: Char) {
        b.sb.insert(b.cursor, c); b.cursor++
        var start = b.cursor - 1
        while (start > 0 && Romaji.isRomajiChar(b.sb[start - 1])) start--
        val run = b.sb.substring(start, b.cursor)
        val (kana, rest) = Romaji.convert(run)
        b.sb.replace(start, b.cursor, kana + rest)
        b.cursor = start + kana.length + rest.length
        b.resetToggle()
    }

    private fun finalizeRomaji(b: Buf) {
        var i = 0
        val out = StringBuilder()
        var newCursor = b.cursor
        while (i < b.sb.length) {
            if (Romaji.isRomajiChar(b.sb[i])) {
                var j = i
                while (j < b.sb.length && Romaji.isRomajiChar(b.sb[j])) j++
                val conv = Romaji.convert(b.sb.substring(i, j), final = true).let { it.first + it.second }
                if (b.cursor >= j) newCursor += conv.length - (j - i)
                out.append(conv); i = j
            } else { out.append(b.sb[i]); i++ }
        }
        b.sb.setLength(0); b.sb.append(out); b.cursor = newCursor.coerceIn(0, b.sb.length)
    }

    private fun bufToggle(b: Buf, key: Key) {
        val list = key.toggleList()
        if (list.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        val timeout = prefs.toggleTimeout
        val canCycle = !prefs.flickOnly && b.toggleKey === key && b.togglePos >= 0 && b.cursor == b.togglePos + 1 &&
            b.togglePos < b.sb.length && (timeout <= 0 || now - b.toggleTime < timeout)
        if (canCycle) {
            b.toggleIdx = (b.toggleIdx + 1) % list.size
            b.sb.replace(b.togglePos, b.togglePos + 1, list[b.toggleIdx])
        } else {
            bufInsert(b, list[0])
            b.toggleKey = key; b.toggleIdx = 0; b.togglePos = b.cursor - 1
        }
        b.toggleTime = now
    }

    private fun onDakuten(flick: String?) {
        if (inlineMode != InlineMode.NONE) { modifyLast(inline, flick); updateInline(); return }
        if (converting) return
        if (layout == Layout.EN_12) { onCaseToggle(); return }
        if (comp.isEmpty) return
        modifyLast(comp, flick)
        updateComposing()
    }

    private fun modifyLast(b: Buf, flick: String?) {
        if (b.cursor <= 0) return
        val c = b.sb[b.cursor - 1]
        val n = when (flick) {
            "小" -> Kana.toSmall(c)
            "゛" -> Kana.toDakuten(c)
            "゜" -> Kana.toHandakuten(c)
            else -> Kana.cycleModifier(c)
        } ?: return
        b.sb.setCharAt(b.cursor - 1, n)
        b.resetToggle()
    }

    private fun onUndo() {
        if (inlineMode != InlineMode.NONE) return
        if (isJapanese(layout) && comp.toggleKey != null && comp.togglePos in 0 until comp.sb.length) {
            val list = comp.toggleKey!!.toggleList()
            comp.toggleIdx = (comp.toggleIdx - 1 + list.size) % list.size
            comp.sb.replace(comp.togglePos, comp.togglePos + 1, list[comp.toggleIdx])
            updateComposing(); return
        }
        if (layout == Layout.EN_12 && enToggleKey != null && word.isNotEmpty()) {
            val list = enToggleKey!!.toggleList()
            enToggleIdx = (enToggleIdx - 1 + list.size) % list.size
            word.setCharAt(word.length - 1, list[enToggleIdx][0]); updateEnglish(); return
        }
        // undo the last commit (restores the reading)
        val lc = lastCommit ?: return
        if (!comp.isEmpty) return
        val ic = ic() ?: return
        val before = ic.getTextBeforeCursor(lc.first.length, 0)?.toString()
        if (before == lc.first) {
            ic.deleteSurroundingText(lc.first.length, 0)
            lastCommit = null
            comp.sb.append(lc.second); comp.cursor = comp.sb.length
            compStart = -1
            updateComposing()
        }
    }

    // ------------------------------------------------------------------ Japanese composing → editor
    private fun updateComposing() {
        val ic = ic() ?: return
        if (comp.isEmpty && !converting) {
            ic.setComposingText("", 1)
            ic.finishComposingText()
            compStart = -1
            refreshSpaceLabel()
            showNextWordOrIdle()
            return
        }
        if (compStart < 0) compStart = cursorNow(ic)
        if (converting) {
            val ssb = SpannableStringBuilder()
            for ((i, s) in segments.withIndex()) {
                val st = ssb.length
                ssb.append(s.current.surface)
                ssb.setSpan(UnderlineSpan(), st, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (i == focus) ssb.setSpan(BackgroundColorSpan(palette.composingBg), st, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            ic.setComposingText(ssb, 1)
            val seg = segments.getOrNull(focus)
            if (seg != null) candBar.showCandidates(seg.candidates, seg.selected, conversion = true)
        } else {
            val ssb = SpannableStringBuilder(comp.sb)
            ssb.setSpan(UnderlineSpan(), 0, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            ic.setComposingText(ssb, 1)
            if (comp.cursor < comp.sb.length && compStart >= 0) ic.setSelection(compStart + comp.cursor, compStart + comp.cursor)
            requestPredictions()
        }
        refreshSpaceLabel()
    }

    /** Length of the text currently shown as composing in the editor. */
    private fun composingLength(): Int = when {
        converting -> segments.sumOf { it.current.surface.length }
        !comp.isEmpty -> comp.sb.length
        word.isNotEmpty() -> word.length
        else -> alphaRaw.length + 8
    }

    /** Absolute cursor position asked from the editor itself (selection updates may still be in flight). */
    private fun cursorNow(ic: InputConnection): Int {
        val before = try { ic.getTextBeforeCursor(4096, 0) } catch (_: Exception) { null }
        return if (before != null && before.length < 4096) before.length else selStart
    }

    private fun readingForConversion(): String {
        val b = Buf(); b.sb.append(comp.sb); b.cursor = comp.cursor
        finalizeRomaji(b)
        return b.toString()
    }

    private fun requestPredictions() {
        val conv = converter
        val input = readingForConversion()
        val gen = ++predictGen
        if (conv == null) { candBar.showCandidates(listOf(Candidate(input, input, kind = CandKind.RAW), Candidate(Kana.toKatakana(input), input, kind = CandKind.RAW))); return }
        val pw = prevWord
        val usePrediction = prefs.prediction
        worker.execute {
            val list = try {
                if (usePrediction) conv.predict(input, pw)
                else {
                    val segs = conv.convert(input)
                    listOf(Candidate(segs.joinToString("") { it.current.surface }, input)) + (segs.firstOrNull()?.candidates ?: emptyList())
                }
            } catch (e: Exception) { listOf(Candidate(input, input, kind = CandKind.RAW)) }
            main.post {
                if (gen == predictGen && !converting && !comp.isEmpty && inlineMode == InlineMode.NONE) candBar.showCandidates(list, 0)
            }
        }
    }

    private fun startConversion() {
        val conv = converter ?: return
        val input = readingForConversion()
        if (input.isEmpty()) return
        comp.sb.setLength(0); comp.sb.append(input); comp.cursor = input.length; comp.resetToggle()
        segments = conv.convert(input)
        if (segments.isEmpty()) return
        converting = true
        focus = 0
        predictGen++
        updateComposing()
    }

    /** Commits the first [count] segments; the rest stay in conversion. */
    private fun commitSegments(count: Int) {
        val ic = ic() ?: return
        val n = count.coerceIn(0, segments.size)
        val committed = StringBuilder()
        val reading = StringBuilder()
        for (i in 0 until n) {
            val c = segments[i].current
            committed.append(c.surface); reading.append(segments[i].reading)
            converter?.commitLearn(c, prevWord)
            prevWord = c.surface; prevRid = c.rid
        }
        if (n >= segments.size) {
            ic.commitText(committed, 1)
            expectSelUpdate++
            lastCommit = committed.toString() to reading.toString()
            comp.clear(); converting = false; segments = emptyList(); focus = 0; compStart = -1
            refreshSpaceLabel()
            showNextWordOrIdle()
            return
        }
        ic.beginBatchEdit()
        ic.setComposingText("", 1)
        ic.commitText(committed, 1)
        ic.endBatchEdit()
        segments = segments.drop(n)
        val rest = segments.joinToString("") { it.reading }
        comp.sb.setLength(0); comp.sb.append(rest); comp.cursor = rest.length
        compStart = -1
        focus = 0
        // re-run the remainder as a sentence of its own
        converter?.let { segments = it.convert(rest) }
        updateComposing()
    }

    private fun commitRawComposing() {
        val ic = ic() ?: return
        finalizeRomaji(comp)
        val t = comp.toString()
        ic.commitText(t, 1)
        expectSelUpdate++
        if (t.isNotEmpty()) { prevWord = t; prevRid = 0; lastCommit = t to t }
        comp.clear(); compStart = -1
        refreshSpaceLabel()
        showNextWordOrIdle()
    }

    private fun showNextWordOrIdle() {
        if (inlineMode != InlineMode.NONE) return
        val conv = converter
        val pw = prevWord
        if (conv != null && pw != null && prefs.prediction && isJapanese(layout)) {
            val list = conv.nextWord(pw, prevRid)
            if (list.isNotEmpty()) { candBar.showCandidates(list, -1); return }
        }
        if (pw != null && isEnglish(layout)) {
            val nexts = user.nextWords(pw, 6).map { Candidate(it.next, it.next, kind = CandKind.NEXT) }
            if (nexts.isNotEmpty() && !incognito) { candBar.showCandidates(nexts, -1); return }
        }
        showIdleBar()
    }

    /** Commits whatever is being composed (Japanese conversion/composition or English word). */
    private fun commitAll() {
        if (converting) commitSegments(segments.size)
        else if (!comp.isEmpty) commitRawComposing()
        if (word.isNotEmpty()) enCommitWord(autocorrect = false, addSpace = false)
        alphaCommit()
    }

    private fun commitText(t: String) {
        val ic = ic() ?: return
        ic.commitText(t, 1)
        expectSelUpdate++
        prevWord = null
        updateShift()
    }

    // ------------------------------------------------------------------ space / enter / delete / arrows
    private fun onSpace() {
        if (isJapanese(layout)) {
            when {
                converting -> {
                    val seg = segments.getOrNull(focus) ?: return
                    seg.selected = (seg.selected + 1) % seg.candidates.size
                    updateComposing()
                }
                !comp.isEmpty -> startConversion()
                else -> commitText(if (prefs.fullWidthSpace && layout != Layout.NUM_12) "　" else " ")
            }
            return
        }
        if (isEnglish(layout) || layout == Layout.ALPHA) {
            val now = SystemClock.uptimeMillis()
            if (alphaRaw.isNotEmpty()) {
                if (isPinyin) { pinyinTop()?.let { pinyinPick(it) } ?: alphaCommit(); return }
                alphaCommit(space = true)
            } else if (word.isNotEmpty()) {
                enCommitWord(autocorrect = prefs.autocorrect && !incognito, addSpace = true)
            } else if (layout == Layout.ALPHA && !alphaLang.cased) {
                ic()?.commitText(" ", 1); expectSelUpdate++
            } else {
                val ic = ic() ?: return
                val before = ic.getTextBeforeCursor(2, 0)?.toString() ?: ""
                if (prefs.doubleSpace && now - lastSpaceTime < 700 && before.length == 2 && before[1] == ' ' && before[0].isLetterOrDigit()) {
                    ic.deleteSurroundingText(1, 0)
                    ic.commitText(". ", 1)
                    expectSelUpdate++
                    lastSpaceTime = 0
                    updateShift()
                    return
                }
                ic.commitText(" ", 1); expectSelUpdate++
            }
            lastSpaceTime = now
            afterGlide = false
            autoSpaced = false
            updateShift()
            return
        }
        commitText(" ")
    }

    private fun onEnter() {
        if (inlineMode != InlineMode.NONE) { submitInline(); return }
        if (isJapanese(layout)) {
            if (converting) { commitSegments(segments.size); return }
            if (!comp.isEmpty) { commitRawComposing(); return }
        }
        if (word.isNotEmpty()) enCommitWord(autocorrect = false, addSpace = false)
        if (alphaRaw.isNotEmpty()) {
            if (isPinyin) {
                // Enter types the letters themselves (like Gboard's pinyin keyboard)
                val letters = alphaRaw.toString().replace("'", "")
                alphaRaw.setLength(0)
                ic()?.commitText(letters, 1); expectSelUpdate++
                predictGen++; showIdleBar(); return
            }
            alphaCommit()
        }
        if (translating) { translateEnter(); return }
        if (assisting) { aiEnter(); return }
        sendEnter()
    }

    /** Enter / editor action on the app's own field (never the translation buffer). */
    private fun sendEnter() {
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo
        val opts = info?.imeOptions ?: 0
        val action = opts and EditorInfo.IME_MASK_ACTION
        val multi = info != null && (info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        if ((opts and EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0 && !multi &&
            action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
        prevWord = null
        updateShift()
    }

    private fun onDelete() {
        if (inlineMode != InlineMode.NONE) {
            if (inline.cursor > 0) { inline.sb.deleteCharAt(inline.cursor - 1); inline.cursor--; inline.resetToggle() }
            updateInline(); return
        }
        if (converting) {
            converting = false; segments = emptyList(); focus = 0
            updateComposing(); return
        }
        if (!comp.isEmpty) {
            if (comp.cursor > 0) { comp.sb.deleteCharAt(comp.cursor - 1); comp.cursor-- }
            comp.resetToggle()
            updateComposing(); return
        }
        if (word.isNotEmpty()) {
            word.setLength(word.length - 1); enToggleKey = null
            updateEnglish(); return
        }
        if (alphaRaw.isNotEmpty()) {
            alphaRaw.setLength(alphaRaw.length - 1)
            updateAlpha(); return
        }
        val ic = ic() ?: return
        val la = lastAutocorrect
        if (la != null) {
            val before = ic.getTextBeforeCursor(la.second.length + 1, 0)?.toString()
            if (before == la.second + " ") {
                ic.deleteSurroundingText(la.second.length + 1, 0)
                ic.commitText(la.first, 1)
                expectSelUpdate++
                user.learnEnglish(la.first)
                lastAutocorrect = null
                return
            }
            lastAutocorrect = null
        }
        if (afterGlide && lastGlideWord != null) {
            val g = lastGlideWord!!
            val before = ic.getTextBeforeCursor(g.length, 0)?.toString()
            if (before == g) { ic.deleteSurroundingText(g.length, 0); afterGlide = false; lastGlideWord = null; showIdleBar(); return }
        }
        lastCommit = null
        if (selEnd > selStart) ic.commitText("", 1) else sendKey(KeyEvent.KEYCODE_DEL)
        prevWord = null
        main.post { updateShift() }
    }

    private fun onArrow(dir: Int) {
        if (inlineMode != InlineMode.NONE) return
        if (converting) {
            val nf = focus + dir
            if (nf in segments.indices) { focus = nf; updateComposing() }
            return
        }
        if (!comp.isEmpty) {
            if (dir > 0 && comp.toggleKey != null) { comp.resetToggle(); return }
            val nc = comp.cursor + dir
            if (nc in 0..comp.sb.length) { comp.cursor = nc; comp.resetToggle(); updateComposing() }
            return
        }
        if (word.isNotEmpty()) {
            if (dir > 0 && enToggleKey != null) { enToggleKey = null; return }
            enCommitWord(false, false)
        }
        alphaCommit()
        moveCursor(dir)
    }

    private fun moveCursor(steps: Int) {
        val code = if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        val ic = ic() ?: return
        repeat(kotlin.math.abs(steps)) {
            if (selecting) {
                val t = SystemClock.uptimeMillis()
                ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, KeyEvent.META_SHIFT_ON))
                ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0, KeyEvent.META_SHIFT_ON))
            } else sendKey(code)
        }
    }

    override fun onSpaceDrag(steps: Int) {
        if (!comp.isEmpty) {
            val nc = (comp.cursor + steps).coerceIn(0, comp.sb.length)
            if (nc != comp.cursor) { comp.cursor = nc; comp.resetToggle(); updateComposing(); feedback() }
            return
        }
        if (word.isNotEmpty()) enCommitWord(false, false)
        alphaCommit()
        moveCursor(steps)
        feedback()
    }

    override fun onDeleteSwipe(words: Int, release: Boolean) {
        if (!prefs.deleteSwipe) return
        val ic = ic() ?: return
        if (!comp.isEmpty || word.isNotEmpty() || alphaRaw.isNotEmpty()) {
            if (release && words > 0) {
                ic.setComposingText("", 1); ic.finishComposingText()
                comp.clear(); converting = false; segments = emptyList(); word.setLength(0); compStart = -1; alphaRaw.setLength(0)
                refreshSpaceLabel(); showIdleBar()
            }
            return
        }
        if (deleteSwipeAnchor < 0) {
            deleteSwipeAnchor = selEnd.coerceAtLeast(0)
            deleteSwipeText = ic.getTextBeforeCursor(400, 0)?.toString() ?: ""
        }
        val cur = deleteSwipeAnchor
        val before = deleteSwipeText
        if (!release) {
            if (words <= 0 || before.isEmpty()) { ic.setSelection(cur, cur); return }
            val start = wordBoundaryBack(before, words)
            ic.setSelection(cur - (before.length - start), cur)
        } else {
            if (words > 0 && before.isNotEmpty()) {
                val start = wordBoundaryBack(before, words)
                ic.setSelection(cur - (before.length - start), cur)
                ic.commitText("", 1); feedback()
            }
            deleteSwipeAnchor = -1; deleteSwipeText = ""
        }
    }

    private var deleteSwipeAnchor = -1
    private var deleteSwipeText = ""

    private fun wordBoundaryBack(text: String, words: Int): Int {
        val bi = BreakIterator.getWordInstance(Locale.JAPANESE)
        bi.setText(text)
        var pos = text.length
        var count = 0
        while (count < words) {
            var p = bi.preceding(pos)
            if (p == BreakIterator.DONE) { pos = 0; break }
            // skip pure whitespace chunks
            while (p > 0 && text.substring(p, pos).isBlank()) { pos = p; p = bi.preceding(pos).let { if (it == BreakIterator.DONE) 0 else it } }
            pos = p
            count++
        }
        return pos.coerceAtLeast(0)
    }

    override fun onOneHand(action: Int) {
        val cur = prefs.oneHand
        prefs.oneHand = if (action == 0) (if (cur == 1) 2 else 1) else 0
        kbView.oneHand = prefs.oneHand
        candBar.setToolActive(Glyph.ONEHAND, prefs.oneHand != 0)
    }

    // ------------------------------------------------------------------ English
    private fun isSentencePunct(c: Char) = c in ".,!?;:"

    private fun enInsertText(t: String) {
        if (passwordField) { if (word.isNotEmpty()) enCommitWord(false, false); commitText(t); return }
        if (t.length == 1 && (t[0].isLetter() || t[0] == '\'' || (t[0].isDigit() && word.isNotEmpty()))) {
            if (afterGlide) { ic()?.commitText(" ", 1); expectSelUpdate++; afterGlide = false; lastGlideWord = null }
            autoSpaced = false
            word.append(t)
            updateEnglish()
        } else if (t.length == 1 && isSentencePunct(t[0])) {
            enPunct(t)
        } else {
            if (word.isNotEmpty()) enCommitWord(false, false)
            commitText(t)
            afterGlide = false
        }
    }

    private fun enPunct(t: String) {
        val ic = ic() ?: return
        if (word.isNotEmpty()) enCommitWord(autocorrect = prefs.autocorrect && !incognito, addSpace = false)
        if (autoSpaced || afterGlide) {
            val before = ic.getTextBeforeCursor(1, 0)?.toString()
            if (before == " ") ic.deleteSurroundingText(1, 0)
        }
        ic.commitText(t, 1)
        expectSelUpdate++
        afterGlide = false
        autoSpaced = false
        updateShift()
        showIdleBar()
    }

    private fun enToggle(key: Key) {
        val list = key.toggleList()
        if (list.isEmpty()) return
        if (enToggleKey === key && word.isNotEmpty() && !prefs.flickOnly) {
            enToggleIdx = (enToggleIdx + 1) % list.size
            val ch = list[enToggleIdx][0]
            val wasUpper = word.last().isUpperCase()
            word.setCharAt(word.length - 1, if (wasUpper) ch.uppercaseChar() else ch)
            updateEnglish()
        } else {
            enToggleKey = key; enToggleIdx = 0
            val ch = list[0]
            if (ch[0].isLetter() || ch[0] == '\'') { word.append(ch); updateEnglish() }
            else { if (word.isNotEmpty()) enCommitWord(false, false); commitText(ch); enToggleKey = key }
        }
    }

    private fun onCaseToggle() {
        if (word.isEmpty()) return
        val c = word.last()
        word.setCharAt(word.length - 1, if (c.isUpperCase()) c.lowercaseChar() else c.uppercaseChar())
        updateEnglish()
    }

    private fun updateEnglish() {
        val ic = ic() ?: return
        if (word.isEmpty()) {
            ic.setComposingText("", 1); ic.finishComposingText()
            showIdleBar(); updateShift(); return
        }
        val ssb = SpannableStringBuilder(word)
        ssb.setSpan(UnderlineSpan(), 0, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        ic.setComposingText(ssb, 1)
        val typed = word.toString()
        val en = english ?: run { candBar.showCandidates(listOf(Candidate(typed, typed, kind = CandKind.ENGLISH))); return }
        val gen = ++predictGen
        worker.execute {
            val out = LinkedHashSet<String>()
            val auto = if (prefs.autocorrect && !incognito) en.autoCorrect(typed) else null
            if (auto != null) out.add(auto)
            val comps = en.completions(typed, 6)
            val known = en.isWord(typed)
            if (known) out.add(typed)
            out.addAll(comps.take(2))
            for (c in en.corrections(typed, 3, deep = false)) out.add(c.word)
            out.addAll(comps)
            out.add(typed)
            val cands = out.take(10).map { Candidate(it, typed, kind = CandKind.ENGLISH) }
            main.post { if (gen == predictGen && word.toString() == typed) candBar.showCandidates(cands, 0) }
        }
    }

    private fun enCommitWord(autocorrect: Boolean, addSpace: Boolean) {
        val ic = ic() ?: return
        val typed = word.toString()
        var out = typed
        val en = english
        if (autocorrect && en != null) {
            val c = en.autoCorrect(typed)
            if (c != null && c != typed) { out = c; lastAutocorrect = typed to c } else lastAutocorrect = null
        } else lastAutocorrect = null
        ic.commitText(if (addSpace) "$out " else out, 1)
        expectSelUpdate++
        if (!incognito && prefs.learning) {
            prevWord?.let { user.learnBigram(it, out, out) }
            if (en != null && !en.isWord(out)) { /* learned only when picked explicitly */ } else user.learnEnglish(out)
        }
        prevWord = out
        word.setLength(0); enToggleKey = null
        if (!addSpace) showIdleBar() else showNextWordOrIdle()
    }

    override fun onGlide(path: List<PointF>, centers: Map<Char, PointF>, keyWidth: Float) {
        val en = english ?: return
        val words = en.decodeGlide(path, centers, keyWidth)
        if (words.isEmpty()) return
        val ic = ic() ?: return
        if (word.isNotEmpty()) enCommitWord(prefs.autocorrect && !incognito, false)
        val before = ic.getTextBeforeCursor(1, 0)?.toString() ?: ""
        val prefix = if (before.isEmpty() || before[0].isWhitespace() || before[0] in "([{\"'") "" else " "
        val w = applyShiftCase(words[0])
        ic.commitText(prefix + w, 1)
        expectSelUpdate++
        lastGlideWord = prefix + w
        afterGlide = true
        if (shift == 1) { shift = 0; kbView.shiftState = 0 }
        if (!incognito && prefs.learning) { prevWord?.let { user.learnBigram(it, w, w) }; user.learnEnglish(w) }
        prevWord = w
        candBar.showCandidates(words.map { Candidate(applyShiftCase(it), "\u0000glide", kind = CandKind.ENGLISH) }, 0)
    }

    private fun applyShiftCase(w: String) = when (shift) {
        2 -> w.uppercase()
        1 -> w.replaceFirstChar { it.uppercase() }
        else -> w
    }

    // ================================================================== CandidateListener
    override fun onCandidate(index: Int, c: Candidate) {
        val ic = ic() ?: return
        feedback()
        if (panel == Panel.GRID) showPanel(Panel.NONE)
        if (inlineMode == InlineMode.EMOJI_SEARCH) { onEmoji(c.surface); return }
        when {
            c.kind == CandKind.CLIP -> { ic.commitText(c.surface, 1); expectSelUpdate++; lastClip = null; showIdleBar() }
            isPinyin && alphaRaw.isNotEmpty() -> pinyinPick(c)
            converting -> {
                val seg = segments.getOrNull(focus) ?: return
                seg.selected = index.coerceIn(0, seg.candidates.size - 1)
                commitSegments(focus + 1)
            }
            !comp.isEmpty -> {
                val reading = readingForConversion()
                ic.commitText(c.surface, 1)
                expectSelUpdate++
                // prediction candidates are learned under their full reading; prefix lookups find them later
                val learnC = when {
                    c.kind == CandKind.RAW -> c.copy(reading = reading)
                    c.reading.startsWith(reading) || c.kind == CandKind.EMOJI -> c
                    else -> c.copy(reading = reading)
                }
                converter?.commitLearn(learnC, prevWord)
                if (c.kind == CandKind.EMOJI) addRecentEmoji(c.surface)
                prevWord = c.surface; prevRid = c.rid
                lastCommit = c.surface to reading
                comp.clear(); compStart = -1
                refreshSpaceLabel()
                showNextWordOrIdle()
            }
            c.kind == CandKind.ENGLISH && c.reading == "\u0000glide" -> {
                val g = lastGlideWord ?: return
                val before = ic.getTextBeforeCursor(g.length, 0)?.toString()
                if (before == g) {
                    ic.deleteSurroundingText(g.length, 0)
                    val prefix = if (g.startsWith(" ")) " " else ""
                    ic.commitText(prefix + c.surface, 1)
                    expectSelUpdate++
                    lastGlideWord = prefix + c.surface
                    if (!incognito && prefs.learning) user.learnEnglish(c.surface)
                    prevWord = c.surface
                }
            }
            word.isNotEmpty() -> {
                val typed = word.toString()
                ic.commitText(c.surface + " ", 1)
                expectSelUpdate++
                if (!incognito && prefs.learning) {
                    user.learnEnglish(c.surface)
                    prevWord?.let { user.learnBigram(it, c.surface, c.surface) }
                }
                if (c.surface == typed) lastAutocorrect = null
                prevWord = c.surface
                word.setLength(0); enToggleKey = null; autoSpaced = true
                updateShift()
                showNextWordOrIdle()
            }
            else -> {
                // next-word prediction
                val text = c.surface
                ic.commitText(text, 1)
                expectSelUpdate++
                converter?.commitLearn(c, prevWord)
                if (isEnglish(layout)) { ic.commitText(" ", 1); expectSelUpdate++; autoSpaced = true }
                prevWord = text; prevRid = c.rid
                lastCommit = null
                showNextWordOrIdle()
            }
        }
    }

    override fun onCandidateLongPress(index: Int, c: Candidate) {
        if (isPinyin && c.kind == CandKind.LEARNED) {
            pinyin()?.learnKey(c.reading)?.let { user.forget(zhPrefix() + it, c.surface) }
            Toast.makeText(this, "「${c.surface}」を学習履歴から削除しました", Toast.LENGTH_SHORT).show()
            if (alphaRaw.isNotEmpty()) requestPinyinCandidates()
            return
        }
        if (c.kind == CandKind.LEARNED || c.kind == CandKind.CONVERSION) {
            user.forget(c.reading, c.surface)
            Toast.makeText(this, "「${c.surface}」を学習履歴から削除しました", Toast.LENGTH_SHORT).show()
            if (!comp.isEmpty && !converting) requestPredictions()
        }
    }

    override fun onExpand() {
        if (panel == Panel.GRID) { showPanel(Panel.NONE); candBar.setExpanded(false); return }
        val list = candBar.candidates
        if (list.isEmpty()) return
        val hl = if (converting) segments.getOrNull(focus)?.selected ?: -1 else -1
        candBar.setExpanded(true)
        showPanel(Panel.GRID, CandidateGridPanel(this, palette, list, hl, { i, c -> candBar.setExpanded(false); onCandidate(i, c) }) {
            candBar.setExpanded(false); showPanel(Panel.NONE)
        })
    }

    override fun onResize(delta: Int) {
        if (!converting) return
        val conv = converter ?: return
        val n = conv.resize(segments, focus, delta) ?: return
        segments = n
        updateComposing()
    }

    override fun onToolbar(action: Glyph) {
        feedback()
        when (action) {
            Glyph.EMOJI -> openEmoji()
            Glyph.CLIPBOARD -> openClipboard()
            Glyph.CURSOR -> showPanel(Panel.EDIT, EditPanel(this, palette, this))
            Glyph.ONEHAND -> {
                prefs.oneHand = if (prefs.oneHand == 0) 2 else 0
                kbView.oneHand = prefs.oneHand
                candBar.setToolActive(Glyph.ONEHAND, prefs.oneHand != 0)
            }
            Glyph.MIC -> startVoice()
            Glyph.TRANSLATE -> if (translating) stopTranslate() else startTranslate()
            Glyph.SPARK -> if (assisting) stopAi() else startAi()
            Glyph.SETTINGS -> startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            Glyph.HIDE -> requestHideSelf(0)
            else -> {}
        }
    }

    // ================================================================== emoji
    private fun openEmoji() {
        val data = emojiData ?: run { Toast.makeText(this, "絵文字データを読み込み中…", Toast.LENGTH_SHORT).show(); return }
        commitAll()
        showPanel(Panel.EMOJI, EmojiPanel(this, palette, data, this, emojiTab))
        showIdleBar()
    }

    override fun onEmoji(text: String) {
        commitAll()
        val ic = ic() ?: return
        ic.commitText(text, 1)
        expectSelUpdate++
        addRecentEmoji(text)
        feedback()
    }

    private fun addRecentEmoji(e: String) {
        if (incognito) return
        prefs.recentEmoji = listOf(e) + prefs.recentEmoji.filter { it != e }
    }

    override fun onEmojiDelete() { sendKey(KeyEvent.KEYCODE_DEL); feedback() }
    override fun onEmojiBack() { showPanel(Panel.NONE); showIdleBar() }
    override fun recentEmoji(): List<String> = prefs.recentEmoji

    override fun onEmojiSearch() {
        showPanel(Panel.NONE)
        openInline(InlineMode.EMOJI_SEARCH, "絵文字を検索（例: ねこ, heart）")
    }

    // ================================================================== inline field (emoji search / Claude instruction)
    private fun openInline(mode: InlineMode, prompt: String) {
        commitAll()
        inlineMode = mode
        inline.clear()
        inlineBar.prompt = prompt
        inlineBar.visibility = View.VISIBLE
        updateInline()
    }

    private fun closeInline(back: Boolean = true) {
        if (!::inlineBar.isInitialized) return
        val was = inlineMode
        inlineMode = InlineMode.NONE
        inline.clear()
        inlineBar.visibility = View.GONE
        if (back && was == InlineMode.EMOJI_SEARCH) openEmoji()
        else showIdleBar()
    }

    private fun handleInlineKey(key: Key, flick: String?): Boolean {
        when (key.code) {
            Code.CHAR -> {
                when (layout) {
                    Layout.JA_12 -> if (flick != null) { bufInsert(inline, flick); inline.resetToggle() } else bufToggle(inline, key)
                    Layout.JA_QWERTY -> {
                        val t = key.text ?: key.label
                        if (t.length == 1 && t[0] in 'a'..'z' && shift == 0) bufRomaji(inline, t[0]) else bufInsert(inline, if (shift > 0) t.uppercase() else t)
                    }
                    Layout.EN_12 -> if (flick != null) bufInsert(inline, flick) else bufToggle(inline, key)
                    else -> {
                        val t = flick ?: key.text ?: key.flick?.firstOrNull() ?: key.label
                        bufInsert(inline, if (shift > 0) key.shifted ?: t.uppercase() else t)
                        if (shift == 1) { shift = 0; kbView.shiftState = 0 }
                    }
                }
                updateInline(); return true
            }
            Code.SPACE -> { bufInsert(inline, " "); inline.resetToggle(); updateInline(); return true }
            Code.DELETE, Code.ENTER, Code.DAKUTEN -> return false
            Code.LEFT, Code.RIGHT -> { inline.resetToggle(); return true }
            Code.UNDO -> return true
            else -> return false
        }
    }

    private fun inlineInsert(t: String) { bufInsert(inline, t); inline.resetToggle(); updateInline() }

    private fun updateInline() {
        val b = Buf(); b.sb.append(inline.sb); b.cursor = b.sb.length
        if (layout == Layout.JA_QWERTY) finalizeRomaji(b)
        val q = inline.toString()
        inlineBar.show(q)
        if (inlineMode == InlineMode.EMOJI_SEARCH) {
            val data = emojiData ?: return
            val query = b.toString().trim()
            if (query.isEmpty()) { candBar.showCandidates(prefs.recentEmoji.take(20).map { Candidate(it, "", kind = CandKind.EMOJI) }); return }
            val gen = ++predictGen
            val conv = converter
            worker.execute {
                val terms = ArrayList<String>()
                terms.add(query)
                if (conv != null && query.all { Kana.isHiragana(it) }) {
                    try { terms.addAll(conv.predict(query, null, 6).map { it.surface }) } catch (_: Exception) {}
                }
                val res = data.search(terms, 60).map { Candidate(it, query, kind = CandKind.EMOJI) }
                main.post { if (gen == predictGen && inlineMode == InlineMode.EMOJI_SEARCH) candBar.showCandidates(res, -1) }
            }
        } else {
            candBar.showToolbar()
        }
    }

    private fun submitInline() {
        val b = Buf(); b.sb.append(inline.sb); b.cursor = b.sb.length
        finalizeRomaji(b)
        val text = b.toString().trim()
        when (inlineMode) {
            InlineMode.EMOJI_SEARCH -> {
                val first = candBar.candidates.firstOrNull()
                if (first != null) onEmoji(first.surface)
            }
            else -> {}
        }
    }

    // ================================================================== clipboard
    private fun onClipChanged() {
        if (!prefs.clipboard) return
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip ?: return
            if (clip.itemCount == 0) return
            val desc = clip.description
            // password managers mark copies as sensitive (the extra is honoured on every Android version) or label them
            val ex = desc.extras
            if (ex?.getBoolean("android.content.extra.IS_SENSITIVE") == true || ex?.getBoolean("android.content.extra.IS_REMOTE_DEVICE") == true) return
            if (sensitiveLabel.containsMatchIn(desc.label?.toString().orEmpty())) return
            val text = clip.getItemAt(0).coerceToText(this)?.toString() ?: return
            if (text.isBlank()) return
            // copied while typing into a password / code field, or the text itself looks like a password or code
            if ((incognito && isInputViewShown) || UserStore.isSensitiveClip(text)) { lastClip = null; return }
            user.addClip(text)
            lastClip = text; lastClipTime = SystemClock.elapsedRealtime()
            if (comp.isEmpty && word.isEmpty() && panel == Panel.NONE && inlineMode == InlineMode.NONE && ::candBar.isInitialized) showIdleBar()
        } catch (_: Exception) {}
    }

    private fun openClipboard() {
        commitAll()
        showPanel(Panel.CLIP, ClipboardPanel(this, palette, user.clips(), this))
    }

    override fun onClipPaste(text: String) { ic()?.commitText(text, 1); expectSelUpdate++; feedback() }
    override fun onClipPin(item: ClipItem) { user.setPinned(item.id, !item.pinned); main.postDelayed({ if (panel == Panel.CLIP) openClipboard() }, 120) }
    override fun onClipDelete(item: ClipItem) { user.deleteClip(item.id); main.postDelayed({ if (panel == Panel.CLIP) openClipboard() }, 120) }
    override fun onClipClear() { user.clearClips(); lastClip = null; main.postDelayed({ if (panel == Panel.CLIP) openClipboard() }, 120) }
    override fun clipEnabled() = prefs.clipboard
    override fun onClipToggle(enable: Boolean) { prefs.sp.edit().putBoolean("clipboard_history", enable).apply(); openClipboard() }
    override fun onPanelClose() { showPanel(Panel.NONE); selecting = false; showIdleBar() }

    // ================================================================== editing panel
    override fun selecting() = selecting

    override fun onEdit(action: String) {
        val ic = ic() ?: return
        feedback()
        when (action) {
            "left" -> moveCursor(-1)
            "right" -> moveCursor(1)
            "up", "down" -> {
                val code = if (action == "up") KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN
                val t = SystemClock.uptimeMillis(); val meta = if (selecting) KeyEvent.META_SHIFT_ON else 0
                ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, meta)); ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0, meta))
            }
            "select" -> { selecting = !selecting; showPanel(Panel.EDIT, EditPanel(this, palette, this)) }
            "home" -> {
                if (selecting) ic.setSelection(0, selEnd.coerceAtLeast(selStart)) else ic.setSelection(0, 0)
            }
            "end" -> {
                val et = ic.getExtractedText(ExtractedTextRequest(), 0)
                val len = et?.text?.length ?: return
                if (selecting) ic.setSelection(selStart, len) else ic.setSelection(len, len)
            }
            "selectall" -> ic.performContextMenuAction(android.R.id.selectAll)
            "copy" -> ic.performContextMenuAction(android.R.id.copy)
            "cut" -> ic.performContextMenuAction(android.R.id.cut)
            "paste" -> ic.performContextMenuAction(android.R.id.paste)
            "delete" -> if (selEnd > selStart) ic.commitText("", 1) else sendKey(KeyEvent.KEYCODE_DEL)
        }
    }

    // ================================================================== translation mode
    private fun langLabel(code: String) = if (code == "auto") "自動検出" else TranslateLangs.byCode(code)?.ja ?: code

    private fun startTranslate() {
        if (incognito) { Toast.makeText(this, "パスワード欄では翻訳を使えません", Toast.LENGTH_SHORT).show(); return }
        stopAi()
        commitAll()
        closeInline(false)
        showPanel(Panel.NONE)
        resetComposingState()
        tBuf = TranslateBuffer(kbView) { onTranslateBufferChanged() }
        translating = true
        if (useLocalAi()) localAi().warmUp()
        expectSelUpdate = 0
        tDone = ""; tRequested = null; tInFlight = false; tCommitAfter = false
        translateBar.visibility = View.VISIBLE
        refreshTranslateBar()
        candBar.setToolActive(Glyph.TRANSLATE, true)
        if (translateNeedsKey()) translateBar.setStatus("設定で Claude API キーを入力すると翻訳されます", true)
        else translateBar.setStatus("${aiName()} 翻訳")
        onTranslateBufferChanged()
        showIdleBar()
        updateShift()
    }

    private fun stopTranslate() {
        if (!translating) return
        commitAll()                       // finishes anything composed in the buffer
        main.removeCallbacks(tDebounce)
        translator.cancel()
        translating = false
        tBuf = null
        resetComposingState()
        expectSelUpdate = 0
        val real = currentInputConnection
        real?.finishComposingText()       // keep the translation that is showing
        real?.getExtractedText(ExtractedTextRequest(), 0)?.let {
            selStart = it.startOffset + it.selectionStart; selEnd = it.startOffset + it.selectionEnd
        }
        if (::translateBar.isInitialized) translateBar.visibility = View.GONE
        if (::candBar.isInitialized) { candBar.setToolActive(Glyph.TRANSLATE, false); showIdleBar() }
        if (panel != Panel.NONE) showPanel(Panel.NONE)
        updateShift()
    }

    private fun refreshTranslateBar() {
        val src = prefs.translateSource; val tgt = prefs.translateTarget
        translateBar.setLanguages(langLabel(src), langLabel(tgt))
        translateBar.hint = "ここに入力 → ${langLabel(tgt)}に翻訳して入力欄へ"
        tBuf?.let { translateBar.setText(it.spanned, it.selEnd, it.composingStart, it.composingEnd) }
    }

    private fun onTranslateBufferChanged() {
        val b = tBuf ?: return
        selStart = b.selStart; selEnd = b.selEnd
        translateBar.setText(b.spanned, b.selEnd, b.composingStart, b.composingEnd)
        main.removeCallbacks(tDebounce)
        val text = b.text
        if (text.isBlank()) {
            if (tInFlight || tDone.isNotEmpty() || tRequested != null) {
                translator.cancel(); tInFlight = false; tRequested = null; tDone = ""
                currentInputConnection?.setComposingText("", 1)
            }
            if (!translateNeedsKey()) translateBar.setStatus("")
            return
        }
        if (text == tDone || (tInFlight && text == tRequested)) return
        val delay = prefs.translateDelay
        if (delay >= 0) main.postDelayed(tDebounce, delay.toLong())
    }

    private fun requestTranslation() {
        val b = tBuf ?: return
        val text = b.text
        if (text.isBlank() || !translating) return
        val key = prefs.apiKey
        val fn = translateOverride
        if (translateNeedsKey()) {
            translateBar.setStatus("設定で Claude API キーを入力すると翻訳されます", true); tCommitAfter = false; return
        }
        tRequested = text; tInFlight = true
        translateBar.setStatus("翻訳中…")
        val target = TranslateLangs.byCode(prefs.translateTarget)?.en ?: "English"
        val source = prefs.translateSource.takeIf { it != "auto" }?.let { TranslateLangs.byCode(it)?.en }
        val onText: (String) -> Unit = { s -> if (translating && tRequested == text) currentInputConnection?.setComposingText(s, 1) }
        val onDone: (String?) -> Unit = { err ->
            if (translating && tRequested == text) {
                tInFlight = false
                if (err == null) {
                    tDone = text
                    translateBar.setStatus("")
                    if (tCommitAfter) { if (tBuf?.text == text) finishTranslation() else requestTranslation() }
                } else {
                    tCommitAfter = false
                    translateBar.setStatus(err, true)
                }
            }
        }
        when {
            fn != null -> fn(source, target, text, onText, onDone)
            useLocalAi() -> localAi().translate(source, target, text, onText, onDone)
            else -> translator.translate(key, prefs.translateModel, source, target, text, onText, onDone)
        }
    }

    /** Enter in translation mode: confirm the translation, or send when the buffer is already empty. */
    private fun translateEnter() {
        val b = tBuf ?: return
        if (b.text.isBlank()) { sendEnter(); return }
        if (!tInFlight && b.text == tDone) { finishTranslation(); return }
        tCommitAfter = true
        main.removeCallbacks(tDebounce)
        if (!(tInFlight && tRequested == b.text)) requestTranslation()
    }

    private fun finishTranslation() {
        tCommitAfter = false
        currentInputConnection?.finishComposingText()
        tDone = ""; tRequested = null
        resetComposingState()
        tBuf?.clear()
        translateBar.setStatus("確定しました（Enter でもう一度押すと送信）")
        showIdleBar()
    }

    override fun onPickSource() = openLanguagePicker(source = true)
    override fun onPickTarget() = openLanguagePicker(source = false)

    private fun openLanguagePicker(source: Boolean) {
        commitAll()
        val current = if (source) prefs.translateSource else prefs.translateTarget
        showPanel(Panel.LANG, LanguagePanel(this, palette, if (source) "翻訳元の言語" else "翻訳先の言語", source, current,
            prefs.recentTranslateLangs, { code ->
                if (source) prefs.translateSource = code else prefs.translateTarget = code
                if (code != "auto") prefs.recentTranslateLangs = listOf(code) + prefs.recentTranslateLangs
                showPanel(Panel.NONE)
                retranslate()
            }) { showPanel(Panel.NONE) })
    }

    override fun onSwapLanguages() {
        val src = prefs.translateSource.takeIf { it != "auto" } ?: when (currentLang()) {
            "ja" -> "ja"; "en" -> "en"; "zh" -> "zh-Hans"; else -> currentLang()
        }.takeIf { TranslateLangs.byCode(it) != null } ?: "ja"
        val tgt = prefs.translateTarget
        prefs.translateSource = tgt
        prefs.translateTarget = src
        retranslate()
    }

    private fun retranslate() {
        refreshTranslateBar()
        tDone = ""; tRequested = null
        tBuf?.let { if (it.text.isNotBlank()) { main.removeCallbacks(tDebounce); requestTranslation() } }
    }

    override fun onTranslateClose() = stopTranslate()
    override fun onTranslateCursor(index: Int) = moveBufferCursor(index)
    override fun onAiCursor(index: Int) = moveBufferCursor(index)

    private fun moveBufferCursor(index: Int) {
        val b = tBuf ?: return
        if (index == b.selStart && index == b.selEnd) return
        commitAll()                       // a half-typed word is settled before the caret leaves it
        val at = index.coerceIn(0, b.text.length)
        b.setSelection(at, at)
        updateShift()
    }

    // ================================================================== assistant
    private fun aiConfigured() = prefs.apiKey.isNotEmpty() || useLocalAi()

    private fun startAi() {
        if (incognito) { Toast.makeText(this, "パスワード欄ではAIアシストを使えません", Toast.LENGTH_SHORT).show(); return }
        if (translating) stopTranslate()
        commitAll()
        closeInline(false)
        showPanel(Panel.NONE)
        resetComposingState()
        val bodyBuf = TranslateBuffer(kbView) { onAiBufferChanged() }
        val orderBuf = TranslateBuffer(kbView) { onAiBufferChanged() }
        aiSource = appText()
        aiSource?.let { bodyBuf.commitText(it.first, 1) }
        aiBody = bodyBuf; aiOrder = orderBuf
        tBuf = if (aiSource != null) orderBuf else bodyBuf
        assisting = true
        if (useLocalAi()) localAi().warmUp()
        expectSelUpdate = 0
        val bar = AiBar(this, { palette }, this, aiConfigured())
        aiSlot.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        aiBar = bar
        bar.setFocus(tBuf === orderBuf)
        bar.setReplaceable(aiSource != null)
        if (aiResult.isNotEmpty()) bar.setOutput(aiResult, true)
        candBar.setToolActive(Glyph.SPARK, true)
        onAiBufferChanged()
        showIdleBar()
        updateShift()
    }

    private fun stopAi() {
        if (!assisting) return
        commitAll()
        assisting = false
        tBuf = null
        aiBody = null; aiOrder = null
        assist.cancel(); localAiInst?.cancel()
        aiSlot.removeAllViews()
        aiBar = null
        resetComposingState()
        expectSelUpdate = 0
        currentInputConnection?.getExtractedText(ExtractedTextRequest(), 0)?.let {
            selStart = it.startOffset + it.selectionStart; selEnd = it.startOffset + it.selectionEnd
        }
        candBar.setToolActive(Glyph.SPARK, false)
        showIdleBar()
        if (panel != Panel.NONE) showPanel(Panel.NONE)
        updateShift()
    }

    private fun onAiBufferChanged() {
        val b = tBuf ?: return
        val bar = aiBar ?: return
        selStart = b.selStart; selEnd = b.selEnd
        aiBody?.let { bar.body.set(it.spanned, it.selEnd, it.composingStart, it.composingEnd) }
        aiOrder?.let { bar.order.set(it.spanned, it.selEnd, it.composingStart, it.composingEnd) }
    }

    override fun onAiFocus(order: Boolean) {
        val next = (if (order) aiOrder else aiBody) ?: return
        if (next === tBuf) return
        commitAll()                       // a half-typed word stays in the box it was typed into
        resetComposingState()
        tBuf = next
        aiBar?.setFocus(order)
        onAiBufferChanged()
        showIdleBar()
        updateShift()
    }

    override fun onAiClose() = stopAi()

    private fun setBody(text: String) {
        val b = aiBody ?: return
        commitAll()
        resetComposingState()
        b.clear()
        if (text.isNotEmpty()) b.commitText(text, 1)
        onAiBufferChanged()
        updateShift()
    }

    override fun onAiAction(action: String) {
        if (action == "settings") {
            startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return
        }
        commitAll()
        val text = aiBody?.text.orEmpty()
        if (text.isBlank()) { aiBar?.setStatus("本文がありません。本文欄に入力してください"); return }
        // Anything in the instruction box refines the quick action.
        val extra = aiOrder?.text.orEmpty().trim()
        val instruction = assist.instructionFor(action)
        runAi(if (extra.isEmpty()) instruction else "$instruction\n追加の指示: $extra", text)
    }

    /** "Run": the instruction box applied to the text box, or a new text written from the instruction alone. */
    private fun runOrder() {
        if (!aiConfigured()) return
        commitAll()
        val instruction = aiOrder?.text.orEmpty().trim()
        if (instruction.isEmpty()) { aiBar?.setStatus("指示を入力してください"); return }
        runAi(instruction, aiBody?.text.orEmpty())
    }

    /** Enter runs the instruction; in the text box it starts a new line. */
    private fun aiEnter() {
        if (tBuf === aiOrder) runOrder() else commitText("\n")
    }

    /** The selection in the app's field, or else all of it: (text, selection start, end). */
    private fun appText(): Triple<String, Int, Int>? {
        val ic = currentInputConnection ?: return null
        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
        val sel = ic.getSelectedText(0)?.toString()
        if (!sel.isNullOrEmpty() && extracted != null) {
            return Triple(sel, extracted.startOffset + extracted.selectionStart, extracted.startOffset + extracted.selectionEnd)
        }
        val all = extracted?.text?.toString()
            ?: ((ic.getTextBeforeCursor(4000, 0) ?: "").toString() + (ic.getTextAfterCursor(4000, 0) ?: "").toString())
        return if (all.isBlank()) null else Triple(all, -1, -1)
    }

    private fun runAi(instruction: String, text: String) {
        aiLast = instruction to text
        aiResult = ""
        aiBar?.setStatus("${aiName()} が考えています…")
        aiBar?.setOutput("", false)
        aiBar?.setBusy(true)
        val onText: (String) -> Unit = { t -> aiResult = t; aiBar?.setOutput(t, false) }
        val onDone: (String?) -> Unit = { err ->
            aiBar?.setBusy(false)
            aiBar?.setStatus(err ?: "")
            aiBar?.setOutput(aiResult, err == null)
        }
        val translation = if (useLocalAi()) TranslateIntent.parse(instruction, text) else null
        if (translation != null) localAi().translate(null, translation.lang.en, translation.text, onText, onDone)
        else if (useLocalAi()) localAi().run(instruction, text, onText, onDone)
        else assist.run(prefs.apiKey, prefs.model, instruction, text, onText = onText, onDone = onDone)
    }

    override fun onAiApply(mode: String) {
        when (mode) {
            "run" -> runOrder()
            "stop" -> {
                assist.cancel(); localAiInst?.cancel()
                aiBar?.setBusy(false)
                aiBar?.setStatus("停止しました")
                aiBar?.setOutput(aiResult, true)
            }
            "again" -> aiLast?.let { runAi(it.first, it.second) }
            "back" -> aiBar?.showInputs()
            "clear" -> setBody("")
            "reload" -> {
                val source = appText()
                if (source == null) aiBar?.setStatus("アプリの入力欄に文章がありません")
                else { aiSource = source; aiBar?.setReplaceable(true); aiBar?.setStatus(""); setBody(source.first) }
            }
            // The answer becomes the text, ready for the next instruction.
            "reuse" -> {
                setBody(aiResult)
                aiResult = ""
                aiBar?.showInputs()
                aiOrder?.clear()
                onAiFocus(true)
                onAiBufferChanged()
            }
            else -> applyResult(mode)
        }
    }

    private fun applyResult(mode: String) {
        val ic = currentInputConnection ?: return
        val result = aiResult
        if (result.isEmpty()) return
        when (mode) {
            "copy" -> {
                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Claude", result))
                Toast.makeText(this, "コピーしました", Toast.LENGTH_SHORT).show()
            }
            "insert" -> ic.commitText(result, 1)
            "replace" -> {
                val t = aiSource ?: return
                if (t.second >= 0) ic.setSelection(t.second, t.third)
                else {
                    val len = ic.getExtractedText(ExtractedTextRequest(), 0)?.text?.length
                    if (len != null) ic.setSelection(0, len) else ic.performContextMenuAction(android.R.id.selectAll)
                }
                ic.commitText(result, 1)
            }
        }
        aiResult = ""
        stopAi()
    }

    // ================================================================== voice input
    private fun startVoice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            startActivity(Intent(this, MainActivity::class.java).putExtra("request_mic", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val available = SpeechRecognizer.isRecognitionAvailable(this)
        val onDevice = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
        if (!available && !onDevice) {
            Toast.makeText(this, "この端末には音声認識サービスがありません（GMSなし端末では別途音声認識アプリが必要です）", Toast.LENGTH_LONG).show()
            return
        }
        commitAll()
        val vp = VoicePanel(this, palette, { stopVoice() }) { stopVoice(); showPanel(Panel.NONE); showIdleBar() }
        showPanel(Panel.VOICE, vp)
        voicePanel = vp
        recognizer?.destroy()
        val r = if (!available && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(this) else SpeechRecognizer.createSpeechRecognizer(this)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { voicePanel?.setText("お話しください…") }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) { voicePanel?.setLevel(rmsdB) }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { voicePanel?.setListening(false) }
            override fun onError(error: Int) {
                voicePanel?.setListening(false)
                voicePanel?.setText(when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "聞き取れませんでした。マイクをタップして閉じるか、もう一度お試しください"
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "ネットワークエラー"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "マイクの権限がありません"
                    else -> "音声認識エラー ($error)"
                })
            }
            override fun onResults(results: Bundle?) {
                val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!t.isNullOrEmpty()) { ic()?.commitText(t, 1); expectSelUpdate++ }
                stopVoice()
                showPanel(Panel.NONE); showIdleBar()
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!t.isNullOrEmpty()) voicePanel?.setText(t)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (isEnglish(layout)) "en-US" else "ja-JP")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        }
        try { r.startListening(intent) } catch (e: Exception) { voicePanel?.setText("開始できませんでした: ${e.message}") }
    }

    private fun stopVoice() {
        try { recognizer?.stopListening(); recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
        voicePanel?.setListening(false)
    }
}
