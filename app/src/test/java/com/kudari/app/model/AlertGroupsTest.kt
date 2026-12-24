package com.kudari.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertGroupsTest {
    private fun marker(id: String, lat: Double, type: RoadReportType = RoadReportType.HAZARD, label: String = "Roadworks") =
        OsmRoadMarker(id, type, label, lat, -97.7)

    // Three within about 700 m, one 20 km away.
    private val markers = listOf(
        marker("a", 30.500),
        marker("b", 30.503),
        marker("crash", 30.506, RoadReportType.ACCIDENT, "Crash"),
        marker("far", 30.700)
    )

    @Test fun zoomedOutNearbyAlertsShareOneMarkerLedByTheCrash() {
        val groups = AlertGroups.of(markers, 10.0)
        assertEquals(listOf("crash" to 3, "far" to 1), groups.map { it.lead.id to it.count })
        assertTrue(groups[0].serious)
    }

    @Test fun zoomedInEveryAlertStandsAlone() {
        assertEquals(4, AlertGroups.of(markers, 16.0).size)
        // Far enough apart on screen at city level too.
        assertEquals(4, AlertGroups.of(markers, 14.0).size)
    }

    @Test fun noAlertIsLostAtAnyZoom() {
        for (zoom in 3..18) assertEquals(4, AlertGroups.of(markers, zoom.toDouble()).sumOf { it.count })
    }

    @Test fun closedRoadsAreSeriousButClosedLanesAreNot() {
        assertTrue(AlertGroups.isSerious(marker("r", 30.0, label = "Road Closed • FM 1460 (TomTom)")))
        assertTrue(!AlertGroups.isSerious(marker("l", 30.0, label = "Lane Closed • FM 1460 (TomTom)")))
    }
}
