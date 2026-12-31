package com.kudari.app

import com.kudari.app.data.LiveTrafficTimeService
import com.kudari.app.data.TomTomIncidentParser
import com.kudari.app.data.TomTomRouteSummaryParser
import com.kudari.app.model.GeoPointData
import com.kudari.app.model.RoadReportType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// org.json is an Android class, so these tests need Robolectric's real implementation.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TomTomIncidentParserTest {

    private val sample = """
        {"incidents":[
          {"type":"Feature","geometry":{"type":"Point","coordinates":[-97.7431,30.2672]},
           "properties":{"id":"a1","iconCategory":1,"magnitudeOfDelay":3,"delay":780,
             "events":[{"description":"Accident"}],"from":"6th St","to":"7th St","roadNumbers":["I-35"]}},
          {"type":"Feature","geometry":{"type":"LineString","coordinates":[[-95.36,29.76],[-95.35,29.77]]},
           "properties":{"id":"j1","iconCategory":6,"magnitudeOfDelay":3,
             "events":[{"description":"Stationary traffic"}],"roadNumbers":["I-10"]}},
          {"type":"Feature","geometry":{"type":"LineString","coordinates":[[-96.8,32.78],[-96.79,32.79]]},
           "properties":{"id":"j2","iconCategory":6,"magnitudeOfDelay":1,"events":[]}},
          {"type":"Feature","geometry":{"type":"LineString","coordinates":[[-98.49,29.42],[-98.48,29.43]]},
           "properties":{"id":"c1","iconCategory":8,"magnitudeOfDelay":4,"from":"Loop 410"}}
        ]}
    """.trimIndent()

    @Test
    fun mapsIncidentsToExistingBadges() {
        val markers = TomTomIncidentParser.parse(sample)
        // The minor jam (magnitude 1) is left off the map.
        assertEquals(3, markers.size)

        val crash = markers[0]
        assertEquals("tomtom_a1", crash.id)
        assertEquals(RoadReportType.ACCIDENT, crash.type)
        assertEquals(30.2672, crash.lat, 1e-6)
        assertEquals(-97.7431, crash.lng, 1e-6)
        assertTrue(crash.label.startsWith("Crash • I-35"))
        assertTrue(crash.label.endsWith("(TomTom)"))
        // TomTom's own delay estimate is kept so the route ETA can use it.
        assertEquals(780L, crash.delaySeconds)

        val jam = markers[1]
        assertEquals(RoadReportType.TRAFFIC_JAM, jam.type)
        // Line incidents are pinned where they begin.
        assertEquals(29.76, jam.lat, 1e-6)
        assertEquals(-95.36, jam.lng, 1e-6)

        val closure = markers[2]
        assertEquals(RoadReportType.HAZARD, closure.type)
        assertTrue(closure.label.startsWith("Road Closed • Loop 410"))
        assertEquals(0L, closure.delaySeconds)
    }

    @Test
    fun readsLiveTrafficRouteSummary() {
        val body = """{"routes":[{"summary":{"lengthInMeters":9800,"travelTimeInSeconds":1500,
            "trafficDelayInSeconds":780}}]}"""
        val live = TomTomRouteSummaryParser.parse(body)!!
        assertEquals(1500L, live.travelTimeSeconds)
        assertEquals(780L, live.trafficDelaySeconds)
        assertNull(TomTomRouteSummaryParser.parse(""))
        assertNull(TomTomRouteSummaryParser.parse("{\"routes\":[]}"))
    }

    @Test
    fun supportingPointsAreCappedAndKeepBothEnds() {
        val pts = (0 until 1000).map { GeoPointData(lat = 30.0 + it * 1e-4, lng = -97.0) }
        val json = org.json.JSONObject(LiveTrafficTimeService.supportingPointsBody(pts))
        val arr = json.getJSONArray("supportingPoints")
        assertEquals(LiveTrafficTimeService.MAX_SUPPORTING_POINTS, arr.length())
        assertEquals(30.0, arr.getJSONObject(0).getDouble("latitude"), 1e-9)
        assertEquals(pts.last().lat, arr.getJSONObject(arr.length() - 1).getDouble("latitude"), 1e-9)
    }

    @Test
    fun handlesEmptyOrUnknownInput() {
        assertTrue(TomTomIncidentParser.parse("").isEmpty())
        assertTrue(TomTomIncidentParser.parse("{}").isEmpty())
        assertNull(TomTomIncidentParser.typeFor(0, 0))
        assertEquals(RoadReportType.HAZARD, TomTomIncidentParser.typeFor(14, 0))
    }

    @Test
    fun aBusyCityKeepsItsCrashesAndTheNearestRoadWork() {
        fun incident(id: String, category: Int, lat: Double) =
            """{"geometry":{"type":"Point","coordinates":[-97.7,$lat]},
                "properties":{"id":"$id","iconCategory":$category,"magnitudeOfDelay":3}}"""
        // Far road work first, as TomTom may list it, and the only crash last.
        val all = (100 downTo 1).map { incident("work$it", 9, 30.0 + it * 0.001) } + incident("crash", 1, 30.15)
        val markers = TomTomIncidentParser.parse("""{"incidents":[${all.joinToString(",")}]}""", nearLat = 30.0, nearLng = -97.7)
        assertEquals(TomTomIncidentParser.MAX_MARKERS, markers.size)
        assertEquals("tomtom_crash", markers.first().id)
        assertEquals("tomtom_work1", markers[1].id)
        assertTrue(markers.none { it.id == "tomtom_work100" })
    }
}
