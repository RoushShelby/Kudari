package com.kudari.app.tracking

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.kudari.app.MainActivity
import com.kudari.app.R

/**
 * Foreground service that runs for the length of a drive (Start Drive until Stop & Save).
 *
 * It does no tracking itself: the GPS and sensor streams live in the drive view model. What it
 * does is keep the app in the foreground state while a drive is active, so Android keeps
 * delivering full-rate location fixes after the driver presses the power button and the screen
 * goes off. It also holds a PARTIAL wake lock (CPU only, never the screen) so the per-second
 * drive tick keeps running with the screen off.
 */
class DriveTrackingService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            ensureChannel()
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), type)
        } catch (e: Exception) {
            // E.g. location permission revoked mid-session. Tracking still works while the app is visible.
            Log.w(TAG, "Could not enter foreground for drive tracking: ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }
        acquireWakeLock()
        // The drive state lives in the app process; if the system kills it there is nothing to resume.
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // App swiped away from recents: the drive (and its view model) is gone, so stop with it.
        stopTracking()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    private fun stopTracking() {
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Kudari:DriveTracking").apply {
            setReferenceCounted(false)
            // Safety cap so a lost stop signal can never drain the battery indefinitely.
            acquire(MAX_DRIVE_WAKE_MS)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.drive_tracking_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.drive_tracking_channel_description)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            ),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_rally_steering_wheel)
            .setContentTitle(getString(R.string.drive_tracking_notification_title))
            .setContentText(getString(R.string.drive_tracking_notification_text))
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val TAG = "DriveTrackingService"
        private const val CHANNEL_ID = "drive_tracking"
        private const val NOTIFICATION_ID = 4107
        private const val MAX_DRIVE_WAKE_MS = 12L * 60L * 60L * 1000L

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, DriveTrackingService::class.java)
                )
            } catch (e: Exception) {
                Log.w(TAG, "Could not start drive tracking service: ${e.message}")
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, DriveTrackingService::class.java))
        }
    }
}
