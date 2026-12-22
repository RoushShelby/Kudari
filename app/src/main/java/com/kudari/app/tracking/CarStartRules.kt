package com.kudari.app.tracking

/** Why a drive is starting without the driver pressing Start Drive. */
enum class CarStartCue(val startedMessage: String, val askTitle: String) {
    BLUETOOTH("Car Bluetooth connected: drive started", "Car connected"),
    MOTION("Driving detected: drive started", "Looks like you're driving")
}

/** When a cue from the car may start a drive. Free of Android types so it is unit tested. */
object CarStartRules {
    enum class Decision {
        /** Do nothing. */
        IGNORE,
        /** Start recording right away. */
        START,
        /** Android won't allow location from the background: show a notification to tap. */
        ASK
    }

    /** Driving sensed longer ago than this is old news (delivered late, or after a reboot). */
    const val MAX_CUE_AGE_MS = 5 * 60_000L

    /** A drive with no GPS fix at all for this long (an underground garage) is ended and saved. */
    const val NO_FIX_STOP_MS = 10 * 60_000L

    /**
     * [autoStartStopOn] is the main "Auto start and stop drives" setting. It must be on, because
     * it is also what ends the drive once parked. [backgroundLocation] is "Allow all the time".
     */
    fun decide(
        cueEnabled: Boolean,
        autoStartStopOn: Boolean,
        locationAllowed: Boolean,
        backgroundLocation: Boolean,
        appVisible: Boolean,
        alreadyRecording: Boolean
    ): Decision = when {
        !cueEnabled || !autoStartStopOn || !locationAllowed || alreadyRecording -> Decision.IGNORE
        backgroundLocation || appVisible -> Decision.START
        else -> Decision.ASK
    }

    fun isFresh(cueAgeMs: Long): Boolean = cueAgeMs <= MAX_CUE_AGE_MS

    /** Bluetooth addresses are compared without regard to case. */
    fun isPickedCar(address: String?, picked: Set<String>): Boolean =
        address != null && picked.any { it.equals(address, ignoreCase = true) }
}
