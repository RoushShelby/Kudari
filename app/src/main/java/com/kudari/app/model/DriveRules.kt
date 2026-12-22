package com.kudari.app.model

/**
 * Small rules about drives, kept free of Android types so they are unit tested.
 */
object DriveRules {
    /** Drives shorter than this aren't saved. */
    const val MIN_SAVE_SECONDS = 10L
    /** Drives that cover less ground than this aren't saved (a phone moved around a parked car). */
    const val MIN_SAVE_METERS = 50.0

    /** True when a finished drive is too short or too small to keep. */
    fun tooShortToSave(durationSeconds: Long, distanceMeters: Double): Boolean =
        durationSeconds < MIN_SAVE_SECONDS || distanceMeters < MIN_SAVE_METERS

    /** How long the "Drive saved" card stays before it hides itself (a bar on it counts down). */
    const val SAVED_CARD_MS = 5_000L

    /** Trips that still show their start and end points: only the latest drive. */
    const val RECENT_TRIPS_WITH_ENDPOINTS = 1

    /**
     * Keep the screen awake: while a drive runs, while following a route, and while the car is
     * moving or was moving in the last [awakeAfterMovingMs] (stops at lights and in traffic).
     */
    fun keepScreenAwake(
        driveActive: Boolean,
        navigating: Boolean,
        lastMovingAtMs: Long,
        nowMs: Long,
        awakeAfterMovingMs: Long = 5 * 60_000L
    ): Boolean = driveActive || navigating || (lastMovingAtMs > 0L && nowMs - lastMovingAtMs <= awakeAfterMovingMs)

    /** Above this speed the car counts as moving for the screen and the bottom bar. */
    const val MOVING_MPH = 5.0

    /**
     * Search typing during a drive opens only when stopped (or for a passenger). Once it is open,
     * it closes again when the car pulls away faster than [MOVING_MPH], unless a passenger is
     * typing. The gap above the 3 mph "stopped" line keeps GPS jitter at a light from closing it.
     */
    fun closeDriveSearch(searchOpen: Boolean, passengerMode: Boolean, speedMph: Double): Boolean =
        searchOpen && !passengerMode && speedMph > MOVING_MPH

    /**
     * Whether the drive search may be on screen at all: never once the car is moving faster than
     * [MOVING_MPH], unless a passenger is typing. Anything that kept it open (a focused field,
     * suggestions still listed) is overruled.
     */
    fun driveSearchAllowed(passengerMode: Boolean, speedMph: Double): Boolean =
        passengerMode || speedMph <= MOVING_MPH

    /** How long the bottom bar stays up after a tap while it is hidden. */
    const val NAV_BAR_PEEK_MS = 6_000L

    /**
     * The bottom tab bar hides while driving (a drive running, or faster than [MOVING_MPH]) so the
     * map gets the room, and comes back for a few seconds when the screen is tapped.
     */
    fun hideBottomBar(driveActive: Boolean, speedMph: Double, peeking: Boolean): Boolean =
        !peeking && (driveActive || speedMph > MOVING_MPH)
}

/**
 * Starts a drive when the car has clearly started driving, and ends one after it has been parked
 * a while. Feed it every GPS fix; it answers with what to do.
 *
 * Start: faster than [startMph] for [startHoldMs], covering at least [startMeters]. Walking,
 * cycling at a jog, or GPS jumps don't add up to that.
 * With a route ready to go ([onFix]'s routeReady) setting off is enough: [routeStartMph] for
 * [routeStartHoldMs] over [routeStartMeters], so directions are up before the first turn.
 * Stop: slower than [stoppedMph] for [stopAfterMs] (about five minutes), so lights, drive-throughs
 * and traffic jams don't end the drive. A drive the driver paused is never ended automatically.
 */
class AutoDriveDetector(
    private val startMph: Double = 12.0,
    private val startHoldMs: Long = 20_000L,
    private val startMeters: Double = 200.0,
    private val stoppedMph: Double = 3.0,
    private val stopAfterMs: Long = 5 * 60_000L,
    private val routeStartMph: Double = 8.0,
    private val routeStartHoldMs: Long = 3_000L,
    private val routeStartMeters: Double = 15.0
) {
    enum class Action { NONE, START, STOP }

    private var fastSinceMs = -1L
    private var fastMeters = 0.0
    private var stoppedSinceMs = -1L
    /** After the driver ends a drive by hand, don't start another until the car has stopped. */
    private var suppressUntilStopped = false

    fun reset() {
        fastSinceMs = -1L
        fastMeters = 0.0
        stoppedSinceMs = -1L
    }

    /** The driver ended a drive themselves while moving: wait for a stop before auto-starting again. */
    fun onManualStop(speedMph: Double) {
        reset()
        suppressUntilStopped = speedMph > stoppedMph
    }

    fun onFix(
        speedMph: Double,
        movedMeters: Double,
        recording: Boolean,
        paused: Boolean,
        nowMs: Long,
        /** A destination is picked and its route is on screen, waiting for the drive to start. */
        routeReady: Boolean = false
    ): Action {
        if (speedMph < stoppedMph) suppressUntilStopped = false
        if (!recording && !paused) {
            stoppedSinceMs = -1L
            // A destination picked after ending a drive is a new trip, even if the car never stopped.
            if (suppressUntilStopped && !routeReady) return Action.NONE
            val fromMph = if (routeReady) routeStartMph else startMph
            val holdMs = if (routeReady) routeStartHoldMs else startHoldMs
            val overMeters = if (routeReady) routeStartMeters else startMeters
            if (speedMph >= fromMph) {
                if (fastSinceMs < 0L) {
                    fastSinceMs = nowMs
                    fastMeters = 0.0
                }
                fastMeters += movedMeters
                if (nowMs - fastSinceMs >= holdMs && fastMeters >= overMeters) {
                    reset()
                    return Action.START
                }
            } else if (speedMph < fromMph * 0.5) {
                fastSinceMs = -1L
                fastMeters = 0.0
            }
            return Action.NONE
        }
        fastSinceMs = -1L
        fastMeters = 0.0
        if (paused) {
            stoppedSinceMs = -1L
            return Action.NONE
        }
        if (speedMph < stoppedMph) {
            if (stoppedSinceMs < 0L) stoppedSinceMs = nowMs
            if (nowMs - stoppedSinceMs >= stopAfterMs) {
                stoppedSinceMs = -1L
                return Action.STOP
            }
        } else {
            stoppedSinceMs = -1L
        }
        return Action.NONE
    }
}
