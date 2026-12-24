package com.kudari.app.model

import com.kudari.app.navigation.RouteControls

/** Counts the alerts along a route, for the line that stands in for their icons before a drive. */
object RouteAlerts {
    /** How close to the route's line an alert on the map must be to be on it. */
    private const val ON_ROUTE_METERS = 60.0

    /**
     * Crashes, jams and hazards found on [route] when it was planned, plus the map's own markers and
     * driver reports that sit on it. Police stations are places, not alerts.
     */
    fun count(route: RouteOption, markers: List<OsmRoadMarker>, reports: List<RoadReport>): Int {
        val ids = route.trafficAlerts.mapTo(HashSet()) { it.id }
        markers.filter { it.type != RoadReportType.POLICE && it.id !in ids }
            .filter { RouteControls.isNear(route.points, it.lat, it.lng, ON_ROUTE_METERS) }
            .mapTo(ids) { it.id }
        reports.filter { RouteControls.isNear(route.points, it.lat, it.lng, ON_ROUTE_METERS) }
            .mapTo(ids) { "report_${it.id}" }
        return ids.size
    }

    /** "3 alerts on your route", or null when there are none. */
    fun label(count: Int): String? = when {
        count <= 0 -> null
        count == 1 -> "1 alert on your route"
        else -> "$count alerts on your route"
    }
}
