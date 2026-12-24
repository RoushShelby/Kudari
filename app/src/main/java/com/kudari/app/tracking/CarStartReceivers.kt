package com.kudari.app.tracking

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.content.IntentCompat
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity
import com.kudari.app.AppContainer

/** A Bluetooth device connected. Only the cars picked in Settings start a drive. */
class CarBluetoothReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BluetoothDevice.ACTION_ACL_CONNECTED) return
        val settings = AppContainer.get(context).carStartStore.settings.value
        if (!settings.bluetoothEnabled) return
        val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        if (CarStartRules.isPickedCar(device?.address, settings.carAddresses)) {
            CarStart.onCue(context, CarStartCue.BLUETOOTH)
        }
    }
}

/** Driving was sensed, or the phone restarted or updated Kudari and detection must be set up again. */
class CarMotionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> CarStart.syncMotionDetection(context)
            ACTION_TRANSITION -> {
                val events = ActivityTransitionResult.extractResult(intent)?.transitionEvents.orEmpty()
                val driving = events.any { event ->
                    event.activityType == DetectedActivity.IN_VEHICLE &&
                        event.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER &&
                        CarStartRules.isFresh(SystemClock.elapsedRealtime() - event.elapsedRealTimeNanos / 1_000_000L)
                }
                if (driving) CarStart.onCue(context, CarStartCue.MOTION)
            }
        }
    }

    companion object {
        const val ACTION_TRANSITION = "com.kudari.app.VEHICLE_TRANSITION"
    }
}
