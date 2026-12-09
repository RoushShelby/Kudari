package com.kudari.app.data

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import com.kudari.app.BuildConfig
import com.kudari.app.model.CongestionLevel
import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.model.GeoPointData
import com.kudari.app.model.MapPoiItem
import com.kudari.app.model.OsmRoadMarker
import com.kudari.app.model.PoiCategory
import com.kudari.app.model.RoadReport
import com.kudari.app.model.RoadReportType
import com.kudari.app.model.RouteOption
import com.kudari.app.model.RouteTrafficAlert
import com.kudari.app.navigation.RouteManeuver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Driving routes from the public OSRM server. Crowd road reports along each route add a delay,
 * and the fastest route is marked recommended. Split out of [TrafficAndRoutingService], which
 * still exposes the same `fetchBestRoutes` call.
 */
internal class OsrmRoutingProvider(private val client: OkHttpClient) {

    suspend fun fetchBestRoutes(
        originLat: Double,
        originLng: Double,
        destLat: Double,
        destLng: Double,
        activeReports: List<RoadReport> = emptyList(),
        viaPoints: List<GeoPointData> = emptyList(),
        avoidTolls: Boolean = false,
        liveIncidents: List<OsmRoadMarker> = emptyList(),
        liveTrafficTime: (suspend (slot: Int, points: List<GeoPointData>, freeFlowSeconds: Long) -> LiveTrafficTime?)? = null
    ): Result<List<RouteOption>> = withContext(Dispatchers.IO) {
        try {
            val waypoints = buildList {
                add(originLng to originLat)
                viaPoints.forEach { add(it.lng to it.lat) }
                add(destLng to destLat)
            }
            val coords = waypoints.joinToString(";") { (lng, lat) ->
                String.format(Locale.US, "%.6f,%.6f", lng, lat)
            }
            // OSRM only returns alternatives for plain A to B requests.
            val alternatives = if (viaPoints.isEmpty()) "true" else "false"
            val baseUrl =
                "https://router.project-osrm.org/route/v1/driving/$coords" +
                    "?overview=full&geometries=geojson&alternatives=$alternatives&steps=true&annotations=speed"

            val routesArr: JSONArray
            var tollAvoidanceUnavailable = false
            if (avoidTolls) {
                // The public server can reject or ignore exclude=toll, so check the routes it
                // sends back for toll roads instead of trusting the request alone.
                val excluded = executeOsrm("$baseUrl&exclude=toll")?.optJSONArray("routes")
                val plain by lazy { executeOsrm(baseUrl)?.optJSONArray("routes") }
                val tollFree = excluded?.let { withoutTolls(it) }?.takeIf { it.length() > 0 }
                    ?: plain?.let { withoutTolls(it) }?.takeIf { it.length() > 0 }
                if (tollFree != null) {
                    routesArr = tollFree
                } else {
                    tollAvoidanceUnavailable = true
                    routesArr = excluded ?: plain
                        ?: return@withContext Result.failure(Exception("OSRM routing failed"))
                }
            } else {
                val root = executeOsrm(baseUrl)
                    ?: return@withContext Result.failure(Exception("OSRM routing failed"))
                routesArr = root.optJSONArray("routes")
                    ?: return@withContext Result.success(emptyList())
            }
            val options = mutableListOf<RouteOption>()
            for (i in 0 until routesArr.length()) {
                val route = routesArr.getJSONObject(i)
                val distMeters = route.optDouble("distance", 0.0)
                val baseDurationSec = route.optDouble("duration", 0.0).toLong()
                val pts = parseGeoJsonPoints(route.optJSONObject("geometry"))
                val maneuvers = parseManeuvers(route.optJSONArray("legs"))

                val (crowdCount, crowdPenaltySec) = scoreCorridorReports(pts, activeReports)
                val liveAlerts = liveIncidentsAlong(pts, liveIncidents)
                val livePenaltySec = liveAlerts.sumOf { (_, marker) -> incidentPenaltySeconds(marker) }
                val incidentCount = crowdCount + liveAlerts.size
                // TomTom's live time already counts its own crashes and jams, so only Kudari's own
                // crowd reports are added on top. Without it, every alert adds its own delay.
                val live = liveTrafficTime?.invoke(i, pts, baseDurationSec)
                val adjustedDurationSec: Long
                val estDelaySec: Long
                if (live != null) {
                    adjustedDurationSec = live.travelTimeSeconds + crowdPenaltySec
                    estDelaySec = (adjustedDurationSec - baseDurationSec).coerceAtLeast(live.trafficDelaySeconds + crowdPenaltySec)
                } else {
                    val incidentPenaltySec = crowdPenaltySec + livePenaltySec
                    adjustedDurationSec = baseDurationSec + incidentPenaltySec
                    estDelaySec = incidentPenaltySec
                }
                val avgSpeedMs = if (adjustedDurationSec > 0L) distMeters / adjustedDurationSec else 12.0
                val congestion = when {
                    estDelaySec >= 300L || avgSpeedMs < 7.5 -> CongestionLevel.HEAVY
                    estDelaySec >= 90L || avgSpeedMs < 13.5 -> CongestionLevel.MODERATE
                    else -> CongestionLevel.CLEAR
                }
                val trafficAlerts = liveAlerts.map { (_, m) -> RouteTrafficAlert(m.id, m.type, m.label) }

                val label = when {
                    viaPoints.isNotEmpty() -> "Custom Stage Route"
                    i == 0 -> "OpenStreetMap Optimal Route"
                    else -> "Alternative Stage ${i + 1}"
                }
                val usesTolls = routeUsesTolls(route)
                val tollNote = when {
                    !avoidTolls -> ""
                    usesTolls -> " • Tolls could not be avoided"
                    else -> " • No tolls"
                }
                val base = if (live != null) "OSM/OSRM + TomTom live traffic" else "OpenStreetMap / OSRM"
                val sourceNote = if (incidentCount > 0) {
                    "$base + $incidentCount Traffic Alert${if (incidentCount == 1) "" else "s"}$tollNote"
                } else {
                    "$base$tollNote"
                }
                options.add(
                    RouteOption(
                        id = "osrm_$i",
                        name = label,
                        distanceMeters = distMeters,
                        durationSeconds = adjustedDurationSec,
                        trafficDelaySeconds = estDelaySec,
                        congestionLevel = congestion,
                        points = pts,
                        recommended = i == 0,
                        sourceLabel = sourceNote,
                        maneuvers = maneuvers,
                        tollAvoidanceUnavailable = avoidTolls && (tollAvoidanceUnavailable || usesTolls),
                        trafficAlerts = trafficAlerts
                    )
                )
            }
            val sorted = options.sortedBy { it.durationSeconds }
                .mapIndexed { idx, opt -> opt.copy(recommended = idx == 0) }
            Result.success(sorted)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w("TrafficRouting", "OSRM routing error: ${e.message}")
            Result.failure(e)
        }
    }

