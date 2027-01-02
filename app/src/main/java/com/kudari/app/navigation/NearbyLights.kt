package com.kudari.app.navigation

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow

/** One signed junction on the map, in the middle of its traffic lights. */
data class LightJunction(val lat: Double, val lng: Double)

/** The traffic lights around the car, route or not, as the map shows them. Pure logic. */
object NearbyLights {
    /** Lights this close to the middle of a junction belong to it (as in [RouteControls.perJunction]). */
    private const val SAME_JUNCTION_METERS = 60.0
    private const val METERS_PER_DEGREE = 111_320.0

    /** Zoomed out further than this the icons of a downtown would bury its streets, so none are drawn. */
    const val MIN_ZOOM = 15.5

    /**
     * One entry per junction. OpenStreetMap has a light on every arm of a big one, which would pile
     * up on the map. The order [lights] come in makes no difference, so icons hold still when more
     * roads load.
     */
    fun junctions(lights: List<RoadControlNode>): List<LightJunction> {
        class Open(var lat: Double, var lng: Double, var count: Int = 1)

        // South to north, so only the last few junctions can still be in reach.
        val open = ArrayList<Open>()
        val sorted = lights.filter { it.type == RoadControlType.TRAFFIC_LIGHT }
            .distinctBy { it.id }
            .sortedWith(compareBy({ it.lat }, { it.id }))
        var first = 0
        for (light in sorted) {
            while (first < open.size && (light.lat - open[first].lat) * METERS_PER_DEGREE > 2 * SAME_JUNCTION_METERS) first++
            var best: Open? = null
            var bestMeters = SAME_JUNCTION_METERS
            for (i in first until open.size) {
                val meters = meters(open[i].lat, open[i].lng, light.lat, light.lng)
                if (meters <= bestMeters) {
                    best = open[i]
                    bestMeters = meters
                }
            }
            if (best == null) {
                open += Open(light.lat, light.lng)
            } else {
                best.count++
                best.lat += (light.lat - best.lat) / best.count
                best.lng += (light.lng - best.lng) / best.count
            }
        }
        return open.map { LightJunction(it.lat, it.lng) }
    }

    /** The [junctions] a route doesn't already show a light for, so none is drawn twice. */
    fun notOnRoute(junctions: List<LightJunction>, route: List<RouteControl>): List<LightJunction> {
        val shown = route.filter { it.type == RoadControlType.TRAFFIC_LIGHT }
        if (shown.isEmpty()) return junctions
        return junctions.filter { j -> shown.none { meters(j.lat, j.lng, it.lat, it.lng) <= SAME_JUNCTION_METERS } }
    }

    /** The [controls] of a route without the [doubtful] lights, which the map data most likely has wrong. */
    fun withoutDoubtful(controls: List<RouteControl>, doubtful: List<RoadControlNode>): List<RouteControl> {
        if (doubtful.isEmpty()) return controls
        return controls.filterNot { c ->
            c.type == RoadControlType.TRAFFIC_LIGHT && doubtful.any { meters(c.lat, c.lng, it.lat, it.lng) < 2.0 }
        }
    }

    /**
     * How far from the middle of the map lights are drawn, in meters: about a screen's length. Less in
     * the [tilted] view, where distant ones would crowd together at the top of the screen.
     */
    fun reachMeters(zoom: Double, lat: Double, tilted: Boolean): Double {
        val metersPerDp = 40_075_017.0 * cos(Math.toRadians(lat)) / (256.0 * 2.0.pow(zoom))
        return metersPerDp * (if (tilted) 400.0 else 650.0)
    }

    /** Distance on the ground, exact enough over the few kilometers around a car. */
    fun meters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double =
        hypot((lat2 - lat1) * METERS_PER_DEGREE, (lng2 - lng1) * METERS_PER_DEGREE * cos(Math.toRadians(lat1)))
}
