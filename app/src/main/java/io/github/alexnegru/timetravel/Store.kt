package io.github.alexnegru.timetravel

import android.content.Context
import android.content.SharedPreferences
import io.github.alexnegru.timetravel.core.Eta
import io.github.alexnegru.timetravel.core.Place
import io.github.alexnegru.timetravel.core.TripStats
import org.json.JSONArray
import org.json.JSONObject

/**
 * The saved lists: recent destinations and the trip history. The data stays
 * on the phone. Use it on the main thread only.
 */
object Store {
    private const val MAX_RECENTS = 20
    private const val MAX_TRIPS = 200
    private var prefs: SharedPreferences? = null

    data class TripRecord(val endedAt: Long, val summary: TripStats.Summary)

    fun init(context: Context) {
        if (prefs == null) prefs = context.applicationContext.getSharedPreferences("lists", Context.MODE_PRIVATE)
    }

    // ---- Recent destinations, newest first ----

    fun recents(): List<Place> = read("recents").mapNotNull { o ->
        runCatching { Place(o.getString("name"), o.optString("address"), o.getDouble("lat"), o.getDouble("lon")) }.getOrNull()
    }

    fun addRecent(p: Place) {
        val list = listOf(p) + recents().filterNot { same(it, p) }
        writeRecents(list.take(MAX_RECENTS))
    }

    fun removeRecent(p: Place) = writeRecents(recents().filterNot { same(it, p) })

    private fun same(a: Place, b: Place) = a.name == b.name && a.lat == b.lat && a.lon == b.lon

    private fun writeRecents(list: List<Place>) = write("recents", list.map {
        JSONObject().put("name", it.name).put("address", it.address).put("lat", it.lat).put("lon", it.lon)
    })

    // ---- Trip history, newest first ----

    fun trips(): List<TripRecord> = read("trips").mapNotNull { o ->
        runCatching {
            val distance = o.getDouble("distanceM")
            val avg = o.getDouble("avgKmh")
            TripRecord(
                o.getLong("endedAt"),
                TripStats.Summary(o.getString("destination"), distance, o.getLong("seconds"), avg, Eta.ladder(distance, avg))
            )
        }.getOrNull()
    }

    fun addTrip(s: TripStats.Summary, endedAt: Long = System.currentTimeMillis()) =
        writeTrips((listOf(TripRecord(endedAt, s)) + trips()).take(MAX_TRIPS))

    fun removeTrip(endedAt: Long) = writeTrips(trips().filterNot { it.endedAt == endedAt })

    private fun writeTrips(list: List<TripRecord>) = write("trips", list.map {
        JSONObject().put("endedAt", it.endedAt).put("destination", it.summary.destination)
            .put("distanceM", it.summary.distanceM).put("seconds", it.summary.seconds).put("avgKmh", it.summary.avgKmh)
    })

    // ---- Storage ----

    private fun read(key: String): List<JSONObject> {
        val text = prefs?.getString(key, null) ?: return emptyList()
        return runCatching {
            val a = JSONArray(text)
            (0 until a.length()).map { a.getJSONObject(it) }
        }.getOrDefault(emptyList())
    }

    private fun write(key: String, items: List<JSONObject>) {
        val a = JSONArray()
        items.forEach { a.put(it) }
        prefs?.edit()?.putString(key, a.toString())?.apply()
    }
}
