package com.kudari.app.navigation

import com.kudari.app.data.GpsTelemetryManager
import com.kudari.app.model.GeoPointData
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot

/** What makes traffic stop at a junction, as mapped in OpenStreetMap. */
enum class RoadControlType(val spoken: String) {
    TRAFFIC_LIGHT("at the light"),
    STOP_SIGN("at the stop sign")
}

/** A traffic light or stop sign as OpenStreetMap has it, before it is matched to a route. */
data class RoadControlNode(
    val id: Long,
    val type: RoadControlType,
    val lat: Double,
    val lng: Double,
    /** Directions of travel (degrees from north) the sign faces, or null when it applies to any. */
    val headings: List<Double>? = null
)

/** A traffic light or stop sign the driver meets on a route, [alongMeters] from its start. */
data class RouteControl(
    val type: RoadControlType,
    val lat: Double,
    val lng: Double,
    val alongMeters: Double
)

/** Finds the lights and stop signs on a route and the ones its turns are made at. Pure logic. */
object RouteControls {
    /** Nodes sit exactly on the road's line; anything further off belongs to a crossing street. */
    private const val ON_ROUTE_METERS = 5.0
    /** Lights closer together than this are one junction (each side of a divided road has its own). */
    private const val SAME_JUNCTION_METERS = 60.0
    /** A stop sign this close to one end of its road only, faces drivers heading to that end. */
    private const val NEAR_ROAD_END_METERS = 40.0
    private const val HEADING_TOLERANCE_DEG = 60.0
    /** On the same road as a line already looked up: its signs were all within reach of that lookup. */
    private const val COVERED_METERS = 8.0
    private const val SAMPLE_METERS = 25.0
    /** New stretches closer together than this many samples are looked up as one. */
    private const val JOIN_SAMPLES = 8

    /** Lights that don't mark a junction where drivers turn. */
    private val IGNORED_SIGNALS = setOf("ramp_meter", "blinker", "emergency")

    /** True for a light that stops drivers at a junction, going by its `traffic_signals` tag. */
    fun isJunctionLight(signalsTag: String): Boolean = signalsTag !in IGNORED_SIGNALS

    /** Reads an Overpass answer with the control nodes, plus the roads the stop signs are on. */
    fun parse(json: String): List<RoadControlNode> {
        val elements = JSONObject(json).optJSONArray("elements") ?: return emptyList()
        val all = (0 until elements.length()).mapNotNull { elements.optJSONObject(it) }
        val roads = all.filter { it.optString("type") == "way" }
        return all.mapNotNull { el ->
            if (el.optString("type") != "node" || !el.has("lat") || !el.has("lon")) return@mapNotNull null
            val tags = el.optJSONObject("tags") ?: return@mapNotNull null
            val id = el.optLong("id")
            val lat = el.optDouble("lat")
            val lng = el.optDouble("lon")
            when (tags.optString("highway")) {
                "traffic_signals" ->
                    if (!isJunctionLight(tags.optString("traffic_signals"))) null
                    else RoadControlNode(id, RoadControlType.TRAFFIC_LIGHT, lat, lng)
                "stop" -> RoadControlNode(
                    id, RoadControlType.STOP_SIGN, lat, lng,
                    stopHeadings(id, tags.optString("direction"), roads)
                )
                else -> null
            }
        }.distinctBy { it.id }
    }

    /**
     * Which way drivers a stop sign is for are heading. From its `direction` tag when it has one;
     * otherwise a sign near one end of its road is for drivers heading to that end. Null (any
     * direction) when the data doesn't say.
     */
    private fun stopHeadings(nodeId: Long, direction: String, roads: List<JSONObject>): List<Double>? {
        val out = ArrayList<Double>()
        var found = false
        for (road in roads) {
            val nodes = road.optJSONArray("nodes") ?: continue
            val geometry = road.optJSONArray("geometry") ?: continue
            val n = minOf(nodes.length(), geometry.length())
            val at = (0 until n).firstOrNull { nodes.optLong(it) == nodeId } ?: continue
            // On the joint between two roads: the drawing directions may disagree, so don't guess.
            if (found || at == 0 || at == n - 1) return null
            found = true
            val pts = (0 until n).map { i ->
                val g = geometry.optJSONObject(i) ?: return null
                GeoPointData(lat = g.optDouble("lat"), lng = g.optDouble("lon"))
            }
            val forward = bearing(pts[at - 1], pts[at])
            val backward = bearing(pts[at + 1], pts[at])
            when (direction) {
                "forward" -> out += forward
                "backward" -> out += backward
                "both" -> return null
                else -> {
                    val toStart = length(pts.subList(0, at + 1))
                    val toEnd = length(pts.subList(at, n))
                    when {
                        toEnd <= NEAR_ROAD_END_METERS && toStart > NEAR_ROAD_END_METERS -> out += forward
                        toStart <= NEAR_ROAD_END_METERS && toEnd > NEAR_ROAD_END_METERS -> out += backward
                        else -> return null
                    }
                }
            }
        }
        return out.takeIf { it.isNotEmpty() }
    }

