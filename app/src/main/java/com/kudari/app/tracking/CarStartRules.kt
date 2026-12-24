package com.kudari.app.tracking

/** A Bluetooth device paired with the phone, for picking the car in Settings. */
data class PairedDevice(val address: String, val name: String, val kind: CarStartRules.DeviceKind)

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

    /** What a paired device most likely is, going by what it says about itself over Bluetooth. */
    enum class DeviceKind { CAR, UNKNOWN, OTHER }

    /**
     * [deviceClass] is Android's `BluetoothClass.getDeviceClass()`, null when the device gives none.
     * Cars say car audio or hands-free; watches, controllers, earbuds and computers say so too.
     */
    fun deviceKind(deviceClass: Int?): DeviceKind = when {
        deviceClass == null -> DeviceKind.UNKNOWN
        deviceClass == CLASS_CAR_AUDIO || deviceClass == CLASS_HANDS_FREE -> DeviceKind.CAR
        // No category at all, or audio of no particular sort.
        deviceClass == 0 || deviceClass == CLASS_UNCATEGORIZED || deviceClass == CLASS_AUDIO -> DeviceKind.UNKNOWN
        else -> DeviceKind.OTHER
    }

    /**
     * The devices to offer when picking a car: the ones that say they are cars, or when none does,
     * the ones that say nothing. A device already picked always shows, so it can be turned off.
     */
    fun likelyCars(devices: List<PairedDevice>, picked: Set<String>): List<PairedDevice> {
        val wanted = if (devices.any { it.kind == DeviceKind.CAR }) DeviceKind.CAR else DeviceKind.UNKNOWN
        return devices.filter { it.kind == wanted || isPickedCar(it.address, picked) }
    }

    private const val CLASS_CAR_AUDIO = 0x0420
    private const val CLASS_HANDS_FREE = 0x0408
    private const val CLASS_AUDIO = 0x0400
    private const val CLASS_UNCATEGORIZED = 0x1F00

    fun isFresh(cueAgeMs: Long): Boolean = cueAgeMs <= MAX_CUE_AGE_MS

    /** Bluetooth addresses are compared without regard to case. */
    fun isPickedCar(address: String?, picked: Set<String>): Boolean =
        address != null && picked.any { it.equals(address, ignoreCase = true) }
}
