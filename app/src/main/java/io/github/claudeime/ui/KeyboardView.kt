package io.github.claudeime.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import io.github.claudeime.keyboard.Code
import io.github.claudeime.keyboard.Icon
import io.github.claudeime.keyboard.Key
import io.github.claudeime.keyboard.Keyboard
import io.github.claudeime.keyboard.Layout
import kotlin.math.abs
import kotlin.math.hypot

interface KeyboardListener {
    fun onPress(key: Key)
    fun onTap(key: Key)
    fun onFlick(key: Key, text: String)
    fun onLongChoice(key: Key, text: String)
    fun onRepeat(key: Key)
    fun onSpaceDrag(steps: Int)
    fun onDeleteSwipe(words: Int, release: Boolean)
    fun onGlide(path: List<PointF>, centers: Map<Char, PointF>, keyWidth: Float)
    fun onOneHand(action: Int) // 0 = swap side, 1 = exit
    fun glideEnabled(): Boolean
    fun spaceDragEnabled(): Boolean
}

@SuppressLint("ViewConstructor")
class KeyboardView(ctx: Context, private val overlay: Overlay) : View(ctx) {
    var listener: KeyboardListener? = null
    var palette: Palette = Themes.ivory
        set(v) { field = v; invalidate() }
    var keyboard: Keyboard? = null
        set(v) { field = v; cancelAll(); requestLayout(); layoutKeys(); invalidate() }
    var rowHeightPx = 0f
        set(v) { field = v; requestLayout() }
    var showPreview = true
    var showFlickHints = true
    var flickThresholdPx = 0f
    var oneHand = 0  // 0 none, 1 left, 2 right
        set(v) { field = v; layoutKeys(); invalidate() }
    var shiftState = 0 // 0 off, 1 on, 2 lock
        set(v) { field = v; invalidate() }
    var enterIcon: Icon = Icon.ENTER
        set(v) { field = v; invalidate() }
    var enterLabel: String? = null
        set(v) { field = v; invalidate() }
    var spaceLabel: String? = null
        set(v) { field = v; invalidate() }
    var glideTrail = true

    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val handler = Handler(Looper.getMainLooper())
    private val sideButtons = arrayOf(RectF(), RectF())

    private val trail = ArrayList<PointF>()
    private val trailPath = Path()

    private class Ptr(val id: Int, var key: Key?, val downX: Float, val downY: Float) {
        var flickDir = 0
        var guide = false      // full flick guide (all five characters) shown after holding the key
        var longShown = false
        var longKind = 0 // 1 = choices, 2 = flick guide
        var selfFirst = false
        var slid = false       // the finger really moved after the popup opened (jitter does not change the choice)
        var popX = 0f; var popY = 0f  // the popup starts with the key's own letter (releasing without sliding types it)
        var choice = 0
        var glide = false
        val path = ArrayList<PointF>()
        var spaceDrag = false
        var spaceStep = 0
        var delSwipe = false
        var delWords = 0
        var repeated = false
        var consumed = false
        var lastX = downX
        var lastY = downY
        // timers belong to each finger, so a second finger never cancels the first one's long-press / repeat
        var longR: Runnable? = null
        var repeatR: Runnable? = null
        var guideR: Runnable? = null
    }

    private val ptrs = HashMap<Int, Ptr>()

    /** How long a 12-key key must be held before the five-way flick guide appears. */
    var flickGuideDelayMs = 1000L
    /** Hold time before a key's long-press popup opens. */
    var longPressMs = 450L

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val rows = keyboard?.rows?.size ?: 4
        val h = (rows * rowHeightPx + 6 * dp).toInt()
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { layoutKeys() }

    private fun keyArea(): RectF {
        val w = width.toFloat()
        val side = w * 0.18f
        return when (oneHand) {
            1 -> RectF(0f, 0f, w - side, height.toFloat())
            2 -> RectF(side, 0f, w, height.toFloat())
            else -> RectF(0f, 0f, w, height.toFloat())
        }
    }

