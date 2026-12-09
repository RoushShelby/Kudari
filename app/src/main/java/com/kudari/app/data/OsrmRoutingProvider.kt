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
        avoidTolls: Boolean = false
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

                val (incidentCount, incidentPenaltySec) = scoreCorridorReports(pts, activeReports)
                val adjustedDurationSec = baseDurationSec + incidentPenaltySec
                val avgSpeedMs = if (adjustedDurationSec > 0L) distMeters / adjustedDurationSec else 12.0
                val congestion = when {
                    incidentPenaltySec >= 300L || avgSpeedMs < 7.5 -> CongestionLevel.HEAVY
                    incidentPenaltySec >= 90L || avgSpeedMs < 13.5 -> CongestionLevel.MODERATE
                    else -> CongestionLevel.CLEAR
                }
                val estDelaySec = incidentPenaltySec + when {
                    incidentPenaltySec > 0L -> 0L
                    congestion == CongestionLevel.HEAVY -> (baseDurationSec * 0.20).toLong()
                    congestion == CongestionLevel.MODERATE -> (baseDurationSec * 0.08).toLong()
                    else -> 0L
                }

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
                val sourceNote = if (incidentCount > 0) {
                    "OSM/OSRM + $incidentCount Crowd Alert${if (incidentCount == 1) "" else "s"}$tollNote"
                } else {
                    "OpenStreetMap / OSRM Live$tollNote"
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
                        tollAvoidanceUnavailable = avoidTolls && (tollAvoidanceUnavailable || usesTolls)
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
                            isWaypoint = type == "arrive" && !isLastLeg,
                            // Highway exits: the exit number and the sign text ("251", "Hester's Crossing").
                            exitNumber = step.optString("exits").takeIf { it.isNotBlank() }
                                ?.substringBefore(';')?.trim(),
                            destinations = step.optString("destinations").takeIf { it.isNotBlank() }
                                ?.replace(";", ", ")?.trim()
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
        val sampledPts = if (pts.size > 40) {
            val step = (pts.size / 40).coerceAtLeast(1)
            pts.filterIndexed { idx, _ -> idx % step == 0 }
        } else {
            pts
        }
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
}
