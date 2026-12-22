package com.kudari.app.data.roads

import com.kudari.app.data.garage.RoadTrace
import com.kudari.app.model.RoutePointSample
import com.kudari.app.speedlimit.RoadData
import com.kudari.app.speedlimit.RoadTile
import com.kudari.app.speedlimit.RoadTileStore
import com.kudari.app.speedlimit.RoadWay
import com.kudari.app.speedlimit.SpeedLimitTracker
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos

/** Which road each square of a drive's [RoadTrace] was on. */
class DriveRoads(
    /** An OpenStreetMap way id for each of the trace's cells, or 0 for none. */
    val wayByCell: LongArray,
    /** False when road data was missing for part of the drive, so it is worth trying again. */
    val complete: Boolean
)

/**
 * Finds the roads of a saved drive by running its route through the same map matching that picks
 * the speed limit while driving.
 */
object RoadMatcher {
    /** Typical phone GPS accuracy; saved routes don't keep the real one. */
    private const val ACCURACY_METERS = 12.0
    /** Below this the matcher ignores the heading, but a saved route always has one. */
    private const val MIN_SPEED_MPH = 5.0

    /** Crossing a road at more than this angle is not driving on it. */
    private const val MAX_ANGLE_DEGREES = 45.0
    private const val NO_ROAD = 0L

    class Result(val roads: DriveRoads, val ways: List<RoadWay>)

    /** [tile] gives the road data for a [RoadTileStore] tile key, or null when it can't be had. */
    suspend fun match(route: List<RoutePointSample>, trace: RoadTrace, tile: suspend (String) -> RoadTile?): Result {
        val lats = DoubleArray(route.size) { route[it].lat }
        val lngs = DoubleArray(route.size) { route[it].lng }
        val tracker = SpeedLimitTracker()
        val metersOnWay = HashMap<Long, HashMap<Long, Double>>()
        val ways = HashMap<Long, RoadWay>()
        var missing = false
        var key: String? = null
        var loaded: RoadTile? = null
        var byId: Map<Long, RoadWay> = emptyMap()
        var step = 0L
        RoadTrace.forEachStep(lats, lngs) { i, lat, lng, meters ->
            val here = RoadTileStore.tileKey(lat, lng)
            if (here != key) {
                key = here
                loaded = tile(here)
                byId = loaded?.ways?.associateBy { it.id }.orEmpty()
                if (loaded == null) missing = true
            }
            step++
            val roads = loaded
            var on = NO_ROAD
            if (roads != null) {
                val east = (lngs[i] - lngs[i - 1]) * cos(lat * PI / 180)
                val bearing = (Math.toDegrees(atan2(east, lats[i] - lats[i - 1])) + 360.0) % 360.0
                tracker.onFix(
                    lat = lat,
                    lng = lng,
                    speedMph = route[i].speedMph.coerceAtLeast(MIN_SPEED_MPH),
                    bearingDeg = bearing,
                    accuracyMeters = ACCURACY_METERS,
                    tiles = listOf(roads),
                    nowMs = step * 1000
                )
                val way = tracker.currentWayId?.let(byId::get)
                if (way != null) {
                    val angle = RoadData.angleDiff(bearing, RoadData.project(way, lat, lng).segBearingDeg)
                    if (minOf(angle, 180.0 - angle) <= MAX_ANGLE_DEGREES) {
                        ways[way.id] = way
                        on = way.id
                    }
                }
            }
            val onCell = metersOnWay.getOrPut(RoadTrace.cellAt(lat, lng)) { HashMap(2) }
            onCell[on] = (onCell[on] ?: 0.0) + meters
        }
        val wayByCell = LongArray(trace.cells.size) { c ->
            metersOnWay[trace.cells[c]]?.maxByOrNull { it.value }?.key ?: NO_ROAD
        }
        val used = wayByCell.toHashSet()
        return Result(DriveRoads(wayByCell, !missing), ways.values.filter { it.id in used })
    }
}
