package com.kudari.app.data

import com.kudari.app.model.DriveTrip
import com.kudari.app.model.GeoPointData
import com.kudari.app.model.ReplaySync
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * GPX 1.1 export of drives and stages, and import of a GPX track or route as a rally stage.
 * Plain string handling (no XML library), so it runs the same in tests and on the phone.
 */
object GpxCodec {

    fun tripToGpx(trip: DriveTrip): String {
        val points = trip.parsedRoutePoints()
        // A drive is dated when it is saved, which is at its end.
        val start = trip.createdAt?.toDate()?.time?.let { it - trip.durationSeconds * 1000L }
        val step = if (points.size > 1 && trip.durationSeconds > 0) trip.durationSeconds * 1000.0 / (points.size - 1) else 0.0
        val seconds = ReplaySync(trip.parsedSpeedSamples(), points).secondsAtPoints()
        fun msAt(i: Int): Long = seconds?.let { (it[i] * 1000.0).toLong() } ?: (i * step).toLong()
        val fmt = isoFormat()
        return buildString {
            append(header())
            append("  <metadata><name>").append(escape(trip.title.ifBlank { "Kudari drive" })).append("</name>")
            if (start != null) append("<time>").append(fmt.format(Date(start))).append("</time>")
            append("</metadata>\n")
            append("  <trk>\n    <name>").append(escape(trip.title.ifBlank { "Kudari drive" })).append("</name>\n    <trkseg>\n")
            points.forEachIndexed { i, p ->
                append(String.format(Locale.US, "      <trkpt lat=\"%.6f\" lon=\"%.6f\">", p.lat, p.lng))
                if (start != null) append("<time>").append(fmt.format(Date(start + msAt(i)))).append("</time>")
                // Speed in m/s, as GPX extensions commonly carry it.
                append(String.format(Locale.US, "<extensions><speed>%.2f</speed></extensions>", p.speedMph * 0.44704))
                append("</trkpt>\n")
            }
            append("    </trkseg>\n  </trk>\n</gpx>\n")
        }
    }

    fun stageToGpx(stage: SavedStage): String = buildString {
        append(header())
        append("  <metadata><name>").append(escape(stage.name)).append("</name></metadata>\n")
        append("  <rte>\n    <name>").append(escape(stage.name)).append("</name>\n")
        (listOf(stage.start) + stage.via + listOf(stage.finish)).forEachIndexed { i, p ->
            val label = when (i) {
                0 -> "Start"
                stage.via.size + 1 -> "Finish"
                else -> "Via $i"
            }
            append(String.format(Locale.US, "    <rtept lat=\"%.6f\" lon=\"%.6f\"><name>%s</name></rtept>\n", p.lat, p.lng, label))
        }
        append("  </rte>\n</gpx>\n")
    }

    /** A track, route or waypoints read from GPX: its name and points in order. */
    data class Parsed(val name: String?, val points: List<GeoPointData>)

    /**
     * Reads track points, else route points, else waypoints from [xml]. Returns null when the file
     * has fewer than two usable points.
     */
    fun parse(xml: String): Parsed? {
        val name = Regex("<name>\\s*(?:<!\\[CDATA\\[)?(.*?)(?:]]>)?\\s*</name>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1)?.let(::unescape)?.trim()?.takeIf { it.isNotBlank() }
        for (tag in listOf("trkpt", "rtept", "wpt")) {
            val pts = Regex("<$tag\\b([^>]*)/?>").findAll(xml).mapNotNull { m ->
                val attrs = m.groupValues[1]
                val lat = Regex("lat\\s*=\\s*[\"']([-0-9.eE+]+)[\"']").find(attrs)?.groupValues?.get(1)?.toDoubleOrNull()
                val lon = Regex("lon\\s*=\\s*[\"']([-0-9.eE+]+)[\"']").find(attrs)?.groupValues?.get(1)?.toDoubleOrNull()
                if (lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) null
                else GeoPointData(lat = lat, lng = lon)
            }.toList()
            if (pts.size >= 2) return Parsed(name, pts)
        }
        return null
    }

    /**
     * Turns a parsed track into a stage: first point is the start, last the finish, and up to
     * [maxVia] evenly spread points in between keep the route on the same roads.
     */
    fun toStage(parsed: Parsed, fallbackName: String, maxVia: Int = 8): SavedStage {
        val pts = parsed.points
        val inner = pts.subList(1, pts.size - 1)
        val via = if (inner.isEmpty()) emptyList() else {
            val n = minOf(maxVia, inner.size)
            (1..n).map { k -> inner[((k * inner.size) / (n + 1)).coerceIn(0, inner.lastIndex)] }
        }
        return SavedStage(
            id = java.util.UUID.randomUUID().toString(),
            name = parsed.name ?: fallbackName,
            start = pts.first(),
            finish = pts.last(),
            via = via
        )
    }

    private fun header() =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<gpx version=\"1.1\" creator=\"Kudari\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n"

    private fun isoFormat() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }

    fun escape(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun unescape(s: String): String = s
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
}
