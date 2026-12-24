package io.github.alexnegru.timetravel

import io.github.alexnegru.timetravel.core.Eta
import io.github.alexnegru.timetravel.core.LatLon
import io.github.alexnegru.timetravel.core.Place
import io.github.alexnegru.timetravel.core.RouteTracker
import io.github.alexnegru.timetravel.core.TripStats
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.roundToInt

/**
 * State of the current trip. The activity, the service and the floating
 * window all read it. Change it on the main thread only.
 */
object Trip {
    var destination: Place? = null
        private set
    var tracker: RouteTracker? = null
        private set
    var remainingM: Double? = null
    var speedKmh: Double? = null
    var avgKmh: Double? = null
    var here: LatLon? = null
    var status: String? = null
    var arrived = false
    var summary: TripStats.Summary? = null
    var stats = TripStats()
        private set

    /** True when the floating window must show. The service does the work. */
    var overlayWanted = false
        set(value) {
            if (field != value) {
                field = value
                changed()
            }
        }

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun addListener(l: () -> Unit) { listeners.addIfAbsent(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    fun changed() { listeners.forEach { it() } }

    fun start(place: Place) {
        reset()
        summary = null
        destination = place
        status = "Waiting for GPS"
        changed()
    }

    fun setRoute(t: RouteTracker) {
        tracker = t
        remainingM = t.totalM
        status = null
        changed()
    }

    /** Ends the trip and keeps the summary, if the trip was long enough. */
    fun finish() {
        val name = destination?.name ?: return
        val s = stats.summary(name)
        reset()
        summary = s
        if (s != null) Store.addTrip(s)
        changed()
    }

    /** Shows a trip from the history. */
    fun showSummary(s: TripStats.Summary) {
        summary = s
        changed()
    }

    fun dismissSummary() {
        summary = null
        changed()
    }

    /** The five lines for the display. The speed base is the 40-second average, as an integer. */
    fun ladder(): List<Eta.Row> = Eta.ladder(remainingM, avgKmh?.roundToInt()?.toDouble())

    private fun reset() {
        destination = null
        tracker = null
        remainingM = null
        speedKmh = null
        avgKmh = null
        status = null
        arrived = false
        stats = TripStats()
        overlayWanted = false
    }
}
