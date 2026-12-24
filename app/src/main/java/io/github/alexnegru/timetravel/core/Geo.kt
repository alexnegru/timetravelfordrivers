package io.github.alexnegru.timetravel.core

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class LatLon(val lat: Double, val lon: Double)

data class Place(val name: String, val address: String, val lat: Double, val lon: Double) {
    val point get() = LatLon(lat, lon)
}

object Geo {
    const val EARTH_M = 6_371_000.0

    fun distance(a: LatLon, b: LatLon): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
        return 2 * EARTH_M * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** Decodes a Google encoded polyline (precision 5). */
    fun decodePolyline(encoded: String): List<LatLon> {
        val out = ArrayList<LatLon>()
        var i = 0
        var lat = 0
        var lon = 0
        while (i < encoded.length) {
            var result = 0
            var shift = 0
            var b: Int
            do {
                b = encoded[i++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20 && i < encoded.length)
            lat += if (result and 1 != 0) (result shr 1).inv() else result shr 1
            if (i >= encoded.length) break
            result = 0
            shift = 0
            do {
                b = encoded[i++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20 && i < encoded.length)
            lon += if (result and 1 != 0) (result shr 1).inv() else result shr 1
            out.add(LatLon(lat / 1e5, lon / 1e5))
        }
        return out
    }
}
