package io.github.claudeime.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View

/**
 * One line of the keyboard's own input with a caret that follows the finger: tapping or dragging
 * reports the character position, which the owner applies to its buffer. (A real EditText cannot
 * receive the keyboard's own typing.) Long text scrolls so the caret stays in view.
 */
@SuppressLint("ViewConstructor")
class BufferField(ctx: Context, private val pal: () -> Palette, private val onCursor: (Int) -> Unit) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16f, resources.displayMetrics)
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private var text = ""
    private var cursor = 0
    private var compStart = -1
    private var compEnd = -1
    private var shift = 0f
    var hint = ""
        set(v) { field = v; invalidate() }

    private val pad get() = 14 * d

    fun set(value: CharSequence, at: Int, composingStart: Int, composingEnd: Int) {
        text = value.toString()
        cursor = at.coerceIn(0, text.length)
        compStart = composingStart
        compEnd = composingEnd
        contentDescription = text.ifEmpty { hint }
        invalidate()
    }

    private fun advance(index: Int): Float =
        if (index <= 0) 0f else paint.getRunAdvance(text, 0, text.length, 0, text.length, false, index)

    override fun onDraw(canvas: Canvas) {
        val p = pal()
        val base = height / 2f - (paint.ascent() + paint.descent()) / 2f
        val room = width - 2 * pad
        line.color = p.accent
        if (text.isEmpty()) {
            shift = 0f
            paint.color = p.subText
            canvas.drawText(android.text.TextUtils.ellipsize(hint, paint, room - 6 * d, android.text.TextUtils.TruncateAt.END).toString(), pad + 6 * d, base, paint)
            canvas.drawRect(pad, height * 0.24f, pad + 2 * d, height * 0.76f, line)
            return
        }
        val at = advance(cursor)
        // Keep the caret inside the box, moving the text no further than needed.
        if (at - shift > room) shift = at - room
        if (at < shift) shift = at
        shift = shift.coerceIn(0f, maxOf(0f, advance(text.length) - room))
        canvas.save()
        canvas.clipRect(pad - 2 * d, 0f, width - pad + 2 * d, height.toFloat())
        val x = pad - shift
        paint.color = p.text
        canvas.drawText(text, x, base, paint)
        if (compStart in 0 until compEnd && compEnd <= text.length) {
            canvas.drawRect(x + advance(compStart), base + 3 * d, x + advance(compEnd), base + 4 * d, paint)
        }
        canvas.drawRect(x + at - d, height * 0.24f, x + at + d, height * 0.76f, line)
        canvas.restore()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_MOVE) {
            if (text.isNotEmpty()) {
                val x = e.x - pad + shift
                onCursor(paint.getOffsetForAdvance(text, 0, text.length, 0, text.length, false, x))
            }
        }
        return true
    }
}
