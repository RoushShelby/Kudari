package com.kudari.app.data

import com.kudari.app.model.GeoPointData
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
}