    /** The [nodes] a driver on [route] meets, in driving order. */
    fun along(route: List<GeoPointData>, nodes: List<RoadControlNode>): List<RouteControl> {
        if (route.size < 2 || nodes.isEmpty()) return emptyList()
        val cumulative = cumulativeMeters(route)
        return nodes.mapNotNull { node ->
            val spot = nearest(route, node.lat, node.lng) ?: return@mapNotNull null
            if (spot.offsetMeters > ON_ROUTE_METERS) return@mapNotNull null
            val a = route[spot.segment]
            val b = route[spot.segment + 1]
            if (node.headings != null) {
                val heading = bearing(a, b)
                if (node.headings.none { angleBetween(it, heading) <= HEADING_TOLERANCE_DEG }) return@mapNotNull null
            }
            val at = cumulative[spot.segment] + spot.t * (cumulative[spot.segment + 1] - cumulative[spot.segment])
            RouteControl(node.type, node.lat, node.lng, at)
        }.sortedBy { it.alongMeters }
    }

    /** True when a spot is within [withinMeters] of the route's line. */
    fun isNear(route: List<GeoPointData>, lat: Double, lng: Double, withinMeters: Double): Boolean =
        (nearest(route, lat, lng)?.offsetMeters ?: Double.MAX_VALUE) <= withinMeters

    /** One entry per junction: several lights of the same crossing count once. */
    fun perJunction(controls: List<RouteControl>): List<RouteControl> {
        val out = ArrayList<RouteControl>(controls.size)
        for (c in controls) {
            val last = out.lastOrNull { it.type == c.type }
            if (last == null || c.alongMeters - last.alongMeters > SAME_JUNCTION_METERS) out += c
        }
        return out
    }

    /** How far before a turn its light or stop sign can stand. */
    fun reachBefore(type: RoadControlType): Double = when (type) {
        RoadControlType.TRAFFIC_LIGHT -> 60.0
        RoadControlType.STOP_SIGN -> 35.0
    }

    /** The light or stop sign a turn [turnAlong] meters into the route is made at, if any. */
    fun atTurn(controls: List<RouteControl>, turnAlong: Double): RoadControlType? =
        RoadControlType.entries.firstOrNull { type ->
            val after = if (type == RoadControlType.TRAFFIC_LIGHT) 12.0 else 5.0
            controls.any { it.type == type && it.alongMeters in (turnAlong - reachBefore(type))..(turnAlong + after) }
        }

    /**
     * The stretches in the first [maxMeters] of [route] that none of the [corridors] already looked
     * up run along. After a reroute that is only the new part, so its answer comes quickly and no
     * sign on a short detour is skipped.
     */
    fun notCovered(corridors: List<List<GeoPointData>>, route: List<GeoPointData>, maxMeters: Double): List<List<GeoPointData>> {
        if (route.size < 2) return emptyList()
        val known = corridors.filter { it.size >= 2 }
        val hints = IntArray(known.size)
        fun covered(p: GeoPointData): Boolean = known.indices.any { c ->
            val line = known[c]
            fun near(i: Int) = segmentOffset(line[i], line[i + 1], p.lat, p.lng).first <= COVERED_METERS
            // The route usually carries on where the last point was.
            val hint = (hints[c]..minOf(hints[c] + 3, line.size - 2)).firstOrNull { near(it) }
                ?: (0..line.size - 2).firstOrNull { near(it) }
            if (hint != null) hints[c] = hint
            hint != null
        }

        val points = sampled(route, maxMeters, SAMPLE_METERS)
        val missing = BooleanArray(points.size) { !covered(points[it]) }
        val out = ArrayList<List<GeoPointData>>()
        var from = -1
        var to = -1
        for (i in points.indices) {
            if (!missing[i]) continue
            // A little to each side, so a sign right where the new part begins is included.
            val start = maxOf(0, i - 2)
            if (from >= 0 && start > to + JOIN_SAMPLES) {
                out += points.subList(from, to + 1)
                from = -1
            }
            if (from < 0) from = start
            to = minOf(points.lastIndex, i + 2)
        }
        if (from >= 0 && to > from) out += points.subList(from, to + 1)
        return out
    }

