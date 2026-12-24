package io.github.alexnegru.timetravel.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import io.github.alexnegru.timetravel.core.Eta
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Speedometer and paceometer on one dial. The inner numbers are km/h.
 * The outer numbers are the minutes for 10 km at that speed.
 */
class DialView(context: Context) : View(context) {

    var speedKmh: Double? = null
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val box = RectF()

    private fun angle(kmh: Double) = START + SWEEP * (kmh.coerceIn(0.0, MAX) / MAX)

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f
        if (r <= 0) return
        val arcR = r * 0.70f
        val v = speedKmh

        arc.strokeWidth = r * 0.045f
        box.set(cx - arcR, cy - arcR, cx + arcR, cy + arcR)
        arc.color = Palette.TRACK
        canvas.drawArc(box, START.toFloat(), SWEEP.toFloat(), false, arc)
        if (v != null && v > 0.5) {
            arc.color = Palette.AMBER
            canvas.drawArc(box, START.toFloat(), (angle(v) - START).toFloat(), false, arc)
        }

        for (kmh in 0..MAX.toInt() step 10) {
            val a = Math.toRadians(angle(kmh.toDouble()))
            val ca = cos(a).toFloat()
            val sa = sin(a).toFloat()
            val major = kmh % 20 == 0
            tick.color = if (major) Palette.TEXT_DIM else Palette.TEXT_FAINT
            tick.strokeWidth = r * (if (major) 0.012f else 0.007f)
            val inner = arcR * (if (major) 0.88f else 0.92f)
            canvas.drawLine(cx + ca * inner, cy + sa * inner, cx + ca * arcR * 0.955f, cy + sa * arcR * 0.955f, tick)
            if (!major) continue

            text.textSize = r * 0.085f
            text.color = Palette.TEXT_DIM
            val off = -(text.ascent() + text.descent()) / 2
            canvas.drawText(kmh.toString(), cx + ca * arcR * 0.74f, cy + sa * arcR * 0.74f + off, text)

            if (kmh > 0) {
                text.color = Palette.AMBER_DIM
                canvas.drawText(Eta.formatPace(kmh.toDouble()).removeSuffix(".0"), cx + ca * r * 0.87f, cy + sa * r * 0.87f + off, text)
            }
        }

        text.color = Palette.TEXT
        text.textSize = r * 0.42f
        canvas.drawText(v?.roundToInt()?.toString() ?: "--", cx, cy + r * 0.08f, text)
        text.textSize = r * 0.085f
        text.color = Palette.TEXT_DIM
        canvas.drawText("km/h", cx, cy + r * 0.20f, text)

        text.color = Palette.AMBER
        text.textSize = r * 0.15f
        canvas.drawText(if (v == null) "--" else Eta.formatPace(v), cx, cy + r * 0.46f, text)
        text.textSize = r * 0.075f
        text.color = Palette.AMBER_DIM
        canvas.drawText("min / 10 km", cx, cy + r * 0.57f, text)
    }

    companion object {
        private const val MAX = 200.0
        private const val START = 135.0
        private const val SWEEP = 270.0
    }
}
