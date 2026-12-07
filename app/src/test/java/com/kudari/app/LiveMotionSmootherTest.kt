package com.kudari.app

import com.kudari.app.data.GpsTelemetryManager
import com.kudari.app.data.LiveMotionSmoother
import com.kudari.app.model.GeoPointData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveMotionSmootherTest {

    private fun runFrames(s: LiveMotionSmoother, fromMs: Long, toMs: Long, frameMs: Long = 16L): Long {
        var t = fromMs
        while (t < toMs) {
            t += frameMs
            s.step(t)
        }
        return t
    }

    @Test
    fun firstFixSnapsImmediately() {
        val s = LiveMotionSmoother()
        s.onFix(GeoPointData(40.0, -75.0, speedMph = 0.0, bearing = 90f), 1_000L)
        assertEquals(40.0, s.lat, 1e-9)
        assertEquals(-75.0, s.lng, 1e-9)
    }

    @Test
    fun puckKeepsMovingBetweenOneHertzFixes() {
        val s = LiveMotionSmoother()
        // 45 mph due north
        s.onFix(GeoPointData(40.0, -75.0, speedMph = 45.0, bearing = 0.0001f), 0L)
        s.step(0L)
        val samples = mutableListOf<Double>()
        var t = 0L
        repeat(60) { // ~1 s of 60 fps frames, no new fix
            t += 16L
            s.step(t)
            samples += s.lat
        }
        // Position must increase every frame (no freeze, no jump-backs)
        for (i in 1 until samples.size) assertTrue(samples[i] > samples[i - 1])
        val travelled = GpsTelemetryManager.haversineMeters(40.0, -75.0, s.lat, s.lng)
        assertTrue("moved $travelled m", travelled in 8.0..21.0) // 45 mph ≈ 20 m/s, minus smoothing lag
    }

    @Test
    fun nextFixIsBlendedWithoutJump() {
        val s = LiveMotionSmoother()
        s.onFix(GeoPointData(40.0, -75.0, speedMph = 45.0, bearing = 0.0001f), 0L)
        var t = runFrames(s, 0L, 1_000L)
        val before = s.lat
        // Next fix ~20 m north
        s.onFix(GeoPointData(40.0 + 20.0 / 111_320.0, -75.0, speedMph = 45.0, bearing = 0.0001f), t)
        t += 16L
        s.step(t)
        val stepMeters = GpsTelemetryManager.haversineMeters(before, -75.0, s.lat, s.lng)
        assertTrue("single-frame step $stepMeters m", stepMeters < 3.0)
    }

    @Test
    fun speedEasesTowardTarget() {
        val s = LiveMotionSmoother()
        s.onFix(GeoPointData(40.0, -75.0, speedMph = 30.0, bearing = 10f), 0L)
        s.onFix(GeoPointData(40.0001, -75.0, speedMph = 40.0, bearing = 10f), 1L)
        s.step(1L)
        s.step(200L)
        assertTrue(s.speedMph > 30.0 && s.speedMph < 40.0)
        runFrames(s, 200L, 3_000L)
        assertEquals(40.0, s.speedMph, 0.05)
    }

    @Test
    fun bearingTakesShortestPathAcrossNorth() {
        val s = LiveMotionSmoother()
        s.onFix(GeoPointData(40.0, -75.0, speedMph = 20.0, bearing = 350f), 0L)
        s.onFix(GeoPointData(40.0001, -75.0, speedMph = 20.0, bearing = 10f), 1L)
        s.step(1L)
        s.step(100L)
        // Should pass through ~355-5 rather than swinging back through 180
        assertTrue(s.bearingDeg > 345.0 || s.bearingDeg < 15.0)
    }

    @Test
    fun settlesWhenStationary() {
        val s = LiveMotionSmoother()
        s.onFix(GeoPointData(40.0, -75.0, speedMph = 0.0), 0L)
        runFrames(s, 0L, 5_000L)
        assertFalse(s.step(5_016L))
    }

    @Test
    fun largeJumpSnaps() {
        val s = LiveMotionSmoother()
        s.onFix(GeoPointData(40.0, -75.0, speedMph = 0.0), 0L)
        s.onFix(GeoPointData(40.1, -75.0, speedMph = 0.0), 1_000L)
        assertEquals(40.1, s.lat, 1e-9)
    }
}
