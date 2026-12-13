package io.github.claudeime.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

interface AiListener {
    fun onAiAction(action: String)
    fun onAiApply(mode: String)
    /** The text box or the instruction box was touched: typing goes there now. */
    fun onAiFocus(order: Boolean)
    fun onAiCursor(index: Int)
    fun onAiClose()
}

/**
 * The assistant above the keyboard: quick actions, a box for the text to work on, a separate box for
 * the instruction, and the answer with what to do with it.
 */
@SuppressLint("ViewConstructor")
class AiBar(ctx: Context, private val pal: () -> Palette, private val l: AiListener, configured: Boolean) : LinearLayout(ctx) {
    /** A short window (landscape): the boxes sit side by side and make way for the answer. */
    private val compact = resources.configuration.screenHeightDp < 600
    val body = TextBox(ctx, pal, "本文", { l.onAiFocus(false) }) { l.onAiCursor(it) }
    val order = TextBox(ctx, pal, if (configured) "指示（例: お礼を足して）" else "AI モデルが未設定です", { l.onAiFocus(true) }) { l.onAiCursor(it) }
    private val inputs = LinearLayout(ctx)
    private val status = TextView(ctx)
    private val output = TextView(ctx)
    private val outputBox = ScrollView(ctx)
    private val applyRow = LinearLayout(ctx)
    private lateinit var run: TextView
    private lateinit var replace: TextView
    private lateinit var insert: TextView
    private lateinit var back: TextView
    private var busy = false

    private fun px(v: Float) = (v * resources.displayMetrics.density).toInt()

    private fun chip(label: String, accent: Boolean = false, size: Float = 13f, onClick: () -> Unit): TextView =
        UiKit.chip(context, label, pal(), accent, size).apply {
            maxLines = 1
            setPadding(px(10f), px(4f), px(10f), px(4f))
            setOnClickListener { onClick() }
        }

    init {
        orientation = VERTICAL
        val p = pal()
        setBackgroundColor(p.bg)

        val actions = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val list = if (!configured) listOf("設定を開く" to "settings") else listOf(
            "校正" to "proofread", "丁寧に" to "polite", "カジュアルに" to "casual", "短く" to "shorten",
            "返信を考える" to "reply", "続きを書く" to "continue", "絵文字を添える" to "emoji",
            "要約" to "summarize", "箇条書き" to "bullets", "メール文に" to "mail")
        for ((label, action) in list) {
            val c = UiKit.chip(ctx, label, p, accent = !configured, size = 13f)
            c.setOnClickListener { l.onAiAction(action) }
            actions.addView(c, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = px(6f) })
        }
        val top = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(actions) },
            LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(GlyphButton(ctx, Glyph.CLOSE, pal).apply { setOnClickListener { l.onAiClose() }; contentDescription = "AIアシストを閉じる" },
            LayoutParams(px(40f), ViewGroup.LayoutParams.MATCH_PARENT))
        addView(top, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(if (compact) 36f else 40f)))

        val bodyRow = LinearLayout(ctx)
        val bodySide = LinearLayout(ctx).apply { orientation = if (compact) HORIZONTAL else VERTICAL }
        for ((label, mode) in listOf("読込" to "reload", "消去" to "clear")) {
            bodySide.addView(chip(label, size = 12f) { l.onAiApply(mode) },
                if (compact) LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { leftMargin = px(3f) }
                else LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = px(2f) })
        }
        bodyRow.addView(body, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        bodyRow.addView(bodySide, LayoutParams(if (compact) ViewGroup.LayoutParams.WRAP_CONTENT else px(52f), ViewGroup.LayoutParams.MATCH_PARENT).apply { leftMargin = px(4f) })

        val orderRow = LinearLayout(ctx)
        run = chip("実行", accent = true) { l.onAiApply(if (busy) "stop" else "run") }
        orderRow.addView(order, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        if (configured) orderRow.addView(run, LayoutParams(px(52f), ViewGroup.LayoutParams.MATCH_PARENT).apply { leftMargin = px(4f) })

        inputs.orientation = if (compact) HORIZONTAL else VERTICAL
        if (compact) {
            inputs.addView(bodyRow, LayoutParams(0, px(44f), 1f))
            inputs.addView(orderRow, LayoutParams(0, px(44f), 1f).apply { leftMargin = px(6f) })
        } else {
            inputs.addView(bodyRow, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(68f)))
            inputs.addView(orderRow, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(44f)).apply { topMargin = px(4f) })
        }
        addView(inputs, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(px(6f), 0, px(6f), px(4f)) })

        status.setTextColor(p.subText)
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        status.maxLines = 1
        status.ellipsize = TextUtils.TruncateAt.END
        status.setPadding(px(14f), 0, px(14f), px(2f))
        status.visibility = GONE
        addView(status, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        output.setTextColor(p.text)
        output.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        output.setPadding(px(10f), px(8f), px(10f), px(8f))
        outputBox.addView(output)
        outputBox.background = GradientDrawable().apply { cornerRadius = px(10f).toFloat(); setColor(p.key) }
        outputBox.visibility = GONE
        addView(outputBox, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(if (compact) 56f else 84f)).apply { setMargins(px(6f), 0, px(6f), 0) })

        applyRow.orientation = HORIZONTAL
        applyRow.visibility = GONE
        fun apply(label: String, mode: String, accent: Boolean = false) = chip(label, accent) { l.onAiApply(mode) }.also {
            it.gravity = Gravity.CENTER
            applyRow.addView(it, LayoutParams(0, px(32f), 1f).apply { setMargins(px(3f), px(4f), px(3f), px(4f)) })
        }
        back = apply("戻る", "back")
        back.visibility = GONE
        replace = apply("置き換え", "replace", true)
        insert = apply("挿入", "insert")
        apply("コピー", "copy")
        apply("本文へ", "reuse")
        apply("作り直す", "again")
        addView(applyRow, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    fun setFocus(onOrder: Boolean) {
        body.focusedBox = !onOrder
        order.focusedBox = onOrder
    }

    /** Whether "replace" makes sense: the text came from the app's field. */
    fun setReplaceable(yes: Boolean) {
        replace.visibility = if (yes) VISIBLE else GONE
    }

    fun setBusy(yes: Boolean) {
        busy = yes
        run.text = if (yes) "停止" else "実行"
    }

    fun setStatus(s: String) {
        status.text = s
        status.visibility = if (s.isEmpty()) GONE else VISIBLE
    }

    fun setOutput(s: String, done: Boolean) {
        output.text = s
        outputBox.visibility = if (s.isEmpty()) GONE else VISIBLE
        applyRow.visibility = if (done && s.isNotEmpty()) VISIBLE else GONE
        if (compact) {
            inputs.visibility = if (done && s.isNotEmpty()) GONE else VISIBLE
            back.visibility = inputs.visibility.let { if (it == GONE) VISIBLE else GONE }
        }
    }

    /** Short window only: put the answer away and show the boxes again. */
    fun showInputs() = setOutput("", false)
}
