package com.kudari.app

import com.kudari.app.ui.components.TwoFingerGestureLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class TwoFingerGestureLockTest {

    /** Span ratio for a pinch of [levels] zoom levels. */
    private fun span(levels: Double) = 2.0.pow(levels).toFloat()

    @Test
    fun twistWithSpacingWobbleRotatesButDoesNotZoom() {
        val lock = TwoFingerGestureLock()
        var zoomed = 0.0
        var rotated = 0.0
        // 90 degree twist in 3 degree steps while finger spacing drifts by ~25% overall.
        repeat(30) { i ->
            val wobble = if (i % 2 == 0) 0.03 else -0.01
            val step = lock.update(span(wobble), 3f)
            zoomed += step.zoomLevels
            rotated += step.rotateDeg
        }
        assertTrue(lock.rotating)
        assertFalse(lock.zooming)
        assertEquals(0.0, zoomed, 0.0)
        assertTrue(rotated < -60.0)
    }

    @Test
    fun pinchWithSlightTwistZoomsButDoesNotRotate() {
        val lock = TwoFingerGestureLock()
        var rotated = 0.0
        var zoomed = 0.0
        repeat(20) {
            val step = lock.update(span(0.05), 1.2f)
            rotated += step.rotateDeg
            zoomed += step.zoomLevels
        }
        assertTrue(lock.zooming)
        assertFalse(lock.rotating)
        assertEquals(0.0, rotated, 0.0)
        assertTrue(zoomed > 0.8)
    }

    @Test
    fun smallMovementsDoNothing() {
        val lock = TwoFingerGestureLock()
        repeat(5) {
            val step = lock.update(span(0.02), 2f)
            assertEquals(0.0, step.zoomLevels, 0.0)
            assertEquals(0.0, step.rotateDeg, 0.0)
        }
    }

    @Test
    fun deliberatePinchDuringRotateStillZooms() {
        val lock = TwoFingerGestureLock()
        repeat(6) { lock.update(1f, 4f) }
        assertTrue(lock.rotating)
        repeat(10) { lock.update(span(0.1), 0f) }
        assertTrue(lock.zooming)
    }
}
