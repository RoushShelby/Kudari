package com.kudari.app

import com.kudari.app.data.KnownSpeedLimits
import com.kudari.app.data.SpeedLimitResult
import com.kudari.app.data.TrafficAndRoutingService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedLimitPlausibilityTest {

    @Test
    fun `main roads never take a 15 mph limit`() {
        assertFalse(TrafficAndRoutingService.isPlausibleLimit(15, "secondary"))
        assertFalse(TrafficAndRoutingService.isPlausibleLimit(15, "primary"))
        assertFalse(TrafficAndRoutingService.isPlausibleLimit(15, "tertiary"))
        assertTrue(TrafficAndRoutingService.isPlausibleLimit(40, "secondary"))
        assertTrue(TrafficAndRoutingService.isPlausibleLimit(20, "tertiary"))
        assertTrue(TrafficAndRoutingService.isPlausibleLimit(10, "living_street"))
    }

    @Test
    fun `an implausible tag on a main road falls back to the road-type estimate`() {
        val ways = listOf(
            TrafficAndRoutingService.RoadWaySegment(
                wayId = 1L,
                name = "North Lakeline Boulevard",
                highwayClass = "secondary",
                maxSpeedMph = 15,
                forwardSpeedMph = null,
                backwardSpeedMph = null,
                points = listOf(30.5800 to -97.8000, 30.5900 to -97.8000)
            )
        )
        val res = TrafficAndRoutingService.matchBestRoadSegment(30.5850, -97.8000, 0f, ways, 45)
        assertEquals(false, res?.fromRoadTag)
        assertEquals(45, res?.speedLimitMph)
    }

    @Test
    fun `a 15 mph limit is never learned for a main road`() {
        val store = KnownSpeedLimits()
        store.remember(
            SpeedLimitResult(15, "North Lakeline Boulevard", true, wayId = 1L, highwayClass = "secondary", forward = true),
            30.58, -97.80, 0f, 0L
        )
        assertEquals(0, store.size())
        assertNull(store.forWay(1L, true))
    }
}
