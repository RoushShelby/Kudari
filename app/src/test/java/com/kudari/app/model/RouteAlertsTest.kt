package com.kudari.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RouteAlertsTest {
    private val route = RouteOption(
        id = "r", name = "r", distanceMeters = 1_110.0, durationSeconds = 60L, trafficDelaySeconds = 0L,
        congestionLevel = CongestionLevel.CLEAR,
        points = listOf(GeoPointData(30.0, -97.0), GeoPointData(30.01, -97.0)),
        recommended = true, sourceLabel = "",
        trafficAlerts = listOf(RouteTrafficAlert("crash", RoadReportType.ACCIDENT, "Crash"))
    )

    private fun marker(id: String, type: RoadReportType, lng: Double = -97.0) = OsmRoadMarker(id, type, id, 30.005, lng)

    @Test fun eachAlertOnTheRouteCountsOnce() {
        val markers = listOf(
            marker("crash", RoadReportType.ACCIDENT), // Already found when the route was planned.
            marker("roadwork", RoadReportType.HAZARD),
            marker("station", RoadReportType.POLICE),
            marker("elsewhere", RoadReportType.HAZARD, lng = -96.99)
        )
        val reports = listOf(RoadReport(id = "a", lat = 30.002, lng = -97.0), RoadReport(id = "b", lat = 31.0, lng = -97.0))
        assertEquals(3, RouteAlerts.count(route, markers, reports))
    }

    @Test fun labelReadsNaturally() {
        assertNull(RouteAlerts.label(0))
        assertEquals("1 alert on your route", RouteAlerts.label(1))
        assertEquals("4 alerts on your route", RouteAlerts.label(4))
    }
}
