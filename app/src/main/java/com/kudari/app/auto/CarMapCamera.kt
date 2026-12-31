package com.kudari.app.auto

import com.kudari.app.data.BehindCarFollow
import com.kudari.app.data.LiveMotionSmoother
import com.kudari.app.model.GeoPointData
import com.kudari.app.ui.components.DEFAULT_FOLLOW_ZOOM
import com.kudari.app.ui.components.MAP_3D_TILT_DEG
import com.kudari.app.ui.components.MapCameraState
import com.kudari.app.ui.components.normalizeBearing
import com.kudari.app.ui.components.recenterHeading
import com.kudari.app.ui.components.recenterZoom
import com.kudari.app.ui.components.shortestBearingDelta
import kotlin.math.abs
import kotlin.math.exp

/**
 * The car map's camera, moving the way the phone's does: behind the car while driving, tilted, with
 * more road ahead than behind. It is stepped by the car's own frame clock, not by Compose, so it also
 * moves when the phone app is closed.
 */
internal class CarMapCamera(startLat: Double, startLng: Double) {
    val state = MapCameraState(startLat, startLng, DEFAULT_FOLLOW_ZOOM)
    val motion = LiveMotionSmoother()
    private val movingLatch = BehindCarFollow()

    var following = true
        private set
    var behindCar = false
        private set
    var tiltDeg = 0f
        private set

    /** Empty room kept on each side of the car, in pixels: the camera looks at the middle of the rest. */
    val focus = FloatArray(4)
    private val focusGoal = FloatArray(4)
    private var focusSet = false

    private var turningBack = false
    private var lastTouchMs = 0L
    private var lastStepMs = 0L

    /** Where on a screen this wide the camera's spot is. */
    fun focusX(width: Int): Float = (focus[0] + width - focus[2]) / 2f
    fun focusY(height: Int): Float = (focus[1] + height - focus[3]) / 2f

    fun onFix(fix: GeoPointData?, nowMs: Long) {
        if (fix == null) {
            motion.reset()
            return
        }
        val first = !motion.hasPosition
        motion.onFix(fix, nowMs)
        if (first && following) state.snapTo(motion.lat, motion.lng)
    }

    /** The map area [width] x [height] and the part of it no card covers. */
    fun onAreaChanged(width: Int, height: Int, left: Int, top: Int, right: Int, bottom: Int) {
        val visibleHeight = (bottom - top).coerceAtLeast(1)
        focusGoal[0] = left.toFloat()
        focusGoal[1] = top + if (behindCar) visibleHeight * BEHIND_CAR_FOCUS else 0f
        focusGoal[2] = (width - right).toFloat()
        focusGoal[3] = (height - bottom).toFloat()
        if (!focusSet) {
            focusGoal.copyInto(focus)
            focusSet = true
        }
    }

    /** The driver moved the map: leave it there for a moment. */
    fun onTouch(nowMs: Long) {
        lastTouchMs = nowMs
        if (following) {
            if (!state.followZoom.isFinite()) state.followZoom = state.zoomLevel
            following = false
        }
        turningBack = false
    }

    fun zoomBy(delta: Double) {
        // A zoom still being returned to would pull against the driver's.
        if (following) state.followZoom = Double.NaN
        state.zoomBy(delta)
    }

    fun recenter() {
        following = true
        turningBack = true
        recenterZoom(state.followZoom, state.zoomLevel, behindCar)?.let { state.followZoom = it }
    }

    /** One frame. True when the picture changed. */
    fun step(nowMs: Long, driving: Boolean, threeD: Boolean): Boolean {
        val dt = if (lastStepMs == 0L) 0.016 else ((nowMs - lastStepMs) / 1000.0).coerceIn(0.001, 0.1)
        lastStepMs = nowMs
        var changed = motion.step(nowMs)
        val wasBehind = behindCar
        behindCar = movingLatch.onSpeed(if (motion.hasPosition) motion.speedMph else 0.0, nowMs) || driving
        if (behindCar && !wasBehind && following) recenter()
        if (!following && behindCar && nowMs - lastTouchMs >= BehindCarFollow.AUTO_RECENTER_IDLE_MS) recenter()

        val ease = 1.0 - exp(-dt * 6.0)
        val tiltGoal = if (threeD) MAP_3D_TILT_DEG else 0f
        if (tiltDeg != tiltGoal) {
            tiltDeg = if (abs(tiltGoal - tiltDeg) < 0.2f) tiltGoal else tiltDeg + (tiltGoal - tiltDeg) * ease.toFloat()
            changed = true
        }
        for (i in focus.indices) {
            val left = focusGoal[i] - focus[i]
            if (left == 0f) continue
            focus[i] = if (abs(left) < 0.5f) focusGoal[i] else focus[i] + left * ease.toFloat()
            changed = true
        }

        if (!following || !motion.hasPosition) return changed
        if (motion.lat != state.centerLat || motion.lng != state.centerLng) {
            state.snapTo(motion.lat, motion.lng)
            changed = true
        }
        if (turningBack) {
            changed = true
            turnBack(ease)
        } else if (behindCar && motion.speedMph > 3.0) {
            val delta = shortestBearingDelta(state.bearingDeg, motion.bearingDeg)
            if (abs(delta) > 0.05) {
                state.rotateBy(delta * (1.0 - exp(-dt * 5.0)))
                changed = true
            }
        }
        return changed
    }

    /** Swings back behind the car, to the zoom it was followed at. */
    private fun turnBack(ease: Double) {
        val heading = if (behindCar) {
            recenterHeading(motion.travelBearingDeg, motion.bearingDeg, motion.bearingDeg.toFloat())
        } else {
            null
        }
        val turn = heading?.let { shortestBearingDelta(state.bearingDeg, it) } ?: 0.0
        val zoomGoal = state.followZoom.takeIf { it.isFinite() }
        val zoom = zoomGoal?.let { it - state.zoomLevel } ?: 0.0
        if (abs(turn) < 0.5 && abs(zoom) < 0.01) {
            if (heading != null) state.bearingDeg = normalizeBearing(heading)
            if (zoomGoal != null) state.zoomLevel = zoomGoal
            state.followZoom = Double.NaN
            turningBack = false
            return
        }
        state.rotateBy(turn * ease)
        state.zoomLevel += zoom * ease
    }

    companion object {
        /** The same share of the screen the phone keeps free above the car's spot. */
        private const val BEHIND_CAR_FOCUS = 0.30f
    }
}
