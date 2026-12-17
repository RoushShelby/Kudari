package com.kudari.app.bigupdate

import com.kudari.app.data.GhostRun
import com.kudari.app.data.GpxCodec
import com.kudari.app.data.SavedStage
import com.kudari.app.model.GeoPointData
import com.kudari.app.navigation.PaceDirection
import com.kudari.app.navigation.PaceNoteGrade
import com.kudari.app.navigation.StageCorners
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class StageAndGpxTest {
    private val mPerDegLat = 111_320.0

    /** A straight, then a 90-degree corner of [radius] meters turning right, then a straight. */
    private fun cornerRoute(radius: Double, right: Boolean = true): List<GeoPointData> {
        val pts = ArrayList<GeoPointData>()
        val lat0 = 30.5
        val mPerDegLng = mPerDegLat * cos(Math.toRadians(lat0))
        fun add(x: Double, y: Double) { pts += GeoPointData(lat = lat0 + y / mPerDegLat, lng = -97.8 + x / mPerDegLng) }
        // North for 300 m
        var y = 0.0
        while (y < 300.0) { add(0.0, y); y += 10.0 }
        // Arc to the east (right) or west (left)
        val sign = if (right) 1.0 else -1.0
        val steps = 18
        for (i in 0..steps) {
            val a = Math.toRadians(90.0 * i / steps)
            add(sign * (radius - radius * cos(a)), 300.0 + radius * sin(a))
        }
        // Then 300 m east/west
        var x = 0.0
        while (x <= 300.0) { add(sign * (radius + x), 300.0 + radius); x += 10.0 }
        return pts
    }

    @Test fun findsATightRightCorner() {
        val corners = StageCorners.find(cornerRoute(15.0))
        assertEquals(1, corners.size)
        val c = corners.first()
        assertEquals(PaceDirection.RIGHT, c.note.direction)
        assertTrue(c.note.grade == PaceNoteGrade.SQUARE || c.note.grade == PaceNoteGrade.ONE || c.note.grade == PaceNoteGrade.TWO)
        assertTrue("called near the corner entry, was ${c.atMeters}", c.atMeters in 230.0..330.0)
    }

    @Test fun findsAFastLeftKink() {
        val corners = StageCorners.find(cornerRoute(140.0, right = false))
        assertEquals(1, corners.size)
        assertEquals(PaceDirection.LEFT, corners.first().note.direction)
        assertTrue(corners.first().note.grade.ordinal != PaceNoteGrade.HAIRPIN.ordinal)
    }

    @Test fun straightRoadHasNoCorners() {
        val pts = (0..60).map { GeoPointData(lat = 30.5 + it * 10.0 / mPerDegLat, lng = -97.8) }
        assertTrue(StageCorners.find(pts).isEmpty())
    }

    @Test fun gradesByRadius() {
        assertEquals(PaceNoteGrade.HAIRPIN, StageCorners.grade(12.0, 170.0))
        assertEquals(PaceNoteGrade.SQUARE, StageCorners.grade(10.0, 90.0))
        assertEquals(PaceNoteGrade.FOUR, StageCorners.grade(80.0, 45.0))
        assertEquals(PaceNoteGrade.SIX, StageCorners.grade(400.0, 25.0))
    }

    @Test fun cornersNearRouterTurnsAreDropped() {
        val pts = cornerRoute(15.0)
        val c = StageCorners.find(pts).first()
        assertTrue(StageCorners.asManeuverNotes(pts, listOf(c.atMeters + 10.0)).isEmpty())
        assertEquals(1, StageCorners.asManeuverNotes(pts, emptyList()).size)
    }

    @Test fun ghostShowsAheadAndBehind() {
        // Best run: 5 s per 50 m.
        val best = (1..10).map { it * 5_000L }
        val ghost = GhostRun(best)
        assertEquals(-1_000L, ghost.onProgress(50.0, 4_000L))
        assertEquals(2_000L, ghost.onProgress(50.0, 12_000L))
        assertNull(GhostRun(emptyList()).onProgress(50.0, 1_000L))
        assertEquals(2, ghost.recordedSplits.size)
    }

    @Test fun gpxRoundTripsAStage() {
        val stage = SavedStage(
            id = "s1",
            name = "Hill & Dale <Stage>",
            start = GeoPointData(lat = 30.5, lng = -97.8),
            finish = GeoPointData(lat = 30.52, lng = -97.82),
            via = listOf(GeoPointData(lat = 30.51, lng = -97.81))
        )
        val xml = GpxCodec.stageToGpx(stage)
        val parsed = GpxCodec.parse(xml)
        assertNotNull(parsed)
        assertEquals("Hill & Dale <Stage>", parsed!!.name)
        val back = GpxCodec.toStage(parsed, "fallback")
        assertEquals(30.5, back.start.lat, 1e-5)
        assertEquals(-97.82, back.finish.lng, 1e-5)
    }

    @Test fun gpxFallsBackToRoutePointsAndRejectsJunk() {
        val rte = """<gpx><rte><rtept lat="1.0" lon="2.0"/><rtept lat="1.1" lon="2.1"/></rte></gpx>"""
        assertEquals(2, GpxCodec.parse(rte)!!.points.size)
        assertNull(GpxCodec.parse("<gpx><trk><trkseg><trkpt lat=\"99\" lon=\"2\"/></trkseg></trk></gpx>"))
        assertNull(GpxCodec.parse("not xml"))
    }
}
