package com.kudari.app.tracking

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What may start a drive while Kudari is closed. Everything is off until the driver turns it on. */
data class CarStartSettings(
    /** Start when one of [carAddresses] connects over Bluetooth. */
    val bluetoothEnabled: Boolean = false,
    /** Bluetooth addresses of the cars the driver picked. */
    val carAddresses: Set<String> = emptySet(),
    /** Start when the phone senses it is in a moving vehicle. */
    val motionEnabled: Boolean = false
) {
    val anyEnabled: Boolean get() = bluetoothEnabled || motionEnabled
}

/**
 * Settings for starting drives with the app closed. Kept in a file of their own, out of Android's
 * cloud backup, because they name the driver's Bluetooth devices.
 */
class CarStartStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(
        CarStartSettings(
            bluetoothEnabled = prefs.getBoolean(KEY_BLUETOOTH, false),
            carAddresses = prefs.getStringSet(KEY_CARS, emptySet()).orEmpty().toSet(),
            motionEnabled = prefs.getBoolean(KEY_MOTION, false)
        )
    )
    val settings: StateFlow<CarStartSettings> = _settings.asStateFlow()

    fun setBluetoothEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BLUETOOTH, enabled).apply()
        _settings.update { it.copy(bluetoothEnabled = enabled) }
    }

    fun setMotionEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MOTION, enabled).apply()
        _settings.update { it.copy(motionEnabled = enabled) }
    }

    fun setCar(address: String, selected: Boolean) {
        val current = _settings.value.carAddresses
        val cars = if (selected) current + address else current - address
        prefs.edit().putStringSet(KEY_CARS, cars).apply()
        _settings.update { it.copy(carAddresses = cars) }
    }

    companion object {
        /** Listed in backup_rules.xml and data_extraction_rules.xml. */
        const val PREFS_NAME = "kudari_car_start"
        private const val KEY_BLUETOOTH = "bluetooth_start"
        private const val KEY_CARS = "car_addresses"
        private const val KEY_MOTION = "motion_start"
    }
}
