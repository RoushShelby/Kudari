package com.kudari.app.ui

import com.kudari.app.ui.components.ReplayCamera
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayCameraTest {
    private val north = ReplayCamera(lat = 30.5, lng = -97.7, zoom = 13.0, bearingDeg = 0.0)

    private fun ReplayCamera.step(
        x: Double = 0.0, y: Double = 0.0, panX: Double = 0.0, panY: Double = 0.0, zoom: Double = 0.0, turn: Double = 0.0
    ) = afterGesture(x, y, panX, panY, zoom, turn)

    private fun assertSame(expected: ReplayCamera, actual: ReplayCamera) {
        assertEquals(expected.lat, actual.lat, 1e-7)
        assertEquals(expected.lng, actual.lng, 1e-7)
        assertEquals(expected.zoom, actual.zoom, 1e-9)
        assertEquals(expected.bearingDeg, actual.bearingDeg, 1e-9)
    }

    @Test fun turningAroundTheMiddleOnlyChangesTheBearing() {
        assertSame(north.copy(bearingDeg = 40.0), north.step(turn = 40.0))
        assertSame(north.copy(bearingDeg = 350.0), north.step(turn = -10.0))
    }

    /** Turning and zooming around a spot and back again returns to the same view. */
    @Test fun theSpotUnderTheFingersStaysPut() {
        val there = north.step(x = 120.0, y = -80.0, zoom = 1.5, turn = 70.0)
        assertSame(north, there.step(x = 120.0, y = -80.0, zoom = -1.5, turn = -70.0))
    }

    /** With east at the top, dragging the map down shows what is farther east. */
    @Test fun draggingFollowsTheFingersOnATurnedMap() {
        val east = north.copy(bearingDeg = 90.0).step(panY = 100.0)
        assertTrue(east.lng > north.lng)
        assertEquals(north.lat, east.lat, 1e-7)
    }
}