    /** The first [maxMeters] of [route] with extra points so none are more than [stepMeters] apart. */
    private fun sampled(route: List<GeoPointData>, maxMeters: Double, stepMeters: Double): List<GeoPointData> {
        val out = ArrayList<GeoPointData>()
        out += route.first()
        var along = 0.0
        for (i in 1 until route.size) {
            val a = route[i - 1]
            val b = route[i]
            val length = meters(a, b)
            if (length < 0.1) continue
            val steps = ceil(length / stepMeters).toInt()
            for (k in 1..steps) {
                val t = k / steps.toDouble()
                if (along + length * t > maxMeters && out.size >= 2) return out
                out += if (k == steps) b else GeoPointData(lat = a.lat + (b.lat - a.lat) * t, lng = a.lng + (b.lng - a.lng) * t)
            }
            along += length
        }
        return out
    }

    /**
     * The first [maxMeters] of a route with the points that don't change its shape by more than
     * [toleranceMeters] left out, and at most [maxPoints] of them: short enough to send in a query.
     */
    fun simplify(
        route: List<GeoPointData>,
        maxMeters: Double,
        toleranceMeters: Double = 6.0,
        maxPoints: Int = 600
    ): List<GeoPointData> {
        if (route.size < 2) return route
        val cumulative = cumulativeMeters(route)
        val end = cumulative.indexOfLast { it <= maxMeters }.coerceAtLeast(1)
        val keep = BooleanArray(end + 1)
        keep[0] = true
        keep[end] = true
        val todo = ArrayDeque<Pair<Int, Int>>()
        todo.addLast(0 to end)
        while (todo.isNotEmpty()) {
            val (from, to) = todo.removeLast()
            var worst = toleranceMeters
            var at = -1
            for (i in from + 1 until to) {
                val d = segmentOffset(route[from], route[to], route[i].lat, route[i].lng).first
                if (d > worst) {
                    worst = d
                    at = i
                }
            }
            if (at > 0) {
                keep[at] = true
                todo.addLast(from to at)
                todo.addLast(at to to)
            }
        }
        return (0..end).filter { keep[it] }.map { route[it] }.take(maxPoints)
    }

    fun length(points: List<GeoPointData>): Double = points.zipWithNext { a, b -> meters(a, b) }.sum()

    private data class Spot(val segment: Int, val t: Double, val offsetMeters: Double)

    private fun nearest(route: List<GeoPointData>, lat: Double, lng: Double): Spot? {
        var best: Spot? = null
        for (i in 0 until route.lastIndex) {
            val (d, t) = segmentOffset(route[i], route[i + 1], lat, lng)
            if (best == null || d < best.offsetMeters) best = Spot(i, t, d)
        }
        return best
    }

    /** Distance in meters from a point to the segment a-b, and how far along it (0..1) it is nearest. */
    private fun segmentOffset(a: GeoPointData, b: GeoPointData, lat: Double, lng: Double): Pair<Double, Double> {
        val mPerLat = 111_320.0
        val mPerLng = (111_320.0 * cos(Math.toRadians(lat))).coerceAtLeast(1.0)
        val ax = (a.lng - lng) * mPerLng
        val ay = (a.lat - lat) * mPerLat
        val dx = (b.lng - lng) * mPerLng - ax
        val dy = (b.lat - lat) * mPerLat - ay
        val lenSq = dx * dx + dy * dy
        val t = if (lenSq > 1e-6) ((-ax * dx - ay * dy) / lenSq).coerceIn(0.0, 1.0) else 0.0
        return hypot(ax + t * dx, ay + t * dy) to t
    }

    private fun cumulativeMeters(points: List<GeoPointData>): DoubleArray {
        val out = DoubleArray(points.size)
        for (i in 1 until points.size) out[i] = out[i - 1] + meters(points[i - 1], points[i])
        return out
    }

    private fun meters(a: GeoPointData, b: GeoPointData): Double =
        GpsTelemetryManager.haversineMeters(a.lat, a.lng, b.lat, b.lng)

    private fun bearing(a: GeoPointData, b: GeoPointData): Double {
        val dx = (b.lng - a.lng) * cos(Math.toRadians(a.lat))
        return (Math.toDegrees(atan2(dx, b.lat - a.lat)) + 360.0) % 360.0
    }

    private fun angleBetween(a: Double, b: Double): Double {
        val d = abs(a - b) % 360.0
        return if (d > 180.0) 360.0 - d else d
    }
}
