package io.github.alexnegru.timetravel.core

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

object Eta {
    /** Below this speed a duration has no use: the car is stopped or in a queue. */
    const val MIN_KMH = 5.0

    val DELTAS = intArrayOf(20, 10, 0, -10, -20)

    /**
     * One line of the ladder. [seconds] is null when the line has no meaning.
     * [diffSeconds] is the difference from the line with delta 0 (negative = sooner).
     */
    data class Row(val delta: Int, val kmh: Int?, val seconds: Long?, val diffSeconds: Long?)

    fun seconds(distanceM: Double, kmh: Double): Double = distanceM / (kmh / 3.6)

    /** Five lines in display order: +20, +10, 0, -10, -20. */
    fun ladder(distanceM: Double?, baseKmh: Double?): List<Row> {
        val usable = distanceM != null && baseKmh != null && baseKmh >= MIN_KMH
        val baseSeconds = if (usable) seconds(distanceM!!, baseKmh!!) else null
        return DELTAS.map { delta ->
            val kmh = baseKmh?.plus(delta)
            if (baseSeconds == null || kmh == null || kmh < MIN_KMH) {
                Row(delta, kmh?.takeIf { it >= 0 }?.roundToInt(), null, null)
            } else {
                val s = seconds(distanceM!!, kmh)
                Row(
                    delta, kmh.roundToInt(), s.roundToLong(),
                    if (delta == 0) null else (s - baseSeconds).roundToLong()
                )
            }
        }
    }

    /** "7:30" below 10 minutes, "23 min" below 1 hour, "1 h 05" above. */
    fun formatDuration(seconds: Long?): String {
        if (seconds == null) return "--"
        if (seconds < 600) return "%d:%02d".format(seconds / 60, seconds % 60)
        val minutes = (seconds + 30) / 60
        if (minutes < 60) return "$minutes min"
        return "%d h %02d".format(minutes / 60, minutes % 60)
    }

    fun formatDiff(seconds: Long?): String {
        if (seconds == null) return ""
        val sign = if (seconds < 0) "-" else "+"
        val a = abs(seconds)
        if (a < 60) return "$sign$a s"
        val minutes = (a + 30) / 60
        if (minutes < 60) return "$sign$minutes min"
        return "%s%d h %02d".format(sign, minutes / 60, minutes % 60)
    }

    /** Paceometer value: minutes for 10 km at this speed. */
    fun paceMinutesPer10Km(kmh: Double): Double? = if (kmh < 1.0) null else 600.0 / kmh

    fun formatPace(kmh: Double): String {
        val p = paceMinutesPer10Km(kmh) ?: return "--"
        return if (p >= 100) "99+" else if (p >= 10) p.roundToInt().toString() else "%.1f".format(java.util.Locale.US, p)
    }
}