    private fun layoutKeys() {
        val kb = keyboard ?: return
        if (width == 0) return
        val area = keyArea()
        val padX = 3 * dp; val top = 3 * dp
        val rh = (height - 6 * dp) / kb.rows.size
        for ((ri, row) in kb.rows.withIndex()) {
            val total = row.sumOf { it.weight.toDouble() }.toFloat()
            var x = area.left + padX
            val unit = (area.width() - 2 * padX) / total
            for (k in row) {
                val w = unit * k.weight
                k.rect.set(x, top + ri * rh, x + w, top + (ri + 1) * rh)
                x += w
            }
        }
        if (oneHand != 0) {
            val sideLeft = if (oneHand == 1) area.right else 0f
            val sideRight = if (oneHand == 1) width.toFloat() else area.left
            val mid = height / 2f
            sideButtons[0].set(sideLeft, mid - 56 * dp, sideRight, mid - 4 * dp)
            sideButtons[1].set(sideLeft, mid + 4 * dp, sideRight, mid + 56 * dp)
        }
    }

    private fun glyphFor(k: Key): Glyph? {
        val icon = if (k.code == Code.ENTER) enterIcon else if (k.code == Code.SHIFT) when (shiftState) {
            1 -> Icon.SHIFT_ON; 2 -> Icon.SHIFT_LOCK; else -> Icon.SHIFT
        } else k.icon
        return when (icon) {
            Icon.NONE -> null
            Icon.DELETE -> Glyph.DELETE
            Icon.SHIFT -> Glyph.SHIFT
            Icon.SHIFT_ON -> Glyph.SHIFT_ON
            Icon.SHIFT_LOCK -> Glyph.SHIFT_LOCK
            Icon.ENTER -> Glyph.ENTER
            Icon.SEARCH -> Glyph.SEARCH
            Icon.SEND -> Glyph.SEND
            Icon.NEXT -> Glyph.NEXT
            Icon.DONE -> Glyph.DONE
            Icon.GLOBE -> Glyph.GLOBE
            Icon.EMOJI -> Glyph.EMOJI
            Icon.LEFT -> Glyph.LEFT
            Icon.RIGHT -> Glyph.RIGHT
            Icon.UNDO -> Glyph.UNDO
            Icon.SPACE -> null
        }
    }

    private fun isPressed(k: Key) = ptrs.values.any { it.key === k && !it.glide }

