package com.kudari.app.data

import android.util.Log
import com.kudari.app.BuildConfig
import com.kudari.app.model.OsmRoadMarker
import com.kudari.app.model.RoadReportType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Live crashes, jams, closures and hazards from TomTom's licensed Traffic Incidents API
 * (https://developer.tomtom.com/traffic-api). Shown with the same badges as Kudari's own
 * road reports. Needs a TomTom API key at build time (TOMTOM_API_KEY); without one this
 * source stays off and returns nothing.
 */
class LiveTrafficIncidentService(
    private val apiKey: String = BuildConfig.TOMTOM_API_KEY,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
) {
    private data class CacheEntry(val fetchedAtMs: Long, val markers: List<OsmRoadMarker>)

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    val isEnabled: Boolean get() = apiKey.isNotBlank()

    suspend fun fetchNearby(lat: Double, lng: Double): Result<List<OsmRoadMarker>> =
        withContext(Dispatchers.IO) {
            if (!isEnabled) return@withContext Result.success(emptyList())

            val cellKey = String.format(Locale.US, "%.2f_%.2f", lat, lng)
            val now = System.currentTimeMillis()
            cache[cellKey]?.takeIf { now - it.fetchedAtMs < CACHE_TTL_MS }?.let {
                return@withContext Result.success(it.markers)
            }

            try {
                // About 45 km x 45 km around the driver, well under TomTom's 10,000 km² limit.
                val bbox = String.format(
                    Locale.US, "%.5f,%.5f,%.5f,%.5f",
                    lng - LNG_SPAN, lat - LAT_SPAN, lng + LNG_SPAN, lat + LAT_SPAN
                )
                val fields = URLEncoder.encode(FIELDS, "UTF-8")
                val url = "https://api.tomtom.com/traffic/services/5/incidentDetails" +
                    "?key=${URLEncoder.encode(apiKey, "UTF-8")}" +
                    "&bbox=$bbox&fields=$fields&language=en-US&timeValidityFilter=present"
                val request = Request.Builder().url(url).build()

                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext Result.failure(Exception("TomTom incidents HTTP ${response.code}"))
                    }
                    val markers = TomTomIncidentParser.parse(response.body?.string().orEmpty(), nearLat = lat, nearLng = lng)
                    cache[cellKey] = CacheEntry(now, markers)
                    Result.success(markers)
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.d("LiveTraffic", "Live traffic incidents skipped: ${e.message}")
                Result.failure(e)
            }
        }

    companion object {
        const val CACHE_TTL_MS = 3 * 60 * 1000L
        private const val LAT_SPAN = 0.2
        private const val LNG_SPAN = 0.24
        private const val FIELDS =
            "{incidents{type,geometry{type,coordinates},properties{id,iconCategory," +
                "magnitudeOfDelay,delay,events{description},from,to,roadNumbers}}}"
    }
}

/** Turns a TomTom Incident Details (v5) response into map markers. */
object TomTomIncidentParser {

    /** Most incidents to keep, so a busy city doesn't flood the map. */
    const val MAX_MARKERS = 60

    /**
     * Crashes come first, then jams, closures and the rest, each nearest to [nearLat], [nearLng]
     * first, so what [MAX_MARKERS] leaves out in a busy city is far-off road work, not a crash.
     */
    fun parse(body: String, nearLat: Double? = null, nearLng: Double? = null): List<OsmRoadMarker> {
        if (body.isBlank()) return emptyList()
        val incidents = JSONObject(body).optJSONArray("incidents") ?: return emptyList()
        val found = mutableListOf<Pair<Int, OsmRoadMarker>>()
        for (i in 0 until incidents.length()) {
            val incident = incidents.optJSONObject(i) ?: continue
            val category = incident.optJSONObject("properties")?.optInt("iconCategory", 0) ?: 0
            toMarker(incident)?.let { found.add(importance(category) to it) }
        }
        return found.sortedWith(
            compareBy<Pair<Int, OsmRoadMarker>> { it.first }.thenBy { (_, marker) ->
                if (nearLat == null || nearLng == null) {
                    0.0
                } else {
                    GpsTelemetryManager.haversineMeters(nearLat, nearLng, marker.lat, marker.lng)
                }
            }
        ).take(MAX_MARKERS).map { it.second }
    }

    private fun importance(iconCategory: Int): Int = when (iconCategory) {
        1 -> 0
        6 -> 1
        8 -> 2
        else -> 3
    }

    /** TomTom iconCategory -> Kudari badge, or null to leave the incident off the map. */
    fun typeFor(iconCategory: Int, magnitudeOfDelay: Int): RoadReportType? = when (iconCategory) {
        1 -> RoadReportType.ACCIDENT
        // Only show jams that actually slow you down (moderate, major, or road closed).
        6 -> if (magnitudeOfDelay >= 2) RoadReportType.TRAFFIC_JAM else null
        2, 3, 4, 5, 7, 8, 9, 10, 11, 14 -> RoadReportType.HAZARD
        else -> null
    }

    fun titleFor(iconCategory: Int): String = when (iconCategory) {
        1 -> "Crash"
        2 -> "Fog"
        3 -> "Dangerous Conditions"
        4 -> "Heavy Rain"
        5 -> "Ice"
        6 -> "Heavy Traffic"
        7 -> "Lane Closed"
        8 -> "Road Closed"
        9 -> "Road Work"
        10 -> "High Wind"
        11 -> "Flooding"
        14 -> "Stalled Vehicle"
        else -> "Incident"
    }

    private fun toMarker(incident: JSONObject): OsmRoadMarker? {
        val props = incident.optJSONObject("properties") ?: return null
        val iconCategory = props.optInt("iconCategory", 0)
        val type = typeFor(iconCategory, props.optInt("magnitudeOfDelay", 0)) ?: return null
        val (lat, lng) = startPoint(incident.optJSONObject("geometry")) ?: return null
        val id = props.optString("id").ifBlank { "${lat}_$lng" }

        val road = props.optJSONArray("roadNumbers")?.optString(0)?.takeIf { it.isNotBlank() }
            ?: props.optString("from").takeIf { it.isNotBlank() }
        val description = props.optJSONArray("events")?.optJSONObject(0)
            ?.optString("description")?.takeIf { it.isNotBlank() }

        val label = buildString {
            append(titleFor(iconCategory))
            road?.let { append(" • ").append(it) }
            description?.takeIf { !it.equals(titleFor(iconCategory), ignoreCase = true) }
                ?.let { append(" • ").append(it) }
            append(" (TomTom)")
        }
        val delaySeconds = props.optLong("delay", 0L).coerceAtLeast(0L)
        return OsmRoadMarker(
            id = "tomtom_$id", type = type, label = label, lat = lat, lng = lng,
            delaySeconds = delaySeconds
        )
    }

    /** Point incidents use their point; line incidents (jams, closures) use where they begin. */
    private fun startPoint(geometry: JSONObject?): Pair<Double, Double>? {
        val coords = geometry?.optJSONArray("coordinates") ?: return null
        val first: JSONArray = when (geometry.optString("type")) {
            "Point" -> coords
            else -> coords.optJSONArray(0) ?: return null
        }
        if (first.length() < 2) return null
        val lng = first.optDouble(0)
        val lat = first.optDouble(1)
        if (lat.isNaN() || lng.isNaN()) return null
        return lat to lng
    }
}
