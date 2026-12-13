package io.github.claudeime.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.sin

enum class Glyph {
    DELETE, SHIFT, SHIFT_ON, SHIFT_LOCK, ENTER, SEARCH, SEND, NEXT, DONE, GLOBE, EMOJI, LEFT, RIGHT, UNDO, SPACE,
    CLIPBOARD, CURSOR, ONEHAND, MIC, SPARK, SETTINGS, HIDE, CHEV_DOWN, CHEV_UP, SWAP, EXPAND, PIN, TRASH, CLOCK,
    UP, DOWN, SELECT_ALL, COPY, CUT, PASTE, KEYBOARD, CLOSE, SHRINK, GROW, TRANSLATE
}

/** Line icons drawn with Canvas primitives so they follow the theme colours exactly. */
object Icons {
    private val path = Path()
    private val rect = RectF()

    fun draw(c: Canvas, g: Glyph, cx: Float, cy: Float, size: Float, color: Int, base: Paint) {
        val s = size
        val p = base
        p.color = color
        p.style = Paint.Style.STROKE
        p.strokeWidth = maxOf(2f, s * 0.085f)
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        path.reset()
        when (g) {
            Glyph.DELETE -> {
                path.moveTo(cx - s * 0.5f, cy); path.lineTo(cx - s * 0.2f, cy - s * 0.34f); path.lineTo(cx + s * 0.48f, cy - s * 0.34f)
                path.lineTo(cx + s * 0.48f, cy + s * 0.34f); path.lineTo(cx - s * 0.2f, cy + s * 0.34f); path.close()
                c.drawPath(path, p)
                val x0 = cx + s * 0.13f; val d = s * 0.14f
                c.drawLine(x0 - d, cy - d, x0 + d, cy + d, p); c.drawLine(x0 - d, cy + d, x0 + d, cy - d, p)
            }
            Glyph.SHIFT, Glyph.SHIFT_ON, Glyph.SHIFT_LOCK -> {
                path.moveTo(cx, cy - s * 0.45f); path.lineTo(cx + s * 0.42f, cy); path.lineTo(cx + s * 0.18f, cy)
                path.lineTo(cx + s * 0.18f, cy + s * 0.3f); path.lineTo(cx - s * 0.18f, cy + s * 0.3f); path.lineTo(cx - s * 0.18f, cy)
                path.lineTo(cx - s * 0.42f, cy); path.close()
                if (g != Glyph.SHIFT) p.style = Paint.Style.FILL_AND_STROKE
                c.drawPath(path, p)
                if (g == Glyph.SHIFT_LOCK) { p.style = Paint.Style.STROKE; c.drawLine(cx - s * 0.2f, cy + s * 0.46f, cx + s * 0.2f, cy + s * 0.46f, p) }
            }
            Glyph.ENTER -> {
                path.moveTo(cx + s * 0.38f, cy - s * 0.36f); path.lineTo(cx + s * 0.38f, cy + s * 0.08f); path.lineTo(cx - s * 0.38f, cy + s * 0.08f)
                c.drawPath(path, p)
                path.reset(); path.moveTo(cx - s * 0.16f, cy - s * 0.14f); path.lineTo(cx - s * 0.4f, cy + s * 0.08f); path.lineTo(cx - s * 0.16f, cy + s * 0.3f)
                c.drawPath(path, p)
            }
            Glyph.SEARCH -> {
                c.drawCircle(cx - s * 0.08f, cy - s * 0.08f, s * 0.26f, p)
                c.drawLine(cx + s * 0.12f, cy + s * 0.12f, cx + s * 0.4f, cy + s * 0.4f, p)
            }
            Glyph.SEND -> {
                path.moveTo(cx - s * 0.4f, cy - s * 0.36f); path.lineTo(cx + s * 0.44f, cy); path.lineTo(cx - s * 0.4f, cy + s * 0.36f)
                path.lineTo(cx - s * 0.24f, cy); path.close()
                p.style = Paint.Style.FILL_AND_STROKE; c.drawPath(path, p)
            }
            Glyph.NEXT, Glyph.RIGHT -> {
                if (g == Glyph.NEXT) c.drawLine(cx - s * 0.4f, cy, cx + s * 0.38f, cy, p)
                path.moveTo(cx + s * 0.08f, cy - s * 0.3f); path.lineTo(cx + s * 0.38f, cy); path.lineTo(cx + s * 0.08f, cy + s * 0.3f)
                if (g == Glyph.RIGHT) { path.reset(); path.moveTo(cx - s * 0.12f, cy - s * 0.3f); path.lineTo(cx + s * 0.2f, cy); path.lineTo(cx - s * 0.12f, cy + s * 0.3f) }
                c.drawPath(path, p)
            }
            Glyph.LEFT -> {
                path.moveTo(cx + s * 0.12f, cy - s * 0.3f); path.lineTo(cx - s * 0.2f, cy); path.lineTo(cx + s * 0.12f, cy + s * 0.3f)
                c.drawPath(path, p)
            }
            Glyph.DONE -> {
                path.moveTo(cx - s * 0.38f, cy + s * 0.02f); path.lineTo(cx - s * 0.1f, cy + s * 0.3f); path.lineTo(cx + s * 0.42f, cy - s * 0.32f)
                c.drawPath(path, p)
            }
            Glyph.GLOBE -> {
                val r = s * 0.42f
                c.drawCircle(cx, cy, r, p)
                rect.set(cx - r * 0.42f, cy - r, cx + r * 0.42f, cy + r); c.drawOval(rect, p)
                c.drawLine(cx - r, cy, cx + r, cy, p)
                p.strokeWidth *= 0.8f
                c.drawLine(cx - r * 0.86f, cy - r * 0.5f, cx + r * 0.86f, cy - r * 0.5f, p)
                c.drawLine(cx - r * 0.86f, cy + r * 0.5f, cx + r * 0.86f, cy + r * 0.5f, p)
            }
            Glyph.EMOJI -> {
                val r = s * 0.42f
                c.drawCircle(cx, cy, r, p)
                rect.set(cx - r * 0.55f, cy - r * 0.4f, cx + r * 0.55f, cy + r * 0.62f)
                c.drawArc(rect, 25f, 130f, false, p)
                p.style = Paint.Style.FILL
                c.drawCircle(cx - r * 0.36f, cy - r * 0.22f, s * 0.05f, p); c.drawCircle(cx + r * 0.36f, cy - r * 0.22f, s * 0.05f, p)
            }
            Glyph.UNDO -> {
                rect.set(cx - s * 0.34f, cy - s * 0.3f, cx + s * 0.34f, cy + s * 0.38f)
                c.drawArc(rect, 180f, 230f, false, p)
                path.moveTo(cx - s * 0.48f, cy - s * 0.12f); path.lineTo(cx - s * 0.34f, cy + s * 0.06f); path.lineTo(cx - s * 0.14f, cy - s * 0.08f)
                c.drawPath(path, p)
            }
            Glyph.SPACE -> {
                path.moveTo(cx - s * 0.45f, cy - s * 0.08f); path.lineTo(cx - s * 0.45f, cy + s * 0.14f); path.lineTo(cx + s * 0.45f, cy + s * 0.14f); path.lineTo(cx + s * 0.45f, cy - s * 0.08f)
                c.drawPath(path, p)
            }
            Glyph.CLIPBOARD, Glyph.PASTE -> {
                rect.set(cx - s * 0.32f, cy - s * 0.36f, cx + s * 0.32f, cy + s * 0.44f); c.drawRoundRect(rect, s * 0.08f, s * 0.08f, p)
                p.style = Paint.Style.FILL
                rect.set(cx - s * 0.15f, cy - s * 0.46f, cx + s * 0.15f, cy - s * 0.26f); c.drawRoundRect(rect, s * 0.05f, s * 0.05f, p)
                p.style = Paint.Style.STROKE
                if (g == Glyph.CLIPBOARD) { c.drawLine(cx - s * 0.16f, cy, cx + s * 0.16f, cy, p); c.drawLine(cx - s * 0.16f, cy + s * 0.2f, cx + s * 0.08f, cy + s * 0.2f, p) }
            }
            Glyph.CURSOR -> {
                c.drawLine(cx, cy - s * 0.36f, cx, cy + s * 0.36f, p)
                c.drawLine(cx - s * 0.1f, cy - s * 0.36f, cx + s * 0.1f, cy - s * 0.36f, p)
                c.drawLine(cx - s * 0.1f, cy + s * 0.36f, cx + s * 0.1f, cy + s * 0.36f, p)
                path.moveTo(cx - s * 0.3f, cy - s * 0.12f); path.lineTo(cx - s * 0.44f, cy); path.lineTo(cx - s * 0.3f, cy + s * 0.12f)
                path.moveTo(cx + s * 0.3f, cy - s * 0.12f); path.lineTo(cx + s * 0.44f, cy); path.lineTo(cx + s * 0.3f, cy + s * 0.12f)
                c.drawPath(path, p)
            }
            Glyph.ONEHAND -> {
                rect.set(cx - s * 0.42f, cy - s * 0.3f, cx + s * 0.42f, cy + s * 0.3f); c.drawRoundRect(rect, s * 0.08f, s * 0.08f, p)
                p.style = Paint.Style.FILL
                for (r in 0..1) for (k in 0..2) c.drawCircle(cx - s * 0.26f + k * s * 0.16f, cy - s * 0.1f + r * s * 0.18f, s * 0.04f, p)
                p.style = Paint.Style.STROKE
                c.drawLine(cx + s * 0.2f, cy - s * 0.16f, cx + s * 0.2f, cy + s * 0.16f, p)
            }
            Glyph.MIC -> {
                rect.set(cx - s * 0.14f, cy - s * 0.44f, cx + s * 0.14f, cy + s * 0.1f)
                p.style = Paint.Style.FILL; c.drawRoundRect(rect, s * 0.14f, s * 0.14f, p); p.style = Paint.Style.STROKE
                rect.set(cx - s * 0.28f, cy - s * 0.2f, cx + s * 0.28f, cy + s * 0.24f); c.drawArc(rect, 0f, 180f, false, p)
                c.drawLine(cx, cy + s * 0.24f, cx, cy + s * 0.42f, p)
            }
            Glyph.SPARK -> {
                path.moveTo(cx, cy - s * 0.46f)
                path.quadTo(cx + s * 0.06f, cy - s * 0.06f, cx + s * 0.46f, cy)
                path.quadTo(cx + s * 0.06f, cy + s * 0.06f, cx, cy + s * 0.46f)
                path.quadTo(cx - s * 0.06f, cy + s * 0.06f, cx - s * 0.46f, cy)
                path.quadTo(cx - s * 0.06f, cy - s * 0.06f, cx, cy - s * 0.46f)
                p.style = Paint.Style.FILL_AND_STROKE; c.drawPath(path, p)
            }
            Glyph.SETTINGS -> {
                val sw = p.strokeWidth
                p.strokeWidth = s * 0.12f
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0)
                    c.drawLine(cx + (cos(a) * s * 0.28f).toFloat(), cy + (sin(a) * s * 0.28f).toFloat(),
                        cx + (cos(a) * s * 0.42f).toFloat(), cy + (sin(a) * s * 0.42f).toFloat(), p)
                }
                p.strokeWidth = sw
                c.drawCircle(cx, cy, s * 0.27f, p); c.drawCircle(cx, cy, s * 0.1f, p)
            }
            Glyph.HIDE, Glyph.CHEV_DOWN, Glyph.DOWN -> {
                path.moveTo(cx - s * 0.3f, cy - s * 0.12f); path.lineTo(cx, cy + s * 0.18f); path.lineTo(cx + s * 0.3f, cy - s * 0.12f)
                c.drawPath(path, p)
                if (g == Glyph.HIDE) c.drawLine(cx - s * 0.3f, cy + s * 0.36f, cx + s * 0.3f, cy + s * 0.36f, p)
            }
            Glyph.CHEV_UP, Glyph.UP -> {
                path.moveTo(cx - s * 0.3f, cy + s * 0.12f); path.lineTo(cx, cy - s * 0.18f); path.lineTo(cx + s * 0.3f, cy + s * 0.12f)
                c.drawPath(path, p)
            }
            Glyph.SWAP -> {
                c.drawLine(cx - s * 0.4f, cy - s * 0.14f, cx + s * 0.4f, cy - s * 0.14f, p)
                c.drawLine(cx + s * 0.22f, cy - s * 0.32f, cx + s * 0.4f, cy - s * 0.14f, p)
                c.drawLine(cx - s * 0.4f, cy + s * 0.14f, cx + s * 0.4f, cy + s * 0.14f, p)
                c.drawLine(cx - s * 0.22f, cy + s * 0.32f, cx - s * 0.4f, cy + s * 0.14f, p)
            }
            Glyph.EXPAND -> {
                val d = s * 0.38f; val k = s * 0.16f
                c.drawLine(cx - d, cy - d, cx - d + k, cy - d, p); c.drawLine(cx - d, cy - d, cx - d, cy - d + k, p)
                c.drawLine(cx + d, cy + d, cx + d - k, cy + d, p); c.drawLine(cx + d, cy + d, cx + d, cy + d - k, p)
                c.drawLine(cx - d, cy - d, cx + d, cy + d, p)
            }
            Glyph.PIN -> {
                path.moveTo(cx - s * 0.2f, cy - s * 0.4f); path.lineTo(cx + s * 0.2f, cy - s * 0.4f); path.lineTo(cx + s * 0.14f, cy - s * 0.04f)
                path.lineTo(cx + s * 0.3f, cy + s * 0.1f); path.lineTo(cx - s * 0.3f, cy + s * 0.1f); path.lineTo(cx - s * 0.14f, cy - s * 0.04f); path.close()
                c.drawPath(path, p); c.drawLine(cx, cy + s * 0.1f, cx, cy + s * 0.44f, p)
            }
            Glyph.TRASH -> {
                c.drawLine(cx - s * 0.36f, cy - s * 0.28f, cx + s * 0.36f, cy - s * 0.28f, p)
                c.drawLine(cx - s * 0.1f, cy - s * 0.4f, cx + s * 0.1f, cy - s * 0.4f, p)
                path.moveTo(cx - s * 0.26f, cy - s * 0.28f); path.lineTo(cx - s * 0.2f, cy + s * 0.42f); path.lineTo(cx + s * 0.2f, cy + s * 0.42f); path.lineTo(cx + s * 0.26f, cy - s * 0.28f)
                c.drawPath(path, p)
            }
            Glyph.CLOCK -> {
                c.drawCircle(cx, cy, s * 0.4f, p); c.drawLine(cx, cy, cx, cy - s * 0.24f, p); c.drawLine(cx, cy, cx + s * 0.18f, cy + s * 0.1f, p)
            }
            Glyph.SELECT_ALL -> {
                p.pathEffect = android.graphics.DashPathEffect(floatArrayOf(s * 0.1f, s * 0.08f), 0f)
                rect.set(cx - s * 0.38f, cy - s * 0.38f, cx + s * 0.38f, cy + s * 0.38f); c.drawRect(rect, p)
                p.pathEffect = null
            }
            Glyph.COPY -> {
                rect.set(cx - s * 0.36f, cy - s * 0.24f, cx + s * 0.16f, cy + s * 0.42f); c.drawRoundRect(rect, s * 0.06f, s * 0.06f, p)
                path.moveTo(cx - s * 0.18f, cy - s * 0.42f); path.lineTo(cx + s * 0.34f, cy - s * 0.42f); path.lineTo(cx + s * 0.34f, cy + s * 0.22f)
                c.drawPath(path, p)
            }
            Glyph.CUT -> {
                c.drawCircle(cx - s * 0.2f, cy + s * 0.28f, s * 0.13f, p); c.drawCircle(cx + s * 0.2f, cy + s * 0.28f, s * 0.13f, p)
                c.drawLine(cx - s * 0.12f, cy + s * 0.18f, cx + s * 0.22f, cy - s * 0.44f, p)
                c.drawLine(cx + s * 0.12f, cy + s * 0.18f, cx - s * 0.22f, cy - s * 0.44f, p)
            }
            Glyph.KEYBOARD -> {
                rect.set(cx - s * 0.44f, cy - s * 0.28f, cx + s * 0.44f, cy + s * 0.28f); c.drawRoundRect(rect, s * 0.08f, s * 0.08f, p)
                p.style = Paint.Style.FILL
                for (k in 0..3) c.drawCircle(cx - s * 0.27f + k * s * 0.18f, cy - s * 0.08f, s * 0.04f, p)
                p.style = Paint.Style.STROKE
                c.drawLine(cx - s * 0.2f, cy + s * 0.12f, cx + s * 0.2f, cy + s * 0.12f, p)
            }
            Glyph.CLOSE -> {
                val d = s * 0.28f
                c.drawLine(cx - d, cy - d, cx + d, cy + d, p); c.drawLine(cx - d, cy + d, cx + d, cy - d, p)
            }
            Glyph.SHRINK -> {
                path.moveTo(cx - s * 0.1f, cy - s * 0.26f); path.lineTo(cx - s * 0.36f, cy); path.lineTo(cx - s * 0.1f, cy + s * 0.26f)
                c.drawPath(path, p); c.drawLine(cx + s * 0.3f, cy - s * 0.3f, cx + s * 0.3f, cy + s * 0.3f, p)
            }
            Glyph.GROW -> {
                path.moveTo(cx + s * 0.1f, cy - s * 0.26f); path.lineTo(cx + s * 0.36f, cy); path.lineTo(cx + s * 0.1f, cy + s * 0.26f)
                c.drawPath(path, p); c.drawLine(cx - s * 0.3f, cy - s * 0.3f, cx - s * 0.3f, cy + s * 0.3f, p)
            }
            Glyph.TRANSLATE -> {
                p.style = Paint.Style.FILL; p.textAlign = Paint.Align.CENTER; p.textSize = s * 0.5f
                c.drawText("文", cx - s * 0.18f, cy, p); c.drawText("A", cx + s * 0.2f, cy + s * 0.38f, p)
            }
        }
        p.style = Paint.Style.FILL
    }
}