    /** Keeps only the routes that never touch a road OSRM classes as toll. */
    internal fun withoutTolls(routes: JSONArray): JSONArray {
        val out = JSONArray()
        for (i in 0 until routes.length()) {
            val route = routes.optJSONObject(i) ?: continue
            if (!routeUsesTolls(route)) out.put(route)
        }
        return out
    }

    /** True when any intersection on the route is on a road OSRM classes as toll. */
    internal fun routeUsesTolls(route: JSONObject): Boolean {
        val legs = route.optJSONArray("legs") ?: return false
        for (l in 0 until legs.length()) {
            val steps = legs.optJSONObject(l)?.optJSONArray("steps") ?: continue
            for (s in 0 until steps.length()) {
                val intersections = steps.optJSONObject(s)?.optJSONArray("intersections") ?: continue
                for (n in 0 until intersections.length()) {
                    val classes = intersections.optJSONObject(n)?.optJSONArray("classes") ?: continue
                    for (c in 0 until classes.length()) {
                        if (classes.optString(c) == "toll") return true
                    }
                }
            }
        }
        return false
    }

    private fun executeOsrm(url: String): JSONObject? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", AppIdentity.USER_AGENT)
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    Log.d("TrafficRouting", "OSRM HTTP ${response.code}: ${body.take(160)}")
                    return null
                }
                val json = JSONObject(body)
                if (json.optString("code") != "Ok") null else json
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.d("TrafficRouting", "OSRM request failed: ${e.message}")
            null
        }
    }

    /** Flattens OSRM legs/steps into maneuvers placed by distance along the whole route. */
    private fun parseManeuvers(legs: JSONArray?): List<RouteManeuver> {
        if (legs == null) return emptyList()
        val out = ArrayList<RouteManeuver>()
        var along = 0.0
        for (l in 0 until legs.length()) {
            val leg = legs.optJSONObject(l) ?: continue
            val steps = leg.optJSONArray("steps") ?: continue
            val isLastLeg = l == legs.length() - 1
            for (s in 0 until steps.length()) {
                val step = steps.optJSONObject(s) ?: continue
                val maneuver = step.optJSONObject("maneuver")
                val loc = maneuver?.optJSONArray("location")
                if (maneuver != null && loc != null && loc.length() >= 2) {
                    val type = maneuver.optString("type")
                    val name = step.optString("name").takeIf { it.isNotBlank() }
                    val ref = step.optString("ref").takeIf { it.isNotBlank() }
                    val roadName = when {
                        name != null && ref != null && !name.contains(ref) -> "$name ($ref)"
                        else -> name ?: ref
                    }
                    out.add(
                        RouteManeuver(
                            lat = loc.getDouble(1),
                            lng = loc.getDouble(0),
                            type = type,
                            modifier = maneuver.optString("modifier").takeIf { it.isNotBlank() },
                            bearingBefore = maneuver.optInt("bearing_before", 0),
                            bearingAfter = maneuver.optInt("bearing_after", 0),
                            roadName = roadName,
                            distanceFromStartMeters = along,
                            roundaboutExit = if (maneuver.has("exit")) maneuver.optInt("exit") else null,
                            isWaypoint = type == "arrive" && !isLastLeg
                        )
                    )
                }
                along += step.optDouble("distance", 0.0)
            }
        }
        // A waypoint's "depart" step repeats the arrive point; drop departs after the first leg.
        return out.filterIndexed { idx, m -> !(m.type == "depart" && idx > 0) }
    }

    private fun parseGeoJsonPoints(geom: JSONObject?): List<GeoPointData> {
        val coordsArr = geom?.optJSONArray("coordinates") ?: return emptyList()
        val pts = mutableListOf<GeoPointData>()
        for (c in 0 until coordsArr.length()) {
            val pair = coordsArr.getJSONArray(c)
            pts.add(
                GeoPointData(
                    lat = pair.getDouble(1),
                    lng = pair.getDouble(0)
                )
            )
        }
        return pts
    }

    internal fun scoreCorridorReports(
        pts: List<GeoPointData>,
        activeReports: List<RoadReport>
    ): Pair<Int, Long> {
        var incidentPenaltySec = 0L
        var incidentCount = 0
        val sampledPts = corridorSamples(pts)
        activeReports.forEach { report ->
            val type = RoadReportType.fromKey(report.reportType)
            val affectsFlow = type == RoadReportType.ACCIDENT ||
                type == RoadReportType.TRAFFIC_JAM ||
                type == RoadReportType.HAZARD
            if (affectsFlow && sampledPts.any { pt ->
                    GpsTelemetryManager.haversineMeters(pt.lat, pt.lng, report.lat, report.lng) <= 350.0
                }
            ) {
                incidentCount += 1
                incidentPenaltySec += when (type) {
                    RoadReportType.ACCIDENT -> 360L
                    RoadReportType.TRAFFIC_JAM -> 240L
                    else -> 90L
                }
            }
        }
        return incidentCount to incidentPenaltySec
    }

    /** Route points to test alerts against: dense enough that a 350 m radius doesn't skip roads. */
    private fun corridorSamples(pts: List<GeoPointData>): List<GeoPointData> =
        if (pts.size > MAX_CORRIDOR_SAMPLES) {
            val step = (pts.size / MAX_CORRIDOR_SAMPLES).coerceAtLeast(1)
            pts.filterIndexed { idx, _ -> idx % step == 0 || idx == pts.lastIndex }
        } else {
            pts
        }

    /** Live crashes, jams and hazards (TomTom) that sit on this route, in route order. */
    internal fun liveIncidentsAlong(
        pts: List<GeoPointData>,
        incidents: List<OsmRoadMarker>
    ): List<Pair<Int, OsmRoadMarker>> {
        if (incidents.isEmpty() || pts.isEmpty()) return emptyList()
        val sampled = corridorSamples(pts)
        return incidents.mapNotNull { marker ->
            val affectsFlow = marker.type == RoadReportType.ACCIDENT ||
                marker.type == RoadReportType.TRAFFIC_JAM ||
                marker.type == RoadReportType.HAZARD
            if (!affectsFlow) return@mapNotNull null
            val idx = sampled.indexOfFirst { pt ->
                GpsTelemetryManager.haversineMeters(pt.lat, pt.lng, marker.lat, marker.lng) <= CORRIDOR_RADIUS_M
            }
            if (idx < 0) null else idx to marker
        }.sortedBy { it.first }
    }

    /** Delay to add for one live incident: what TomTom reports, or a typical figure for its kind. */
    internal fun incidentPenaltySeconds(marker: OsmRoadMarker): Long {
        val typical = when (marker.type) {
            RoadReportType.ACCIDENT -> 360L
            RoadReportType.TRAFFIC_JAM -> 240L
            else -> 90L
        }
        return if (marker.delaySeconds > 0L) marker.delaySeconds else typical
    }

    private companion object {
        const val MAX_CORRIDOR_SAMPLES = 200
        const val CORRIDOR_RADIUS_M = 350.0
    }
}
