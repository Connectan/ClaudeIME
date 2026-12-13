package io.github.claudeime.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import io.github.claudeime.Prefs
import io.github.claudeime.ui.Glyph
import io.github.claudeime.ui.GlyphButton
import io.github.claudeime.ui.Icons
import io.github.claudeime.ui.Palette
import io.github.claudeime.ui.Themes

/**
 * Picture editor for the keyboard's top buttons: the bar as it will look (drag an icon sideways to
 * move it) above a tile for every button (tap to show or hide it). Every change is saved at once.
 */
@SuppressLint("ViewConstructor")
class ToolbarEditor(ctx: Context, private val prefs: Prefs) : LinearLayout(ctx) {
    private val d = resources.displayMetrics.density
    private val pal: Palette = Themes.resolve(ctx, prefs.theme, prefs.keyBorders)
    private val names = linkedMapOf(
        Glyph.EMOJI to "絵文字", Glyph.CLIPBOARD to "コピー履歴", Glyph.CURSOR to "カーソル", Glyph.ONEHAND to "片手",
        Glyph.MIC to "音声", Glyph.TRANSLATE to "翻訳", Glyph.SPARK to "AI", Glyph.SETTINGS to "設定", Glyph.HIDE to "閉じる",
    )
    private val order = (prefs.toolbarOrder.mapNotNull { n -> names.keys.firstOrNull { it.name == n } } + names.keys)
        .distinct().toMutableList()
    private val hidden = prefs.toolbarHidden.toMutableSet()
    private val shown get() = order.filter { it.name !in hidden }

    private val items = ArrayList<Glyph>()
    private val bar = Strip(ctx)
    private val tiles = LinearLayout(ctx).apply { orientation = VERTICAL }

    private fun px(v: Int) = (v * d).toInt()
    private fun round(color: Int, r: Int) = GradientDrawable().apply { setColor(color); cornerRadius = r * d }

    /** The shown buttons in equal slots, as on the keyboard; the one under the finger follows it. */
    private inner class Strip(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val held = Paint(Paint.ANTI_ALIAS_FLAG)
        private var dragging = -1
        private var fingerX = 0f

        private val slot get() = width.toFloat() / items.size.coerceAtLeast(1)

        override fun onDraw(c: Canvas) {
            val size = minOf(slot, height.toFloat()) * 0.55f
            items.forEachIndexed { i, g ->
                if (i != dragging) Icons.draw(c, g, slot * (i + 0.5f), height / 2f, size, pal.candText, paint)
            }
            if (dragging >= 0) {
                val x = fingerX.coerceIn(slot / 2f, width - slot / 2f)
                held.color = pal.candHighlight
                c.drawCircle(x, height / 2f, height * 0.44f, held)
                Icons.draw(c, items[dragging], x, height / 2f, size * 1.15f, pal.candHighlightText, paint)
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (items.isEmpty()) return false
            val at = (e.x / slot).toInt().coerceIn(0, items.lastIndex)
            fingerX = e.x
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { dragging = at; parent.requestDisallowInterceptTouchEvent(true) }
                MotionEvent.ACTION_MOVE -> if (dragging >= 0 && at != dragging) {
                    items.add(at, items.removeAt(dragging))
                    dragging = at
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { dragging = -1; save() }
            }
            invalidate()
            return true
        }
    }

    init {
        orientation = VERTICAL
        setPadding(px(16), px(12), px(16), px(4))
        bar.background = round(pal.bg, 14)
        addView(caption("並び順：アイコンを左右にドラッグ"))
        addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, px(52)))
        addView(caption("表示：タップで表示と非表示を切り替え"))
        addView(tiles)
        refresh()
    }

    private fun caption(text: String) = TextView(context).apply {
        this.text = text; textSize = 13f   // colour comes from the dialog's theme
        setPadding(px(2), px(8), 0, px(8))
    }

    private fun save() {
        // Hidden buttons keep their place, so switching one back on puts it where it was.
        val moved = items.iterator()
        for (i in order.indices) if (order[i].name !in hidden) order[i] = moved.next()
        prefs.toolbarOrder = order.map { it.name }
    }

    private fun refresh() {
        items.clear()
        items.addAll(shown)
        bar.contentDescription = items.joinToString("、") { names[it].orEmpty() }
        bar.invalidate()
        tiles.removeAllViews()
        names.keys.chunked(5).forEach { row ->
            val line = LinearLayout(context)
            row.forEach { g -> line.addView(tile(g), LayoutParams(0, px(68), 1f).apply { setMargins(px(3), px(3), px(3), px(3)) }) }
            repeat(5 - row.size) { line.addView(View(context), LayoutParams(0, 1, 1f).apply { setMargins(px(3), 0, px(3), 0) }) }
            tiles.addView(line)
        }
    }

    private fun tile(g: Glyph): View {
        val on = g.name !in hidden
        return LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            background = round(if (on) pal.candHighlight else pal.bg, 14)
            alpha = if (on) 1f else 0.45f
            val icon = GlyphButton(context, g) { pal }.apply { isClickable = false; background = null; tint = if (on) pal.candHighlightText else pal.candText }
            addView(icon, LayoutParams(px(34), px(34)))
            addView(TextView(context).apply {
                text = names[g]; textSize = 10f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER
                setTextColor(if (on) pal.candHighlightText else pal.candText)
            })
            contentDescription = names[g] + if (on) "：表示中" else "：非表示"
            isClickable = true
            setOnClickListener {
                if (on) hidden.add(g.name) else hidden.remove(g.name)
                prefs.toolbarHidden = hidden.toSet()
                refresh()
            }
        }
    }

    fun reset() {
        hidden.clear()
        order.clear(); order.addAll(names.keys)
        prefs.toolbarHidden = emptySet()
        prefs.toolbarOrder = emptyList()
        refresh()
    }
}
