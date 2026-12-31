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
import com.kudari.app.navigation.OtherTurn
import com.kudari.app.navigation.OtherTurns
import com.kudari.app.navigation.PaceNoteGrader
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
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * Driving routes from the public OSRM server. Crowd road reports along each route add a delay,
 * and the fastest route is marked recommended. Split out of [TrafficAndRoutingService], which
 * still exposes the same `fetchBestRoutes` call.
 */
internal class OsrmRoutingProvider(private val client: OkHttpClient) {

    private companion object {
        /** FOSSGIS public Valhalla server: first choice with Avoid tolls, else the backup. */
        const val VALHALLA_ROUTE_URL = "https://valhalla1.openstreetmap.de/route"
        const val ROUTING_FAILED_MESSAGE =
            "Couldn't reach the route servers. Check your connection and try again."
        /** Reports are pinned up to about 80 m from the spot, so a little more than that. */
        const val CORRIDOR_RADIUS_M = 150.0
        /** An unnamed piece up to this long, inside one junction, doesn't end the road it interrupts. */
        const val UNNAMED_GAP_METERS = 150.0
        /** How far before and after a maneuver the route's direction is compared. */
        const val SHAPE_REACH_METERS = 40.0
        /** How far a road may point away from the car's direction and still be the one it is on. */
        const val HEADING_RANGE_DEG = 50
    }

    suspend fun fetchBestRoutes(
        originLat: Double,
        originLng: Double,
        destLat: Double,
        destLng: Double,
        activeReports: List<RoadReport> = emptyList(),
        viaPoints: List<GeoPointData> = emptyList(),
        avoidTolls: Boolean = false,
        liveIncidents: List<OsmRoadMarker> = emptyList(),
        liveTrafficTime: (suspend (slot: Int, points: List<GeoPointData>, freeFlowSeconds: Long) -> LiveTrafficTime?)? = null,
        /** Direction the car is driving in degrees, so the route starts on its road and its side of it. */
        originHeading: Int? = null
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

            val headed = baseUrl + osrmBearings(originHeading, waypoints.size)

            val routesArr: JSONArray
            var tollAvoidanceUnavailable = false
            if (avoidTolls) {
                // The public OSRM server does not honour exclude=toll, and its alternatives
                // all use the same tolled main road (e.g. 183A), so filtering them leaves
                // nothing toll-free. Ask Valhalla first: it routes around tolls and answers
                // in the same OSRM format. Fall back to OSRM, still checking for toll roads.
                val valhalla = executeValhalla(waypoints, viaPoints.isEmpty(), avoidTolls = true, originHeading)
                val excluded by lazy { executeOsrm("$headed&exclude=toll")?.optJSONArray("routes") }
                val plain by lazy { (executeOsrm(headed) ?: executeOsrm(baseUrl))?.optJSONArray("routes") }
                val tollFree = valhalla?.let { withoutTolls(it) }?.takeIf { it.length() > 0 }
                    ?: excluded?.let { withoutTolls(it) }?.takeIf { it.length() > 0 }
                    ?: plain?.let { withoutTolls(it) }?.takeIf { it.length() > 0 }
                if (tollFree != null) {
                    routesArr = tollFree
                } else {
                    tollAvoidanceUnavailable = true
                    routesArr = valhalla?.takeIf { it.length() > 0 } ?: excluded ?: plain
                        ?: return@withContext Result.failure(Exception(ROUTING_FAILED_MESSAGE))
                }
            } else {
                // The public OSRM server is busy or rate-limited at times. Try it twice,
                // then ask Valhalla, before telling the driver no route could be found. The second
                // try leaves the car's direction out, in case no mapped road here runs that way.
                routesArr = executeOsrm(headed)?.optJSONArray("routes")?.takeIf { it.length() > 0 }
                    ?: executeOsrm(baseUrl)?.optJSONArray("routes")?.takeIf { it.length() > 0 }
                    ?: executeValhalla(waypoints, viaPoints.isEmpty(), avoidTolls = false, originHeading)
                    ?: return@withContext Result.failure(Exception(ROUTING_FAILED_MESSAGE))
            }
            val options = mutableListOf<RouteOption>()
            for (i in 0 until routesArr.length()) {
                val route = routesArr.getJSONObject(i)
                val distMeters = route.optDouble("distance", 0.0)
                val baseDurationSec = route.optDouble("duration", 0.0).toLong()
                val pts = route.optJSONObject("geometry")?.let { parseGeoJsonPoints(it) }
                    ?: decodePolyline6(route.optString("geometry"))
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
                val base = if (live != null) "OpenStreetMap + TomTom live traffic" else "OpenStreetMap Live"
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

    /** OSRM's bearings option: the first waypoint within [HEADING_RANGE_DEG] of [heading], the rest free. */
    internal fun osrmBearings(heading: Int?, waypointCount: Int): String =
        if (heading == null) "" else "&bearings=${((heading % 360) + 360) % 360},$HEADING_RANGE_DEG" + ";".repeat(waypointCount - 1)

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

    /**
     * Routes from the FOSSGIS Valhalla server, in OSRM's JSON shape so the rest of the
     * parsing is shared. With [avoidTolls], use_tolls=0 makes Valhalla route around toll
     * roads whenever a toll-free way exists. Returns null if the server fails.
     */
    private fun executeValhalla(
        waypoints: List<Pair<Double, Double>>,
        wantAlternatives: Boolean,
        avoidTolls: Boolean,
        originHeading: Int? = null
    ): JSONArray? {
        val body = buildValhallaRequest(waypoints, wantAlternatives, avoidTolls, originHeading).toString()
        val request = Request.Builder()
            .url(VALHALLA_ROUTE_URL)
            .header("User-Agent", AppIdentity.USER_AGENT)
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    Log.d("TrafficRouting", "Valhalla HTTP ${response.code}: ${text.take(160)}")
                    return null
                }
                val json = JSONObject(text)
                if (json.optString("code") != "Ok") null
                else json.optJSONArray("routes")?.takeIf { it.length() > 0 }
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.d("TrafficRouting", "Valhalla request failed: ${e.message}")
            null
        }
    }