    override fun onDraw(c: Canvas) {
        c.drawColor(palette.bg)
        val kb = keyboard ?: return
        val inset = if (palette.keyBorders) 2.6f * dp else 1.5f * dp
        val radius = 7 * dp
        val upper = shiftState > 0
        for (k in kb.keys) {
            if (k.code == -100) continue
            val r = RectF(k.rect.left + inset, k.rect.top + inset, k.rect.right - inset, k.rect.bottom - inset)
            val pressed = isPressed(k)
            val fill = when {
                k.accent -> if (pressed) palette.accentPressed else palette.accent
                k.func || k.code == Code.DAKUTEN || k.code == Code.CASE -> if (pressed) palette.funcPressed else palette.func
                else -> if (pressed) palette.keyPressed else palette.key
            }
            if (palette.keyBorders || pressed || k.accent) {
                paint.color = palette.shadow
                c.drawRoundRect(r.left, r.top + 1.2f * dp, r.right, r.bottom + 1.2f * dp, radius, radius, paint)
                paint.color = fill
                c.drawRoundRect(r, radius, radius, paint)
            }
            val fg = if (k.accent) palette.onAccent else palette.text
            val glyph = glyphFor(k)
            if (glyph != null) {
                Icons.draw(c, glyph, r.centerX(), r.centerY(), minOf(r.height(), r.width()) * 0.42f, fg, iconPaint)
                continue
            }
            var label = when {
                k.code == Code.SPACE -> spaceLabel ?: k.label
                k.code == Code.ENTER -> enterLabel ?: k.label
                else -> k.label
            }
            if (k.isChar && upper) label = shiftedLabel(k, kb)
            text.color = if (k.func && !k.accent && k.code != Code.SPACE) palette.text else fg
            val base = r.height()
            text.textSize = when {
                kb.flickStyle && k.isChar && label.length == 1 -> base * 0.44f
                label.length >= 4 -> base * 0.24f
                label.length >= 3 -> base * 0.28f
                k.func -> base * 0.3f
                else -> base * 0.42f
            }
            text.isFakeBoldText = false
            c.drawText(label, r.centerX(), r.centerY() - (text.descent() + text.ascent()) / 2, text)
            if (k.hint != null && !kb.flickStyle) {
                text.color = palette.subText
                text.textSize = base * 0.2f
                c.drawText(k.hint, r.right - 7 * dp, r.top + text.textSize + 1 * dp, text)
            }
            if (kb.flickStyle && showFlickHints && k.isChar && k.flick != null && label.length == 1) {
                text.color = palette.subText
                text.textSize = base * 0.17f
                val f = k.flick
                val d = r.height() * 0.32f
                if (f[1].isNotEmpty()) c.drawText(f[1], r.centerX() - r.width() * 0.32f, r.centerY() + text.textSize / 3, text)
                if (f[2].isNotEmpty()) c.drawText(f[2], r.centerX(), r.centerY() - d + text.textSize / 3, text)
                if (f[3].isNotEmpty()) c.drawText(f[3], r.centerX() + r.width() * 0.32f, r.centerY() + text.textSize / 3, text)
                if (f[4].isNotEmpty()) c.drawText(f[4], r.centerX(), r.centerY() + d + text.textSize / 2, text)
            }
        }
        if (oneHand != 0) {
            for ((i, b) in sideButtons.withIndex()) {
                Icons.draw(c, if (i == 0) Glyph.SWAP else Glyph.EXPAND, b.centerX(), b.centerY(), 26 * dp, palette.subText, iconPaint)
            }
        }
        if (trail.size > 1 && glideTrail) {
            trailPath.reset()
            trailPath.moveTo(trail[0].x, trail[0].y)
            for (i in 1 until trail.size) trailPath.lineTo(trail[i].x, trail[i].y)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 6 * dp
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = palette.accent
            paint.alpha = 190
            c.drawPath(trailPath, paint)
            paint.alpha = 255
            paint.style = Paint.Style.FILL
        }
    }

    // ------------------------------------------------------------------ touch
    private fun keyAt(x: Float, y: Float): Key? {
        val kb = keyboard ?: return null
        for (row in kb.rows) {
            if (row.isEmpty()) continue
            val rt = row[0].rect
            if (y < rt.top - 6 * dp || y > rt.bottom + 6 * dp) continue
            var best: Key? = null; var bd = Float.MAX_VALUE
            for (k in row) {
                if (k.code == -100) continue
                val d = if (x < k.rect.left) k.rect.left - x else if (x > k.rect.right) x - k.rect.right else 0f
                if (d < bd) { bd = d; best = k }
            }
            return best
        }
        // outside rows: nearest
        return kb.keys.filter { it.code != -100 }.minByOrNull { hypot(it.rect.centerX() - x, it.rect.centerY() - y) }
    }

    private fun overlayRect(r: RectF): RectF {
        val a = IntArray(2); val b = IntArray(2)
        getLocationInWindow(a); overlay.getLocationInWindow(b)
        val dx = (a[0] - b[0]).toFloat(); val dy = (a[1] - b[1]).toFloat()
        return RectF(r.left + dx, r.top + dy, r.right + dx, r.bottom + dy)
    }

