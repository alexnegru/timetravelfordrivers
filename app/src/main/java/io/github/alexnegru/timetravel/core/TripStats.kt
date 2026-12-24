package io.github.alexnegru.timetravel.core

/** Collects the distance and time of one trip for the summary. */
class TripStats {
    private var last: LatLon? = null
    private var firstMs = 0L
    private var lastMs = 0L
    var distanceM = 0.0
        private set

    val elapsedSeconds: Long get() = (lastMs - firstMs) / 1000

    fun add(timeMs: Long, p: LatLon, accuracyM: Float) {
        // A bad fix would add distance the car did not drive.
        if (accuracyM > MAX_ACCURACY_M) return
        val prev = last
        if (prev == null) {
            firstMs = timeMs
        } else {
            val d = Geo.distance(prev, p)
            val dt = (timeMs - lastMs) / 1000.0
            // Ignore jumps that no car can do (above 250 km/h).
            if (dt > 0 && d / dt > 70.0) return
            distanceM += d
        }
        last = p
        lastMs = timeMs
    }

    data class Summary(
        val destination: String,
        val distanceM: Double,
        val seconds: Long,
        val avgKmh: Double,
        val rows: List<Eta.Row>,
    )

    /** Null when the trip is too short to say something useful. */
    fun summary(destination: String): Summary? {
        val s = elapsedSeconds
        if (distanceM < MIN_DISTANCE_M || s < 30) return null
        val avg = distanceM / s * 3.6
        return Summary(destination, distanceM, s, avg, Eta.ladder(distanceM, avg))
    }

    companion object {
        const val MAX_ACCURACY_M = 50f
        const val MIN_DISTANCE_M = 300.0
    }
}
