package com.kudari.app

import com.kudari.app.model.NearbyAlerts
import com.kudari.app.model.OsmRoadMarker
import com.kudari.app.model.RoadReport
import com.kudari.app.model.RoadReportType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NearbyAlertsTest {

    private val here = 30.2672 to -97.7431

    @Test
    fun sortsNearestFirstAcrossReportsAndMarkers() {
        val reports = listOf(
            RoadReport(id = "far", reportType = RoadReportType.POLICE.name, lat = 30.30, lng = -97.7431),
            RoadReport(id = "near", reportType = RoadReportType.ACCIDENT.name, lat = 30.268, lng = -97.7431)
        )
        val markers = listOf(
            OsmRoadMarker(id = "cam", type = RoadReportType.SPEED_CAMERA, label = "Camera", lat = 30.28, lng = -97.7431)
        )
        val alerts = NearbyAlerts.build(reports, markers, here.first, here.second)
        assertEquals(listOf("rep_near", "osm_cam", "rep_far"), alerts.map { it.key })
        assertTrue(alerts.all { it.distanceMeters != null })
    }

    @Test
    fun withoutGpsKeepsReportsFirstAndHasNoDistance() {
        val reports = listOf(
            RoadReport(id = "a", confirmations = 1),
            RoadReport(id = "b", confirmations = 5)
        )
        val markers = listOf(OsmRoadMarker("m", RoadReportType.HAZARD, "", 1.0, 1.0))
        val alerts = NearbyAlerts.build(reports, markers, null, null)
        assertEquals(listOf("rep_b", "rep_a", "osm_m"), alerts.map { it.key })
        assertNull(alerts.first().distanceMeters)
        assertEquals("Hazard", alerts.last().title)
    }

    @Test
    fun skipsInactiveReportsAndCountsEveryType() {
        val reports = listOf(
            RoadReport(id = "x", reportType = RoadReportType.POLICE.name),
            RoadReport(id = "y", reportType = RoadReportType.POLICE.name, active = false)
        )
        val counts = NearbyAlerts.countsByType(NearbyAlerts.build(reports, emptyList(), null, null))
        assertEquals(RoadReportType.entries.size, counts.size)
        assertEquals(1, counts[RoadReportType.POLICE])
        assertEquals(0, counts[RoadReportType.HAZARD])
    }

    @Test
    fun distanceIsAboutOneKilometerPerHundredthDegreeLatitude() {
        val d = NearbyAlerts.distanceMeters(30.0, -97.0, 30.01, -97.0)
        assertTrue(d in 1100.0..1125.0)
    }
}
