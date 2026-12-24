package io.github.alexnegru.timetravel.core

/** Mean of the speed samples in the last [windowMs] milliseconds. */
class SpeedAverager(private val windowMs: Long = 40_000) {
    private val times = ArrayDeque<Long>()
    private val speeds = ArrayDeque<Double>()

    fun add(timeMs: Long, kmh: Double) {
        times.addLast(timeMs)
        speeds.addLast(kmh)
        trim(timeMs)
    }

    fun average(nowMs: Long): Double? {
        trim(nowMs)
        return if (speeds.isEmpty()) null else speeds.sum() / speeds.size
    }

    fun clear() {
        times.clear()
        speeds.clear()
    }

    private fun trim(nowMs: Long) {
        while (times.isNotEmpty() && nowMs - times.first() > windowMs) {
            times.removeFirst()
            speeds.removeFirst()
        }
    }
}
