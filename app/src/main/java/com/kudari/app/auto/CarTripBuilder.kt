package com.kudari.app.auto

import android.content.Context
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.navigation.model.Trip
import com.kudari.app.navigation.PaceNoteGuidance
import com.kudari.app.navigation.TripInfo
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToLong

/**
 * Builds Android Auto [Trip] and [TravelEstimate] objects from the live [AutoTelemetrySnapshot]
 * so the head unit and instrument cluster receive step, distance, road, and arrival updates.
 */
object CarTripBuilder {

    private const val FALLBACK_SPEED_MPS = 15.0

    /**
     * Remaining travel time in seconds to the destination, scaling the active route's travel time
     * by [PaceNoteGuidance.remainingMeters] (or falling back to a steady road speed if no route
     * duration is available).
     */
    fun remainingSeconds(snap: AutoTelemetrySnapshot, guidance: PaceNoteGuidance): Long {
        val remainingMeters = guidance.remainingMeters.coerceAtLeast(0.0)
        if (remainingMeters <= 0.0) return 0L
        val route = snap.activeRoute
        if (route != null && route.durationSeconds > 0L) {
            return TripInfo.remainingSeconds(route.durationSeconds, route.distanceMeters, remainingMeters)
        }
        return (remainingMeters / FALLBACK_SPEED_MPS).roundToLong().coerceAtLeast(1L)
    }

    /**
     * Builds the destination [TravelEstimate] using [PaceNoteGuidance.remainingMeters] for the
     * distance left and an arrival clock time derived from [nowMs] and [timeZone].
     */
    fun destinationEstimate(
        snap: AutoTelemetrySnapshot,
        guidance: PaceNoteGuidance,
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): TravelEstimate {
        val remainingMeters = guidance.remainingMeters.coerceAtLeast(0.0)
        val secondsLeft = remainingSeconds(snap, guidance)
        return TravelEstimate.Builder(
            CarRoutingInfo.distance(remainingMeters, snap.useMetricUnits),
            arrivalTime(nowMs, secondsLeft, timeZone)
        )
            .setRemainingTimeSeconds(secondsLeft)
            .build()
    }

    /**
     * Builds the [Trip] sent to [androidx.car.app.navigation.NavigationManager.updateTrip].
     * Sends a loading trip while rerouting or off-route instead of ending navigation.
     */
    fun buildTrip(
        context: Context,
        snap: AutoTelemetrySnapshot,
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Trip {
        val guidance = snap.paceNote
        if (snap.rerouting || guidance == null || guidance.offRoute) {
            return Trip.Builder().setLoading(true).build()
        }

        val destRemainingSeconds = remainingSeconds(snap, guidance)
        val destEstimate = destinationEstimate(snap, guidance, nowMs, timeZone)

        val selected = snap.selectedDestination
        val destName = selected?.title?.takeIf { it.isNotBlank() } ?: "Destination"
        val destination = Destination.Builder()
            .setName(destName)
            .apply {
                selected?.displayName
                    ?.takeIf { it.isNotBlank() && it != destName }
                    ?.let { setAddress(it) }
            }
            .build()

        val step = CarRoutingInfo.buildStep(context, guidance)
        val stepMeters = guidance.distanceToTurnMeters.coerceAtLeast(0.0)
        val stepSeconds = stepRemainingSeconds(stepMeters, guidance.remainingMeters, destRemainingSeconds)
        val stepEstimate = TravelEstimate.Builder(
            CarRoutingInfo.distance(stepMeters, snap.useMetricUnits),
            arrivalTime(nowMs, stepSeconds, timeZone)
        )
            .setRemainingTimeSeconds(stepSeconds)
            .build()

        return Trip.Builder()
            .addDestination(destination, destEstimate)
            .addStep(step, stepEstimate)
            .apply {
                guidance.roadName?.takeIf { it.isNotBlank() }?.let { setCurrentRoad(it) }
            }
            .build()
    }

    internal fun stepRemainingSeconds(
        distanceToTurnMeters: Double,
        totalRemainingMeters: Double,
        totalRemainingSeconds: Long
    ): Long {
        val stepM = distanceToTurnMeters.coerceAtLeast(0.0)
        if (stepM <= 0.0) return 0L
        if (totalRemainingMeters > 0.0 && totalRemainingSeconds > 0L) {
            val fraction = (stepM / totalRemainingMeters).coerceIn(0.0, 1.0)
            return (totalRemainingSeconds * fraction).roundToLong()
        }
        return (stepM / FALLBACK_SPEED_MPS).roundToLong().coerceAtLeast(1L)
    }

    private fun arrivalTime(nowMs: Long, secondsLeft: Long, timeZone: TimeZone): DateTimeWithZone {
        val arrivalMs = nowMs + secondsLeft.coerceAtLeast(0L) * 1000L
        val offsetSeconds = timeZone.getOffset(arrivalMs) / 1000
        val shortName = timeZone.getDisplayName(
            timeZone.inDaylightTime(Date(arrivalMs)),
            TimeZone.SHORT,
            Locale.US
        )
        return DateTimeWithZone.create(arrivalMs, offsetSeconds, shortName)
    }
}

/**
 * Ensures [androidx.car.app.navigation.NavigationManager.updateTrip] is called at most once per
 * [minIntervalMs] (1 second by default). Reset whenever navigation starts or ends so the first
 * update in a session goes out immediately.
 */
internal class CarTripUpdateThrottle(private val minIntervalMs: Long = 1_000L) {
    private var lastSentMs: Long? = null

    fun shouldSend(nowMs: Long): Boolean {
        val last = lastSentMs
        if (last != null && nowMs - last < minIntervalMs) return false
        lastSentMs = nowMs
        return true
    }

    fun reset() {
        lastSentMs = null
    }
}
