package io.github.alexnegru.timetravel.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import io.github.alexnegru.timetravel.core.Eta

/**
 * The five duration lines. The line for the current speed is large, the
 * lines for 10 km/h more or less are smaller, the lines for 20 are the smallest.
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

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.AMBER_DIM }

    // Width of one monospace character as a fraction of the text size.
    private val charK: Float = run {
        paint.textSize = 100f
        paint.measureText("0") / 100f
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0 || rows.size != WEIGHTS.size) return
        val pad = w * 0.04f
        val nowH = h * WEIGHTS[2] / WEIGHT_SUM
        // The widest line must fit: label, speed, duration and difference.
        val size = minOf(nowH * 0.70f, (w - 2 * pad) / (TOTAL_CHARS * charK))
        val cw = size * charK
        val speedRight = pad + (3 * SMALL + 0.8f + 3f) * cw
        val durationRight = speedRight + 7f * cw
        val diffRight = w - pad

        var top = 0f
        for (i in rows.indices) {
            val row = rows[i]
            val rowH = h * WEIGHTS[i] / WEIGHT_SUM
            val s = size * WEIGHTS[i]
            val isBase = row.delta == 0
            val main = if (isBase) Palette.AMBER else if (kotlin.math.abs(row.delta) == 10) Palette.TEXT else Palette.TEXT_DIM
            val dim = if (isBase) Palette.AMBER_DIM else Palette.TEXT_FAINT

            if (isBase) {
                line.strokeWidth = (h * 0.006f).coerceAtLeast(1f)
                canvas.drawLine(pad, top, w - pad, top, line)
                canvas.drawLine(pad, top + rowH, w - pad, top + rowH, line)
            }

            paint.textSize = s
            val base = top + rowH / 2 - (paint.ascent() + paint.descent()) / 2

            paint.textAlign = Paint.Align.RIGHT
            paint.color = main
            canvas.drawText(row.kmh?.toString() ?: "--", speedRight, base, paint)
            canvas.drawText(Eta.formatDuration(row.seconds), durationRight, base, paint)

            paint.textSize = s * SMALL
            paint.color = dim
            paint.textAlign = Paint.Align.LEFT
            canvas.drawText(if (isBase) baseLabel else "%+d".format(row.delta), pad, base, paint)
            paint.textAlign = Paint.Align.RIGHT
            canvas.drawText(Eta.formatDiff(row.diffSeconds), diffRight, base, paint)

            top += rowH
        }
    }

    companion object {
        private val WEIGHTS = floatArrayOf(0.45f, 0.62f, 1f, 0.62f, 0.45f)
        private val WEIGHT_SUM = WEIGHTS.sum()
        private const val SMALL = 0.55f
        // label (3 small) + gap + speed (3) + gap and duration (7) + gap + difference (7 small)
        private const val TOTAL_CHARS = 3 * SMALL + 0.8f + 3f + 7f + 0.8f + 7 * SMALL
    }
}

object Palette {
    const val BLACK = 0xFF000000.toInt()
    const val AMBER = 0xFFFFB300.toInt()
    const val AMBER_DIM = 0x99FFB300.toInt()
    const val TEXT = 0xFFE6E6E6.toInt()
    const val TEXT_DIM = 0xFFA0A0A0.toInt()
    const val TEXT_FAINT = 0xFF707070.toInt()
    const val TRACK = 0xFF2A2A2A.toInt()
    const val PANEL = 0xFF161616.toInt()
}
