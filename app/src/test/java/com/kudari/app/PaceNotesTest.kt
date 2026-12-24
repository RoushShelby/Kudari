package com.kudari.app

import com.kudari.app.model.GeoPointData
import com.kudari.app.navigation.PaceDirection
import com.kudari.app.navigation.PaceNote
import com.kudari.app.navigation.PaceNoteGrade
import com.kudari.app.navigation.PaceNoteGrader
import com.kudari.app.navigation.PaceSignGeometry
import com.kudari.app.navigation.RouteManeuver
import com.kudari.app.navigation.RouteProgressTracker
import com.kudari.app.navigation.formatStageTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PaceNotesTest {

    private fun maneuver(type: String, modifier: String?, before: Int, after: Int, at: Double = 0.0, waypoint: Boolean = false) =
        RouteManeuver(0.0, 0.0, type, modifier, before, after, "Test Rd", at, null, waypoint)

    @Test
    fun gradesCornersLikeRallyPaceNotes() {
        assertEquals(PaceNoteGrade.SIX, PaceNoteGrader.grade(maneuver("turn", "slight left", 0, 335))!!.grade)
        assertEquals(PaceNoteGrade.SQUARE, PaceNoteGrader.grade(maneuver("turn", "right", 0, 90))!!.grade)
        assertEquals(PaceNoteGrade.HAIRPIN, PaceNoteGrader.grade(maneuver("turn", "sharp left", 0, 190))!!.grade)
        val left = PaceNoteGrader.grade(maneuver("turn", "left", 90, 0))!!
        assertEquals(PaceDirection.LEFT, left.direction)
        assertEquals("Sq Left", left.callout)
    }

    @Test
    fun osrmTurnTypeWinsOverJunctionBearings() {
        // A real left turn whose junction bearings look shallow (turn lane, slip road) is still a turn.
        val shallowLeft = PaceNoteGrader.grade(maneuver("turn", "left", 0, 340))!!
        assertEquals(PaceNoteGrade.THREE, shallowLeft.grade)
        assertEquals("Turn left", shallowLeft.instruction)
        // A fork or ramp that OSRM calls a full turn is not "Keep left".
        val forkTurn = PaceNoteGrader.grade(maneuver("fork", "left", 0, 335))!!
        assertEquals("Turn left", forkTurn.instruction)
        val offRampTurn = PaceNoteGrader.grade(maneuver("off ramp", "right", 0, 20))!!
        assertEquals("Turn right", offRampTurn.instruction)
        // A slight fork is still a keep, and a slight turn is never squared up.
        assertEquals("Keep left", PaceNoteGrader.grade(maneuver("fork", "slight left", 0, 345))!!.instruction)
        assertEquals("Slight right", PaceNoteGrader.grade(maneuver("turn", "slight right", 0, 95))!!.instruction)
        // A name change that OSRM says turns left is called.
        assertEquals("Turn left", PaceNoteGrader.grade(maneuver("continue", "left", 0, 345))!!.instruction)
    }

    @Test
    fun stayingOnTheSameRoadIsAKeepAndNotATurn() {
        // The router called the split on RM 1431 a "sharp left" although the road runs on ahead.
        val split = maneuver("fork", "sharp left", 270, 250).copy(sameRoad = true)
        val keep = PaceNoteGrader.grade(split)!!
        assertEquals("Keep left", keep.instruction)
        assertEquals(PaceNoteGrade.KEEP, keep.grade)
        // An odd first few meters doesn't make a corner when the route itself runs on.
        assertEquals("Keep left", PaceNoteGrader.grade(maneuver("turn", "sharp left", 270, 150).copy(sameRoad = true, routeAngleDeg = -12))!!.instruction)
        assertEquals("Keep right", PaceNoteGrader.grade(maneuver("turn", "slight right", 0, 20).copy(sameRoad = true))!!.instruction)
        // Following a gentle bend needs no call.
        assertNull(PaceNoteGrader.grade(maneuver("continue", "slight left", 0, 340).copy(sameRoad = true)))
        // A split that only sounds sharp is a keep on any road.
        assertEquals("Keep left", PaceNoteGrader.grade(maneuver("fork", "sharp left", 0, 345))!!.instruction)
    }

    @Test
    fun cornersTheRoadItselfMakesAreStillCalled() {
        assertEquals("Turn left", PaceNoteGrader.grade(maneuver("continue", "left", 90, 0).copy(sameRoad = true))!!.instruction)
        // A turn lane that starts gently but leads round a full corner.
        assertEquals("Turn left", PaceNoteGrader.grade(maneuver("turn", "left", 0, 340).copy(sameRoad = true, routeAngleDeg = -85))!!.instruction)
        assertEquals("Turn sharp left", PaceNoteGrader.grade(maneuver("turn", "sharp left", 0, 230).copy(sameRoad = true, routeAngleDeg = -125))!!.instruction)
        assertEquals("Make a U-turn", PaceNoteGrader.grade(maneuver("continue", "uturn", 0, 180).copy(sameRoad = true))!!.instruction)
        // Another road: a sharp left is still a sharp left.
        assertEquals("Turn sharp left", PaceNoteGrader.grade(maneuver("turn", "sharp left", 0, 230))!!.instruction)
    }

    @Test
    fun keepAndExitSignsLookDifferent() {
        val keep = PaceNote(PaceNoteGrade.KEEP, PaceDirection.RIGHT, 15)
        val exit = PaceNote(PaceNoteGrade.EXIT, PaceDirection.RIGHT, 15)
        assertTrue(keep.grade.colorArgb != exit.grade.colorArgb)
        val shape = PaceSignGeometry.shapeFor(keep)
        // A split road: the arrow takes the right side and the other side is drawn too.
        assertTrue(shape.arrow.last().first > 0.6f)
        assertTrue(shape.otherBranch.last().first < 0.4f)
        assertTrue(PaceSignGeometry.shapeFor(exit).otherBranch.isEmpty())
        // The arrow ends pointing straight ahead.
        assertEquals(shape.arrow.last().first, shape.arrow[shape.arrow.size - 2].first, 0.001f)
    }

    @Test
    fun offRampsAreExitsWithTheirNumber() {
        val m = RouteManeuver(0.0, 0.0, "off ramp", "slight right", 0, 12, null, 0.0, exitNumber = "251", destinations = "Hester's Crossing")
        val note = PaceNoteGrader.grade(m)!!
        assertEquals(PaceNoteGrade.EXIT, note.grade)
        assertEquals(PaceDirection.RIGHT, note.direction)
        assertEquals("Take the exit on the right", note.instruction)
        assertEquals("Take exit 251 on the right", note.spokenInstruction)
    }

    @Test
    fun aLeftLaneAtAnInterchangeIsNotAnExit() {
        val lane = RouteManeuver(0.0, 0.0, "off ramp", "slight left", 90, 75, null, 0.0, destinations = "Interstate 35")
        assertEquals("Keep left", PaceNoteGrader.grade(lane)!!.instruction)
        // Leaving a freeway on the left is an exit.
        assertEquals("Take the exit on the left", PaceNoteGrader.grade(lane.copy(fromFreeway = true))!!.instruction)
        assertEquals("Take exit 12 on the left", PaceNoteGrader.grade(lane.copy(exitNumber = "12"))!!.spokenInstruction)
    }

    @Test
    fun cardWordingIsPlain() {
        assertEquals("Turn left", PaceNoteGrader.grade(maneuver("turn", "left", 90, 0))!!.instruction)
        assertEquals("Slight right", PaceNoteGrader.grade(maneuver("turn", "slight right", 0, 20))!!.instruction)
        assertEquals("Arrive", PaceNoteGrader.grade(maneuver("arrive", null, 0, 0))!!.shortInstruction)
    }

    @Test
    fun skipsDepartAndStraightAndMarksStartFinish() {
        assertNull(PaceNoteGrader.grade(maneuver("depart", null, 0, 0)))
        assertNull(PaceNoteGrader.grade(maneuver("turn", "straight", 0, 2)))
        assertEquals(PaceNoteGrade.START, PaceNoteGrader.grade(maneuver("arrive", null, 0, 0, waypoint = true))!!.grade)
        assertEquals(PaceNoteGrade.FINISH, PaceNoteGrader.grade(maneuver("arrive", null, 0, 0))!!.grade)
    }

    @Test
    fun trackerGivesDistanceToNextTurnAndDetectsOffset() {
        val pts = (0..100).map { GeoPointData(37.0 + it * 0.0001, -122.0) }
        val turnAt = 555.0
        val tracker = RouteProgressTracker(pts, listOf(maneuver("turn", "right", 0, 90, at = turnAt)))
        val match = tracker.match(37.002, -122.0)!!
        assertTrue(match.offsetMeters < 1.0)
        val g = tracker.guidanceAt(match.alongMeters, offRoute = false)
        assertNotNull(g)
        assertEquals(turnAt - match.alongMeters, g!!.distanceToTurnMeters, 0.5)
        assertEquals("Test Rd", g.roadName)

        val off = tracker.match(37.002, -121.999)!!
        assertTrue(off.offsetMeters > 80.0)
    }

    @Test
    fun formatsStageTimeAndDistances() {
        assertEquals("2:41.7", formatStageTime(161_734))
        assertEquals("280 ft", PaceNoteGrader.formatDistance(87.0, useMetric = false))
        assertEquals("150 m", PaceNoteGrader.formatDistance(152.0, useMetric = true))
    }
}
