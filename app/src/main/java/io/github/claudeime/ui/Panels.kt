package io.github.claudeime.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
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
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.claudeime.engine.Candidate
import io.github.claudeime.engine.ClipItem
import io.github.claudeime.engine.EmojiData
import io.github.claudeime.engine.Kaomoji
import io.github.claudeime.engine.SymbolSets

private fun Context.dp(v: Float) = v * resources.displayMetrics.density

/** Simple wrapping layout. */
class FlowLayout(ctx: Context) : ViewGroup(ctx) {
    var hGap = ctx.dp(6f).toInt()
    var vGap = ctx.dp(6f).toInt()
    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val maxW = MeasureSpec.getSize(wSpec) - paddingLeft - paddingRight
        var x = 0; var y = 0; var rowH = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            c.measure(MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED)
            if (x > 0 && x + c.measuredWidth > maxW) { x = 0; y += rowH + vGap; rowH = 0 }
            x += c.measuredWidth + hGap
            rowH = maxOf(rowH, c.measuredHeight)
        }
        setMeasuredDimension(MeasureSpec.getSize(wSpec), y + rowH + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val maxW = r - l - paddingLeft - paddingRight
        var x = 0; var y = 0; var rowH = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (x > 0 && x + c.measuredWidth > maxW) { x = 0; y += rowH + vGap; rowH = 0 }
            c.layout(paddingLeft + x, paddingTop + y, paddingLeft + x + c.measuredWidth, paddingTop + y + c.measuredHeight)
            x += c.measuredWidth + hGap
            rowH = maxOf(rowH, c.measuredHeight)
        }
    }
}

object UiKit {
    fun chip(ctx: Context, text: String, p: Palette, accent: Boolean = false, size: Float = 16f): TextView = TextView(ctx).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(if (accent) p.onAccent else p.text)
        gravity = Gravity.CENTER
        val pad = ctx.dp(12f).toInt()
        setPadding(pad, ctx.dp(8f).toInt(), pad, ctx.dp(8f).toInt())
        background = GradientDrawable().apply {
            cornerRadius = ctx.dp(10f)
            setColor(if (accent) p.accent else p.key)
            if (p.keyBorders && !accent) setStroke(ctx.dp(1f).toInt().coerceAtLeast(1), p.border)
        }
        isClickable = true
    }

    fun header(ctx: Context, title: String, p: Palette, onClose: () -> Unit, extra: List<View> = emptyList()): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val close = GlyphButton(ctx, Glyph.KEYBOARD) { p }
            close.setOnClickListener { onClose() }
            addView(close, LinearLayout.LayoutParams(ctx.dp(44f).toInt(), ctx.dp(40f).toInt()))
            addView(TextView(ctx).apply {
                text = title; setTextColor(p.text); setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f); typeface = Typeface.DEFAULT_BOLD
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            for (v in extra) addView(v, LinearLayout.LayoutParams(ctx.dp(44f).toInt(), ctx.dp(40f).toInt()))
        }
}

