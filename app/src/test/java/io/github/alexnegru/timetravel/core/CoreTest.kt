package io.github.alexnegru.timetravel.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {

    // ---- Eta ----

    @Test fun ladderAt110Over42Km() {
        val rows = Eta.ladder(42_000.0, 110.0)
        assertEquals(listOf(20, 10, 0, -10, -20), rows.map { it.delta })
        assertEquals(listOf(130, 120, 110, 100, 90), rows.map { it.kmh })
        assertEquals(1163L, rows[0].seconds)   // 42 km at 130
        assertEquals(1375L, rows[2].seconds)   // 42 km at 110
        assertEquals(1680L, rows[4].seconds)   // 42 km at 90
        assertNull(rows[2].diffSeconds)
        assertEquals(-211L, rows[0].diffSeconds)
        assertEquals(305L, rows[4].diffSeconds)
    }

    @Test fun paceometerExampleFromTheArticle() {
        // 10 miles: 20 to 30 mph saves 10 minutes, 70 to 80 mph saves about 1.
        val tenMiles = 16_093.44
        val mph = 1.609344
        val slow = Eta.seconds(tenMiles, 20 * mph) - Eta.seconds(tenMiles, 30 * mph)
        val fast = Eta.seconds(tenMiles, 70 * mph) - Eta.seconds(tenMiles, 80 * mph)
        assertEquals(600.0, slow, 0.01)
        assertEquals(64.3, fast, 0.1)
    }

    @Test fun stoppedCarGivesNoDurations() {
        val rows = Eta.ladder(10_000.0, 2.0)
        assertTrue(rows.all { it.seconds == null && it.diffSeconds == null })
        assertTrue(Eta.ladder(10_000.0, null).all { it.seconds == null })
        assertTrue(Eta.ladder(null, 80.0).all { it.seconds == null })
    }

    @Test fun slowCarHidesTheLinesBelowTheMinimum() {
        val rows = Eta.ladder(10_000.0, 18.0)
        assertNotNull(rows[2].seconds)
        assertNotNull(rows[3].seconds)        // 8 km/h
        assertNull(rows[4].seconds)           // -2 km/h
        assertNull(rows[4].kmh)
        val r12 = Eta.ladder(10_000.0, 12.0)
        assertNull(r12[3].seconds)            // 2 km/h is below the minimum
        assertEquals(2, r12[3].kmh)
    }

    @Test fun formats() {
        assertEquals("--", Eta.formatDuration(null))
        assertEquals("7:30", Eta.formatDuration(450))
        assertEquals("10 min", Eta.formatDuration(600))
        assertEquals("23 min", Eta.formatDuration(1375))
        assertEquals("1 h 05", Eta.formatDuration(3900))
        assertEquals("1 h 00", Eta.formatDuration(3590))
        assertEquals("", Eta.formatDiff(null))
        assertEquals("-40 s", Eta.formatDiff(-40))
        assertEquals("+5 min", Eta.formatDiff(305))
        assertEquals("-4 min", Eta.formatDiff(-212))
        assertEquals("+1 h 10", Eta.formatDiff(4200))
        assertEquals("6.0", Eta.formatPace(100.0))
        assertEquals("30", Eta.formatPace(20.0))
        assertEquals("--", Eta.formatPace(0.0))
    }

    // ---- Geo ----

    @Test fun haversine() {
        // Bucharest to Brasov, about 137 km in a straight line.
        val d = Geo.distance(LatLon(44.4268, 26.1025), LatLon(45.6427, 25.5887))
        assertEquals(141_000.0, d, 3_000.0)
    }

    @Test fun decodePolyline() {
        // Example from the Google documentation.
        val pts = Geo.decodePolyline("_p~iF~ps|U_ulLnnqC_mqNvxq`@")
        assertEquals(3, pts.size)
        assertEquals(38.5, pts[0].lat, 1e-6); assertEquals(-120.2, pts[0].lon, 1e-6)
        assertEquals(40.7, pts[1].lat, 1e-6); assertEquals(-120.95, pts[1].lon, 1e-6)
        assertEquals(43.252, pts[2].lat, 1e-6); assertEquals(-126.453, pts[2].lon, 1e-6)
    }

    // ---- RouteTracker ----

    // About 1113 m for each 0.01 degree of latitude.
    private val line = listOf(LatLon(45.00, 25.0), LatLon(45.01, 25.0), LatLon(45.02, 25.0), LatLon(45.03, 25.0))

    @Test fun remainingDistanceAlongTheLine() {
        val t = RouteTracker(line)
        assertEquals(3336.0, t.totalM, 5.0)
        assertEquals(t.totalM, t.update(line[0]).remainingM, 1.0)
        val mid = t.update(LatLon(45.015, 25.0))
        assertEquals(t.totalM / 2, mid.remainingM, 2.0)
        assertEquals(0.0, mid.offRouteM, 1.0)
        assertEquals(0.0, t.update(line[3]).remainingM, 1.0)
    }

    @Test fun offRouteDistance() {
        val t = RouteTracker(line)
        // 0.002 degree of longitude at latitude 45 is about 157 m.
        val p = t.update(LatLon(45.015, 25.002))
        assertEquals(157.0, p.offRouteM, 3.0)
        assertEquals(t.totalM / 2, p.remainingM, 2.0)
    }

    @Test fun trackerFindsThePositionAfterAJump() {
        val long = (0..500).map { LatLon(45.0 + it * 0.001, 25.0) }
        val t = RouteTracker(long)
        t.update(long[0])
        val p = t.update(long[400])
        assertEquals(100 * 111.2, p.remainingM, 30.0)
    }

    @Test fun trackerWithOnePoint() {
        val t = RouteTracker(listOf(LatLon(45.0, 25.0)))
        assertEquals(1112.0, t.update(LatLon(45.01, 25.0)).remainingM, 3.0)
    }

    // ---- SpeedAverager ----

    @Test fun averageOfTheLast40Seconds() {
        val a = SpeedAverager()
        assertNull(a.average(0))
        a.add(0, 50.0)
        a.add(10_000, 100.0)
        assertEquals(75.0, a.average(10_000)!!, 1e-9)
        a.add(31_000, 90.0)               // 31 seconds: the first sample still counts
        assertEquals(80.0, a.average(31_000)!!, 1e-9)
        a.add(41_000, 90.0)               // the first sample is now too old
        assertEquals(280.0 / 3, a.average(41_000)!!, 1e-9)
        assertNull(a.average(100_000))
    }

    // ---- TripStats ----

    @Test fun summaryOfATrip() {
        val s = TripStats()
        // 0.001 degree of latitude each 4 seconds = 111.2 m / 4 s = 100 km/h.
        for (i in 0..90) s.add(i * 4000L, LatLon(45.0 + i * 0.001, 25.0), 5f)
        val sum = s.summary("Home")!!
        assertEquals(10_008.0, sum.distanceM, 10.0)
        assertEquals(360L, sum.seconds)
        assertEquals(100.0, sum.avgKmh, 0.2)
        assertEquals(360L, sum.rows[2].seconds)
        assertEquals(300L, sum.rows[0].seconds)     // 120 km/h
        assertEquals(-60L, sum.rows[0].diffSeconds)
        assertEquals(90L, sum.rows[4].diffSeconds)      // 80 km/h
    }

    @Test fun summaryIgnoresBadFixesAndShortTrips() {
        val s = TripStats()
        s.add(0, LatLon(45.0, 25.0), 5f)
        s.add(1000, LatLon(46.0, 25.0), 5f)       // 111 km in 1 s: a jump
        s.add(2000, LatLon(45.0001, 25.0), 500f)  // bad accuracy
        assertEquals(0.0, s.distanceM, 0.001)
        assertNull(s.summary("x"))
    }

    // ---- DestinationParser ----

    private fun point(s: String) = DestinationParser.parse(s).point

    @Test fun parsesLinks() {
        assertEquals(LatLon(45.6427, 25.5887), point("geo:45.6427,25.5887"))
        assertEquals(LatLon(45.6427, 25.5887), point("geo:0,0?q=45.6427,25.5887(Brasov)"))
        assertEquals("Brasov", DestinationParser.parse("geo:0,0?q=45.6427,25.5887(Brasov)").label)
        assertEquals(LatLon(45.6427, 25.5887), point("https://waze.com/ul?ll=45.6427%2C25.5887&navigate=yes"))
        assertEquals(LatLon(45.6427, 25.5887), point("google.navigation:q=45.6427,25.5887"))
        assertEquals(
            LatLon(45.6427, 25.5887),
            point("https://www.google.com/maps/place/X/@45.7,25.6,15z/data=!3m1!4b1!4m6!3m5!8m2!3d45.6427!4d25.5887")
        )
        assertEquals(LatLon(-33.86, 151.2), point("https://maps.google.com/?q=-33.86,151.2"))
        assertEquals(LatLon(45.5, 25.5), point(" 45.5, 25.5 "))
    }

    @Test fun textWithNoCoordinates() {
        val p = DestinationParser.parse("geo:0,0?q=Piata+Sfatului+Brasov")
        assertNull(p.point)
        assertEquals("Piata Sfatului Brasov", p.label)
        val shared = DestinationParser.parse("Black Church\nhttps://maps.app.goo.gl/abc123")
        assertNull(shared.point)
        assertEquals("Black Church", shared.label)
        assertNull(point("geo:95.0,25.0"))
        assertNull(point("call 0722,123"))
    }
}
