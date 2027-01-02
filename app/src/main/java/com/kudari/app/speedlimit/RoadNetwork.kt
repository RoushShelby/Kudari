package com.kudari.app.speedlimit

import com.kudari.app.navigation.NearbyLights
import com.kudari.app.navigation.RoadControlNode
import com.kudari.app.navigation.RoadControlType
import com.kudari.app.navigation.RouteControls
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * One drivable OpenStreetMap way with what the speed limit system needs from it.
 * Limits are in mph; [maxForwardMph] and [maxBackwardMph] are the limits along and against the
 * direction the way is drawn in (from `maxspeed`, `maxspeed:forward` and `maxspeed:backward`).
 */
data class RoadWay(
    val id: Long,
    val highway: String,
    val name: String?,
    val ref: String?,
    /** 1 one way along the drawing direction, -1 one way against it, 0 both ways. */
    val oneway: Int,
    val maxForwardMph: Int?,
    val maxBackwardMph: Int?,
    val nodeIds: LongArray,
    val lats: DoubleArray,
    val lngs: DoubleArray
) {
    val firstNode: Long get() = nodeIds.firstOrNull() ?: -1L
    val lastNode: Long get() = nodeIds.lastOrNull() ?: -1L

    /** Posted limit for travel along ([forward] true) or against the drawing direction. */
    fun postedMph(forward: Boolean): Int? = if (forward) maxForwardMph else maxBackwardMph

    val hasAnyPosted: Boolean get() = maxForwardMph != null || maxBackwardMph != null

    override fun equals(other: Any?): Boolean = other is RoadWay && other.id == id
    override fun hashCode(): Int = id.hashCode()
}

/** Roads and traffic lights in one map tile, with an index from node id to the ways that use it. */
class RoadTile(
    val key: String,
    val ways: List<RoadWay>,
    val fetchedAtMs: Long,
    val lights: List<RoadControlNode> = emptyList(),
    /** Lights the map data has that are most likely not there (see [RoadData.isDoubtfulLight]). */
    val doubtfulLights: List<RoadControlNode> = emptyList()
) {
    private val waysByNode: Map<Long, List<RoadWay>> = HashMap<Long, MutableList<RoadWay>>().also { map ->
        for (w in ways) for (n in w.nodeIds) map.getOrPut(n) { ArrayList(2) }.add(w)
    }

    /** Ways that share at least one node with [way] (a junction or a continuation). */
    fun neighbours(way: RoadWay): List<RoadWay> {
        val out = LinkedHashSet<RoadWay>()
        for (n in way.nodeIds) waysByNode[n]?.forEach { if (it.id != way.id) out.add(it) }
        return out.toList()
    }

    fun connected(a: RoadWay, b: RoadWay): Boolean {
        if (a.id == b.id) return true
        val bNodes = b.nodeIds.toHashSet()
        return a.nodeIds.any { it in bNodes }
    }
}

/** Parsing of OpenStreetMap road data and its speed tags. Pure logic, unit tested. */
object RoadData {

    /** Road classes a car drives on (OSM `highway=*`). Parking aisles are service roads. */
    val DRIVABLE = setOf(
        "motorway", "motorway_link", "trunk", "trunk_link", "primary", "primary_link",
        "secondary", "secondary_link", "tertiary", "tertiary_link", "unclassified",
        "residential", "living_street", "service", "road"
    )

    /**
     * A `maxspeed` value in mph, or null when it isn't a number we can trust ("signals",
     * "variable", "none", conditional values). "45 mph" is mph; a bare number is km/h, as in OSM,
     * converted and rounded to the nearest 5 mph.
     */
    fun parseMaxspeedMph(raw: String?): Int? {
        val v = raw?.trim()?.lowercase(Locale.US) ?: return null
        if (v.isEmpty()) return null
        // "45 mph;35 mph" (lanes) or ranges: take the first value.
        val first = v.split(';', '|').first().trim()
        val mph = Regex("^(\\d{1,3})\\s*mph$").find(first)?.groupValues?.get(1)?.toIntOrNull()
        if (mph != null) return mph.takeIf { it in 5..90 }
        val kmh = Regex("^(\\d{1,3})(\\s*km/h)?$").find(first)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val converted = ((kmh / 1.609344) / 5.0).roundToInt() * 5
        return converted.takeIf { it in 5..90 }
    }

    /** Reads the saved or downloaded Overpass answer for one tile: its roads and its traffic lights. */
    fun parseTile(key: String, json: String, fetchedAtMs: Long): RoadTile {
        val elements = JSONObject(json).optJSONArray("elements") ?: JSONArray()
        val ways = ways(elements)
        val all = lights(elements)
        val crossings = signalCrossings(elements)
        val (doubtful, lights) = all.partition { isDoubtfulLight(it, key, all, crossings, ways) }
        return RoadTile(key, ways, fetchedAtMs, lights, doubtful)
    }

