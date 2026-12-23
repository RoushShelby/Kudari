package com.kudari.app.navigation

import com.kudari.app.data.GpsTelemetryManager
import com.kudari.app.model.GeoPointData
import com.kudari.app.model.RouteOption
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Decides what a routine route refresh may change while the car is following a route.
 *
 * The router is asked again every minute for the time left. Its answer starts from wherever the car
 * is at that moment, and in the middle of a junction that can be the wrong road, or a different way
 * round than a minute ago. Taking every answer made the directions change on the driver at the
 * worst moment. So the route being followed stays, with its times brought up to date, and only a
 * clearly faster way replaces it, never close to a turn. A car that isn't on the route any more, such
 * as one parked in a lot just past a missed turn, takes the fresh one instead of being sent back.
 * Leaving the route for good is noticed elsewhere.
 */
object RouteKeeper {
    /** A new way has to save at least this much... */
    const val MIN_SAVING_SECONDS = 120L
    /** ...and this share of the time left. */
    const val MIN_SAVING_SHARE = 0.10
    /** No switching this close to the next turn. */
    const val NO_SWITCH_NEAR_TURN_METERS = 800.0
    /** Farther from the route than this and it isn't kept. Lanes and normal GPS drift stay well inside. */
    const val ON_ROUTE_METERS = 20.0
    /** Allowed on top of the GPS accuracy when that is poor. */
    private const val ACCURACY_MARGIN_METERS = 10.0
    /** The first stretch isn't compared: a fresh route can start on the road beside the car's. */
    private const val SKIP_START_METERS = 200.0
    private const val SAMPLE_EVERY_METERS = 100.0
    private const val SAME_ROAD_METERS = 35.0
    private const val SAME_SHARE = 0.95

    /**
     * The routes to show after a refresh, the one to follow first, or null to take [fresh] as it is.
     * [alongMeters] is how far along [current] the car is, and [driverChose] is true when the
     * driver picked this route over the suggested one. [offsetMeters] is how far the car is from
     * [current], by a fix good to [accuracyMeters].
     */
    fun afterRefresh(
        current: RouteOption,
        alongMeters: Double,
        metersToTurn: Double?,
        fresh: List<RouteOption>,
        driverChose: Boolean,
        offsetMeters: Double = 0.0,
        accuracyMeters: Float = 0f
    ): List<RouteOption>? {
        if (fresh.isNotEmpty() && offsetMeters > maxOf(ON_ROUTE_METERS, accuracyMeters + ACCURACY_MARGIN_METERS)) return null
        val left = remainingOf(current, alongMeters) ?: return null
        if (fresh.isEmpty()) return listOf(left)
        val same = fresh.firstOrNull { sameWay(left.points, it.points) }
        val updated = if (same == null) {
            left
        } else {
            left.copy(
                durationSeconds = same.durationSeconds,
                trafficDelaySeconds = same.trafficDelaySeconds,
                congestionLevel = same.congestionLevel,
                sourceLabel = same.sourceLabel,
                trafficAlerts = same.trafficAlerts
            )
        }
        val best = fresh.first()
        val saving = updated.durationSeconds - best.durationSeconds
        val clearlyFaster = best !== same && saving >= MIN_SAVING_SECONDS && saving >= updated.durationSeconds * MIN_SAVING_SHARE
        val nearTurn = metersToTurn != null && metersToTurn < NO_SWITCH_NEAR_TURN_METERS
        if (clearlyFaster && !nearTurn && !driverChose) return null
        val others = fresh.filter { it !== same }.map { it.copy(recommended = false) }
        // Its id must not clash with a fresh route's.
        return listOf(updated.copy(id = same?.id ?: "followed", recommended = true)) + others
    }

