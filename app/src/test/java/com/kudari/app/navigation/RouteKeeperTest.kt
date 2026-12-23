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
        assertEquals(turnAt - 2_224.0, kept[0].maneuvers.single().distanceFromStartMeters, 1.0)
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

    @Test fun aCarParkedJustPastAMissedTurnIsNotSentBack() {
        // The turn was missed: the car drove straight on into a lot and stopped 42 m past it.
        val tracker = RouteProgressTracker(points, listOf(turn(turnAt)))
        tracker.match(30.0499, -97.0)
        val parked = GeoPointData(30.05 + 42.0 / 111_320.0, -97.0, speedMph = 0.0)
        val match = tracker.match(parked.lat, parked.lng)!!
        // Too close to count as off the route...
        assertFalse(tracker.hasLeft(match, parked, 5f))
        assertEquals(42.0, match.offsetMeters, 1.0)
        // ...but the refresh doesn't hold on to the turn behind the car.
        val fresh = listOf(otherWay(900, fromLat = 30.05))
        assertNull(RouteKeeper.afterRefresh(current, match.alongMeters, 0.0, fresh, driverChose = false, match.offsetMeters, 5f))
        assertNull(RouteKeeper.afterRefresh(current, match.alongMeters, 0.0, fresh, driverChose = true, match.offsetMeters, 5f))
        // With no fresh route to use, the old one stays.
        assertEquals(1, RouteKeeper.afterRefresh(current, 100.0, 0.0, emptyList(), driverChose = false, match.offsetMeters, 5f)!!.size)
    }

    @Test fun lanesAndGpsDriftDoNotDropTheRoute() {
        fun kept(offset: Double, accuracy: Float) =
            RouteKeeper.afterRefresh(current, 2_224.0, 3_336.0, listOf(otherWay(400)), driverChose = false, offset, accuracy) != null
        // The far lane of a wide road.
        assertTrue(kept(15.0, 5f))
        // Poor GPS between tall buildings.
        assertTrue(kept(32.0, 25f))
        assertFalse(kept(32.0, 5f))
        assertFalse(kept(40.0, 25f))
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

    @Test fun theCountdownEndsAtTheTurnWhenTheRouterMeasuresDifferently() {
        // The router put the turn 60 m too far along; the line has it at 5,560 m.
        val tracker = RouteProgressTracker(points, listOf(turn(5_620.0)))
        assertEquals(60.0, tracker.guidanceAt(5_500.0, false)!!.distanceToTurnMeters, 2.0)
        assertNull(tracker.guidanceAt(5_580.0, false))
        val kept = RouteKeeper.remainingOf(current.copy(maneuvers = listOf(turn(5_620.0))), 3_000.0)!!
        assertEquals(2_560.0, kept.maneuvers.single().distanceFromStartMeters, 2.0)
    }

    @Test fun turningOffTheRouteIsNoticedBeforeTheCarIsFarAway() {
        val tracker = RouteProgressTracker(points, listOf(turn(turnAt)))
        // 25 m west of the northbound road.
        val beside = GeoPointData(30.0205, -97.00026, speedMph = 20.0, bearing = 270f)
        val match = tracker.match(beside.lat, beside.lng)!!
        assertEquals(0.0, match.routeBearingDeg, 0.5)
        assertTrue(tracker.hasLeft(match, beside, 5f))
        // Same spot, still driving north: GPS drift.
        assertFalse(tracker.hasLeft(match, beside.copy(bearing = 355f), 5f))
        // Stopped, the direction says nothing.
        assertFalse(tracker.hasLeft(match, beside.copy(speedMph = 0.0), 5f))
    }

    @Test fun onARoadDrivenTwiceTheCarStaysOnTheRightPass() {
        // 2 km north, and back south on the other side of the same road, 12 m to the west.
        val north = (0..20).map { GeoPointData(30.0 + it * 0.0009, -97.0) }
        val both = north + north.asReversed().map { it.copy(lng = -97.000125) }
        val tracker = RouteProgressTracker(both, emptyList())
        // GPS puts the car nearer the way back, but it is driving north.
        val out = GeoPointData(30.009, -97.0001, speedMph = 40.0, bearing = 1f)
        val match = tracker.match(out)!!
        assertEquals(1_000.0, match.alongMeters, 20.0)
        assertFalse(tracker.hasLeft(match, out, 5f))
        // On the way back it is the other pass, even when GPS puts the car nearer the way out.
        for (step in 11..29) tracker.match(both[step].copy(speedMph = 40.0, bearing = if (step <= 20) 1f else 180f))
        val back = tracker.match(GeoPointData(30.009, -97.00003, speedMph = 40.0, bearing = 180f))!!
        assertEquals(3_000.0, back.alongMeters, 40.0)
    }

    @Test fun turningAroundOnTheRouteCountsAsLeavingIt() {
        val tracker = RouteProgressTracker(points, listOf(turn(turnAt)))
        val back = GeoPointData(30.0205, -97.0, speedMph = 30.0, bearing = 180f)
        assertTrue(tracker.hasLeft(tracker.match(back)!!, back, 5f))
        // Backing out of a parking spot isn't.
        assertFalse(tracker.hasLeft(tracker.match(back)!!, back.copy(speedMph = 5.0), 5f))
    }
}
