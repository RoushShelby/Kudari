package com.kudari.app.navigation

import com.kudari.app.data.GpsTelemetryManager
import com.kudari.app.model.GeoPointData

/**
 * Knows when the driver has got there, so directions go quiet while they look for a parking spot
 * instead of rerouting them back again and again. Fed every GPS fix while a route is followed.
 */
class ArrivalWatch {
    enum class State {
        /** Still on the way. */
        DRIVING,

        /** At the place: off the route is fine now. */
        ARRIVED,

        /** Parked there for a while and now driving off: the trip to this place is over. */
        LEFT
    }

    private var place: Pair<Double, Double>? = null
    private var arrived = false
    private var parkedMs = 0L
    private var lastSlowAtMs: Long? = null

    fun reset() {
        place = null
        arrived = false
        parkedMs = 0L
        lastSlowAtMs = null
    }

    /**
     * [remainingMeters] is what is left along the route, [offsetMeters] how far the car is from its
     * line and [routeEnd] where the line stops, which can be across a parking lot from the place itself.
     */
    fun onFix(
        point: GeoPointData,
        placeLat: Double,
        placeLng: Double,
        routeEnd: GeoPointData,
        remainingMeters: Double,
        offsetMeters: Double
    ): State {
        val here = placeLat to placeLng
        if (place != here) {
            reset()
            place = here
        }
        val away = minOf(
            GpsTelemetryManager.haversineMeters(point.lat, point.lng, placeLat, placeLng),
            GpsTelemetryManager.haversineMeters(point.lat, point.lng, routeEnd.lat, routeEnd.lng)
        )
        if (!arrived) {
            val onLine = offsetMeters < ON_ROUTE_METERS
            // Waiting at a light just short of the place, still on the route, isn't there yet.
            val there = if (onLine) remainingMeters < ROUTE_END_METERS else away < NEAR_METERS
            if (point.speedMph >= ARRIVE_BELOW_MPH || !there) return State.DRIVING
            arrived = true
        }

        if (point.speedMph <= PARKED_BELOW_MPH) {
            lastSlowAtMs?.let { parkedMs += (point.timestampMs - it).coerceAtLeast(0L) }
            lastSlowAtMs = point.timestampMs
        } else {
            lastSlowAtMs = null
        }

        // Nobody drives this fast in a parking lot, so a turn missed right by the place, or driving
        // past it slowly, gets directions back quickly.
        val gone = away > GONE_METERS || (away > NEAR_METERS && point.speedMph >= DRIVING_OFF_MPH)
        if (!gone) return State.ARRIVED
        val stayed = parkedMs >= PARKED_FOR_MS
        reset()
        return if (stayed) State.LEFT else State.DRIVING
    }

    companion object {
        /** Closer to the line than this counts as on the route. */
        const val ON_ROUTE_METERS = 25.0
        private const val ROUTE_END_METERS = 35.0
        private const val NEAR_METERS = 100.0
        private const val GONE_METERS = 300.0
        private const val ARRIVE_BELOW_MPH = 10.0
        private const val PARKED_BELOW_MPH = 3.0
        private const val DRIVING_OFF_MPH = 25.0
        private const val PARKED_FOR_MS = 120_000L
    }
}