    /** The Valhalla request body: car costing (avoiding tolls if asked), answered as OSRM JSON. */
    internal fun buildValhallaRequest(
        waypoints: List<Pair<Double, Double>>,
        wantAlternatives: Boolean,
        avoidTolls: Boolean,
        originHeading: Int? = null
    ): JSONObject {
        val locations = JSONArray()
        waypoints.forEachIndexed { i, (lng, lat) ->
            val location = JSONObject().put("lat", lat).put("lon", lng).put("type", "break")
            if (i == 0 && originHeading != null) {
                location.put("heading", ((originHeading % 360) + 360) % 360).put("heading_tolerance", HEADING_RANGE_DEG)
            }
            locations.put(location)
        }
        return JSONObject()
            .put("locations", locations)
            .put("costing", "auto")
            .apply {
                if (avoidTolls) {
                    put("costing_options", JSONObject().put("auto", JSONObject().put("use_tolls", 0.0)))
                }
            }
            .put("format", "osrm")
            .put("shape_format", "geojson")
            .put("directions_options", JSONObject().put("language", "en-US"))
            .apply { if (wantAlternatives) put("alternates", 2) }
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
    internal fun parseManeuvers(legs: JSONArray?): List<RouteManeuver> {
        if (legs == null) return emptyList()
        val out = ArrayList<RouteManeuver>()
        var along = 0.0
        val shape = RouteShape()
        var road = RoadLabel(null, null)
        var unnamedMeters = 0.0
        var onFreeway = false
        for (l in 0 until legs.length()) {
            val leg = legs.optJSONObject(l) ?: continue
            val steps = leg.optJSONArray("steps") ?: continue
            val isLastLeg = l == legs.length() - 1
            // Side roads passed on the way to the next turn, found on the step that leads there.
            var otherTurns = emptyList<OtherTurn>()
            for (s in 0 until steps.length()) {
                val step = steps.optJSONObject(s) ?: continue
                val maneuver = step.optJSONObject("maneuver")
                val loc = maneuver?.optJSONArray("location")
                if (maneuver != null && loc != null && loc.length() >= 2) {
                    val type = maneuver.optString("type")
                    val name = step.optString("name").takeIf { it.isNotBlank() }
                    val ref = step.optString("ref").takeIf { it.isNotBlank() }
                    val roadName = roadTitle(name, ref)
                    val label = RoadLabel(name, ref)
                    val sameRoad = label.sameAs(road)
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
                                ?.replace(";", ", ")?.trim(),
                            otherTurns = otherTurns,
                            sameRoad = sameRoad,
                            fromFreeway = onFreeway
                        )
                    )
                    // A short piece with no name (inside a big junction) doesn't end the road.
                    if (!label.isEmpty) {
                        road = label
                        unnamedMeters = 0.0
                    } else {
                        unnamedMeters += step.optDouble("distance", 0.0)
                        if (unnamedMeters > UNNAMED_GAP_METERS) road = label
                    }
                }
                otherTurns = OtherTurns.beforeEndOf(step)
                onFreeway = endsOnFreeway(step)
                shape.add(parseGeoJsonPoints(step.optJSONObject("geometry")), along)
                along += step.optDouble("distance", 0.0)
            }
        }
        // A waypoint's "depart" step repeats the arrive point; drop departs after the first leg.
        return out.filterIndexed { idx, m -> !(m.type == "depart" && idx > 0) }
            .map { it.copy(routeAngleDeg = shape.angleAt(it.distanceFromStartMeters)) }
    }

    /**
     * The road as shown and read out loud. A road with several numbers has them as "US 183;TX 29"
     * in the map data: two are enough to recognize it.
     */
    private fun roadTitle(name: String?, ref: String?): String? {
        fun readable(text: String?): String? = text?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?.distinct()?.take(2)?.joinToString(", ")?.takeIf { it.isNotEmpty() }
        val road = readable(name)
        val number = readable(ref)
        return if (road != null && number != null && !road.contains(number)) "$road ($number)" else road ?: number
    }

    private fun endsOnFreeway(step: JSONObject): Boolean {
        val intersections = step.optJSONArray("intersections") ?: return false
        val classes = intersections.optJSONObject(intersections.length() - 1)?.optJSONArray("classes") ?: return false
        return (0 until classes.length()).any { classes.optString(it) == "motorway" }
    }

    /** A road's name and route numbers, to tell whether the route is still on it. */
    internal data class RoadLabel(val name: String?, val ref: String?) {
        val isEmpty: Boolean get() = name == null && ref == null
        private val refs: Set<String>
            get() = ref.orEmpty().split(';', ',', '/').map { it.lowercase().filter(Char::isLetterOrDigit) }
                .filter { it.isNotEmpty() }.toSet()

        fun sameAs(other: RoadLabel): Boolean =
            (name != null && name.equals(other.name, ignoreCase = true)) || refs.any { it in other.refs }
    }

    /** The route's points with their distance along it, to measure how far it really turns. */
    private class RouteShape {
        private val points = ArrayList<Pair<Double, GeoPointData>>()

        fun add(stepPoints: List<GeoPointData>, startMeters: Double) {
            var at = startMeters
            stepPoints.forEachIndexed { i, p ->
                if (i > 0) at += metersBetween(stepPoints[i - 1], p)
                points.add(at to p)
            }
        }

        fun angleAt(alongMeters: Double): Int? {
            val here = points.filter { abs(it.first - alongMeters) <= 1.0 }.minByOrNull { abs(it.first - alongMeters) } ?: return null
            val before = points.lastOrNull { it.first <= alongMeters - SHAPE_REACH_METERS } ?: return null
            val after = points.firstOrNull { it.first >= alongMeters + SHAPE_REACH_METERS } ?: return null
            return PaceNoteGrader.signedTurnAngle(bearing(before.second, here.second), bearing(here.second, after.second))
        }

        private fun bearing(a: GeoPointData, b: GeoPointData): Int {
            val east = (b.lng - a.lng) * cos(Math.toRadians(a.lat))
            return ((Math.toDegrees(atan2(east, b.lat - a.lat)) + 360.0) % 360.0).roundToInt()
        }

        private fun metersBetween(a: GeoPointData, b: GeoPointData): Double =
            GpsTelemetryManager.haversineMeters(a.lat, a.lng, b.lat, b.lng)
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

    /** Decodes a polyline6 string (Valhalla's default shape) into points. */
    internal fun decodePolyline6(encoded: String): List<GeoPointData> {
        val pts = mutableListOf<GeoPointData>()
        var index = 0
        var lat = 0L
        var lng = 0L
        while (index < encoded.length) {
            var result = 0L
            var shift = 0
            var b: Int
            do {
                if (index >= encoded.length) return pts
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f).toLong() shl shift)
                shift += 5
            } while (b >= 0x20)
            lat += if ((result and 1L) != 0L) (result shr 1).inv() else result shr 1
            result = 0L
            shift = 0
            do {
                if (index >= encoded.length) return pts
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f).toLong() shl shift)
                shift += 5
            } while (b >= 0x20)
            lng += if ((result and 1L) != 0L) (result shr 1).inv() else result shr 1
            pts.add(GeoPointData(lat = lat / 1e6, lng = lng / 1e6))
        }
        return pts
    }

    internal fun scoreCorridorReports(
        pts: List<GeoPointData>,
        activeReports: List<RoadReport>
    ): Pair<Int, Long> {
        var incidentPenaltySec = 0L
        var incidentCount = 0
        activeReports.forEach { report ->
            val type = RoadReportType.fromKey(report.reportType)
            val affectsFlow = type == RoadReportType.ACCIDENT ||
                type == RoadReportType.TRAFFIC_JAM ||
                type == RoadReportType.HAZARD
            if (affectsFlow && firstSegmentNear(pts, report.lat, report.lng) >= 0) {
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

    /**
     * The first piece of the route that passes within [CORRIDOR_RADIUS_M] of a spot, or -1. Measured
     * to the line itself: checking only some of its points left gaps on long trips, where a crash
     * between two of them was never announced.
     */
    private fun firstSegmentNear(pts: List<GeoPointData>, lat: Double, lng: Double): Int {
        val mPerLat = 111_320.0
        val mPerLng = (111_320.0 * kotlin.math.cos(Math.toRadians(lat))).coerceAtLeast(1.0)
        if (pts.size == 1) {
            val m = kotlin.math.hypot((pts[0].lng - lng) * mPerLng, (pts[0].lat - lat) * mPerLat)
            return if (m <= CORRIDOR_RADIUS_M) 0 else -1
        }
        for (i in 0 until pts.lastIndex) {
            val ay = (pts[i].lat - lat) * mPerLat
            val by = (pts[i + 1].lat - lat) * mPerLat
            // Most of a long route is nowhere near: skip it without the rest of the math.
            if (minOf(ay, by) > CORRIDOR_RADIUS_M || maxOf(ay, by) < -CORRIDOR_RADIUS_M) continue
            val ax = (pts[i].lng - lng) * mPerLng
            val bx = (pts[i + 1].lng - lng) * mPerLng
            if (minOf(ax, bx) > CORRIDOR_RADIUS_M || maxOf(ax, bx) < -CORRIDOR_RADIUS_M) continue
            val dx = bx - ax
            val dy = by - ay
            val lenSq = dx * dx + dy * dy
            val t = if (lenSq > 1e-6) ((-ax * dx - ay * dy) / lenSq).coerceIn(0.0, 1.0) else 0.0
            if (kotlin.math.hypot(ax + t * dx, ay + t * dy) <= CORRIDOR_RADIUS_M) return i
        }
        return -1
    }

    /** Live crashes, jams and hazards (TomTom) that sit on this route, in route order. */
    internal fun liveIncidentsAlong(
        pts: List<GeoPointData>,
        incidents: List<OsmRoadMarker>
    ): List<Pair<Int, OsmRoadMarker>> {
        if (incidents.isEmpty() || pts.isEmpty()) return emptyList()
        return incidents.mapNotNull { marker ->
            val affectsFlow = marker.type == RoadReportType.ACCIDENT ||
                marker.type == RoadReportType.TRAFFIC_JAM ||
                marker.type == RoadReportType.HAZARD
            if (!affectsFlow) return@mapNotNull null
            val idx = firstSegmentNear(pts, marker.lat, marker.lng)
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
}
