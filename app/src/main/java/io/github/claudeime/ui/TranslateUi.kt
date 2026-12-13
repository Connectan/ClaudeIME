package io.github.claudeime.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.claudeime.keyboard.TranslateLangs

private fun Context.dpx(v: Float) = (v * resources.displayMetrics.density).toInt()

interface TranslateBarListener {
    fun onPickSource()
    fun onPickTarget()
    fun onSwapLanguages()
    fun onTranslateClose()
    /** The input line was tapped or dragged: move the caret to this character. */
    fun onTranslateCursor(index: Int)
}

/**
 * Gboard-style translation strip: "source ⇄ target" selector plus the keyboard's own input line.
 * What is typed here is translated live into the app's text field.
 */
@SuppressLint("ViewConstructor")
class TranslateBar(ctx: Context, private val pal: () -> Palette, private val l: TranslateBarListener) : LinearLayout(ctx) {
    private val source = TextView(ctx)
    private val target = TextView(ctx)
    private val swap = GlyphButton(ctx, Glyph.SWAP, pal)
    private val status = TextView(ctx)
    private val close = GlyphButton(ctx, Glyph.CLOSE, pal)
    private val input = BufferField(ctx, pal) { l.onTranslateCursor(it) }
    var hint: String
        get() = input.hint
        set(v) { input.hint = v }

    init {
        orientation = VERTICAL
        val top = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        for (tv in listOf(source, target)) {
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            tv.maxLines = 1; tv.ellipsize = TextUtils.TruncateAt.END
            tv.gravity = Gravity.CENTER
            tv.setPadding(ctx.dpx(10f), 0, ctx.dpx(10f), 0)
            tv.isClickable = true
        }
        source.setOnClickListener { l.onPickSource() }
        target.setOnClickListener { l.onPickTarget() }
        swap.setOnClickListener { l.onSwapLanguages() }
        close.setOnClickListener { l.onTranslateClose() }
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        status.maxLines = 1; status.ellipsize = TextUtils.TruncateAt.END
        status.setPadding(ctx.dpx(8f), 0, 0, 0)
        top.addView(source, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ctx.dpx(28f)).apply { leftMargin = ctx.dpx(8f) })
        top.addView(swap, LayoutParams(ctx.dpx(36f), ViewGroup.LayoutParams.MATCH_PARENT))
        top.addView(target, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ctx.dpx(28f)))
        top.addView(status, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(close, LayoutParams(ctx.dpx(40f), ViewGroup.LayoutParams.MATCH_PARENT))
        addView(top, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dpx(36f)))

        val box = FrameLayout(ctx)
        box.addView(input, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(box, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dpx(40f)).apply {
            setMargins(ctx.dpx(6f), 0, ctx.dpx(6f), ctx.dpx(4f))
        })
    }

    fun setLanguages(src: String, tgt: String) {
        source.text = "$src ▾"
        target.text = "$tgt ▾"
        applyTheme()
    }

    fun setStatus(s: String, error: Boolean = false) {
        status.text = s
        status.setTextColor(if (error) pal().accent else pal().subText)
    }

    /** Shows the buffer with its composing part underlined and a caret at [cursor]. */
    fun setText(text: CharSequence, cursor: Int, compStart: Int, compEnd: Int) =
        input.set(text, cursor, compStart, compEnd)

    fun applyTheme() {
        val p = pal()
        setBackgroundColor(p.bg)
        for (tv in listOf(source, target)) {
            tv.setTextColor(p.text)
            tv.typeface = Typeface.DEFAULT_BOLD
            tv.background = GradientDrawable().apply { cornerRadius = context.dpx(14f).toFloat(); setColor(p.key) }
        }
        input.background = GradientDrawable().apply {
            cornerRadius = context.dpx(18f).toFloat(); setColor(p.key); setStroke(context.dpx(1.5f).coerceAtLeast(1), p.accent)
        }
        swap.invalidate(); close.invalidate()
    }
}

/** Grid of languages for the translation source/target. */
@SuppressLint("ViewConstructor")
class LanguagePanel(ctx: Context, p: Palette, title: String, includeAuto: Boolean, current: String,
                    recent: List<String>, onPick: (String) -> Unit, onClose: () -> Unit) : LinearLayout(ctx) {
    init {
        orientation = VERTICAL
        setBackgroundColor(p.bg)
        addView(UiKit.header(ctx, title, p, onClose))
        val col = LinearLayout(ctx).apply { orientation = VERTICAL; setPadding(ctx.dpx(8f), 0, ctx.dpx(8f), ctx.dpx(8f)) }
        fun section(name: String) = TextView(ctx).apply {
            text = name; setTextColor(p.subText); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(ctx.dpx(4f), ctx.dpx(6f), 0, ctx.dpx(4f))
        }
        fun flow(codes: List<String>): FlowLayout {
            val f = FlowLayout(ctx)
            for (code in codes) {
                val name = if (code == "auto") "自動検出" else TranslateLangs.byCode(code)?.ja ?: continue
                val chip = UiKit.chip(ctx, name, p, accent = code == current, size = 14f)
                chip.setOnClickListener { onPick(code) }
                f.addView(chip)
            }
            return f
        }
        val rec = (if (includeAuto) listOf("auto") else emptyList()) + recent.filter { it != "auto" && TranslateLangs.byCode(it) != null }.take(8)
        if (rec.isNotEmpty()) { col.addView(section("最近使った言語")); col.addView(flow(rec)) }
        col.addView(section("すべての言語（${TranslateLangs.all.size}）"))
        col.addView(flow(TranslateLangs.all.map { it.code }))
        addView(ScrollView(ctx).apply { addView(col) }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }
}
