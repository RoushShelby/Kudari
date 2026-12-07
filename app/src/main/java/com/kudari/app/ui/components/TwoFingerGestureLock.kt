package com.kudari.app.ui.components

import kotlin.math.abs
import kotlin.math.ln

/**
 * Decides, for a two-finger gesture, whether it is a twist (rotate), a pinch (zoom), or both.
 *
 * Neither starts until the fingers have clearly done it: a twist past [ROTATE_START_DEG] or a
 * pinch past [ZOOM_START_LEVELS]. Whichever starts first raises the bar for the other one, so the
 * small change in finger spacing that comes with any twist no longer nudges the zoom, and the
 * slight twist that comes with any pinch no longer spins the map. A strong, deliberate pinch
 * during a rotate (or twist during a zoom) still gets through.
 */
class TwoFingerGestureLock {
    var rotating = false
        private set
    var zooming = false
        private set
    private var twistDeg = 0.0
    private var pinchLevels = 0.0

    /** Result of one pointer event: how much to rotate (degrees) and zoom (levels) this frame. */
    data class Step(val rotateDeg: Double, val zoomLevels: Double)

    /**
     * Feed one pointer event's [zoomChange] (span ratio, 1 = none) and [rotationDeg] (as reported by
     * Compose, counter-clockwise positive) while two or more fingers are down.
     */
    fun update(zoomChange: Float, rotationDeg: Float): Step {
        val levels = if (zoomChange > 0.01f && zoomChange != 1f) ln(zoomChange.toDouble()) / ln(2.0) else 0.0
        twistDeg += rotationDeg
        pinchLevels += levels

        if (!rotating) {
            val bar = if (zooming) ROTATE_WHILE_ZOOMING_DEG else ROTATE_START_DEG
            if (abs(twistDeg) > bar) rotating = true
        }
        if (!zooming) {
            val bar = if (rotating) ZOOM_WHILE_ROTATING_LEVELS else ZOOM_START_LEVELS
            if (abs(pinchLevels) > bar) zooming = true
        }
        return Step(
            rotateDeg = if (rotating) -rotationDeg.toDouble() else 0.0,
            zoomLevels = if (zooming) levels else 0.0
        )
    }

    companion object {
        /** Twist needed to start rotating when the fingers haven't started zooming. */
        const val ROTATE_START_DEG = 14.0
        /** Twist needed to also rotate once a pinch-zoom is under way. */
        const val ROTATE_WHILE_ZOOMING_DEG = 35.0
        /** Pinch needed to start zooming (about a 9% change in finger spacing). */
        const val ZOOM_START_LEVELS = 0.12
        /** Pinch needed to also zoom once a rotate is under way (about a 50% change in spacing). */
        const val ZOOM_WHILE_ROTATING_LEVELS = 0.6
    }
}
