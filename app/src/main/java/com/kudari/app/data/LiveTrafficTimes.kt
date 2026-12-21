package com.kudari.app.data

import android.util.Log
import com.kudari.app.BuildConfig
import com.kudari.app.model.GeoPointData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Drive time along a route with today's traffic, crashes and closures counted in. */
data class LiveTrafficTime(
    val travelTimeSeconds: Long,
    val trafficDelaySeconds: Long
)

/**
 * Live traffic drive times from TomTom's Routing API. OSRM only knows free-flow speeds, so its
 * times ignore rush hour and crashes. TomTom is asked to follow the same road geometry OSRM picked
 * (supportingPoints) and say how long that drive takes right now. Needs TOMTOM_API_KEY at build
 * time; without one this stays off and the app falls back to free-flow times plus alerts.
 *
 * Fresh lookups are rate-limited per destination. In between, the last traffic factor for the
 * same route slot is applied to OSRM's new free-flow time, so the ETA doesn't jump back and forth.
 */
class LiveTrafficTimeService(
    private val apiKey: String = try { BuildConfig.TOMTOM_API_KEY } catch (e: Throwable) { "" },
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build(),
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private data class Factor(val atMs: Long, val ratio: Double)

    // destination key + route slot -> last traffic factor (live time / OSRM free-flow time).
    private val factors = ConcurrentHashMap<String, Factor>()
    private val lastFetchMs = ConcurrentHashMap<String, Long>()

    val isEnabled: Boolean get() = apiKey.isNotBlank()

    /** True when a new TomTom lookup is due for this destination (otherwise reuse the last factor). */
    fun shouldFetch(destKey: String, force: Boolean): Boolean {
        if (!isEnabled) return false
        val last = lastFetchMs[destKey] ?: return true
        return force || clock() - last >= MIN_FETCH_INTERVAL_MS
    }

    fun markFetched(destKey: String) {
        lastFetchMs[destKey] = clock()
    }

    /**
     * Live time for route [slot] towards [destKey]. Fetches from TomTom when [fetch] is true,
     * otherwise scales [freeFlowSeconds] by the last known factor. Null when nothing is known.
     */
    suspend fun forRoute(
        destKey: String,
        slot: Int,
        points: List<GeoPointData>,
        freeFlowSeconds: Long,
        fetch: Boolean
    ): LiveTrafficTime? {
        if (!isEnabled || freeFlowSeconds <= 0L) return null
        val key = "$destKey#$slot"
        if (fetch) {
            val live = fetchAlong(points)
            if (live != null) {
                factors[key] = Factor(clock(), live.travelTimeSeconds.toDouble() / freeFlowSeconds)
                return live
            }
        }
        val factor = factors[key]?.takeIf { clock() - it.atMs <= FACTOR_MAX_AGE_MS } ?: return null
        return scaled(freeFlowSeconds, factor.ratio)
    }

    private suspend fun fetchAlong(points: List<GeoPointData>): LiveTrafficTime? =
        withContext(Dispatchers.IO) {
            if (points.size < 2) return@withContext null
            try {
                val start = points.first()
                val end = points.last()
                val locations = String.format(
                    Locale.US, "%.6f,%.6f:%.6f,%.6f", start.lat, start.lng, end.lat, end.lng
                )
                val url = "https://api.tomtom.com/routing/1/calculateRoute/$locations/json" +
                    "?key=${URLEncoder.encode(apiKey, "UTF-8")}" +
                    "&traffic=true&routeRepresentation=summaryOnly&travelMode=car"
                val body = supportingPointsBody(points)
                    .toRequestBody("application/json".toMediaType())
                val request = Request.Builder().url(url).post(body).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.d("LiveTrafficTime", "TomTom routing HTTP ${response.code}")
                        return@withContext null
                    }
                    TomTomRouteSummaryParser.parse(response.body?.string().orEmpty())
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.d("LiveTrafficTime", "Live traffic time skipped: ${e.message}")
                null
            }
        }

    companion object {
        /** At most one TomTom routing lookup per destination this often (refreshes run every minute). */
        const val MIN_FETCH_INTERVAL_MS = 2 * 60 * 1000L
        /** A traffic factor older than this is too stale to reuse. */
        const val FACTOR_MAX_AGE_MS = 10 * 60 * 1000L
        /** Most route points sent to TomTom, enough to pin the route to the same roads. */
        const val MAX_SUPPORTING_POINTS = 150

        internal fun scaled(freeFlowSeconds: Long, ratio: Double): LiveTrafficTime {
            val travel = (freeFlowSeconds * ratio).toLong().coerceAtLeast(1L)
            return LiveTrafficTime(travel, (travel - freeFlowSeconds).coerceAtLeast(0L))
        }

        internal fun supportingPointsBody(points: List<GeoPointData>): String {
            val sampled = if (points.size <= MAX_SUPPORTING_POINTS) {
                points
            } else {
                val step = (points.size - 1).toDouble() / (MAX_SUPPORTING_POINTS - 1)
                (0 until MAX_SUPPORTING_POINTS).map { points[(it * step).toInt().coerceAtMost(points.lastIndex)] }
            }
            val arr = JSONArray()
            sampled.forEach { p ->
                arr.put(JSONObject().put("latitude", p.lat).put("longitude", p.lng))
            }
            return JSONObject().put("supportingPoints", arr).toString()
        }
    }
}

/** Reads the first route summary from a TomTom calculateRoute response. */
object TomTomRouteSummaryParser {
    fun parse(body: String): LiveTrafficTime? {
        if (body.isBlank()) return null
        val summary = JSONObject(body).optJSONArray("routes")?.optJSONObject(0)
            ?.optJSONObject("summary") ?: return null
        val travel = summary.optLong("travelTimeInSeconds", -1L)
        if (travel <= 0L) return null
        val delay = summary.optLong("trafficDelayInSeconds", 0L).coerceAtLeast(0L)
        return LiveTrafficTime(travel, delay)
    }
}
