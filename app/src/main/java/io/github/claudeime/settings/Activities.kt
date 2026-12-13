package io.github.claudeime.settings

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.EditTextPreference
import io.github.claudeime.R
import io.github.claudeime.engine.UserStore

private fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

private fun Context.isDark() =
    (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES

private object C {
    const val clay = 0xFFD97757.toInt()
    fun bg(ctx: Context) = if (ctx.isDark()) 0xFF1F1E1D.toInt() else 0xFFFAF9F5.toInt()
    fun card(ctx: Context) = if (ctx.isDark()) 0xFF2B2A28.toInt() else 0xFFFFFFFF.toInt()
    fun text(ctx: Context) = if (ctx.isDark()) 0xFFFAF9F5.toInt() else 0xFF141413.toInt()
    fun sub(ctx: Context) = if (ctx.isDark()) 0xFFA6A39A.toInt() else 0xFF73726C.toInt()
    fun border(ctx: Context) = if (ctx.isDark()) 0xFF3E3D3A.toInt() else 0xFFE8E6DC.toInt()
}

/** Setup screen: enable → select → try it, plus links to settings. */
class MainActivity : AppCompatActivity() {
    private lateinit var step1: TextView
    private lateinit var step2: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this).apply { setBackgroundColor(C.bg(this@MainActivity)); isFillViewport = true }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(36), dp(20), dp(24)) }
        scroll.addView(col)

        col.addView(TextView(this).apply {
            text = "Claude IME"; setTextColor(C.text(context)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f); typeface = Typeface.create("serif", Typeface.BOLD)
        })
        col.addView(TextView(this).apply {
            text = "フリック・ローマ字・英語グライド、学習変換と予測変換。\nGoogle サービスなしで動く、あたたかい色のキーボード。"
            setTextColor(C.sub(context)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f); setPadding(0, dp(6), 0, dp(20))
        })

        step1 = card(col, "1. Claude IME を有効にする", "システム設定の「画面キーボード」で Claude IME をオンにします。", "設定を開く") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        step2 = card(col, "2. Claude IME に切り替える", "入力方法の選択で Claude IME を選びます。", "入力方法を選択") {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        }
        card(col, "3. 試してみる", "下の欄をタップして入力してみましょう。", null) {}
        val test = EditText(this).apply {
            hint = "ここに入力…"
            setTextColor(C.text(context)); setHintTextColor(C.sub(context))
            minLines = 3; gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(C.card(context)); setStroke(dp(1), C.border(context)) }
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        col.addView(test, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(16) })

        card(col, "設定", "テーマ、キーボードの高さ、学習・予測、グライド、Claude アシストなど。", "設定を開く") {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        card(col, "音声入力（任意）", "マイクの権限を許可すると、キーボードのマイクボタンから音声入力できます（端末の音声認識サービスを使用）。", "マイクを許可") {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7)
        }
        setContentView(scroll)
        if (intent?.getBooleanExtra("request_mic", false) == true) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 7) Toast.makeText(this,
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) "マイクを許可しました" else "マイクは許可されていません", Toast.LENGTH_SHORT).show()
    }

    override fun onResume() {
        super.onResume()
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith(packageName) == true
        step1.text = if (enabled) "1. Claude IME を有効にする（完了）" else "1. Claude IME を有効にする"
        step2.text = if (current) "2. Claude IME に切り替える（完了）" else "2. Claude IME に切り替える"
    }

    private fun card(parent: LinearLayout, title: String, body: String, button: String?, action: () -> Unit): TextView {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(C.card(context)); setStroke(dp(1), C.border(context)) }
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val t = TextView(this).apply { text = title; setTextColor(C.text(context)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f); typeface = Typeface.DEFAULT_BOLD }
        c.addView(t)
        c.addView(TextView(this).apply { text = body; setTextColor(C.sub(context)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); setPadding(0, dp(4), 0, 0) })
        if (button != null) {
            val b = Button(this).apply {
                text = button; isAllCaps = false; setTextColor(0xFFFFFFFF.toInt())
                background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(C.clay) }
                setOnClickListener { action() }
            }
            c.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)).apply { topMargin = dp(10) })
        }
        parent.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) })
        return t
    }
}

class SettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val frame = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(C.bg(this@SettingsActivity)); id = View.generateViewId() }
        frame.addView(TextView(this).apply {
            text = "設定"; setTextColor(C.text(context)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            typeface = Typeface.create("serif", Typeface.BOLD); setPadding(dp(20), dp(28), dp(20), dp(8))
        })
        val container = LinearLayout(this).apply { id = View.generateViewId() }
        frame.addView(container, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(frame)
        if (savedInstanceState == null) supportFragmentManager.beginTransaction().replace(container.id, Fragment()).commit()
    }

    class Fragment : PreferenceFragmentCompat() {
        // photo / video picker for the keyboard background (no storage permission needed)
        private val pickBackground = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importBackground(uri)
        }

        private fun bgSummary() {
            val sp = preferenceManager.sharedPreferences ?: return
            val type = sp.getString("bg_type", "") ?: ""
            findPreference<Preference>("bg_pick")?.summary = when (type) {
                "image" -> "写真を設定中（タップで変更）"
                "video" -> "動画を設定中（無音でループ再生・タップで変更）"
                else -> "未設定 — 写真や動画をキーボードの背景にできます"
            }
            findPreference<Preference>("bg_clear")?.isEnabled = type.isNotEmpty()
        }

        /** Copies the chosen file into the app (the keyboard reads its own copy; the original may be deleted later). */
        private fun importBackground(uri: android.net.Uri) {
            val ctx = requireContext().applicationContext
            val mime = ctx.contentResolver.getType(uri).orEmpty()
            val type = if (mime.startsWith("video/")) "video" else if (mime.startsWith("image/")) "image" else ""
            if (type.isEmpty()) { Toast.makeText(ctx, "写真か動画を選んでください", Toast.LENGTH_SHORT).show(); return }
            val size = try { ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L } catch (_: Exception) { -1L }
            if (size > 500L * 1024 * 1024) { Toast.makeText(ctx, "ファイルが大きすぎます（500MBまで）", Toast.LENGTH_LONG).show(); return }
            Toast.makeText(ctx, if (type == "video") "動画を読み込んでいます…" else "写真を読み込んでいます…", Toast.LENGTH_SHORT).show()
            val main = android.os.Handler(android.os.Looper.getMainLooper())
            Thread {
                val dir = java.io.File(ctx.filesDir, "bg").apply { mkdirs() }
                val ext = if (type == "video") "mp4" else "img"
                val out = java.io.File(dir, "keyboard_bg_${System.currentTimeMillis()}.$ext")
                val ok = try {
                    ctx.contentResolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it, 1 shl 16) } } != null
                } catch (_: Exception) { false }
                main.post {
                    if (!ok || out.length() == 0L) { out.delete(); Toast.makeText(ctx, "読み込めませんでした", Toast.LENGTH_LONG).show(); return@post }
                    dir.listFiles()?.forEach { if (it != out) it.delete() }
                    androidx.preference.PreferenceManager.getDefaultSharedPreferences(ctx).edit()
                        .putString("bg_type", type).putString("bg_file", out.path).putLong("bg_version", System.currentTimeMillis()).apply()
                    if (isAdded) bgSummary()
                    Toast.makeText(ctx, "背景を設定しました。キーボードを開き直すと反映されます", Toast.LENGTH_LONG).show()
                }
            }.start()
        }

        // ---- local AI model ----
        private val ticker = android.os.Handler(android.os.Looper.getMainLooper())
        private val tick = object : Runnable {
            override fun run() { localAiSummary(); ticker.postDelayed(this, 1000) }
        }
        private val pickModel = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importModel(uri)
        }

        override fun onResume() { super.onResume(); ticker.post(tick) }
        override fun onPause() { ticker.removeCallbacks(tick); super.onPause() }

        private fun localAiSummary() {
            val ctx = context ?: return
            val dl = findPreference<Preference>("local_ai_download") ?: return
            val ready = io.github.claudeime.ai.LocalAi.isReady(ctx)
            val model = io.github.claudeime.ai.LocalAi.selected(ctx)
            val p = io.github.claudeime.ai.LocalAi.progress(ctx)
            val busy = p != null && p.third != android.app.DownloadManager.STATUS_FAILED
            val other = busy && io.github.claudeime.ai.LocalAi.downloading(ctx).id != model.id
            dl.summary = when {
                ready -> "準備完了：${model.title}（${io.github.claudeime.ai.LocalAi.modelFile(ctx).length() / 1_000_000}MB・端末内で動作）"
                other -> "別のモデル（${io.github.claudeime.ai.LocalAi.downloading(ctx).title}）をダウンロード中です"
                p != null && busy -> "ダウンロード中… ${p.first / 1_000_000}MB" + (if (p.second > 0) " / ${p.second / 1_000_000}MB（${p.first * 100 / p.second}%）" else "")
                else -> "${model.title}・約${model.megabytes}MB（初回のみ・Wi-Fi推奨）。${model.license}"
            }
            dl.isEnabled = !ready && !busy
            findPreference<Preference>("local_ai_delete")?.isEnabled = ready || (busy && !other)
            findPreference<Preference>("local_ai_model")?.summary = "${model.title}\n${model.note}"
        }

        private fun importModel(uri: android.net.Uri) {
            val ctx = requireContext().applicationContext
            Toast.makeText(ctx, "モデルを読み込んでいます…（数十秒かかります）", Toast.LENGTH_LONG).show()
            val main = android.os.Handler(android.os.Looper.getMainLooper())
            Thread {
                val out = io.github.claudeime.ai.LocalAi.modelFile(ctx)
                val tmp = java.io.File(out.parentFile, "import.tmp")
                val ok = try {
                    ctx.contentResolver.openInputStream(uri)?.use { i -> tmp.outputStream().use { i.copyTo(it, 1 shl 20) } } != null && tmp.length() > 100L * 1024 * 1024 &&
                        tmp.inputStream().use { val h = ByteArray(4); it.read(h) == 4 && String(h) == "GGUF" }
                } catch (_: Exception) { false }
                if (ok) { out.delete(); tmp.renameTo(out) } else tmp.delete()
                main.post { Toast.makeText(ctx, if (ok) "ローカルAIモデルを読み込みました" else "読み込めませんでした（GGUF ファイルを選んでください）", Toast.LENGTH_LONG).show() }
            }.start()
        }

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.preferences, rootKey)
            findPreference<androidx.preference.ListPreference>("local_ai_model")?.apply {
                entries = io.github.claudeime.ai.LocalAi.MODELS.map { "${it.title}・約${it.megabytes}MB" }.toTypedArray()
                entryValues = io.github.claudeime.ai.LocalAi.MODELS.map { it.id }.toTypedArray()
                if (value == null) value = io.github.claudeime.ai.LocalAi.MODELS[0].id
            }
            findPreference<Preference>("local_ai_download")?.setOnPreferenceClickListener {
                AlertDialog.Builder(requireContext())
                    .setTitle("ローカルAIモデルをダウンロード")
                    .setMessage("${io.github.claudeime.ai.LocalAi.selected(requireContext()).let { "${it.title}（約${it.megabytes}MB・${it.license}）" }}を Hugging Face からダウンロードします。モバイルデータ通信を使う場合は通信量にご注意ください。\n\nダウンロード後は通信なし・無料で、アシストと翻訳に使えます。")
                    .setPositiveButton("ダウンロード") { _, _ ->
                        try { io.github.claudeime.ai.LocalAi.startDownload(requireContext()); localAiSummary() }
                        catch (e: Exception) { Toast.makeText(requireContext(), "開始できませんでした: ${e.message}", Toast.LENGTH_LONG).show() }
                    }
                    .setNegativeButton("キャンセル", null).show()
                true
            }
            findPreference<Preference>("local_ai_import")?.setOnPreferenceClickListener {
                try { pickModel.launch(arrayOf("*/*")) } catch (_: Exception) {}
                true
            }
            findPreference<Preference>("local_ai_delete")?.setOnPreferenceClickListener {
                AlertDialog.Builder(requireContext())
                    .setTitle("ローカルAIモデルを削除")
                    .setMessage("${io.github.claudeime.ai.LocalAi.selected(requireContext()).title} を端末から削除します。使うには再ダウンロードが必要です。")
                    .setPositiveButton("削除") { _, _ -> io.github.claudeime.ai.LocalAi.delete(requireContext()); localAiSummary() }
                    .setNegativeButton("キャンセル", null).show()
                true
            }
            localAiSummary()
            findPreference<Preference>("toolbar_order")?.setOnPreferenceClickListener { showToolbarOrder(); true }
            findPreference<Preference>("bg_pick")?.setOnPreferenceClickListener {
                try { pickBackground.launch(arrayOf("image/*", "video/*")) }
                catch (_: Exception) { Toast.makeText(requireContext(), "写真を選ぶアプリが見つかりません", Toast.LENGTH_LONG).show() }
                true
            }
            findPreference<Preference>("bg_clear")?.setOnPreferenceClickListener {
                val ctx = requireContext()
                java.io.File(ctx.filesDir, "bg").listFiles()?.forEach { it.delete() }
                preferenceManager.sharedPreferences?.edit()?.putString("bg_type", "")?.putString("bg_file", "")
                    ?.putLong("bg_version", System.currentTimeMillis())?.apply()
                bgSummary()
                Toast.makeText(ctx, "背景を削除しました", Toast.LENGTH_SHORT).show()
                true
            }
            bgSummary()
            findPreference<androidx.preference.MultiSelectListPreference>("languages")?.apply {
                val codes = listOf("ja", "en") + io.github.claudeime.keyboard.Languages.keyboards.map { it.code }
                val jaNames = mapOf("ja" to "日本語", "en" to "英語") + io.github.claudeime.keyboard.Languages.keyboards.associate { it.code to it.ja }
                entryValues = codes.toTypedArray()
                entries = codes.map { c ->
                    val native = io.github.claudeime.keyboard.Languages.nativeName(c)
                    if (native == jaNames[c]) native else "${jaNames[c]}  $native"
                }.toTypedArray()
                if (values.isNullOrEmpty()) values = setOf("ja", "en")
                summaryProvider = Preference.SummaryProvider<androidx.preference.MultiSelectListPreference> { p ->
                    codes.filter { it in p.values }.joinToString(" / ") { io.github.claudeime.keyboard.Languages.nativeName(it) }
                        .ifEmpty { "日本語" } + "\n地球儀キーで切り替え・長押しで一覧"
                }
            }
            findPreference<Preference>("user_dict")?.setOnPreferenceClickListener {
                startActivity(Intent(requireContext(), UserDictActivity::class.java)); true
            }
            findPreference<Preference>("clear_learning")?.setOnPreferenceClickListener {
                AlertDialog.Builder(requireContext())
                    .setTitle("学習履歴を消去")
                    .setMessage("変換の学習・次の言葉の予測・英単語の学習をすべて消去します。元に戻せません。")
                    .setPositiveButton("消去") { _, _ ->
                        UserStore.get(requireContext()).clearLearning()
                        Toast.makeText(requireContext(), "消去しました", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("キャンセル", null).show()
                true
            }
            findPreference<EditTextPreference>("claude_api_key")?.apply {
                setOnBindEditTextListener { it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
                summaryProvider = Preference.SummaryProvider<EditTextPreference> { p ->
                    val k = p.text.orEmpty()
                    if (k.isEmpty()) "未設定 — console.anthropic.com で発行したキーを入力（端末内にのみ保存）" else "設定済み（…${k.takeLast(4)}）"
                }
            }
        }
        /** Order and visibility of the keyboard's top buttons, edited by dragging and tapping icons. */
        private fun showToolbarOrder() {
            val ctx = requireContext()
            val editor = ToolbarEditor(ctx, io.github.claudeime.Prefs(ctx))
            val dialog = androidx.appcompat.app.AlertDialog.Builder(ctx)
                .setTitle("上部ボタン")
                .setView(android.widget.ScrollView(ctx).apply { addView(editor) })
                .setPositiveButton("閉じる", null)
                .setNeutralButton("初期状態に戻す", null)
                .show()
            // Set after show() so resetting keeps the dialog open.
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener { editor.reset() }
        }

    }
}

