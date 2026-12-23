package com.kudari.app.tracking

import com.kudari.app.data.GpsTelemetryManager
import com.kudari.app.data.RawGpsFix

/** How far the car went between two GPS positions, and how fast when the phone didn't say. */
data class FixStep(
    /** Meters to add to the drive. Zero for GPS jitter and for jumps no car can make. */
    val meters: Double,
    /** Speed worked out from the two positions, or null when they can't be trusted for it. */
    val derivedSpeedMph: Double?
) {
    companion object {
        /** Standing still, positions wander about this much. */
        private const val JITTER_METERS = 1.5
        /** A longer step means fixes went missing, such as in a tunnel or a parking garage. */
        private const val GAP_METERS = 500.0
        /** Fixes missing for longer than this say nothing about the road taken. */
        private const val MAX_GAP_SECONDS = 180.0
        private const val MAX_GAP_MPH = 150.0
        /** Short steps faster than this are the position being corrected, not the car. */
        private const val MAX_STEP_MPH = 220.0
        /** Steps under this are never judged by speed: two fixes can come almost together. */
        private const val ALWAYS_COUNT_METERS = 60.0
        /** Positions less exact than this make up speeds. */
        private const val MAX_SPEED_ACCURACY_METERS = 25f
        /** Fixes come a little out of order when the phone's last known position arrives late. */
        private const val LATE_FIX_MS = 10_000L
        private const val MPH_PER_MS = 2.23693629

        /** True when [fix] is from a moment before [previous], so it must be skipped. */
        fun isLate(previous: RawGpsFix, fix: RawGpsFix): Boolean =
            previous.point.timestampMs - fix.point.timestampMs in 1..LATE_FIX_MS

        fun between(previous: RawGpsFix, fix: RawGpsFix): FixStep {
            val seconds = ((fix.point.timestampMs - previous.point.timestampMs) / 1000.0).coerceAtLeast(0.25)
            val meters = GpsTelemetryManager.haversineMeters(
                previous.point.lat, previous.point.lng, fix.point.lat, fix.point.lng
            )
            val mph = meters / seconds * MPH_PER_MS
            val counts = when {
                meters < JITTER_METERS -> false
                meters < ALWAYS_COUNT_METERS -> true
                meters < GAP_METERS -> mph <= MAX_STEP_MPH
                else -> seconds <= MAX_GAP_SECONDS && mph <= MAX_GAP_MPH
            }
            val exact = maxOf(previous.accuracyMeters, fix.accuracyMeters) <= MAX_SPEED_ACCURACY_METERS
            return FixStep(
                meters = if (counts) meters else 0.0,
                derivedSpeedMph = mph.takeIf { counts && exact && it <= MAX_GAP_MPH }
            )
        }
    }
}
