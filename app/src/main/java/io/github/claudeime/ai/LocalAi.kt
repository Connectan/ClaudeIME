package io.github.claudeime.ai

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.preference.PreferenceManager
import com.localmind.app.llm.LlamaNative
import com.localmind.app.llm.TokenCallback
import java.io.File
import java.util.concurrent.Executors

/** A downloadable model. [template] is how its chat is written out. */
class LocalModel(
    val id: String, val title: String, val url: String, val megabytes: Int, val license: String,
    val note: String, val file: String, val template: String = "qwen",
)

/**
 * On-device assistant running llama.cpp inside the keyboard's own process. Works offline, free of
 * charge, and without Google Play services. The chosen model is downloaded once from Hugging Face
 * (or imported from a file) into the app's storage; each model keeps its own file.
 */
class LocalAi(ctx: Context) {
    private val app = ctx.applicationContext
    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()
    private var handle = 0L
    private var loaded = ""
    @Volatile private var generation = 0

    companion object {
        val MODELS = listOf(
            LocalModel("qwen2b", "Qwen3.5 2B（標準・賢い）",
                "https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/main/Qwen3.5-2B-Q4_K_M.gguf", 1280, "Apache-2.0",
                "文章の書き換えと多言語翻訳のバランスが良い", "local-model.gguf"),
            LocalModel("qwen08b", "Qwen3.5 0.8B（最軽量・速い）",
                "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/Qwen3.5-0.8B-Q4_K_M.gguf", 532, "Apache-2.0",
                "軽くて速い。多言語に対応、精度は控えめ", "local-qwen08b.gguf"),
            LocalModel("lfm2jp", "LFM2.5 1.2B JP（日本語向け・速い）",
                "https://huggingface.co/LiquidAI/LFM2.5-1.2B-JP-GGUF/resolve/main/LFM2.5-1.2B-JP-Q4_K_M.gguf", 730, "LFM Open License",
                "日本語と英語向け。中国語や韓国語は苦手", "local-lfm2jp.gguf", "lfm"),
            LocalModel("gemma1b", "Gemma 3 1B（軽量）",
                "https://huggingface.co/unsloth/gemma-3-1b-it-GGUF/resolve/main/gemma-3-1b-it-Q4_K_M.gguf", 806, "Gemma 利用規約",
                "Google の小型モデル。多言語に対応", "local-gemma1b.gguf", "gemma"),
        )

        private fun prefs(ctx: Context) = ctx.getSharedPreferences("local_ai", Context.MODE_PRIVATE)

        /** The model chosen in settings. */
        fun selected(ctx: Context): LocalModel {
            val id = PreferenceManager.getDefaultSharedPreferences(ctx).getString("local_ai_model", null)
            return MODELS.firstOrNull { it.id == id } ?: MODELS[0]
        }

        private const val MIN_BYTES = 100L * 1024 * 1024
        private const val CONTEXT = 4096
        private const val MAX_TOKENS = 1024
        private const val THREADS = 4

        fun dir(ctx: Context): File = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "llm").apply { mkdirs() }
        fun modelFile(ctx: Context, model: LocalModel = selected(ctx)) = File(dir(ctx), model.file)
        private fun partFile(ctx: Context, model: LocalModel) = File(dir(ctx), "${model.file}.download")
        /** The model a running download belongs to (one download at a time). */
        fun downloading(ctx: Context): LocalModel =
            prefs(ctx).getString("download_model", null).let { id -> MODELS.firstOrNull { it.id == id } ?: MODELS[0] }

        /** True when the chosen model's file is present (finishing a completed download first). */
        fun isReady(ctx: Context): Boolean {
            finishDownload(ctx)
            val f = modelFile(ctx)
            return f.exists() && f.length() >= MIN_BYTES
        }

        /** Starts the one-time download of the chosen model with the system download manager (progress in notifications). */
        fun startDownload(ctx: Context): Long {
            val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val model = selected(ctx)
            partFile(ctx, model).delete()
            val req = DownloadManager.Request(Uri.parse(model.url))
                .setTitle("Claude IME ローカルAIモデル")
                .setDescription("${model.title}（約${model.megabytes}MB）")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationUri(Uri.fromFile(partFile(ctx, model)))
                .setAllowedOverMetered(true)
            val id = dm.enqueue(req)
            prefs(ctx).edit().putLong("download_id", id).putString("download_model", model.id).apply()
            return id
        }

        /** (bytes downloaded, total bytes, status) of the running download, or null when none. */
        fun progress(ctx: Context): Triple<Long, Long, Int>? {
            val id = ctx.getSharedPreferences("local_ai", Context.MODE_PRIVATE).getLong("download_id", -1L)
            if (id < 0) return null
            val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager ?: return null
            dm.query(DownloadManager.Query().setFilterById(id))?.use { c ->
                if (!c.moveToFirst()) return null
                val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                return Triple(done, total, status)
            }
            return null
        }

        private fun finishDownload(ctx: Context) {
            val p = progress(ctx) ?: return
            val model = downloading(ctx)
            val part = partFile(ctx, model)
            if (p.third == DownloadManager.STATUS_SUCCESSFUL && part.exists() && part.length() >= MIN_BYTES) {
                modelFile(ctx, model).delete()
                part.renameTo(modelFile(ctx, model))
                prefs(ctx).edit().remove("download_id").apply()
            } else if (p.third == DownloadManager.STATUS_FAILED) {
                part.delete()
                prefs(ctx).edit().remove("download_id").apply()
            }
        }

