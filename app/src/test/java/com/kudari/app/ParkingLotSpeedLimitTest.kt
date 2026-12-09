package com.kudari.app

import com.kudari.app.data.TrafficAndRoutingService
import com.kudari.app.data.TrafficAndRoutingService.RoadWaySegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParkingLotSpeedLimitTest {

    // A 50 mph boulevard running east-west along lat 30.5000.
    private val boulevard = RoadWaySegment(
        wayId = 1L,
        name = "West Whitestone Boulevard",
        highwayClass = "primary",
        maxSpeedMph = 50,
        forwardSpeedMph = null,
        backwardSpeedMph = null,
        points = listOf(30.5000 to -97.8100, 30.5000 to -97.7900)
    )

    // A parking aisle about 25 m north of it, parallel to it.
    private val aisle = RoadWaySegment(
        wayId = 2L,
        name = null,
        highwayClass = "service",
        maxSpeedMph = null,
        forwardSpeedMph = null,
        backwardSpeedMph = null,
        points = listOf(30.50022 to -97.8010, 30.50022 to -97.7990)
    )

    // The lot outline, from about 12 m to 60 m north of the boulevard.
    private val lot = listOf(
        30.50011 to -97.8015,
        30.50011 to -97.7985,
        30.50054 to -97.7985,
        30.50054 to -97.8015,
        30.50011 to -97.8015
    )

    @Test
    fun `driving on a parking aisle shows no limit`() {
        val res = TrafficAndRoutingService.matchBestRoadSegment(
            30.50022, -97.8000, 90f, listOf(boulevard, aisle), 45
        )
        assertTrue(res!!.offRoad)
        assertFalse(res.fromRoadTag)
        assertEquals(TrafficAndRoutingService.PARKING_LOT_ESTIMATE_MPH, res.speedLimitMph)
    }

    @Test
    fun `parked inside a mapped lot shows no limit`() {
        // Between the boulevard and the aisle, stopped (no heading).
        val res = TrafficAndRoutingService.matchBestRoadSegment(
            30.50016, -97.8012, null, listOf(boulevard), 45, parkingAreas = listOf(lot)
        )
        assertTrue(res!!.offRoad)
        assertNull(res.roadName)
        assertEquals(15, res.speedLimitMph)
    }

    @Test
    fun `driving on the boulevard next to a lot keeps its limit`() {
        val res = TrafficAndRoutingService.matchBestRoadSegment(
            30.50002, -97.8000, 90f, listOf(boulevard, aisle), 45, parkingAreas = listOf(lot)
        )
        assertFalse(res!!.offRoad)
        assertEquals(50, res.speedLimitMph)
        assertEquals(1L, res.wayId)
    }

    @Test
    fun `passing a driveway that meets the road keeps the road's limit`() {
        val driveway = RoadWaySegment(
            wayId = 3L,
            name = null,
            highwayClass = "service",
            maxSpeedMph = null,
            forwardSpeedMph = null,
            backwardSpeedMph = null,
            points = listOf(30.5000 to -97.8000, 30.5003 to -97.8000)
        )
        val res = TrafficAndRoutingService.matchBestRoadSegment(
            30.50001, -97.80001, 90f, listOf(boulevard, driveway), 45
        )
        assertFalse(res!!.offRoad)
        assertEquals(50, res.speedLimitMph)
    }

    @Test
    fun `no road within reach is off road only when asked`() {
        val far = 30.5010 // about 110 m north
        assertNull(TrafficAndRoutingService.matchBestRoadSegment(far, -97.8000, null, listOf(boulevard), 45))
        val res = TrafficAndRoutingService.matchBestRoadSegment(
            far, -97.8000, null, listOf(boulevard), 45, offRoadWhenNoMatch = true
        )
        assertTrue(res!!.offRoad)
        assertNull(res.highwayClass)
        assertEquals(45, res.speedLimitMph)
    }

    @Test
    fun `point in polygon`() {
        assertTrue(TrafficAndRoutingService.pointInPolygon(30.5003, -97.8000, lot))
        assertFalse(TrafficAndRoutingService.pointInPolygon(30.5000, -97.8000, lot))
    }
}