    /** What is left of [route] from [alongMeters] on, or null when too little is left to follow. */
    internal fun remainingOf(route: RouteOption, alongMeters: Double): RouteOption? {
        val points = route.points
        if (points.size < 2) return null
        var at = 0.0
        var total = 0.0
        val rest = ArrayList<GeoPointData>(points.size)
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            val length = GpsTelemetryManager.haversineMeters(a.lat, a.lng, b.lat, b.lng)
            total += length
            if (rest.isNotEmpty()) {
                rest += b
            } else if (total > alongMeters) {
                val t = if (length > 0.01) ((alongMeters - at) / length).coerceIn(0.0, 1.0) else 0.0
                rest += a.copy(lat = a.lat + (b.lat - a.lat) * t, lng = a.lng + (b.lng - a.lng) * t)
                rest += b
            }
            at = total
        }
        if (rest.size < 2 || total <= 0.0) return null
        val leftMeters = (total - alongMeters).coerceIn(0.0, total)
        val share = leftMeters / total
        return route.copy(
            points = rest,
            distanceMeters = leftMeters,
            durationSeconds = (route.durationSeconds * share).toLong(),
            // A turn just being made stays until the car is through it.
            maneuvers = RouteProgressTracker.snappedToRoute(points, route.maneuvers)
                .filter { it.distanceFromStartMeters > alongMeters - 10.0 }
                .map { it.copy(distanceFromStartMeters = it.distanceFromStartMeters - alongMeters) }
        )
    }

    /** True when [other] follows the same roads as [route], leaving out the first stretch. */
    internal fun sameWay(route: List<GeoPointData>, other: List<GeoPointData>): Boolean =
        covers(route, other) && covers(other, route)

    /** True when nearly all of [route] lies on [other]. */
    private fun covers(route: List<GeoPointData>, other: List<GeoPointData>): Boolean {
        if (route.size < 2 || other.size < 2) return false
        var sampled = 0
        var near = 0
        var along = 0.0
        var nextAt = SKIP_START_METERS
        // Both run the same way, so each search carries on from where the last one matched.
        var from = 0
        for (i in 1 until route.size) {
            val a = route[i - 1]
            val b = route[i]
            val length = GpsTelemetryManager.haversineMeters(a.lat, a.lng, b.lat, b.lng)
            while (length > 0.0 && nextAt <= along + length) {
                val t = (nextAt - along) / length
                val lat = a.lat + (b.lat - a.lat) * t
                val lng = a.lng + (b.lng - a.lng) * t
                val hit = (from until other.size - 1).firstOrNull { metersToSegment(lat, lng, other[it], other[it + 1]) <= SAME_ROAD_METERS }
                sampled++
                if (hit != null) {
                    near++
                    from = hit
                }
                nextAt += SAMPLE_EVERY_METERS
            }
            along += length
        }
        // Nothing left but the first stretch: the way there no longer differs.
        return sampled == 0 || near >= sampled * SAME_SHARE
    }

    private fun metersToSegment(lat: Double, lng: Double, a: GeoPointData, b: GeoPointData): Double {
        val perLat = 111_320.0
        val perLng = perLat * cos(Math.toRadians(lat))
        val ax = (a.lng - lng) * perLng
        val ay = (a.lat - lat) * perLat
        val dx = (b.lng - a.lng) * perLng
        val dy = (b.lat - a.lat) * perLat
        val lengthSq = dx * dx + dy * dy
        val t = if (lengthSq > 1e-6) ((-ax * dx - ay * dy) / lengthSq).coerceIn(0.0, 1.0) else 0.0
        return hypot(ax + t * dx, ay + t * dy)
    }
}

/**
 * Remembers which way the car was last really driving, for asking the router for a route that
 * starts in that direction. Holds through a stop, and is forgotten once the car has crept away.
 */
class TravelHeading {
    private var bearing: Float? = null
    private var at: GeoPointData? = null

    fun onFix(point: GeoPointData) {
        if (point.speedMph >= MIN_MPH && point.bearing > 0f) {
            bearing = point.bearing % 360f
            at = point
        }
    }

    /** The direction of travel at [point] in whole degrees, or null when it isn't known. */
    fun near(point: GeoPointData): Int? {
        val seen = at ?: return null
        if (GpsTelemetryManager.haversineMeters(seen.lat, seen.lng, point.lat, point.lng) > KEEP_METERS) return null
        return bearing?.toInt()
    }

    private companion object {
        /** Slower than this the GPS direction is noise. */
        const val MIN_MPH = 5.0
        const val KEEP_METERS = 30.0
    }
}
