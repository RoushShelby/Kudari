package com.kudari.app.data

import com.kudari.app.model.GeoPointData
import com.kudari.app.model.OsmRoadMarker
import com.kudari.app.model.RoadReport
import com.kudari.app.model.RoadReportType
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test

class OsrmRoutingProviderTest {

    private val provider = OsrmRoutingProvider(OkHttpClient())
    private val route = (0..10).map { GeoPointData(lat = 35.0 + it * 0.001, lng = 139.0) }

    private fun report(type: RoadReportType, lat: Double) =
        RoadReport(reportType = type.name, lat = lat, lng = 139.0)

    @Test
    fun `reports on the route add their delay`() {
        val (count, penalty) = provider.scoreCorridorReports(
            route,
            listOf(report(RoadReportType.ACCIDENT, 35.003), report(RoadReportType.TRAFFIC_JAM, 35.007))
        )
        assertEquals(2, count)
        assertEquals(360L + 240L, penalty)
    }

    @Test
    fun `reports far from the route are ignored`() {
        val (count, penalty) = provider.scoreCorridorReports(route, listOf(report(RoadReportType.ACCIDENT, 36.0)))
        assertEquals(0, count)
        assertEquals(0L, penalty)
    }

    private fun live(id: String, type: RoadReportType, lat: Double, delay: Long = 0L) =
        OsmRoadMarker(id = id, type = type, label = "x", lat = lat, lng = 139.0, delaySeconds = delay)

    @Test
    fun `live incidents on the route are found in route order`() {
        val found = provider.liveIncidentsAlong(
            route,
            listOf(
                live("far", RoadReportType.ACCIDENT, 36.0),
                live("jam", RoadReportType.TRAFFIC_JAM, 35.008),
                live("crash", RoadReportType.ACCIDENT, 35.002),
                live("cam", RoadReportType.SPEED_CAMERA, 35.005)
            )
        )
        assertEquals(listOf("crash", "jam"), found.map { it.second.id })
    }

    @Test
    fun `live incident uses its reported delay, else a typical one`() {
        assertEquals(780L, provider.incidentPenaltySeconds(live("a", RoadReportType.ACCIDENT, 35.0, delay = 780L)))
        assertEquals(360L, provider.incidentPenaltySeconds(live("b", RoadReportType.ACCIDENT, 35.0)))
        assertEquals(240L, provider.incidentPenaltySeconds(live("c", RoadReportType.TRAFFIC_JAM, 35.0)))
    }

    @Test
    fun `long routes still catch incidents between sparse samples`() {
        // 100 km of points every 10 m: the old 40-sample check left 2.5 km gaps.
        val long = (0..10_000).map { GeoPointData(lat = 35.0 + it * 0.00009, lng = 139.0) }
        val found = provider.liveIncidentsAlong(long, listOf(live("mid", RoadReportType.ACCIDENT, 35.0 + 5_123 * 0.00009)))
        assertEquals(1, found.size)
    }

    @Test
    fun `a crash anywhere on a long route is found`() {
        // 300 km with a point every 30 m; every hundredth spot, halfway between two points.
        val long = (0..10_000).map { GeoPointData(lat = 30.0 + it * 0.00027, lng = 139.0) }
        val crashes = (0 until 10_000 step 100).map {
            live("c$it", RoadReportType.ACCIDENT, 30.0 + (it + 0.5) * 0.00027)
        }
        assertEquals(crashes.map { it.id }, provider.liveIncidentsAlong(long, crashes.reversed()).map { it.second.id })
    }

    @Test
    fun `a crash on a long straight piece is found`() {
        val straight = listOf(GeoPointData(lat = 35.0, lng = 139.0), GeoPointData(lat = 35.2, lng = 139.0))
        assertEquals(1, provider.liveIncidentsAlong(straight, listOf(live("mid", RoadReportType.ACCIDENT, 35.1))).size)
    }

    @Test
    fun `a crash a few blocks over is not on the route`() {
        // About 270 m east of it.
        val nearby = live("side", RoadReportType.ACCIDENT, 35.005).copy(lng = 139.003)
        assertEquals(0, provider.liveIncidentsAlong(route, listOf(nearby)).size)
        // A report is pinned a little off its road on purpose and still counts.
        val fuzzed = live("road", RoadReportType.ACCIDENT, 35.005).copy(lng = 139.0008)
        assertEquals(1, provider.liveIncidentsAlong(route, listOf(fuzzed)).size)
    }
}
