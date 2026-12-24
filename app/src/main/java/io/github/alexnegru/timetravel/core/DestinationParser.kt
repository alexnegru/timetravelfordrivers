package io.github.alexnegru.timetravel.core

import java.net.URLDecoder

/** Reads a destination from a geo: link, a map link or plain shared text. */
object DestinationParser {

    data class Parsed(val point: LatLon?, val label: String?)

    private const val NUM = """(-?\d{1,3}(?:\.\d+)?)"""
    private val GEO = Regex("""^geo:$NUM,$NUM""", RegexOption.IGNORE_CASE)
    private val PIN = Regex("""!3d$NUM!4d$NUM""")
    private val PARAM = Regex(
        """[?&:](?:ll|q|query|destination|daddr)=(?:loc:)?$NUM(?:,|%2C)\+?$NUM""",
        RegexOption.IGNORE_CASE
    )
    private val AT = Regex("""@$NUM,$NUM""")
    private val BARE = Regex("""^\s*$NUM\s*,\s*$NUM\s*$""")
    private val QUERY = Regex("""[?&:]q=([^&]+)""", RegexOption.IGNORE_CASE)
    private val LABEL_IN_Q = Regex("""\(([^)]+)\)\s*$""")
    private val URL = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)

    fun parse(text: String): Parsed {
        val t = text.trim()
        val point = GEO.find(t)?.toPoint()?.takeUnless { it.lat == 0.0 && it.lon == 0.0 }
            ?: PIN.find(t)?.toPoint()
            ?: PARAM.find(t)?.toPoint()
            ?: AT.find(t)?.toPoint()
            ?: BARE.find(t)?.toPoint()
        return Parsed(point, label(t))
    }

    private fun MatchResult.toPoint(): LatLon? {
        val lat = groupValues[1].toDoubleOrNull() ?: return null
        val lon = groupValues[2].toDoubleOrNull() ?: return null
        if (lat < -90 || lat > 90 || lon < -180 || lon > 180) return null
        return LatLon(lat, lon)
    }

    private fun label(t: String): String? {
        val isLink = t.startsWith("geo:", true) || t.startsWith("google.navigation:", true) ||
            t.startsWith("http", true)
        if (isLink && !t.contains('\n')) {
            val q = QUERY.find(t)?.groupValues?.get(1)?.let(::decode) ?: return null
            LABEL_IN_Q.find(q)?.let { return it.groupValues[1].trim().ifEmpty { null } }
            return q.trim().takeUnless { it.isEmpty() || BARE.matches(it) }
        }
        // Shared text: the place name is the first line that is not a link.
        return t.lines()
            .map { URL.replace(it, "").trim() }
            .firstOrNull { it.isNotEmpty() && !BARE.matches(it) }
    }

    private fun decode(s: String): String = try {
        URLDecoder.decode(s, "UTF-8")
    } catch (e: IllegalArgumentException) {
        s
    }
}
