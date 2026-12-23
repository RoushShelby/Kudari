package com.kudari.app.navigation

import com.kudari.app.model.CongestionLevel
import com.kudari.app.model.GeoPointData
import com.kudari.app.model.RouteOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteKeeperTest {
    // 0.001 degrees of latitude is about 111 m.
    private fun north(lng: Double, from: Double, to: Double): List<GeoPointData> {
        val n = Math.round((to - from) / 0.001).toInt()
        return (0..n).map { GeoPointData(from + it * 0.001, lng) }
    }

    private fun east(lat: Double, from: Double, to: Double): List<GeoPointData> {
        val n = Math.round((to - from) / 0.001).toInt()
        return (0..n).map { GeoPointData(lat, from + it * 0.001) }
    }

    private fun turn(at: Double) = RouteManeuver(30.05, -97.0, "turn", "right", 0, 90, "Main Street", at)

    private fun route(id: String, seconds: Long, points: List<GeoPointData>, maneuvers: List<RouteManeuver> = emptyList()) = RouteOption(
        id = id, name = id, distanceMeters = RouteProgressTracker(points, emptyList()).totalMeters, durationSeconds = seconds,
        trafficDelaySeconds = 0L, congestionLevel = CongestionLevel.CLEAR, points = points,
        recommended = true, sourceLabel = "test", maneuvers = maneuvers
    )

    // 5.6 km north, then 1.9 km east.
    private val points = north(-97.0, 30.0, 30.05) + east(30.05, -97.0, -96.98).drop(1)
    private val turnAt = 5_560.0
    private val current = route("osrm_0", 600, points, listOf(turn(turnAt)))

    /** The other way there: east first, then north. */
    private fun otherWay(seconds: Long, fromLat: Double = 30.02) =
        route("osrm_0", seconds, east(fromLat, -97.0, -96.98) + north(-96.98, fromLat, 30.05).drop(1))

    @Test fun aDifferentAnswerDoesNotChangeTheDirections() {
        val kept = RouteKeeper.afterRefresh(current, 2_224.0, 3_336.0, listOf(otherWay(400)), driverChose = false)!!
        assertEquals("followed", kept[0].id)
        assertEquals(turnAt - 2_224.0, kept[0].maneuvers.single().distanceFromStartMeters, 0.01)
        // The new idea is still on offer.
        assertEquals(2, kept.size)
        assertFalse(kept[1].recommended)
        // The next call is the same turn at the same place.
        val before = RouteProgressTracker(current.points, current.maneuvers).guidanceAt(2_500.0, false)!!
        val after = RouteProgressTracker(kept[0].points, kept[0].maneuvers).guidanceAt(276.0, false)!!
        assertEquals(before.note, after.note)
        assertEquals(before.distanceToTurnMeters, after.distanceToTurnMeters, 1.0)
        assertEquals(before.remainingMeters, after.remainingMeters, 1.0)
    }

    @Test fun theSameWayBringsNewTimes() {
        val fresh = route("osrm_0", 512, points.drop(20))
        val kept = RouteKeeper.afterRefresh(current, 2_224.0, 3_336.0, listOf(fresh), driverChose = false)!!
        assertEquals(1, kept.size)
        assertEquals(512L, kept[0].durationSeconds)
        assertEquals("osrm_0", kept[0].id)
        assertEquals(1, kept[0].maneuvers.size)
    }

    @Test fun aClearlyFasterWayIsTakenButNotNearATurn() {
        assertNull(RouteKeeper.afterRefresh(current, 2_224.0, 3_336.0, listOf(otherWay(200)), driverChose = false))
        assertEquals("followed", RouteKeeper.afterRefresh(current, 2_224.0, 300.0, listOf(otherWay(200)), driverChose = false)!![0].id)
        // The driver picked this one: never swapped.
        assertEquals("followed", RouteKeeper.afterRefresh(current, 2_224.0, 3_336.0, listOf(otherWay(200)), driverChose = true)!![0].id)
    }

    @Test fun aRouteStartingOnTheRoadBesideTheCarIsStillTheSameWay() {
        val drop = points.drop(20)
        assertTrue(RouteKeeper.sameWay(drop, listOf(GeoPointData(30.02, -96.9995)) + drop.drop(1)))
        assertFalse(RouteKeeper.sameWay(drop, otherWay(1).points))
    }

    @Test fun nothingLeftToFollow() {
        assertNull(RouteKeeper.afterRefresh(current, 9_000.0, null, listOf(otherWay(200)), driverChose = false))
    }

    @Test fun headingHoldsAtALightButNotAfterCreepingAway() {
        val heading = TravelHeading()
        val here = GeoPointData(30.0, -97.0)
        assertNull(heading.near(here))
        heading.onFix(here.copy(speedMph = 30.0, bearing = 88f))
        heading.onFix(here.copy(speedMph = 0.0, bearing = 200f))
        assertEquals(88, heading.near(here))
        assertNull(heading.near(GeoPointData(30.001, -97.0)))
    }
}
