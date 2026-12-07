package com.kudari.app

import com.kudari.app.model.RouteSnapshotFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteSnapshotFrameTest {

    private val route = listOf(30.40 to -97.90, 30.43 to -97.88, 30.46 to -97.86)

    @Test
    fun routeFitsInsideThePaddedBox() {
        val frame = RouteSnapshotFrame.fit(route, 360.0, 220.0, padFraction = 0.1, bottomPadFraction = 0.3)
        assertNotNull(frame)
        route.forEach { (lat, lng) ->
            val (x, y) = frame!!.project(lat, lng)
            assertTrue("x=$x", x >= 360 * 0.1 - 0.5 && x <= 360 * 0.9 + 0.5)
            assertTrue("y=$y", y >= 220 * 0.1 - 0.5 && y <= 220 * 0.7 + 0.5)
        }
    }

    @Test
    fun northIsUpAndEastIsRight() {
        val frame = RouteSnapshotFrame.fit(route, 300.0, 300.0)!!
        val (x0, y0) = frame.project(30.40, -97.90)
        val (x1, y1) = frame.project(30.46, -97.86)
        assertTrue(x1 > x0)
        assertTrue(y1 < y0)
    }

    @Test
    fun singlePointCentersAtMaxZoom() {
        val frame = RouteSnapshotFrame.fit(listOf(30.0 to -97.0), 200.0, 100.0)!!
        assertEquals(16.5, frame.zoom, 1e-9)
        val (x, y) = frame.project(30.0, -97.0)
        assertEquals(100.0, x, 0.5)
        assertEquals(50.0, y, 0.5)
        assertNull(RouteSnapshotFrame.fit(emptyList(), 200.0, 100.0))
    }
}
