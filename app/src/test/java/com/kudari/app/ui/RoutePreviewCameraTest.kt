package com.kudari.app.ui.components

import com.kudari.app.model.GeoPointData
import com.kudari.app.model.RouteSnapshotFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class RoutePreviewCameraTest {
    private val density = 2.625
    private val insets = MapInsets(left = 20f, top = 260f, right = 170f, bottom = 1_100f)
    private val w = 1080f
    private val h = 2340f

    private fun screen(cam: PreviewCamera, p: GeoPointData): Pair<Double, Double> {
        val world = 256.0 * density * 2.0.pow(cam.zoom)
        return w / 2 + (RouteSnapshotFrame.mercX(p.lng) - RouteSnapshotFrame.mercX(cam.lng)) * world to
            h / 2 + (RouteSnapshotFrame.mercY(p.lat) - RouteSnapshotFrame.mercY(cam.lat)) * world
    }

    @Test fun wholeRouteLandsInTheClearPartOfTheMap() {
        val wide = listOf(GeoPointData(30.52, -97.80), GeoPointData(30.55, -97.70), GeoPointData(30.60, -97.62))
        val tall = listOf(GeoPointData(30.10, -97.75), GeoPointData(30.90, -97.70))
        for (route in listOf(wide, tall)) {
            val cam = routePreviewCamera(route, w, h, insets, density)!!
            val spots = route.map { screen(cam, it) }
            for ((x, y) in spots) {
                assertTrue("x $x", x in 20.0..910.0)
                assertTrue("y $y", y in 260.0..1_240.0)
            }
            // It fills that space one way or the other instead of sitting small in the middle.
            val spanX = spots.maxOf { it.first } - spots.minOf { it.first }
            val spanY = spots.maxOf { it.second } - spots.minOf { it.second }
            assertTrue(spanX > 890 * 0.8 || spanY > 980 * 0.8)
        }
    }

    @Test fun nothingToFitGivesNoCamera() {
        assertNull(routePreviewCamera(emptyList(), w, h, insets, density))
        assertNull(routePreviewCamera(listOf(GeoPointData(30.0, -97.0)), 100f, 100f, insets, density))
    }

    @Test fun aTinyRouteStopsAtStreetLevel() {
        val cam = routePreviewCamera(listOf(GeoPointData(30.0, -97.0), GeoPointData(30.00001, -97.0)), w, h, insets, density)!!
        assertEquals(16.5, cam.zoom, 0.0)
    }
}
