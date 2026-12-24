package com.kudari.app.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.kudari.app.MainActivity
import com.kudari.app.R
import java.util.concurrent.TimeUnit

/**
 * Once a day, with a network connection, checks GitHub for a newer Kudari release and posts
 * "Kudari has a new update!". Tapping it opens the app, where the update prompt offers the install.
 * Never notifies twice for the same version, nor for one the driver chose "Later" on.
 */
class UpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val updater = AppUpdater(applicationContext)
        if (!updater.isEnabled() || !updater.autoChecksEnabled()) return Result.success()
        val update = updater.checkForUpdate().getOrElse { return Result.success() } ?: return Result.success()
        if (!shouldNotify(update.versionCode, updater.lastNotifiedVersion(), updater.wasPromptDismissed(update.versionCode))) {
            return Result.success()
        }
        if (postNotification(applicationContext, update)) updater.markNotified(update.versionCode)
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "kudari_update_check"
        const val CHANNEL_ID = "app_updates"
        /** 4107 is the running drive and 4108 the car start. */
        private const val NOTIFICATION_ID = 4109

        /** Notify once per version, and not for a version the driver chose "Later" on. */
        fun shouldNotify(versionCode: Int, lastNotified: Int, dismissed: Boolean): Boolean =
            !dismissed && versionCode > lastNotified

        /** Starts the daily check. Safe to call on every app start; an existing schedule is kept. */
        fun schedule(context: Context) {
            val updater = AppUpdater(context)
            if (!updater.isEnabled() || !updater.autoChecksEnabled()) return
            val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            // WorkManager can be missing in tests; the update check is a convenience, never a crash.
            runCatching {
                WorkManager.getInstance(context)
                    .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
            }
        }

        /** Stops the daily check (automatic updates turned off in Settings). */
        fun cancel(context: Context) {
            runCatching { WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME) }
        }

        /** Posts the notification; false when notifications are off or not allowed. */
        fun postNotification(context: Context, update: AvailableUpdate): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) return false
            val manager = NotificationManagerCompat.from(context)
            if (!manager.areNotificationsEnabled()) return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(NotificationManager::class.java)
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(CHANNEL_ID, "App updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
                            description = "Tells you when a new version of Kudari is ready to install"
                        }
                    )
                }
            }
            val open = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_rally_steering_wheel)
                .setContentTitle("Kudari has a new update!")
                .setContentText("Version ${update.versionName} is ready. Tap to install.")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            return try {
                manager.notify(NOTIFICATION_ID, notification)
                true
            } catch (e: SecurityException) {
                false
            }
        }
    }
}