// ------------------------------------------------------------------ expanded candidates
@SuppressLint("ViewConstructor")
class CandidateGridPanel(ctx: Context, private val p: Palette, list: List<Candidate>, highlight: Int,
                         onPick: (Int, Candidate) -> Unit, onClose: () -> Unit) : LinearLayout(ctx) {
    init {
        orientation = VERTICAL
        setBackgroundColor(p.bg)
        val flow = FlowLayout(ctx).apply { setPadding(ctx.dp(8f).toInt(), ctx.dp(4f).toInt(), ctx.dp(8f).toInt(), ctx.dp(8f).toInt()) }
        for ((i, c) in list.withIndex()) {
            val chip = UiKit.chip(ctx, c.surface, p, accent = i == highlight, size = 18f)
            chip.minWidth = ctx.dp(52f).toInt()
            chip.setOnClickListener { onPick(i, c) }
            flow.addView(chip)
        }
        addView(UiKit.header(ctx, "候補", p, onClose))
        addView(ScrollView(ctx).apply { addView(flow) }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }
}

// ------------------------------------------------------------------ emoji
interface EmojiListener {
    fun onEmoji(text: String)
    fun onEmojiDelete()
    fun onEmojiBack()
    fun onEmojiSearch()
    fun recentEmoji(): List<String>
}

@SuppressLint("ViewConstructor")
class EmojiPanel(ctx: Context, private val p: Palette, private val data: EmojiData, private val l: EmojiListener, startTab: Int) : LinearLayout(ctx) {
    private val grid = RecyclerView(ctx)
    private val tabs = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val variantBar = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val variantScroll = HorizontalScrollView(ctx).apply { addView(variantBar); visibility = View.GONE; isHorizontalScrollBarEnabled = false }
    var currentTab = startTab
        private set

    private val tabDefs: List<Pair<String, () -> List<String>>> by lazy {
        val t = ArrayList<Pair<String, () -> List<String>>>()
        t.add("🕘" to { l.recentEmoji() })
        for (g in data.groups) t.add(g.icon to { g.items.map { it.char } })
        t.add("(^^)" to { Kaomoji.list })
        for ((name, s) in SymbolSets.sets) t.add(name to { s.codePoints().toArray().map { String(Character.toChars(it)) } })
        t
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(p.bg)
        // search bar
        val search = TextView(ctx).apply {
            text = "  絵文字を検索"
            setTextColor(p.subText); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(12f).toInt(), 0, 0, 0)
            background = GradientDrawable().apply { cornerRadius = ctx.dp(18f); setColor(p.key) }
            setOnClickListener { l.onEmojiSearch() }
        }
        addView(search, LayoutParams(LayoutParams.MATCH_PARENT, ctx.dp(36f).toInt()).apply {
            setMargins(ctx.dp(8f).toInt(), ctx.dp(4f).toInt(), ctx.dp(8f).toInt(), ctx.dp(2f).toInt())
        })
        addView(variantScroll, LayoutParams(LayoutParams.MATCH_PARENT, ctx.dp(44f).toInt()))
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        // bottom bar: ABC | tabs | delete
        val bottom = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val abc = TextView(ctx).apply {
            text = "あいう"; setTextColor(p.text); gravity = Gravity.CENTER; setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setOnClickListener { l.onEmojiBack() }
        }
        bottom.addView(abc, LayoutParams(ctx.dp(56f).toInt(), LayoutParams.MATCH_PARENT))
        bottom.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(tabs) }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        val del = GlyphButton(ctx, Glyph.DELETE) { p }
        del.setOnClickListener { l.onEmojiDelete() }
        bottom.addView(del, LayoutParams(ctx.dp(52f).toInt(), LayoutParams.MATCH_PARENT))
        addView(bottom, LayoutParams(LayoutParams.MATCH_PARENT, ctx.dp(44f).toInt()))

        for ((i, t) in tabDefs.withIndex()) {
            val tv = TextView(ctx).apply {
                text = t.first; gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (t.first.length > 2) 12f else 20f)
                setTextColor(p.text)
                setPadding(ctx.dp(10f).toInt(), 0, ctx.dp(10f).toInt(), 0)
                setOnClickListener { selectTab(i) }
            }
            tabs.addView(tv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        }
        selectTab(if (startTab == 0 && l.recentEmoji().isEmpty()) 1 else startTab)
    }

    private fun selectTab(i: Int) {
        currentTab = i
        for (k in 0 until tabs.childCount) {
            val v = tabs.getChildAt(k)
            v.background = if (k == i) GradientDrawable().apply { cornerRadius = context.dp(10f); setColor(p.candHighlight) } else null
        }
        val items = tabDefs[i].second()
        val wide = i >= 1 + data.groups.size && i == 1 + data.groups.size // kaomoji
        val span = if (wide) 3 else if (i > 1 + data.groups.size) 8 else 8
        grid.layoutManager = GridLayoutManager(context, span)
        grid.adapter = EmojiAdapter(items, wide)
        variantScroll.visibility = View.GONE
    }

    private inner class EmojiAdapter(val items: List<String>, val wide: Boolean) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val tv = TextView(parent.context).apply {
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (wide) 15f else 26f)
                setTextColor(p.text)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(if (wide) 44f else 46f).toInt())
            }
            return object : RecyclerView.ViewHolder(tv) {}
        }

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val tv = holder.itemView as TextView
            val e = items[position]
            tv.text = e
            tv.setOnClickListener { l.onEmoji(e) }
            tv.setOnLongClickListener {
                val v = data.variantsOf(e)
                if (v.isEmpty()) return@setOnLongClickListener false
                variantBar.removeAllViews()
                for (x in listOf(e) + v) {
                    variantBar.addView(TextView(context).apply {
                        text = x; setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f); gravity = Gravity.CENTER
                        setPadding(context.dp(8f).toInt(), 0, context.dp(8f).toInt(), 0)
                        setOnClickListener { l.onEmoji(x); variantScroll.visibility = View.GONE }
                    }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
                }
                variantScroll.visibility = View.VISIBLE
                true
            }
        }
    }
}

