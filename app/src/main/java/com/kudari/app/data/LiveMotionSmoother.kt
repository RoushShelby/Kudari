package com.kudari.app.data

import com.kudari.app.model.GeoPointData
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Turns ~1 Hz GPS fixes into a continuous, per-frame position / heading / speed stream so the map
 * puck, follow camera and speed readouts glide instead of jumping once a second.
 *
 * How it works (frame-rate independent, allocation free per step):
 *  1. Every fix becomes a *target* that keeps moving: we dead-reckon it forward along its bearing at its
 *     speed for up to [maxExtrapolationMs], so the puck keeps rolling smoothly until the next fix lands.
 *  2. The displayed state chases that moving target with a critically-damped exponential approach
 *     (time constant [positionTauSec]), which hides GPS jitter and the small correction each new fix brings.
 *  3. Large jumps (tunnel exits, first fix, teleports) snap instead of sliding across the map.
 *
 * Time values are monotonic milliseconds (e.g. SystemClock.elapsedRealtime / frame time), not wall clock.
 */
class LiveMotionSmoother(
    private val positionTauSec: Double = 0.22,
    private val bearingTauSec: Double = 0.30,
    private val speedTauSec: Double = 0.35,
    private val maxExtrapolationMs: Long = 1_500L,
    private val snapDistanceMeters: Double = 250.0
) {
    private var hasFix = false
    private var fixLat = 0.0
    private var fixLng = 0.0
    private var fixBearing = 0.0
    private var fixSpeedMs = 0.0
    private var fixReceivedAtMs = 0L
    private var lastFix: GeoPointData? = null

    private var lastStepMs = 0L

    var lat = 0.0
        private set
    var lng = 0.0
        private set
    var bearingDeg = 0.0
        private set
    var speedMph = 0.0
        private set

    /**
     * The car's last real direction of travel: the bearing of the latest fix taken while moving at
     * [TRAVEL_MIN_MPH] or more, or null before the car has moved. It stays put while parked or at a
     * light, so "behind the car" keeps meaning the way the car was going.
     */
    var travelBearingDeg: Double? = null
        private set

    val hasPosition: Boolean get() = hasFix

    /** Feed a new GPS fix. [nowMs] is the monotonic time the fix was received. */
    fun onFix(fix: GeoPointData, nowMs: Long) {
        if (fix == lastFix) return
        lastFix = fix
        val jump = if (hasFix) GpsTelemetryManager.haversineMeters(lat, lng, fix.lat, fix.lng) else Double.MAX_VALUE
        fixLat = fix.lat
        fixLng = fix.lng
        fixSpeedMs = (fix.speedMph / MPH_PER_MS).coerceAtLeast(0.0)
        // Bearing 0 is used as "unknown" throughout the app; keep the previous heading in that case.
        // Once the car has a real direction of travel, a crawling or parked phone's bearing (GPS
        // noise that can point anywhere) no longer turns the puck.
        val moving = fix.speedMph >= TRAVEL_MIN_MPH
        if (fix.bearing > 0f && moving) travelBearingDeg = fix.bearing.toDouble() % 360.0
        if ((fix.bearing > 0f && (moving || travelBearingDeg == null)) || !hasFix) {
            fixBearing = fix.bearing.toDouble()
        }
        fixReceivedAtMs = nowMs
        if (!hasFix || jump > snapDistanceMeters) {
            lat = fix.lat
            lng = fix.lng
            bearingDeg = fixBearing
            speedMph = fix.speedMph
            lastStepMs = nowMs
        }
        hasFix = true
    }

    /**
     * Advance the displayed state to [nowMs].
     * @return true if anything visibly moved (caller should redraw), false when settled.
     */
    fun step(nowMs: Long): Boolean {
        if (!hasFix) return false
        val dtSec = if (lastStepMs == 0L) 0.0 else ((nowMs - lastStepMs) / 1000.0).coerceIn(0.0, 0.25)
        lastStepMs = nowMs
        if (dtSec <= 0.0) return false

        // Moving target: last fix dead-reckoned forward along its heading.
        val aheadSec = ((nowMs - fixReceivedAtMs).coerceIn(0L, maxExtrapolationMs)) / 1000.0
        val travel = if (fixSpeedMs > 0.7) fixSpeedMs * aheadSec else 0.0
        val bRad = fixBearing * PI / 180.0
        val targetLat = fixLat + (travel * cos(bRad)) / METERS_PER_DEG_LAT
        val cosLat = cos(fixLat * PI / 180.0).coerceAtLeast(0.01)
        val targetLng = fixLng + (travel * sin(bRad)) / (METERS_PER_DEG_LAT * cosLat)

        val kPos = 1.0 - exp(-dtSec / positionTauSec)
        val kBearing = 1.0 - exp(-dtSec / bearingTauSec)
        val kSpeed = 1.0 - exp(-dtSec / speedTauSec)

        val prevLat = lat
        val prevLng = lng
        val prevBearing = bearingDeg
        val prevSpeed = speedMph

        lat += (targetLat - lat) * kPos
        lng += (targetLng - lng) * kPos
        bearingDeg = normalize(bearingDeg + shortestDelta(bearingDeg, fixBearing) * kBearing)
        val targetSpeedMph = fixSpeedMs * MPH_PER_MS
        speedMph += (targetSpeedMph - speedMph) * kSpeed
        if (abs(targetSpeedMph - speedMph) < 0.01) speedMph = targetSpeedMph

        // ~1 cm / 0.05° / 0.01 mph thresholds: below these nothing changes on screen.
        return abs(lat - prevLat) > 1e-7 || abs(lng - prevLng) > 1e-7 ||
            abs(shortestDelta(prevBearing, bearingDeg)) > 0.05 || abs(speedMph - prevSpeed) > 0.01
    }

    /** The smoothed state as a point, keeping the last fix's timestamp. */
    fun currentPoint(): GeoPointData? {
        val base = lastFix ?: return null
        return base.copy(lat = lat, lng = lng, bearing = bearingDeg.toFloat(), speedMph = speedMph)
    }

    fun reset() {
        // travelBearingDeg is kept: a GPS dropout (tunnel, garage) doesn't change which way the car faces.
        hasFix = false
        lastFix = null
        lastStepMs = 0L
    }

    companion object {
        /** Slowest speed whose GPS bearing is trusted as the direction of travel. */
        const val TRAVEL_MIN_MPH = 3.0
        private const val MPH_PER_MS = 2.23693629
        private const val METERS_PER_DEG_LAT = 111_320.0

        fun shortestDelta(from: Double, to: Double): Double {
            var d = (to - from) % 360.0
            if (d > 180.0) d -= 360.0
            if (d < -180.0) d += 360.0
            return d
        }

        private fun normalize(deg: Double): Double = ((deg % 360.0) + 360.0) % 360.0
    }
}