class UserDictActivity : AppCompatActivity() {
    private lateinit var list: LinearLayout
    private val store by lazy { UserStore.get(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store.loadAsync { runOnUiThread { refresh() } }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(C.bg(this@UserDictActivity)); setPadding(dp(20), dp(28), dp(20), dp(16)) }
        col.addView(TextView(this).apply {
            text = "ユーザー辞書"; setTextColor(C.text(context)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f); typeface = Typeface.create("serif", Typeface.BOLD)
        })
        val add = Button(this).apply {
            text = "＋ 単語を追加"; isAllCaps = false; setTextColor(0xFFFFFFFF.toInt())
            background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(C.clay) }
            setOnClickListener { showAdd() }
        }
        col.addView(add, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)).apply { topMargin = dp(12); bottomMargin = dp(12) })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(col)
    }

    private fun refresh() {
        list.removeAllViews()
        val words = store.allUserWords()
        if (words.isEmpty()) {
            list.addView(TextView(this).apply { text = "登録された単語はありません。"; setTextColor(C.sub(context)) })
        }
        for ((r, s) in words) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(C.card(context)); setStroke(dp(1), C.border(context)) }
                setPadding(dp(14), dp(10), dp(8), dp(10))
            }
            row.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(context).apply { text = s; setTextColor(C.text(context)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f) })
                addView(TextView(context).apply { text = r; setTextColor(C.sub(context)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f) })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply {
                text = "削除"; setTextColor(C.clay); setPadding(dp(12), dp(8), dp(12), dp(8))
                setOnClickListener { store.removeUserWord(r, s); refresh() }
            })
            list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        }
    }

    private fun showAdd() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        val surface = EditText(this).apply { hint = "単語（例: 栞奈）" }
        val reading = EditText(this).apply { hint = "読み（ひらがな、例: かんな）" }
        box.addView(surface); box.addView(reading)
        AlertDialog.Builder(this)
            .setTitle("単語を追加")
            .setView(box)
            .setPositiveButton("追加") { _, _ ->
                val s = surface.text.toString().trim()
                val r = io.github.claudeime.engine.Kana.toHiragana(reading.text.toString().trim())
                if (s.isNotEmpty() && r.isNotEmpty()) { store.addUserWord(r, s); refresh() }
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }
}
