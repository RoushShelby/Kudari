package com.kudari.app.navigation

import com.kudari.app.model.GeoPointData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Runs with Robolectric for a working org.json, which plain unit tests only have as stubs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RouteControlsTest {
    // North for about 1,110 m, then right (east) for about 890 m. 0.0001 degrees of latitude is 11 m.
    private val corner = GeoPointData(30.01, -97.0)
    private val route = (0..100).map { GeoPointData(30.0 + it * 0.0001, -97.0) } +
        (1..100).map { GeoPointData(30.01, -97.0 + it * 0.0001) }
    private val turnAt = 1_112.0
    private val turn = RouteManeuver(corner.lat, corner.lng, "turn", "right", 0, 90, "Main Street", turnAt)

    private fun light(lat: Double, lng: Double, id: Long = 1L) = RoadControlNode(id, RoadControlType.TRAFFIC_LIGHT, lat, lng)

    private fun guidanceAt(along: Double, vararg nodes: RoadControlNode): PaceNoteGuidance {
        val tracker = RouteProgressTracker(route, listOf(turn))
        tracker.controls = RouteControls.along(route, nodes.toList())
        return tracker.guidanceAt(along, offRoute = false)!!
    }

    @Test fun onlyControlsOnTheRoadItselfCount() {
        val found = RouteControls.along(
            route,
            // On the route, 12 m down a crossing street, and further along the route.
            listOf(light(30.01, -96.995, 3), light(30.005, -96.99988, 2), light(30.005, -97.0, 1))
        )
        assertEquals(2, found.size)
        assertEquals(556.0, found[0].alongMeters, 2.0)
        assertTrue(found[1].alongMeters > turnAt)
    }

    @Test fun theLightAtTheTurnIsNamed() {
        val g = guidanceAt(900.0, light(30.0099, -97.0))
        assertEquals(RoadControlType.TRAFFIC_LIGHT, g.control)
        assertTrue(g.controlIsNext)
        // A light well before the turn isn't the turn's light.
        assertNull(guidanceAt(100.0, light(30.005, -97.0)).control)
    }

    @Test fun anEarlierLightHoldsBackAtTheLight() {
        val nodes = arrayOf(light(30.0075, -97.0, 1), light(30.0099, -97.0, 2))
        assertFalse(guidanceAt(700.0, *nodes).controlIsNext)
        // Past the first one, the next light is the turn's.
        assertTrue(guidanceAt(900.0, *nodes).controlIsNext)
    }

    @Test fun bothSidesOfADividedRoadAreOneJunction() {
        val found = RouteControls.along(route, listOf(light(30.005, -97.0, 1), light(30.0052, -97.0, 2), light(30.008, -97.0, 3)))
        assertEquals(3, found.size)
        assertEquals(2, RouteControls.perJunction(found).size)
    }

    private fun stopAnswer(direction: String?): String {
        val tag = direction?.let { ",\"direction\":\"$it\"" }.orEmpty()
        // The road is drawn north; the sign is node 2, about 11 m short of its north end.
        return """{"elements":[
            {"type":"node","id":2,"lat":30.0049,"lon":-97.0,"tags":{"highway":"stop"$tag}},
            {"type":"way","id":9,"nodes":[1,2,3],"tags":{"highway":"residential"},
             "geometry":[{"lat":30.0,"lon":-97.0},{"lat":30.0049,"lon":-97.0},{"lat":30.005,"lon":-97.0}]}]}"""
    }

    @Test fun stopSignsOnlyCountForTheTrafficTheyFace() {
        val northbound = route
        val southbound = route.take(101).reversed()
        // With no direction tag, the sign belongs to drivers reaching the near end of the road.
        for (answer in listOf(stopAnswer(null), stopAnswer("forward"))) {
            val nodes = RouteControls.parse(answer)
            assertEquals(1, RouteControls.along(northbound, nodes).size)
            assertEquals(0, RouteControls.along(southbound, nodes).size)
        }
        val facingSouth = RouteControls.parse(stopAnswer("backward"))
        assertEquals(0, RouteControls.along(northbound, facingSouth).size)
        assertEquals(1, RouteControls.along(southbound, facingSouth).size)
    }

    @Test fun rampMetersAreNotLights() {
        val json = """{"elements":[
            {"type":"node","id":1,"lat":30.0,"lon":-97.0,"tags":{"highway":"traffic_signals","traffic_signals":"ramp_meter"}},
            {"type":"node","id":2,"lat":30.0,"lon":-97.0,"tags":{"highway":"traffic_signals"}}]}"""
        assertEquals(listOf(2L), RouteControls.parse(json).map { it.id })
    }

    @Test fun aRefreshedRouteOnTheSameRoadNeedsNoNewLookup() {
        val corridor = RouteControls.simplify(route, 60_000.0)
        assertEquals(3, corridor.size)
        assertTrue(RouteControls.covers(corridor, route.drop(40), 1_200.0))
        val otherWay = route.take(101) + (1..100).map { GeoPointData(30.01, -97.0 - it * 0.0001) }
        assertFalse(RouteControls.covers(corridor, otherWay, 2_000.0))
    }
}
