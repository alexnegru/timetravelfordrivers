package io.github.alexnegru.timetravel.core

import kotlin.math.cos
import kotlin.math.hypot

/**
 * Keeps the route line and measures how far along it the car is.
 * The remaining distance is the length of the line after the point on it
 * that is nearest to the car.
 */
class RouteTracker(val points: List<LatLon>) {

    data class Progress(val remainingM: Double, val offRouteM: Double)

    private val cumulative = DoubleArray(points.size)
    private var lastSegment = 0

    val totalM: Double

    init {
        for (i in 1 until points.size) {
            cumulative[i] = cumulative[i - 1] + Geo.distance(points[i - 1], points[i])
        }
        totalM = if (points.isEmpty()) 0.0 else cumulative[points.size - 1]
    }

    fun update(p: LatLon): Progress {
        if (points.isEmpty()) return Progress(0.0, 0.0)
        if (points.size == 1) {
            val d = Geo.distance(p, points[0])
            return Progress(d, 0.0)
        }
        val last = points.size - 2
        // Look near the last known segment first. A route can cross itself or
        // run next to itself, and a search of the full line can then jump.
        var best = search(p, (lastSegment - 3).coerceAtLeast(0), (lastSegment + 60).coerceAtMost(last))
        if (best.distM > NEAR_M) {
            val all = search(p, 0, last)
            if (all.distM < best.distM) best = all
        }
        lastSegment = best.segment
        val along = cumulative[best.segment] +
            best.t * (cumulative[best.segment + 1] - cumulative[best.segment])
        return Progress((totalM - along).coerceAtLeast(0.0), best.distM)
    }

    private class Hit(val segment: Int, val t: Double, val distM: Double)

    private fun search(p: LatLon, from: Int, to: Int): Hit {
        var best = Hit(from, 0.0, Double.MAX_VALUE)
        for (i in from..to) {
            val a = points[i]
            val b = points[i + 1]
            // Flat local projection in metres with the origin at a.
            val k = cos(Math.toRadians(a.lat))
            val bx = Math.toRadians(b.lon - a.lon) * k * Geo.EARTH_M
            val by = Math.toRadians(b.lat - a.lat) * Geo.EARTH_M
            val px = Math.toRadians(p.lon - a.lon) * k * Geo.EARTH_M
            val py = Math.toRadians(p.lat - a.lat) * Geo.EARTH_M
            val len2 = bx * bx + by * by
            val t = if (len2 == 0.0) 0.0 else ((px * bx + py * by) / len2).coerceIn(0.0, 1.0)
            val d = hypot(px - t * bx, py - t * by)
            if (d < best.distM) best = Hit(i, t, d)
        }
        return best
    }

    companion object {
        const val NEAR_M = 80.0
    }
}