    /**
     * True for a light that is most likely a mapping mistake, such as a driveway's stop sign entered
     * as a light: it stands alone where a driveway meets one side of a divided road, while the other
     * side has no light and there is no crosswalk with signals. A real light there stops both sides.
     * Anything less clear counts as real, because hiding a real light is the worse mistake.
     */
    internal fun isDoubtfulLight(
        light: RoadControlNode,
        tileKey: String,
        lights: List<RoadControlNode>,
        signalCrossings: List<DoubleArray>,
        ways: List<RoadWay>
    ): Boolean {
        val here = ways.filter { light.id in it.nodeIds }
        val main = here.filter { it.highway != "service" }
        if (main.isEmpty() || main.size == here.size || main.any { it.oneway == 0 }) return false
        // Close to the tile's edge, the rest of the junction may be in the next tile.
        if (RoadTileStore.metersToEdge(tileKey, light.lat, light.lng) < JUNCTION_METERS) return false
        fun near(lat: Double, lng: Double) = NearbyLights.meters(light.lat, light.lng, lat, lng) <= JUNCTION_METERS
        if (lights.any { it.id != light.id && near(it.lat, it.lng) }) return false
        if (signalCrossings.any { near(it[0], it[1]) }) return false
        val travel = travelBearing(main.first(), light.lat, light.lng)
        return ways.any { other ->
            other.oneway != 0 && other.highway != "service" && main.none { it.id == other.id } &&
                sameRoad(other, main.first()) &&
                project(other, light.lat, light.lng).distanceMeters <= OTHER_SIDE_METERS &&
                angleDiff(travelBearing(other, light.lat, light.lng), travel) > 120.0
        }
    }

    /** Which way cars go on one-way [way] where it passes nearest to the point. */
    private fun travelBearing(way: RoadWay, lat: Double, lng: Double): Double {
        val drawn = project(way, lat, lng).segBearingDeg
        return if (way.oneway < 0) (drawn + 180.0) % 360.0 else drawn
    }

    private const val JUNCTION_METERS = 60.0
    private const val OTHER_SIDE_METERS = 40.0

    /** Where people cross at a signal, as latitude and longitude. */
    private fun signalCrossings(elements: JSONArray): List<DoubleArray> =
        (0 until elements.length()).mapNotNull { i ->
            val el = elements.optJSONObject(i)?.takeIf { it.optString("type") == "node" } ?: return@mapNotNull null
            if (el.optJSONObject("tags")?.optString("highway") != "crossing") return@mapNotNull null
            doubleArrayOf(el.optDouble("lat"), el.optDouble("lon"))
        }

    /** Parses an Overpass `out body geom` answer into drivable ways. Bad elements are skipped. */
    fun parseOverpassWays(json: String): List<RoadWay> =
        JSONObject(json).optJSONArray("elements")?.let(::ways).orEmpty()

