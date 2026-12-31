package com.kudari.app.auto

import androidx.compose.ui.graphics.Color
import com.kudari.app.model.GeoPointData
import com.kudari.app.model.RouteLineStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarMapLogicTest {
    @Test
    fun theSimpleMapStepsInWhenThe3dMapNeverDraws() {
        val health = CarMapHealth()
        assertEquals(CarMapHealth.Picture.SIMPLE, health.picture(0))
        health.onStarted(1_000)
        assertEquals(CarMapHealth.Picture.WAITING, health.picture(1_500))
        assertTrue(health.isWaiting(1_500))
        assertEquals(CarMapHealth.Picture.SIMPLE, health.picture(1_000 + CarMapHealth.START_MS))
        assertFalse(health.isWaiting(1_000 + CarMapHealth.START_MS))
    }

    @Test
    fun a3dMapThatStopsIsReplacedUntilItDrawsAgain() {
        val health = CarMapHealth()
        health.onStarted(0)
        health.onFrame()
        // Standing still, no new picture is owed.
        assertEquals(CarMapHealth.Picture.MAP, health.picture(600_000))
        health.onAsked(600_000)
        health.onAsked(601_900)
        assertEquals(CarMapHealth.Picture.MAP, health.picture(601_900))
        assertEquals(CarMapHealth.Picture.SIMPLE, health.picture(602_100))
        health.onFrame()
        assertEquals(CarMapHealth.Picture.MAP, health.picture(602_200))
    }

    private fun camera() = CarMapCamera(40.0, -100.0).apply { onAreaChanged(800, 480, 300, 60, 800, 480) }

    private fun CarMapCamera.drive(fromMs: Long, seconds: Int, driving: Boolean = true): Long {
        var now = fromMs
        for (s in 0 until seconds) {
            // East at about 45 mph.
            onFix(GeoPointData(40.0, -100.0 + (fromMs / 1000 + s) * 0.000235, 45.0, 90f), now)
            repeat(30) {
                now += 33
                onAreaChanged(800, 480, 300, 60, 800, 480)
                step(now, driving, threeD = true)
            }
        }
        return now
    }

    @Test
    fun drivingPutsTheCameraBehindTheCarAndTiltsIt() {
        val camera = camera()
        assertEquals(550f, camera.focusX(800), 1f)
        assertEquals(270f, camera.focusY(480), 1f)
        camera.drive(1_000, 6)
        assertTrue(camera.behindCar)
        assertEquals(90.0, camera.state.bearingDeg, 3.0)
        assertEquals(58f, camera.tiltDeg, 0.5f)
        // The car sits lower than the middle, with more road ahead.
        assertTrue(camera.focusY(480) > 300f)
        assertEquals(camera.motion.lng, camera.state.centerLng, 1e-9)
    }

    @Test
    fun aMovedMapGoesBackToTheCarByItself() {
        val camera = camera()
        val now = camera.drive(1_000, 4)
        camera.onTouch(now)
        camera.state.snapTo(41.0, -101.0)
        assertFalse(camera.following)
        val later = camera.drive(now, 2)
        assertEquals(41.0, camera.state.centerLat, 1e-9)
        camera.drive(later, 3)
        assertTrue(camera.following)
        assertEquals(40.0, camera.state.centerLat, 1e-3)
    }

    @Test
    fun everyLineStyleIsDrawnLikeOnThePhone() {
        for (style in RouteLineStyle.entries) {
            val strokes = CarLineLook.strokes(style, Color.Red)
            assertTrue(style.name, strokes.size in 2..3)
            // Only the speed trail has no color of its own.
            assertEquals(style.name, style == RouteLineStyle.SPEED_HEATMAP, strokes.any { it.color == null })
        }
    }

    @Test
    fun aSpeedTrailIsSplitOnlyWhereItsColorChanges() {
        val slow = List(5) { GeoPointData(40.0, -100.0 + it * 0.001, 30.0) }
        val fast = List(5) { GeoPointData(40.0, -99.995 + it * 0.001, 60.0) }
        val runs = CarLineLook.speedRuns(slow + fast, 40.0)
        assertEquals(2, runs.size)
        assertEquals(runs[0].second.last(), runs[1].second.first())
        assertEquals(slow.first(), runs.first().second.first())
        assertEquals(fast.last(), runs.last().second.last())
        assertTrue(CarLineLook.speedRuns(slow.take(1), 40.0).isEmpty())
    }

    @Test
    fun theSimpleMapMovesWithTheFinger() {
        val before = FlatCarProjection(40.0, -100.0, 16.0, 1.5f, 400f, 300f)
        val at = before.toScreen(40.0, -100.0)
        assertEquals(400f, at.x, 0.1f)
        assertEquals(300f, at.y, 0.1f)
        val (lat, lng) = before.moved(50f, -20f)
        val after = FlatCarProjection(lat, lng, 16.0, 1.5f, 400f, 300f).toScreen(40.0, -100.0)
        assertEquals(350f, after.x, 0.1f)
        assertEquals(320f, after.y, 0.1f)
    }
}
