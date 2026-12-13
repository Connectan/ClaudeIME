package io.github.claudeime.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** Non-interactive layer above the keyboard for key previews, flick guides and long-press menus. */
@SuppressLint("ViewConstructor")
class Overlay(ctx: Context) : View(ctx) {
    var palette: Palette = Themes.ivory
    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    private var previewRect: RectF? = null
    private var previewLabel = ""
    private var flickRect: RectF? = null
    private var flickChars: List<String> = emptyList()
    private var flickDir = 0
    private var choiceRect: RectF? = null
    private var choices: List<String> = emptyList()
    var choiceSelected = 0
        private set
    private val choiceBoxes = ArrayList<RectF>()

    init {
        isClickable = false
        isFocusable = false
    }

    fun showPreview(r: RectF, label: String) { previewRect = RectF(r); previewLabel = label; invalidate() }
    fun hidePreview() { if (previewRect != null) { previewRect = null; invalidate() } }

    fun showFlick(r: RectF, chars: List<String>, dir: Int) { flickRect = RectF(r); flickChars = chars; flickDir = dir; invalidate() }
    fun hideFlick() { if (flickRect != null) { flickRect = null; invalidate() } }

    fun showChoices(r: RectF, opts: List<String>, selected: Int) {
        choiceRect = RectF(r); choices = opts; choiceSelected = selected
        layoutChoices(); invalidate()
    }
    fun hideChoices() { if (choiceRect != null) { choiceRect = null; invalidate() } }

    /** Updates the highlighted long-press option from the finger's x (overlay coords). Returns index. */
    fun updateChoice(x: Float): Int {
        if (choiceBoxes.isEmpty()) return 0
        var best = 0; var bd = Float.MAX_VALUE
        for ((i, b) in choiceBoxes.withIndex()) {
            val d = kotlin.math.abs(b.centerX() - x)
            if (d < bd) { bd = d; best = i }
        }
        if (best != choiceSelected) { choiceSelected = best; invalidate() }
        return best
    }

    private fun layoutChoices() {
        choiceBoxes.clear()
        val r = choiceRect ?: return
        val bw = maxOf(r.width() * 0.9f, 40 * dp)
        val bh = r.height() * 1.05f
        val total = bw * choices.size
        var left = r.centerX() - bw / 2
        if (left + total > width - 4 * dp) left = width - 4 * dp - total
        if (left < 4 * dp) left = 4 * dp
        val top = maxOf(2 * dp, r.top - bh - 6 * dp)
        for (i in choices.indices) choiceBoxes.add(RectF(left + i * bw, top, left + (i + 1) * bw, top + bh))
    }

    private fun bubble(c: Canvas, r: RectF, fill: Int) {
        paint.color = palette.shadow
        c.drawRoundRect(r.left, r.top + 2 * dp, r.right, r.bottom + 2 * dp, 10 * dp, 10 * dp, paint)
        paint.color = fill
        c.drawRoundRect(r, 10 * dp, 10 * dp, paint)
    }

    /**
     * The overlay must never decide the IME's height: report 0 unless the parent gives an exact size.
     * (Without this, View's default measure takes the whole AT_MOST height = the full screen, and the
     * keyboard window grows to cover the app with the keys stuck at the top.) FrameLayout then
     * re-measures this MATCH_PARENT child with EXACTLY the keyboard's height.
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(heightMeasureSpec) else 0
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), h)
    }

    override fun onDraw(c: Canvas) {
        previewRect?.let { r ->
            val w = maxOf(r.width() * 1.15f, 44 * dp)
            val h = r.height() * 1.25f
            val b = RectF(r.centerX() - w / 2, r.top - h - 2 * dp, r.centerX() + w / 2, r.top - 2 * dp)
            if (b.top < 0) b.offset(0f, -b.top)
            bubble(c, b, palette.popup)
            text.color = palette.popupText
            text.textSize = h * 0.5f
            c.drawText(previewLabel, b.centerX(), b.centerY() - (text.descent() + text.ascent()) / 2, text)
        }
        flickRect?.let { r ->
            // centre + 4 directions
            val w = r.width(); val h = r.height()
            val offsets = listOf(0f to 0f, -w to 0f, 0f to -h, w to 0f, 0f to h)
            for (i in 0 until 5) {
                val ch = flickChars.getOrNull(i) ?: ""
                if (ch.isEmpty()) continue
                val (ox, oy) = offsets[i]
                val b = RectF(r.left + ox + 2 * dp, r.top + oy + 2 * dp, r.right + ox - 2 * dp, r.bottom + oy - 2 * dp)
                val sel = i == flickDir
                if (sel || i == 0) bubble(c, b, if (sel) palette.accent else palette.popup)
                else { paint.color = palette.popup; paint.alpha = 235; c.drawRoundRect(b, 10 * dp, 10 * dp, paint); paint.alpha = 255 }
                text.color = if (sel) palette.onAccent else palette.popupText
                text.textSize = minOf(b.height() * 0.48f, b.width() * 0.5f)
                c.drawText(ch, b.centerX(), b.centerY() - (text.descent() + text.ascent()) / 2, text)
            }
        }
        choiceRect?.let { _ ->
            if (choiceBoxes.isEmpty()) return@let
            val all = RectF(choiceBoxes.first().left, choiceBoxes.first().top, choiceBoxes.last().right, choiceBoxes.last().bottom)
            bubble(c, all, palette.popup)
            for ((i, b) in choiceBoxes.withIndex()) {
                if (i == choiceSelected) {
                    paint.color = palette.accent
                    c.drawRoundRect(RectF(b.left + 3 * dp, b.top + 3 * dp, b.right - 3 * dp, b.bottom - 3 * dp), 8 * dp, 8 * dp, paint)
                }
                text.color = if (i == choiceSelected) palette.onAccent else palette.popupText
                val label = choices[i]
                text.textSize = if (label.length > 3) b.height() * 0.28f else b.height() * 0.42f
                c.drawText(label, b.centerX(), b.centerY() - (text.descent() + text.ascent()) / 2, text)
            }
        }
    }
}