    private fun letterCenters(): Map<Char, PointF> {
        val m = HashMap<Char, PointF>()
        keyboard?.keys?.forEach { k -> if (k.isChar && k.label.length == 1 && k.label[0] in 'a'..'z') m[k.label[0]] = PointF(k.rect.centerX(), k.rect.centerY()) }
        return m
    }

    private fun cancelTimers(p: Ptr) {
        p.longR?.let { handler.removeCallbacks(it) }
        p.repeatR?.let { handler.removeCallbacks(it) }
        p.guideR?.let { handler.removeCallbacks(it) }
        p.longR = null; p.repeatR = null; p.guideR = null
    }

    private fun cancelAll() {
        for (p in ptrs.values) cancelTimers(p)
        ptrs.clear(); trail.clear()
        overlay.hidePreview(); overlay.hideFlick(); overlay.hideChoices()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                val x = e.getX(i); val y = e.getY(i)
                if (e.actionMasked == MotionEvent.ACTION_DOWN && ptrs.isNotEmpty()) cancelAll()
                if (oneHand != 0) {
                    for ((bi, b) in sideButtons.withIndex()) if (b.contains(x, y)) { listener?.onOneHand(bi); return true }
                    if (!keyArea().contains(x, y)) return true
                }
                // roll-over: a new finger finalises earlier taps immediately (fast typing)
                for (p in ptrs.values.toList()) {
                    val k = p.key
                    if (k != null && !p.consumed && !p.glide && !p.longShown && !p.spaceDrag && !p.delSwipe && k.isChar && keyboard?.flickStyle == false) {
                        p.consumed = true; listener?.onTap(k)
                    }
                }
                val key = keyAt(x, y)
                val p = Ptr(e.getPointerId(i), key, x, y)
                ptrs[p.id] = p
                if (key != null) {
                    listener?.onPress(key)
                    startLongPress(p)
                    if (key.repeatable) startRepeat(p)
                    if (key.isChar && showPreview && keyboard?.flickStyle == false && key.longPress != null || (key.isChar && showPreview && keyboard?.flickStyle == false)) {
                        overlay.showPreview(overlayRect(key.rect), displayLabel(key))
                    }
                    if (keyboard?.flickStyle == true && (key.flick != null)) {
                        // the full guide only appears after holding still; a normal flick just previews its character
                        p.guideR?.let { handler.removeCallbacks(it) }
                        val g = Runnable {
                            if (ptrs[p.id] === p && !p.consumed && p.flickDir == 0) {
                                p.guide = true
                                overlay.hidePreview()
                                overlay.showFlick(overlayRect(key.rect), key.flick, 0)
                            }
                        }
                        p.guideR = g
                        handler.postDelayed(g, flickGuideDelayMs)
                    }
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until e.pointerCount) {
                    val p = ptrs[e.getPointerId(i)] ?: continue
                    handleMove(p, e.getX(i), e.getY(i))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                val p = ptrs.remove(e.getPointerId(i)) ?: return true
                handleUp(p, e.getX(i), e.getY(i))
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { cancelAll(); invalidate() }
        }
        return true
    }

    private fun displayLabel(k: Key): String {
        val kb = keyboard ?: return k.label
        return if (shiftState > 0 && k.isChar) shiftedLabel(k, kb) else k.label
    }

    /** What a character key shows (and types) while shift is on. */
    private fun shiftedLabel(k: Key, kb: io.github.claudeime.keyboard.Keyboard): String {
        k.shifted?.let { return it }
        return when {
            kb.id == Layout.JA_QWERTY -> if (k.label.length == 1 && k.label[0] in 'a'..'z') k.label.uppercase() else k.label
            kb.caseShift -> k.label.uppercase(kb.locale)
            else -> k.label
        }
    }