        /** Removes the chosen model (and its download, if that is the one running). */
        fun delete(ctx: Context) {
            val model = selected(ctx)
            if (downloading(ctx).id == model.id) {
                val id = prefs(ctx).getLong("download_id", -1L)
                if (id >= 0) (ctx.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager)?.remove(id)
                prefs(ctx).edit().remove("download_id").apply()
            }
            modelFile(ctx, model).delete()
            partFile(ctx, model).delete()
        }

        /** The chat written out the way the model was trained on it. */
        fun chat(template: String, system: String, user: String) = when (template) {
            "gemma" -> "<start_of_turn>user\n$system\n\n$user<end_of_turn>\n<start_of_turn>model\n"
            "lfm" -> "<|im_start|>system\n$system<|im_end|>\n<|im_start|>user\n$user<|im_end|>\n<|im_start|>assistant\n"
            // The empty think block turns Qwen's reasoning mode off.
            else -> "<|im_start|>system\n$system<|im_end|>\n<|im_start|>user\n$user<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n"
        }

        fun clean(s: String) = s.substringBefore("<|im_end|>").substringBefore("<|endoftext|>").substringBefore("<end_of_turn>").trimStart()
    }

    fun cancel() {
        generation++
        synchronized(lock) { if (handle != 0L) LlamaNative.nativeStop(handle) }
    }

    /** Frees the model's memory (it is loaded again on the next request). */
    fun release() {
        cancel()
        exec.execute {
            synchronized(lock) {
                if (handle != 0L) LlamaNative.nativeFree(handle)
                handle = 0L
            }
        }
    }

    /** Loads the model ahead of the first request (loading takes a few seconds). */
    fun warmUp() {
        exec.execute { if (Build.VERSION.SDK_INT >= 31 && isReady(app)) runCatching { engine() } }
    }

    private fun engine(): Long {
        val path = modelFile(app).absolutePath
        if (handle != 0L && loaded == path) return handle
        synchronized(lock) {
            if (handle != 0L) LlamaNative.nativeFree(handle)      // another model was chosen
            handle = 0L
        }
        LlamaNative.ensureLoaded(app.applicationInfo.nativeLibraryDir)
        val h = LlamaNative.nativeLoadModel(path, CONTEXT, THREADS, 512, true, 0)
        check(h != 0L) { LlamaNative.nativeLastError() }
        synchronized(lock) { handle = h }
        loaded = path
        return h
    }

    /** Streams an answer; [onText] gets the accumulated text, [onDone] an error message or null. Main thread callbacks. */
    fun generate(system: String, user: String, onText: (String) -> Unit, onDone: (String?) -> Unit) {
        cancel()
        val gen = generation
        fun done(error: String?) { main.post { if (gen == generation) onDone(error) } }
        exec.execute {
            if (gen != generation) return@execute
            if (Build.VERSION.SDK_INT < 31) return@execute done("端末内AIは Android 12 以降で使えます")
            if (!isReady(app)) return@execute done("ローカルAIのモデルがありません（設定 → ローカルAI）")
            try {
                val h = engine()
                if (gen != generation) return@execute
                val acc = java.io.ByteArrayOutputStream()
                val callback = TokenCallback { bytes ->
                    acc.write(bytes)
                    val text = clean(acc.toString("UTF-8"))
                    main.post { if (gen == generation) onText(text) }
                    gen == generation
                }
                val n = LlamaNative.nativeGenerate(h, chat(selected(app).template, system, user).toByteArray(), 0.2f, 0.9f, 40, 0f,
                    1.05f, 64, MAX_TOKENS, -1, null, 0, 0, callback)
                done(
                    when {
                        n >= 0 -> null
                        n == -2 -> "文章が長すぎます。短く区切ってください。"
                        else -> "ローカルAIのエラー: ${LlamaNative.nativeLastError()}".take(240)
                    }
                )
            } catch (t: Throwable) {
                done("ローカルAIのエラー: ${t.message ?: t.javaClass.simpleName}".take(240))
            }
        }
    }

    fun run(instruction: String, text: String, onText: (String) -> Unit, onDone: (String?) -> Unit) =
        generate(
            "あなたはスマートフォンのキーボードに内蔵された文章アシスタントです。指示に従って結果の文章だけを出力してください。前置き・説明・引用符は不要です。文章がなければ、指示どおりの文章を新しく書いてください。",
            if (text.isBlank()) "指示: $instruction" else "指示: $instruction\n\n文章:\n$text", onText, onDone)

    /** [target] is an English language name. Chinese is asked for in Chinese: these models follow that far better. */
    fun translate(source: String?, target: String, text: String, onText: (String) -> Unit, onDone: (String?) -> Unit) {
        val system = when (target) {
            "Simplified Chinese" -> "你是翻译引擎。把用户发来的文字翻译成简体中文。只输出中文译文，不要解释，不要使用其他语言。"
            "Traditional Chinese" -> "你是翻譯引擎。把使用者傳來的文字翻譯成繁體中文。只輸出中文譯文，不要解釋，不要使用其他語言。"
            "Cantonese" -> "你是翻譯引擎。把使用者傳來的文字翻譯成廣東話。只輸出譯文，不要解釋。"
            else -> "You are a translation engine. Translate the user's text ${source?.let { "from $it " } ?: ""}into $target. " +
                "Output only the translation, nothing else."
        }
        generate(system, text, onText, onDone)
    }
}
