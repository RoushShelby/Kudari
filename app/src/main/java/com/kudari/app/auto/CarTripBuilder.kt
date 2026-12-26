package com.kudari.app.auto

import android.content.Context
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.navigation.model.Trip
import com.kudari.app.model.RecordingState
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
     * True while a destination is set and we are waiting for its route (before turns arrive),
     * and no routing error has occurred.
     */
    fun isRouteLoading(snap: AutoTelemetrySnapshot): Boolean =
        snap.selectedDestination != null &&
            snap.paceNote == null &&
            snap.routeError == null &&
            (snap.routeLoading || snap.activeRoute == null)

    /**
     * Whether Android Auto should be in active navigation mode (between navigationStarted and
     * navigationEnded, receiving updateTrip calls). Never true before a drive has started.
     */
    fun shouldGuide(snap: AutoTelemetrySnapshot, activelyNavigating: Boolean): Boolean =
        snap.recordingState != RecordingState.IDLE &&
            (snap.paceNote != null ||
                isRouteLoading(snap) ||
                (snap.rerouting && (activelyNavigating || snap.selectedDestination != null)))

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
     * Builds the destination [TravelEstimate] shown on `NavigationTemplate`.
     * - While driving: uses [PaceNoteGuidance.remainingMeters] and scaled remaining time.
     * - Before driving starts (idle with destination + route): uses the route's full distance and duration.
     */
    fun templateDestinationEstimate(
        snap: AutoTelemetrySnapshot,
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): TravelEstimate? {
        if (snap.rerouting) return null
        if (snap.recordingState == RecordingState.IDLE) {
            val route = snap.activeRoute ?: return null
            if (snap.selectedDestination == null) return null
            val totalMeters = route.distanceMeters.coerceAtLeast(0.0)
            val totalSeconds = when {
                route.durationSeconds > 0L -> route.durationSeconds
                totalMeters > 0.0 -> (totalMeters / FALLBACK_SPEED_MPS).roundToLong().coerceAtLeast(1L)
                else -> 0L
            }
            return TravelEstimate.Builder(
                CarRoutingInfo.distance(totalMeters, snap.useMetricUnits),
                arrivalTime(nowMs, totalSeconds, timeZone)
            )
                .setRemainingTimeSeconds(totalSeconds)
                .build()
        }
        val guidance = snap.paceNote ?: return null
        if (guidance.offRoute) return null
        return destinationEstimate(snap, guidance, nowMs, timeZone)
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

        val step = CarRoutingInfo.buildStep(context, guidance, includeInto = true)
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

/**
 * Decides when the `NavigationTemplate` should refresh so turn changes, remaining distance,
 * route previews, and the estimated arrival minute stay fresh (even stopped in traffic),
 * while refreshing at most once per [minIntervalMs].
 */
internal class CarTemplateRefreshTracker(private val minIntervalMs: Long = 1_000L) {
    private var lastKey: String? = null
    private var lastRefreshMs: Long? = null

    fun keyFor(snap: AutoTelemetrySnapshot, guiding: Boolean, nowWallMs: Long): String? {
        val etaMinute = estimatedArrivalMinute(snap, nowWallMs)
        val hasDest = snap.selectedDestination != null
        val guidance = snap.paceNote
        if (guidance != null && snap.recordingState != RecordingState.IDLE) {
            return "turn|${guidance.note.callout}|${guidance.roadName}|" +
                "${(guidance.distanceToTurnMeters / 25).toInt()}|" +
                "${(guidance.remainingMeters / 100).toInt()}|" +
                "${guidance.offRoute}|${snap.rerouting}|${snap.useMetricUnits}|$hasDest|$etaMinute"
        }
        if ((snap.rerouting || CarTripBuilder.isRouteLoading(snap)) && guiding) {
            return "loading|${snap.selectedDestination?.lat}|${snap.selectedDestination?.lng}|${snap.rerouting}"
        }
        if (snap.recordingState == RecordingState.IDLE && snap.selectedDestination != null && snap.activeRoute != null) {
            return "preview|${snap.selectedDestination.lat}|${snap.selectedDestination.lng}|" +
                "${snap.activeRoute.id}|${snap.activeRoute.distanceMeters.toLong()}|" +
                "${snap.activeRoute.durationSeconds}|${snap.useMetricUnits}|$etaMinute"
        }
        if (hasDest) {
            return "dest|${snap.selectedDestination?.lat}|${snap.selectedDestination?.lng}|${snap.routeError}"
        }
        return null
    }

    fun shouldRefresh(
        snap: AutoTelemetrySnapshot,
        guiding: Boolean,
        nowElapsedMs: Long,
        nowWallMs: Long
    ): Boolean {
        val key = keyFor(snap, guiding, nowWallMs)
        if (key == lastKey) return false
        val last = lastRefreshMs
        if (last != null && nowElapsedMs - last < minIntervalMs) return false
        lastKey = key
        lastRefreshMs = nowElapsedMs
        return true
    }

    fun recordImmediateRefresh(snap: AutoTelemetrySnapshot, guiding: Boolean, nowElapsedMs: Long, nowWallMs: Long) {
        lastKey = keyFor(snap, guiding, nowWallMs)
        lastRefreshMs = nowElapsedMs
    }

    private fun estimatedArrivalMinute(snap: AutoTelemetrySnapshot, nowWallMs: Long): Long? {
        val estimate = CarTripBuilder.templateDestinationEstimate(snap, nowMs = nowWallMs) ?: return null
        val arrivalMs = estimate.arrivalTimeAtDestination?.timeSinceEpochMillis ?: return null
        return arrivalMs / 60_000L
    }
}

/**
 * Tracks Android Auto navigation ownership between Kudari and other nav apps.
 * Once another nav app takes over (`onStopNavigation`), Kudari stays quiet across routine route
 * refreshes until either guidance ends or the driver explicitly picks a new destination on the car.
 */
internal class CarNavigationHandover {
    var activelyNavigating: Boolean = false
        private set
    var navigationHandedOff: Boolean = false
        private set

    fun onHostStoppedNavigation(setVoiceSuppressed: (Boolean) -> Unit) {
        activelyNavigating = false
        navigationHandedOff = true
        setVoiceSuppressed(true)
    }

    /**
     * Explicit destination pick from the car screen: takes navigation back if another nav app had
     * taken over, restores spoken voice, and starts navigation if [shouldGuide] is true.
     * Returns true when `navigationStarted()` transitioned from false to true.
     */
    fun onCarDestinationPicked(
        shouldGuide: Boolean,
        setVoiceSuppressed: (Boolean) -> Unit,
        startNavigation: () -> Boolean
    ): Boolean {
        if (navigationHandedOff) {
            navigationHandedOff = false
            setVoiceSuppressed(false)
        }
        if (shouldGuide && !activelyNavigating) {
            if (startNavigation()) {
                activelyNavigating = true
                return true
            }
        }
        return false
    }

    /**
     * Routine sync from telemetry snapshots. Never clears [navigationHandedOff] while [guiding]
     * stays true, so routine route refreshes cannot steal navigation back from another app.
     * Returns true when navigation state changed.
     */
    fun syncGuiding(
        guiding: Boolean,
        setVoiceSuppressed: (Boolean) -> Unit,
        startNavigation: () -> Boolean,
        endNavigation: () -> Boolean
    ): Boolean {
        if (!guiding && navigationHandedOff) {
            navigationHandedOff = false
            setVoiceSuppressed(false)
        }
        if (guiding && navigationHandedOff) return false
        if (guiding == activelyNavigating) return false
        val ok = if (guiding) startNavigation() else endNavigation()
        if (ok) activelyNavigating = guiding
        return ok
    }
}