    private fun lights(elements: JSONArray): List<RoadControlNode> {
        val out = ArrayList<RoadControlNode>()
        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            if (el.optString("type") != "node" || !el.has("lat") || !el.has("lon")) continue
            val tags = el.optJSONObject("tags") ?: continue
            if (tags.optString("highway") != "traffic_signals") continue
            if (!RouteControls.isJunctionLight(tags.optString("traffic_signals"))) continue
            out += RoadControlNode(el.optLong("id"), RoadControlType.TRAFFIC_LIGHT, el.optDouble("lat"), el.optDouble("lon"))
        }
        return out
    }

    private fun ways(elements: JSONArray): List<RoadWay> {
        val out = ArrayList<RoadWay>(elements.length())
        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            if (el.optString("type") != "way") continue
            val tags = el.optJSONObject("tags") ?: continue
            val highway = tags.optString("highway")
            if (highway !in DRIVABLE) continue
            val nodes = el.optJSONArray("nodes") ?: continue
            val geom = el.optJSONArray("geometry") ?: continue
            val n = minOf(nodes.length(), geom.length())
            if (n < 2) continue
            val ids = LongArray(n)
            val lats = DoubleArray(n)
            val lngs = DoubleArray(n)
            var ok = true
            for (k in 0 until n) {
                val g = geom.optJSONObject(k)
                if (g == null) { ok = false; break }
                ids[k] = nodes.optLong(k)
                lats[k] = g.optDouble("lat")
                lngs[k] = g.optDouble("lon")
            }
            if (!ok) continue
            out += wayFromTags(el.optLong("id"), tags::optString, ids, lats, lngs)
        }
        return out
    }

    /** Builds a [RoadWay] from its tags ([tag] returns "" for a missing key). */
    fun wayFromTags(
        id: Long,
        tag: (String) -> String,
        nodeIds: LongArray,
        lats: DoubleArray,
        lngs: DoubleArray
    ): RoadWay {
        val highway = tag("highway")
        val both = parseMaxspeedMph(tag("maxspeed"))
        val fwd = parseMaxspeedMph(tag("maxspeed:forward")) ?: both
        val bwd = parseMaxspeedMph(tag("maxspeed:backward")) ?: both
        val onewayTag = tag("oneway").lowercase(Locale.US)
        val oneway = when {
            onewayTag == "yes" || onewayTag == "true" || onewayTag == "1" -> 1
            onewayTag == "-1" || onewayTag == "reverse" -> -1
            onewayTag == "no" -> 0
            highway == "motorway" || highway == "motorway_link" || tag("junction") == "roundabout" -> 1
            else -> 0
        }
        return RoadWay(
            id = id,
            highway = highway,
            name = tag("name").ifBlank { null },
            ref = tag("ref").ifBlank { null },
            oneway = oneway,
            maxForwardMph = fwd,
            maxBackwardMph = bwd,
            nodeIds = nodeIds,
            lats = lats,
            lngs = lngs
        )
    }

    /**
     * What drivers can expect on a road with no posted limit in the data, by road class: US
     * statutory and typical values. Always shown as an estimate, never used to flag speeding.
     */
    fun estimateMph(highway: String): Int = when (highway) {
        "motorway" -> 70
        "trunk" -> 60
        "primary" -> 50
        "secondary" -> 45
        "tertiary" -> 40
        "motorway_link" -> 45
        "trunk_link", "primary_link" -> 40
        "secondary_link", "tertiary_link" -> 35
        "unclassified", "road" -> 35
        "residential" -> 30
        "living_street", "service" -> 15
        else -> 30
    }

    /** Same road for limit purposes: same name (ignoring "St"/"Street" style differences) or same ref. */
    fun sameRoad(a: RoadWay, b: RoadWay): Boolean {
        if (a.id == b.id) return true
        val an = a.name?.let(::normalizeName)
        val bn = b.name?.let(::normalizeName)
        if (!an.isNullOrEmpty() && an == bn) return true
        val ar = a.ref?.let(::normalizeName)
        val br = b.ref?.let(::normalizeName)
        return !ar.isNullOrEmpty() && ar == br
    }

    fun normalizeName(raw: String): String {
        var s = raw.lowercase(Locale.US).replace(Regex("[^a-z0-9 ]"), " ")
        val words = mapOf(
            "street" to "st", "road" to "rd", "avenue" to "ave", "boulevard" to "blvd", "drive" to "dr",
            "lane" to "ln", "parkway" to "pkwy", "highway" to "hwy", "north" to "n", "south" to "s",
            "east" to "e", "west" to "w", "farm to market" to "fm", "ranch to market" to "rm",
            "court" to "ct", "circle" to "cir", "trail" to "trl", "loop" to "lp"
        )
        for ((long, short) in words) s = s.replace(Regex("\\b$long\\b"), short)
        return s.replace(Regex("\\s+"), " ").trim()
    }

    // --- Geometry (flat-earth, fine for the few hundred meters involved) ---

    data class Projection(val segIndex: Int, val t: Double, val distanceMeters: Double, val segBearingDeg: Double)

    /** Nearest point of [way] to [lat],[lng]. */
    fun project(way: RoadWay, lat: Double, lng: Double): Projection = project(way.lats, way.lngs, lat, lng)

    /** Nearest point of the line through [lats],[lngs] to [lat],[lng]. */
    fun project(lats: DoubleArray, lngs: DoubleArray, lat: Double, lng: Double): Projection {
        val mPerLat = 111_320.0
        val mPerLng = (111_320.0 * cos(Math.toRadians(lat))).coerceAtLeast(1.0)
        var best = Projection(0, 0.0, Double.MAX_VALUE, 0.0)
        for (i in 0 until lats.size - 1) {
            val ax = (lngs[i] - lng) * mPerLng
            val ay = (lats[i] - lat) * mPerLat
            val bx = (lngs[i + 1] - lng) * mPerLng
            val by = (lats[i + 1] - lat) * mPerLat
            val dx = bx - ax
            val dy = by - ay
            val lenSq = dx * dx + dy * dy
            val t = if (lenSq > 1e-6) ((-ax * dx - ay * dy) / lenSq).coerceIn(0.0, 1.0) else 0.0
            val d = hypot(ax + t * dx, ay + t * dy)
            if (d < best.distanceMeters) {
                val bearing = (Math.toDegrees(atan2(dx, dy)) + 360.0) % 360.0
                best = Projection(i, t, d, bearing)
            }
        }
        return best
    }

    /** Smallest angle between two bearings, 0..180. */
    fun angleDiff(a: Double, b: Double): Double {
        val d = abs(((a - b) % 360.0 + 360.0) % 360.0)
        return if (d > 180.0) 360.0 - d else d
    }
}
