package com.kudari.app

import com.kudari.app.data.TrafficAndRoutingService
import com.kudari.app.ui.components.recenterHeading
import com.kudari.app.ui.components.shortestBearingDelta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedLimitSourceAndRecenterTest {

    @Test
    fun `street names match across suffix abbreviations`() {
        assertTrue(TrafficAndRoutingService.sameStreet("Westinghouse Rd", "Westinghouse Road"))
        assertTrue(TrafficAndRoutingService.sameStreet("W Hero Way", "Hero Way"))
        assertTrue(TrafficAndRoutingService.sameStreet("FM-1460", "FM 1460"))
        assertTrue(TrafficAndRoutingService.sameStreet("Farm to Market Road 1460", "FM 1460"))
        assertFalse(TrafficAndRoutingService.sameStreet("University Blvd", "Westinghouse Road"))
    }

    @Test
    fun `tomtom answer matches the road by name or route number`() {
        // TomTom names the road differently but lists the route number.
        assertTrue(
            TrafficAndRoutingService.tomTomMatchesRoad("North A.W. Grimes Boulevard", listOf("FM-1460"), "FM 1460", "FM 1460")
        )
        assertTrue(
            TrafficAndRoutingService.tomTomMatchesRoad("Westinghouse Rd", emptyList(), "Westinghouse Road", "CR 111")
        )
        assertTrue(
            TrafficAndRoutingService.tomTomMatchesRoad("County Road 111", emptyList(), "Westinghouse Road", "CR 111")
        )
        // A nearby highway's answer is still rejected.
        assertFalse(
            TrafficAndRoutingService.tomTomMatchesRoad("SH-130", listOf("SH-130"), "Westinghouse Road", "CR 111")
        )
    }

    @Test
    fun `tomtom cache keeps each direction of a road piece apart`() {
        assertNotEquals(
            TrafficAndRoutingService.tomTomCacheKey(7L, true),
            TrafficAndRoutingService.tomTomCacheKey(7L, false)
        )
        assertEquals("7:x", TrafficAndRoutingService.tomTomCacheKey(7L, null))
    }

    @Test
    fun `matched road reports direction of travel and route number`() {
        val ways = listOf(
            TrafficAndRoutingService.RoadWaySegment(
                wayId = 1L,
                name = "Westinghouse Road",
                highwayClass = "secondary",
                maxSpeedMph = 35,
                forwardSpeedMph = null,
                backwardSpeedMph = null,
                points = listOf(30.5880 to -97.6600, 30.5880 to -97.6500),
                ref = "CR 111"
            )
        )
        val east = TrafficAndRoutingService.matchBestRoadSegment(30.5880, -97.6550, 90f, ways, 45)
        val west = TrafficAndRoutingService.matchBestRoadSegment(30.5880, -97.6550, 270f, ways, 45)
        val parked = TrafficAndRoutingService.matchBestRoadSegment(30.5880, -97.6550, null, ways, 45)
        assertEquals(true, east?.forward)
        assertEquals(false, west?.forward)
        assertNull(parked?.forward)
        assertEquals("CR 111", east?.roadRef)
    }

    @Test
    fun `recenter turns the short way to the car heading`() {
        assertEquals(20.0, shortestBearingDelta(350.0, 10.0), 1e-9)
        assertEquals(-20.0, shortestBearingDelta(10.0, 350.0), 1e-9)
        assertEquals(-90.0, shortestBearingDelta(180.0, 90.0), 1e-9)
        assertEquals(185.0, recenterHeading(null, 185.0, 0f)!!, 1e-9)
        assertEquals(90.0, recenterHeading(null, 0.0, 90f)!!, 1e-9)
        assertNull(recenterHeading(null, 0.0, 0f))
        // The last direction of travel wins over a parked phone's drifting heading.
        assertEquals(270.0, recenterHeading(270.0, 40.0, 40f)!!, 1e-9)
        assertEquals(0.0, recenterHeading(360.0, 40.0, 40f)!!, 1e-9)
    }
}