    private fun startLongPress(p: Ptr) {
        p.longR?.let { handler.removeCallbacks(it) }
        val k = p.key ?: return
        val r = Runnable {
            if (!ptrs.containsKey(p.id) || p.glide || p.spaceDrag || p.delSwipe || p.consumed) return@Runnable
            val lp = k.longPress
            if (lp != null && lp.isNotEmpty() && (keyboard?.flickStyle == false || !k.isChar)) {
                p.longShown = true; p.longKind = 1; p.choice = 0
                overlay.hidePreview(); overlay.hideFlick()
                val extra = if (shiftState > 0 && k.isChar) lp.map { it.uppercase() } else lp
                // letter keys: the key's own character comes first and is selected, so a slightly long tap still
                // types the letter; symbols / accents need a slide
                p.selfFirst = k.isChar
                p.slid = false; p.popX = p.lastX; p.popY = p.lastY
                val opts = if (p.selfFirst) listOf(displayLabel(k)) + extra else extra
                overlay.showChoices(overlayRect(k.rect), opts, 0)
                listener?.onPress(k)
            } else if (k.code == Code.SPACE && !p.spaceDrag) {
                p.longShown = true; p.consumed = true
                listener?.onLongChoice(k, "picker")
            }
        }
        p.longR = r
        handler.postDelayed(r, if (k.code == Code.SPACE) 600 else longPressMs)
    }

    private fun startRepeat(p: Ptr) {
        p.repeatR?.let { handler.removeCallbacks(it) }
        val k = p.key ?: return
        val r = object : Runnable {
            override fun run() {
                if (!ptrs.containsKey(p.id) || p.delSwipe || p.consumed) return
                p.repeated = true
                listener?.onRepeat(k)
                handler.postDelayed(this, 55)
            }
        }
        p.repeatR = r
        handler.postDelayed(r, 420)
    }

    private fun handleMove(p: Ptr, x: Float, y: Float) {
        val k = p.key ?: return
        val dx = x - p.downX; val dy = y - p.downY
        val dist = hypot(dx, dy)
        p.lastX = x; p.lastY = y
        if (p.consumed) return
        if (p.longShown && p.longKind == 1) {
            if (!p.slid && hypot(x - p.popX, y - p.popY) < 14 * dp) return
            p.slid = true
            p.choice = overlay.updateChoice(overlayRect(RectF(x, y, x, y)).left)
            return
        }
        // glide typing
        if (p.glide) {
            p.path.add(PointF(x, y)); trail.add(PointF(x, y))
            if (trail.size > 80) trail.removeAt(0)
            invalidate(); return
        }
        val kb = keyboard ?: return
        if (k.isChar && !kb.flickStyle && listener?.glideEnabled() == true && kb.id == Layout.EN_QWERTY && ptrs.size == 1 &&
            k.label.length == 1 && k.label[0] in 'a'..'z' &&
            (abs(dx) > k.rect.width() * 0.75f || abs(dy) > k.rect.height() * 0.75f)) {
            p.glide = true
            p.longR?.let { handler.removeCallbacks(it) }
            overlay.hidePreview()
            p.path.add(PointF(p.downX, p.downY)); p.path.add(PointF(x, y))
            trail.clear(); trail.add(PointF(p.downX, p.downY)); trail.add(PointF(x, y))
            invalidate(); return
        }
        // flick
        if (kb.flickStyle && (k.flick != null)) {
            val th = flickThresholdPx
            val dir = if (dist < th) 0 else if (abs(dx) > abs(dy)) (if (dx < 0) 1 else 3) else (if (dy < 0) 2 else 4)
            if (dir != p.flickDir) {
                p.flickDir = dir
                p.longR?.let { handler.removeCallbacks(it) }
                if (p.guide) overlay.showFlick(overlayRect(k.rect), k.flick, dir)
                else {
                    val ch = k.flick.getOrNull(dir).orEmpty()
                    if (dir == 0 || ch.isEmpty()) overlay.hidePreview() else overlay.showPreview(overlayRect(k.rect), ch)
                }
            }
            return
        }
        // space bar cursor drag
        if (k.code == Code.SPACE && listener?.spaceDragEnabled() == true) {
            val step = 11 * dp
            if (!p.spaceDrag && abs(dx) > 14 * dp) {
                p.spaceDrag = true
                p.longR?.let { handler.removeCallbacks(it) }
            }
            if (p.spaceDrag) {
                val s = (dx / step).toInt()
                if (s != p.spaceStep) { listener?.onSpaceDrag(s - p.spaceStep); p.spaceStep = s }
            }
            return
        }
        // delete swipe: slide left to select words, release to delete
        if (k.code == Code.DELETE && !p.repeated) {
            if (!p.delSwipe && dx < -22 * dp) {
                p.delSwipe = true
                p.repeatR?.let { handler.removeCallbacks(it) }
                p.longR?.let { handler.removeCallbacks(it) }
            }
            if (p.delSwipe) {
                val words = maxOf(0, ((-dx - 10 * dp) / (28 * dp)).toInt() + 1).let { if (dx > -12 * dp) 0 else it }
                if (words != p.delWords) { p.delWords = words; listener?.onDeleteSwipe(words, false) }
            }
            return
        }
        // QWERTY: sliding to another key moves the preview (tap commits where the finger lifts)
        if (k.isChar && !kb.flickStyle && !p.longShown) {
            val nk = keyAt(x, y)
            if (nk != null && nk !== k && nk.isChar) {
                p.key = nk
                p.longR?.let { handler.removeCallbacks(it) }
                startLongPress(p)
                if (showPreview) overlay.showPreview(overlayRect(nk.rect), displayLabel(nk))
                invalidate()
            }
        }
    }

