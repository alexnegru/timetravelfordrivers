package io.github.alexnegru.timetravel

import android.content.Context
import io.github.alexnegru.timetravel.core.LatLon
import io.github.alexnegru.timetravel.core.Place
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** Client for the proxy in server/. All calls block: use a worker thread. */
class Api(context: Context) {

    class Route(val distanceMeters: Double, val durationSeconds: Long, val polyline: String)

    private val base = serverUrl(context)

    fun search(query: String, near: LatLon?): List<Place> {
        var path = "/v1/search?q=" + enc(query)
        if (near != null) path += "&lat=${num(near.lat)}&lon=${num(near.lon)}"
        val arr = get(path).getJSONArray("results")
        return (0 until arr.length()).map { place(arr.getJSONObject(it)) }
    }

    fun route(from: LatLon, to: LatLon): Route {
        val o = get("/v1/route?from=${num(from.lat)},${num(from.lon)}&to=${num(to.lat)},${num(to.lon)}")
        return Route(o.getDouble("distanceMeters"), o.getLong("durationSeconds"), o.getString("polyline"))
    }

    fun resolve(text: String): Place = place(get("/v1/resolve?text=" + enc(text)))

    private fun place(o: JSONObject) =
        Place(o.optString("name"), o.optString("address"), o.getDouble("lat"), o.getDouble("lon"))

    private fun get(path: String): JSONObject {
        if (base.isEmpty()) throw IOException("Set the server address in Settings")
        val c = URL(base + path).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000
            c.readTimeout = 12000
            c.setRequestProperty("Accept", "application/json")
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            val json = try { JSONObject(body) } catch (e: Exception) { null }
            if (code !in 200..299) throw IOException(json?.optString("error")?.ifEmpty { null } ?: "Server error $code")
            return json ?: throw IOException("Bad answer from the server")
        } finally {
            c.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun num(d: Double) = String.format(Locale.US, "%.6f", d)

    companion object {
        private const val PREFS = "settings"
        private const val KEY_SERVER = "server"

        fun serverUrl(context: Context): String {
            val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_SERVER, null)
            return (saved ?: BuildConfig.BACKEND_URL).trim().trimEnd('/')
        }

        fun setServerUrl(context: Context, url: String) {
            val e = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            if (url.isBlank()) e.remove(KEY_SERVER) else e.putString(KEY_SERVER, url.trim())
            e.apply()
        }
    }
}
