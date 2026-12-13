package io.github.claudeime.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.claudeime.engine.CandKind
import io.github.claudeime.engine.Candidate

/** Small square button that paints a [Glyph]. */
@SuppressLint("ViewConstructor")
class GlyphButton(ctx: Context, var glyph: Glyph, private val pal: () -> Palette) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    var active = false
        set(v) { field = v; invalidate() }
    var tint: Int? = null

    init {
        isClickable = true
        val outValue = TypedValue()
        ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, outValue, true)
        if (outValue.resourceId != 0) setBackgroundResource(outValue.resourceId)
    }

    override fun onDraw(c: Canvas) {
        val p = pal()
        val s = minOf(width, height).toFloat()
        if (active) {
            bg.color = p.candHighlight
            c.drawRoundRect(RectF(width / 2f - s * 0.42f, height / 2f - s * 0.42f, width / 2f + s * 0.42f, height / 2f + s * 0.42f), s * 0.2f, s * 0.2f, bg)
        }
        Icons.draw(c, glyph, width / 2f, height / 2f, s * 0.44f, tint ?: if (active) p.candHighlightText else p.candText, paint)
    }
}

interface CandidateListener {
    fun onCandidate(index: Int, c: Candidate)
    fun onCandidateLongPress(index: Int, c: Candidate)
    fun onExpand()
    fun onToolbar(action: Glyph)
    fun onResize(delta: Int)
}

/**
 * Suggestion strip. Shows a toolbar (emoji, clipboard, cursor, one-hand, voice, Claude, settings)
 * when idle, and scrollable candidates while composing.
 */