    private fun handleUp(p: Ptr, x: Float, y: Float) {
        cancelTimers(p)
        overlay.hidePreview(); overlay.hideFlick()
        val k = p.key ?: return
        // a quick flick may lift before any MOVE reached the final position: judge the direction at the lift point
        if (keyboard?.flickStyle == true && k.flick != null && !p.consumed && !p.longShown) {
            val dx = x - p.downX; val dy = y - p.downY
            p.flickDir = if (hypot(dx, dy) < flickThresholdPx) p.flickDir.takeIf { hypot(dx, dy) >= flickThresholdPx * 0.6f } ?: 0
                else if (abs(dx) > abs(dy)) (if (dx < 0) 1 else 3) else (if (dy < 0) 2 else 4)
        }
        if (p.consumed) { overlay.hideChoices(); return }
        if (p.longShown && p.longKind == 1) {
            overlay.hideChoices()
            val lp = k.longPress ?: return
            if (p.selfFirst) {
                if (p.choice <= 0) { listener?.onTap(k); return }          // never slid: the key's own letter
                val opt = lp.getOrNull(p.choice - 1) ?: return
                listener?.onLongChoice(k, opt)
                return
            }
            val opt = lp.getOrNull(p.choice) ?: return
            listener?.onLongChoice(k, opt)
            return
        }
        if (p.longShown) return
        if (p.glide) {
            val path = ArrayList(p.path)
            handler.postDelayed({ trail.clear(); invalidate() }, 160)
            listener?.onGlide(path, letterCenters(), keyboard?.keys?.firstOrNull { it.isChar }?.rect?.width() ?: (40 * dp))
            return
        }
        if (p.spaceDrag) return
        if (p.delSwipe) { listener?.onDeleteSwipe(p.delWords, true); return }
        if (k.repeatable && p.repeated) return
        val kb = keyboard
        if (kb?.flickStyle == true && k.flick != null && p.flickDir != 0) {
            val t = k.flick.getOrNull(p.flickDir).orEmpty()
            if (t.isNotEmpty()) listener?.onFlick(k, t) else listener?.onTap(k)
            return
        }
        listener?.onTap(k)
    }

    fun lastDownTime(): Long = SystemClock.uptimeMillis()
}
