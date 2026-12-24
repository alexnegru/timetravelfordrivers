package io.github.alexnegru.timetravel.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import io.github.alexnegru.timetravel.core.Eta
import kotlin.math.abs

/**
 * The five lines. The large value on each line is the time that the other
 * speed saves or costs. The line for the current speed is the smallest one:
 * it gives only the reference duration.
 */
class LadderView(context: Context) : View(context) {

    var rows: List<Eta.Row> = Eta.ladder(null, null)
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    /** Label of the middle line: "NOW" during a trip, "YOU" in the summary. */
    var baseLabel = "NOW"

    var scheme: Scheme = Palette.s
        set(value) {
            field = value
            invalidate()
        }

    private val bold = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.bold(context) }
    private val medium = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.medium(context) }
    private val band = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    // Column widths for a text size of 1, measured with the widest values.
    private val speedU = unit(bold, "188") * SPEED
    private val diffU = unit(bold, "+1 h 08")
    private val durU = unit(medium, "1 h 08") * DURATION
    private val totalU = speedU + diffU + durU + 2 * GAP

    private fun unit(p: Paint, sample: String): Float {
        p.textSize = 100f
        return p.measureText(sample) / 100f
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat() - paddingTop - paddingBottom
        if (w <= 0 || h <= 0 || rows.size != WEIGHTS.size) return
        val pad = maxOf(w * 0.05f, paddingLeft.toFloat())
        val fullRowH = h / WEIGHT_SUM
        val size = minOf(fullRowH * 0.66f, (w - 2 * pad) / totalU)
        val durationRight = w - pad
        val diffRight = durationRight - (durU + GAP) * size

        var top = paddingTop.toFloat()
        for (i in rows.indices) {
            val row = rows[i]
            val rowH = fullRowH * WEIGHTS[i]
            val s = size * SCALE[i]
            val isBase = row.delta == 0
            val near = abs(row.delta) == 10

            if (isBase) {
                band.color = scheme.track
                box.set(pad * 0.4f, top + rowH * 0.08f, w - pad * 0.4f, top + rowH * 0.92f)
                canvas.drawRoundRect(box, rowH * 0.42f, rowH * 0.42f, band)
            }

            // Speed of the line, on the left.
            bold.textSize = s * SPEED
            bold.textAlign = Paint.Align.LEFT
            bold.color = if (isBase) scheme.text else if (near) scheme.dim else scheme.faint
            val speedBase = top + rowH / 2 - (bold.ascent() + bold.descent()) / 2
            val speed = row.kmh?.toString() ?: "--"
            canvas.drawText(speed, pad, speedBase, bold)

            if (isBase) {
                medium.textSize = s * SPEED * 0.8f
                medium.textAlign = Paint.Align.LEFT
                medium.color = scheme.faint
                canvas.drawText(baseLabel, pad + bold.measureText("$speed "), speedBase, medium)
                // The reference duration, in the column of the differences.
                bold.textSize = s
                bold.textAlign = Paint.Align.RIGHT
                bold.color = scheme.text
                canvas.drawText(Eta.formatDuration(row.seconds), diffRight, baseline(bold, top, rowH), bold)
            } else {
                val diff = row.diffSeconds
                bold.textSize = s
                bold.textAlign = Paint.Align.RIGHT
                bold.color = if (diff == null) scheme.faint else if (diff < 0) scheme.save else scheme.lose
                canvas.drawText(if (diff == null) "--" else Eta.formatDiff(diff), diffRight, baseline(bold, top, rowH), bold)

                medium.textSize = s * DURATION
                medium.textAlign = Paint.Align.RIGHT
                medium.color = if (near) scheme.dim else scheme.faint
                if (row.seconds != null) {
                    canvas.drawText(Eta.formatDuration(row.seconds), durationRight, baseline(medium, top, rowH), medium)
                }
            }
            top += rowH
        }
    }

    private fun baseline(p: Paint, top: Float, rowH: Float) = top + rowH / 2 - (p.ascent() + p.descent()) / 2

    companion object {
        /** Height of each line: +20, +10, now, -10, -20. */
        private val WEIGHTS = floatArrayOf(0.85f, 1f, 0.62f, 1f, 0.85f)
        /** Text size of each line. */
        private val SCALE = floatArrayOf(0.8f, 1f, 0.58f, 1f, 0.8f)
        private val WEIGHT_SUM = WEIGHTS.sum()
        private const val SPEED = 0.6f
        private const val DURATION = 0.5f
        private const val GAP = 0.3f
    }
}
