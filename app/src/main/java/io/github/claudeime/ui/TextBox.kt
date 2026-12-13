package io.github.claudeime.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View

/**
 * A wrapping text box of the keyboard's own (see [BufferField] for why it is not an EditText). Only the
 * focused box shows a caret and takes the typing; touching a box focuses it and places the caret.
 */
@SuppressLint("ViewConstructor")
class TextBox(
    ctx: Context,
    private val pal: () -> Palette,
    private val hint: String,
    private val onFocus: () -> Unit,
    private val onCursor: (Int) -> Unit,
) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 15f, resources.displayMetrics)
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private val frame = GradientDrawable().apply { cornerRadius = 12 * d }
    private var text = ""
    private var cursor = 0
    private var compStart = -1
    private var compEnd = -1
    private var scroll = 0f
    private var laid: StaticLayout? = null

    private val padX get() = 12 * d
    private val padY get() = 7 * d

    var focusedBox = false
        set(v) { field = v; invalidate() }

    fun set(value: CharSequence, at: Int, composingStart: Int, composingEnd: Int) {
        val s = value.toString()
        if (s != text) laid = null
        text = s
        cursor = at.coerceIn(0, s.length)
        compStart = composingStart
        compEnd = composingEnd
        contentDescription = s.ifEmpty { hint }
        invalidate()
    }

    private fun layout(): StaticLayout {
        val room = maxOf(1, (width - 2 * padX).toInt())
        laid?.let { if (it.width == room) return it }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, room)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build().also { laid = it }
    }

    override fun onDraw(canvas: Canvas) {
        val p = pal()
        frame.setColor(p.key)
        frame.setStroke(if (focusedBox) (1.5f * d).toInt().coerceAtLeast(2) else d.toInt().coerceAtLeast(1), if (focusedBox) p.accent else p.border)
        frame.setBounds(0, 0, width, height)
        frame.draw(canvas)
        val l = layout()
        line.color = p.accent
        val room = height - 2 * padY
        val at = l.getLineForOffset(cursor)
        // Keep the caret's line in view, scrolling no further than needed.
        if (l.getLineBottom(at) - scroll > room) scroll = l.getLineBottom(at) - room
        if (l.getLineTop(at) < scroll) scroll = l.getLineTop(at).toFloat()
        scroll = scroll.coerceIn(0f, maxOf(0f, l.height - room))
        canvas.save()
        canvas.clipRect(0f, 2 * d, width.toFloat(), height - 2 * d)
        // A single short line sits in the middle of the box.
        val top = if (l.lineCount == 1) (height - l.height) / 2f else padY - scroll
        canvas.translate(padX, top)
        if (text.isEmpty()) {
            paint.color = p.subText
            val base = l.getLineBaseline(0).toFloat()
            canvas.drawText(TextUtils.ellipsize(hint, paint, width - 2 * padX - 6 * d, TextUtils.TruncateAt.END).toString(), 6 * d, base, paint)
        } else {
            paint.color = p.text
            l.draw(canvas)
            if (compStart in 0 until compEnd && compEnd <= text.length) {
                for (n in l.getLineForOffset(compStart)..l.getLineForOffset(compEnd)) {
                    val from = if (n == l.getLineForOffset(compStart)) l.getPrimaryHorizontal(compStart) else l.getLineLeft(n)
                    val to = if (n == l.getLineForOffset(compEnd)) l.getPrimaryHorizontal(compEnd) else l.getLineRight(n)
                    val y = l.getLineBaseline(n) + 3 * d
                    canvas.drawRect(from, y, to, y + d, paint)
                }
            }
        }
        if (focusedBox) {
            val x = if (text.isEmpty()) 0f else l.getPrimaryHorizontal(cursor)
            canvas.drawRect(x - d, l.getLineTop(at).toFloat(), x + d, l.getLineBottom(at).toFloat(), line)
        }
        canvas.restore()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
            onFocus()
        }
        if ((e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_MOVE) && text.isNotEmpty()) {
            val l = layout()
            val top = if (l.lineCount == 1) (height - l.height) / 2f else padY - scroll
            val n = l.getLineForVertical((e.y - top).toInt())
            onCursor(l.getOffsetForHorizontal(n, e.x - padX))
        }
        return true
    }
}
