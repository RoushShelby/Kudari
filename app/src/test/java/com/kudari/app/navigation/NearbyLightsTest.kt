package com.kudari.app.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NearbyLightsTest {
    private fun light(id: Long, lat: Double, lng: Double) = RoadControlNode(id, RoadControlType.TRAFFIC_LIGHT, lat, lng)

    /** A crossing of two divided roads, with a light on each of its four corners (about 30 m apart). */
    private val bigCrossing = listOf(
        light(1, 30.0000, -97.0000), light(2, 30.0000, -96.9997),
        light(3, 30.0003, -97.0000), light(4, 30.0003, -96.9997)
    )

    @Test fun oneIconPerJunctionInItsMiddle() {
        val found = NearbyLights.junctions(bigCrossing).single()
        assertEquals(30.00015, found.lat, 1e-6)
        assertEquals(-96.99985, found.lng, 1e-6)
    }

    @Test fun theNextBlockKeepsItsOwnLight() {
        // Downtown blocks are about 100 m.
        assertEquals(2, NearbyLights.junctions(listOf(light(1, 30.0, -97.0), light(2, 30.0009, -97.0))).size)
    }

    @Test fun loadingOrderAndTilesThatOverlapChangeNothing() {
        val lights = bigCrossing + light(9, 30.002, -97.0)
        assertEquals(NearbyLights.junctions(lights), NearbyLights.junctions(lights.reversed() + bigCrossing))
    }

    @Test fun stopSignsAreLeftOut() {
        assertTrue(NearbyLights.junctions(listOf(RoadControlNode(1, RoadControlType.STOP_SIGN, 30.0, -97.0))).isEmpty())
    }

    @Test fun aLightTheRouteShowsIsNotDrawnTwice() {
        val junctions = NearbyLights.junctions(bigCrossing + light(9, 30.002, -97.0))
        val onRoute = listOf(RouteControl(RoadControlType.TRAFFIC_LIGHT, 30.0, -97.0, 100.0))
        assertEquals(listOf(LightJunction(30.002, -97.0)), NearbyLights.notOnRoute(junctions, onRoute))
        // A stop sign on the route hides no light.
        val stop = listOf(RouteControl(RoadControlType.STOP_SIGN, 30.0, -97.0, 100.0))
        assertEquals(2, NearbyLights.notOnRoute(junctions, stop).size)
    }

    @Test fun reachShrinksCloserInAndWhenTilted() {
        val wide = NearbyLights.reachMeters(15.0, 30.0, tilted = false)
        assertEquals(2_690.0, wide, 20.0)
        assertTrue(NearbyLights.reachMeters(16.6, 30.0, tilted = false) < wide)
        assertTrue(NearbyLights.reachMeters(15.0, 30.0, tilted = true) < wide)
    }
}