// ------------------------------------------------------------------ clipboard
interface ClipListener {
    fun onClipPaste(text: String)
    fun onClipPin(item: ClipItem)
    fun onClipDelete(item: ClipItem)
    fun onClipClear()
    fun onPanelClose()
    fun clipEnabled(): Boolean
    fun onClipToggle(enable: Boolean)
}

@SuppressLint("ViewConstructor")
class ClipboardPanel(ctx: Context, private val p: Palette, items: List<ClipItem>, private val l: ClipListener) : LinearLayout(ctx) {
    init {
        orientation = VERTICAL
        setBackgroundColor(p.bg)
        val clear = GlyphButton(ctx, Glyph.TRASH) { p }.apply { setOnClickListener { l.onClipClear() } }
        val toggle = TextView(ctx).apply {
            text = if (l.clipEnabled()) "ON" else "OFF"
            setTextColor(if (l.clipEnabled()) p.accent else p.subText); gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD
            setOnClickListener { l.onClipToggle(!l.clipEnabled()) }
        }
        addView(UiKit.header(ctx, "クリップボード", p, { l.onPanelClose() }, listOf(toggle, clear)))
        val flow = LinearLayout(ctx).apply { orientation = VERTICAL; setPadding(ctx.dp(8f).toInt(), 0, ctx.dp(8f).toInt(), ctx.dp(8f).toInt()) }
        if (!l.clipEnabled()) {
            flow.addView(TextView(ctx).apply {
                text = "クリップボード履歴はオフです。右上の OFF をタップすると、コピーしたテキストを端末内に保存します。"
                setTextColor(p.subText); setPadding(ctx.dp(12f).toInt(), ctx.dp(16f).toInt(), ctx.dp(12f).toInt(), 0)
            })
        } else if (items.isEmpty()) {
            flow.addView(TextView(ctx).apply {
                text = "コピーしたテキストがここに表示されます（端末内のみに保存・ピン留めしない項目は最大60件）"
                setTextColor(p.subText); setPadding(ctx.dp(12f).toInt(), ctx.dp(16f).toInt(), ctx.dp(12f).toInt(), 0)
            })
        }
        var row: LinearLayout? = null
        for ((i, it) in items.withIndex()) {
            if (i % 2 == 0) {
                row = LinearLayout(ctx).apply { orientation = HORIZONTAL }
                flow.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            }
            val card = LinearLayout(ctx).apply {
                orientation = VERTICAL
                background = GradientDrawable().apply {
                    cornerRadius = ctx.dp(10f); setColor(p.key)
                    if (it.pinned) setStroke(ctx.dp(1.5f).toInt(), p.accent) else if (p.keyBorders) setStroke(1, p.border)
                }
                setPadding(ctx.dp(10f).toInt(), ctx.dp(8f).toInt(), ctx.dp(10f).toInt(), ctx.dp(8f).toInt())
            }
            val tv = TextView(ctx).apply {
                text = it.text; maxLines = 3; ellipsize = TextUtils.TruncateAt.END; setTextColor(p.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            }
            card.addView(tv)
            val actions = LinearLayout(ctx).apply { orientation = HORIZONTAL; visibility = View.GONE; gravity = Gravity.END }
            val pin = GlyphButton(ctx, Glyph.PIN) { p }.apply { active = it.pinned; setOnClickListener { _ -> l.onClipPin(it) } }
            val del = GlyphButton(ctx, Glyph.TRASH) { p }.apply { setOnClickListener { _ -> l.onClipDelete(it) } }
            actions.addView(pin, LayoutParams(ctx.dp(40f).toInt(), ctx.dp(36f).toInt()))
            actions.addView(del, LayoutParams(ctx.dp(40f).toInt(), ctx.dp(36f).toInt()))
            card.addView(actions)
            card.setOnClickListener { _ -> l.onClipPaste(it.text) }
            card.setOnLongClickListener { actions.visibility = if (actions.visibility == View.VISIBLE) View.GONE else View.VISIBLE; true }
            row!!.addView(card, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(ctx.dp(3f).toInt(), ctx.dp(3f).toInt(), ctx.dp(3f).toInt(), ctx.dp(3f).toInt()) })
        }
        if (items.size % 2 == 1) row?.addView(View(ctx), LayoutParams(0, 1, 1f))
        addView(ScrollView(ctx).apply { addView(flow) }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }
}

// ------------------------------------------------------------------ text editing
interface EditListener {
    fun onEdit(action: String)
    fun onPanelClose()
    fun selecting(): Boolean
}

@SuppressLint("ViewConstructor")
class EditPanel(ctx: Context, private val p: Palette, private val l: EditListener) : LinearLayout(ctx) {
    init {
        orientation = VERTICAL
        setBackgroundColor(p.bg)
        addView(UiKit.header(ctx, "テキスト編集", p, { l.onPanelClose() }))
        val body = LinearLayout(ctx).apply { orientation = HORIZONTAL; setPadding(ctx.dp(6f).toInt(), 0, ctx.dp(6f).toInt(), ctx.dp(6f).toInt()) }
        // left: d-pad
        val pad = LinearLayout(ctx).apply { orientation = VERTICAL }
        fun btn(glyph: Glyph?, label: String?, action: String, accent: Boolean = false): View {
            val v: View = if (glyph != null) GlyphButton(ctx, glyph) { p }.apply { active = accent } else UiKit.chip(ctx, label ?: "", p, accent, 14f)
            if (glyph != null) v.background = GradientDrawable().apply { cornerRadius = ctx.dp(10f); setColor(if (accent) p.candHighlight else p.key) }
            v.setOnClickListener { l.onEdit(action) }
            return v
        }
        fun row(vararg vs: View) = LinearLayout(ctx).apply {
            orientation = HORIZONTAL
            for (v in vs) addView(v, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { setMargins(ctx.dp(3f).toInt(), ctx.dp(3f).toInt(), ctx.dp(3f).toInt(), ctx.dp(3f).toInt()) })
        }
        pad.addView(row(View(ctx), btn(Glyph.UP, null, "up"), View(ctx)), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        pad.addView(row(btn(Glyph.LEFT, null, "left"), btn(null, if (l.selecting()) "選択中" else "選択", "select", l.selecting()), btn(Glyph.RIGHT, null, "right")), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        pad.addView(row(View(ctx), btn(Glyph.DOWN, null, "down"), View(ctx)), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        pad.addView(row(btn(null, "先頭", "home"), btn(null, "末尾", "end")), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        body.addView(pad, LayoutParams(0, LayoutParams.MATCH_PARENT, 3f))
        val side = LinearLayout(ctx).apply { orientation = VERTICAL }
        for ((g, lbl, a) in listOf(Triple(Glyph.SELECT_ALL, "全選択", "selectall"), Triple(Glyph.COPY, "コピー", "copy"),
            Triple(Glyph.CUT, "切り取り", "cut"), Triple(Glyph.PASTE, "貼り付け", "paste"), Triple(Glyph.DELETE, "削除", "delete"))) {
            val c = UiKit.chip(ctx, lbl, p, size = 13f)
            c.setOnClickListener { l.onEdit(a) }
            side.addView(c, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { setMargins(ctx.dp(3f).toInt(), ctx.dp(3f).toInt(), ctx.dp(3f).toInt(), ctx.dp(3f).toInt()) })
        }
        body.addView(side, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.4f))
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }
}

// ------------------------------------------------------------------ Claude assistant
// ------------------------------------------------------------------ voice
@SuppressLint("ViewConstructor")
class VoicePanel(ctx: Context, private val p: Palette, onStop: () -> Unit, onClose: () -> Unit) : LinearLayout(ctx) {
    private val label = TextView(ctx)
    private val mic = PulseMic(ctx, p)

    init {
        orientation = VERTICAL
        setBackgroundColor(p.bg)
        gravity = Gravity.CENTER_HORIZONTAL
        addView(UiKit.header(ctx, "音声入力", p, onClose))
        label.setTextColor(p.text); label.gravity = Gravity.CENTER; label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        label.text = "お話しください…"
        label.setPadding(ctx.dp(16f).toInt(), ctx.dp(8f).toInt(), ctx.dp(16f).toInt(), 0)
        addView(label, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        mic.setOnClickListener { onStop() }
        addView(mic, LayoutParams(ctx.dp(120f).toInt(), 0, 1f))
    }

    fun setText(s: String) { label.text = s }
    fun setLevel(rms: Float) { mic.level = rms }
    fun setListening(b: Boolean) { mic.listening = b }
}

class PulseMic(ctx: Context, private val p: Palette) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ic = Paint(Paint.ANTI_ALIAS_FLAG)
    var level = 0f
        set(v) { field = v.coerceIn(0f, 10f); invalidate() }
    var listening = true
        set(v) { field = v; invalidate() }
    private var phase = 0f
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1400; repeatCount = ValueAnimator.INFINITE
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }

    init { isClickable = true }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val base = minOf(width, height) * 0.26f
        if (listening) {
            paint.color = p.accent
            paint.alpha = ((1 - phase) * 90).toInt()
            c.drawCircle(cx, cy, base * (1.1f + phase * 0.9f + level * 0.04f), paint)
        }
        paint.alpha = 255
        paint.color = if (listening) p.accent else p.func
        c.drawCircle(cx, cy, base, paint)
        Icons.draw(c, Glyph.MIC, cx, cy, base * 1.1f, if (listening) p.onAccent else p.text, ic)
    }
}

/** One-line text field shown above the suggestions for emoji search / Claude instructions. */
@SuppressLint("ViewConstructor")
class InlineFieldBar(ctx: Context, private val pal: () -> Palette, onClose: () -> Unit) : FrameLayout(ctx) {
    private val label = TextView(ctx)
    private val closeBtn = GlyphButton(ctx, Glyph.CLOSE, pal)
    var prompt = ""

    init {
        label.gravity = Gravity.CENTER_VERTICAL
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        label.maxLines = 1
        label.ellipsize = TextUtils.TruncateAt.START
        label.setPadding(ctx.dp(14f).toInt(), 0, ctx.dp(48f).toInt(), 0)
        addView(label, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
            setMargins(ctx.dp(6f).toInt(), ctx.dp(4f).toInt(), ctx.dp(6f).toInt(), ctx.dp(4f).toInt())
        })
        closeBtn.setOnClickListener { onClose() }
        addView(closeBtn, LayoutParams(ctx.dp(44f).toInt(), LayoutParams.MATCH_PARENT, Gravity.END))
    }

    fun show(text: String) {
        val p = pal()
        setBackgroundColor(p.bg)
        label.background = GradientDrawable().apply { cornerRadius = context.dp(18f); setColor(p.key); setStroke(context.dp(1.5f).toInt(), p.accent) }
        label.setTextColor(if (text.isEmpty()) p.subText else p.text)
        label.text = if (text.isEmpty()) prompt else "$text▏"
        closeBtn.invalidate()
    }
}
