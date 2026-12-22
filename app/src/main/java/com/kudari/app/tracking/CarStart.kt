package com.kudari.app.tracking

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.DetectedActivity
import com.kudari.app.AppContainer
import com.kudari.app.MainActivity
import com.kudari.app.R
import com.kudari.app.auto.DriveAutoBridge

/** A Bluetooth device paired with the phone, for picking the car in Settings. */
data class PairedDevice(val address: String, val name: String, val looksLikeCar: Boolean)

/** Starts drives from the car's Bluetooth or from sensed driving, including with the app closed. */
object CarStart {
    private const val TAG = "CarStart"
    private const val CHANNEL_ID = "drive_start"
    private const val NOTIFICATION_ID = 4108
    private const val ASK_TIMEOUT_MS = 10 * 60_000L
    const val EXTRA_START_DRIVE = "com.kudari.app.START_DRIVE"

    /** The car connected or driving was sensed: start a drive, ask, or do nothing. */
    fun onCue(context: Context, cue: CarStartCue) {
        val container = AppContainer.get(context)
        val settings = container.carStartStore.settings.value
        val decision = CarStartRules.decide(
            cueEnabled = if (cue == CarStartCue.BLUETOOTH) settings.bluetoothEnabled else settings.motionEnabled,
            autoStartStopOn = container.backupPrefsStore.backupSettings.value.autoDriveDetection,
            locationAllowed = hasFineLocation(context),
            backgroundLocation = hasBackgroundLocation(context),
            appVisible = CarStartSession.uiVisible,
            alreadyRecording = DriveAutoBridge.isDriveRunning()
        )
        when (decision) {
            CarStartRules.Decision.IGNORE -> Unit
            // Android can still refuse a start from the background; then ask instead.
            CarStartRules.Decision.START -> if (!DriveTrackingService.startFromCar(context, cue)) ask(context, cue)
            CarStartRules.Decision.ASK -> ask(context, cue)
        }
    }

    // --- Permissions ---

    fun hasFineLocation(context: Context) = granted(context, Manifest.permission.ACCESS_FINE_LOCATION)

    /** "Allow all the time". Before Android 10 the normal location permission covers it. */
    fun hasBackgroundLocation(context: Context) =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            granted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    fun hasBluetooth(context: Context) =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || granted(context, Manifest.permission.BLUETOOTH_CONNECT)

    fun hasMotion(context: Context) =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || granted(context, Manifest.permission.ACTIVITY_RECOGNITION)

    private fun granted(context: Context, permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    // --- Paired Bluetooth devices ---

    /** Devices paired with the phone, likely cars first. Empty without permission or Bluetooth. */
    @SuppressLint("MissingPermission")
    fun pairedDevices(context: Context): List<PairedDevice> {
        if (!hasBluetooth(context)) return emptyList()
        return try {
            context.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty()
                .map { device ->
                    val type = device.bluetoothClass?.deviceClass
                    PairedDevice(
                        address = device.address,
                        name = device.name?.takeIf { it.isNotBlank() } ?: device.address,
                        looksLikeCar = type == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO ||
                            type == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE
                    )
                }
                .sortedWith(compareByDescending<PairedDevice> { it.looksLikeCar }.thenBy { it.name.lowercase() })
        } catch (e: SecurityException) {
            Log.w(TAG, "Paired devices unavailable: ${e.message}")
            emptyList()
        }
    }

    // --- Sensed driving ---

    /**
     * Turns driving detection on or off to match the settings. Android forgets it after a restart
     * or an app update, so this also runs then and at every app start.
     */
    @SuppressLint("MissingPermission")
    fun syncMotionDetection(context: Context) {
        val app = context.applicationContext
        if (!hasMotion(app)) return
        val enabled = AppContainer.get(app).carStartStore.settings.value.motionEnabled
        // Mutable because Play services writes the detected activity into the intent.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val pending = PendingIntent.getBroadcast(
            app,
            0,
            Intent(app, CarMotionReceiver::class.java).setAction(CarMotionReceiver.ACTION_TRANSITION),
            flags
        )
        try {
            val client = ActivityRecognition.getClient(app)
            val task = if (enabled) {
                val enterVehicle = ActivityTransition.Builder()
                    .setActivityType(DetectedActivity.IN_VEHICLE)
                    .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_ENTER)
                    .build()
                client.requestActivityTransitionUpdates(ActivityTransitionRequest(listOf(enterVehicle)), pending)
            } else {
                client.removeActivityTransitionUpdates(pending)
            }
            task.addOnFailureListener { Log.w(TAG, "Driving detection update failed: ${it.message}") }
        } catch (e: SecurityException) {
            Log.w(TAG, "Driving detection not allowed: ${e.message}")
        }
    }

    // --- "Tap to start" notification ---

    @SuppressLint("MissingPermission")
    private fun ask(context: Context, cue: CarStartCue) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.drive_start_channel_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply { description = context.getString(R.string.drive_start_channel_description) }
            )
        }
        val open = PendingIntent.getActivity(
            context,
            1,
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_START_DRIVE, cue.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        nm.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_rally_steering_wheel)
                .setContentTitle(cue.askTitle)
                .setContentText(context.getString(R.string.drive_start_notification_text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setTimeoutAfter(ASK_TIMEOUT_MS)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
        )
    }

    fun cancelAsk(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }
}