@SuppressLint("ViewConstructor")
class CandidateBar(ctx: Context, private val pal: () -> Palette) : FrameLayout(ctx) {
    var listener: CandidateListener? = null
    private val dp = resources.displayMetrics.density
    private val toolbar = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val candRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val scroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(candRow) }
    private val candArea = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val resizeBox = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val expand = GlyphButton(ctx, Glyph.CHEV_DOWN, pal)
    private val toolButtons = HashMap<Glyph, GlyphButton>()
    var candidates: List<Candidate> = emptyList()
        private set
    private var highlighted = -1
    private var clipChip: TextView? = null

    val toolbarGlyphs = listOf(Glyph.EMOJI, Glyph.CLIPBOARD, Glyph.CURSOR, Glyph.ONEHAND, Glyph.MIC, Glyph.TRANSLATE, Glyph.SPARK, Glyph.SETTINGS, Glyph.HIDE)

    /** Re-adds the top buttons in the user's order; unknown or missing entries keep their default place at the end. */
    fun setOrder(names: List<String>, hidden: Set<String> = emptySet()) {
        val order = (names.mapNotNull { n -> toolbarGlyphs.firstOrNull { it.name == n } } + toolbarGlyphs).distinct()
        toolbar.removeAllViews()
        order.filter { it.name !in hidden }.forEach { g -> toolButtons[g]?.let { toolbar.addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)) } }
    }

    init {
        for (g in toolbarGlyphs) {
            val b = GlyphButton(ctx, g, pal)
            b.setOnClickListener { listener?.onToolbar(g) }
            toolButtons[g] = b
            toolbar.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
        val shrink = GlyphButton(ctx, Glyph.SHRINK, pal).apply { setOnClickListener { listener?.onResize(-1) } }
        val grow = GlyphButton(ctx, Glyph.GROW, pal).apply { setOnClickListener { listener?.onResize(1) } }
        resizeBox.addView(shrink, LinearLayout.LayoutParams((40 * dp).toInt(), ViewGroup.LayoutParams.MATCH_PARENT))
        resizeBox.addView(grow, LinearLayout.LayoutParams((40 * dp).toInt(), ViewGroup.LayoutParams.MATCH_PARENT))
        resizeBox.visibility = View.GONE
        candArea.addView(resizeBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        candArea.addView(scroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        expand.setOnClickListener { listener?.onExpand() }
        candArea.addView(expand, LinearLayout.LayoutParams((44 * dp).toInt(), ViewGroup.LayoutParams.MATCH_PARENT))
        addView(toolbar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(candArea, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        candArea.visibility = View.GONE
    }

    fun applyTheme() {
        setBackgroundColor(pal().bg)
        toolButtons.values.forEach { it.invalidate() }
        expand.invalidate()
        if (clipChip == null) for (i in 0 until candRow.childCount) (candRow.getChildAt(i) as? TextView)?.let { styleCand(it, i) }
    }

    fun setToolActive(g: Glyph, active: Boolean) { toolButtons[g]?.active = active }
    fun setToolVisible(g: Glyph, visible: Boolean) { toolButtons[g]?.visibility = if (visible) View.VISIBLE else View.GONE }

    fun showToolbar(clip: String? = null) {
        candidates = emptyList()
        candArea.visibility = View.GONE
        toolbar.visibility = View.VISIBLE
        clipChip?.let { (it.parent as? ViewGroup)?.removeView(it) }
        clipChip = null
        if (clip != null) {
            // recently copied text appears as a chip, like Gboard
            val chip = TextView(context).apply {
                text = clip.replace('\n', ' ')
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(pal().candHighlightText)
                background = GradientDrawable().apply { cornerRadius = 16 * dp; setColor(pal().candHighlight) }
                setPadding((12 * dp).toInt(), 0, (12 * dp).toInt(), 0)
                gravity = Gravity.CENTER_VERTICAL
                setOnClickListener { listener?.onCandidate(0, Candidate(clip, clip, kind = CandKind.CLIP)) }
            }
            toolbar.visibility = View.GONE
            candArea.visibility = View.VISIBLE
            resizeBox.visibility = View.GONE
            candRow.removeAllViews()
            candRow.addView(chip, LinearLayout.LayoutParams((220 * dp).toInt(), (32 * dp).toInt()).apply { leftMargin = (8 * dp).toInt() })
            clipChip = chip
            candidates = listOf(Candidate(clip, clip, kind = CandKind.CLIP))
        }
    }

    fun showCandidates(list: List<Candidate>, highlight: Int = -1, conversion: Boolean = false) {
        candidates = list
        highlighted = highlight
        toolbar.visibility = View.GONE
        candArea.visibility = View.VISIBLE
        resizeBox.visibility = if (conversion) View.VISIBLE else View.GONE
        expand.visibility = if (list.size > 3) View.VISIBLE else View.INVISIBLE
        candRow.removeAllViews()
        for ((i, c) in list.withIndex()) {
            val tv = TextView(context)
            tv.text = c.surface
            tv.maxLines = 1
            tv.gravity = Gravity.CENTER
            tv.setPadding((14 * dp).toInt(), 0, (14 * dp).toInt(), 0)
            tv.minWidth = (48 * dp).toInt()
            styleCand(tv, i)
            tv.setOnClickListener { listener?.onCandidate(i, c) }
            tv.setOnLongClickListener { listener?.onCandidateLongPress(i, c); true }
            candRow.addView(tv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
            if (i < list.size - 1) {
                val div = View(context).apply { setBackgroundColor(pal().divider) }
                candRow.addView(div, LinearLayout.LayoutParams((1 * dp).toInt().coerceAtLeast(1), (18 * dp).toInt()))
            }
        }
        scroll.post {
            if (highlight >= 0) {
                val child = candRow.getChildAt(highlight * 2)
                if (child != null) scroll.smoothScrollTo(maxOf(0, child.left - (40 * dp).toInt()), 0)
            } else scroll.scrollTo(0, 0)
        }
    }

    private fun styleCand(tv: TextView, viewIndex: Int) {
        // child indices include dividers
        val i = candidates.indexOfFirst { it.surface == tv.text.toString() }
        val p = pal()
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tv.text.length > 12) 15f else 18f)
        val hl = i == highlighted && highlighted >= 0
        tv.setTextColor(if (hl) p.candHighlightText else p.candText)
        tv.typeface = if (i == 0 || hl) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        tv.background = if (hl) GradientDrawable().apply { cornerRadius = 10 * dp; setColor(p.candHighlight) } else null
    }

    fun setExpanded(expanded: Boolean) { expand.glyph = if (expanded) Glyph.CHEV_UP else Glyph.CHEV_DOWN; expand.invalidate() }
}
