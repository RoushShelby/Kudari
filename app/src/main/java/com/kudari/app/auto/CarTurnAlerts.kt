package com.kudari.app.auto

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.car.app.notification.CarAppExtender
import androidx.car.app.notification.CarNotificationManager
import androidx.core.app.NotificationCompat
import com.kudari.app.R
import com.kudari.app.model.UnitFormatter
import com.kudari.app.navigation.PaceNoteGrade
import com.kudari.app.navigation.PaceNoteGuidance

/**
 * When to pop up a turn on the car screen: once per turn, about 0.1 mi before it on streets and
 * 0.5 mi before it on freeways (driving 50 mph or faster, or the turn is an exit). Pure logic so
 * it is unit tested.
 */
class TurnAlertPlanner {
    private var alertedTurn: String? = null

    /** True when this turn should pop up now. [turnKey] identifies the turn along the route. */
    fun shouldAlert(turnKey: String, distanceToTurnMeters: Double, speedMph: Double, isExit: Boolean): Boolean {
        if (turnKey == alertedTurn) return false
        val freeway = isExit || speedMph >= FREEWAY_MPH
        val threshold = if (freeway) FREEWAY_ALERT_METERS else STREET_ALERT_METERS
        if (distanceToTurnMeters > threshold || distanceToTurnMeters < 0.0) return false
        alertedTurn = turnKey
        return true
    }

    fun reset() {
        alertedTurn = null
    }

    companion object {
        const val FREEWAY_MPH = 50.0
        /** 0.1 mi. */
        const val STREET_ALERT_METERS = 161.0
        /** 0.5 mi. */
        const val FREEWAY_ALERT_METERS = 805.0

        /** Which turn this is: the call plus where it sits along the route (to ~20 m). */
        fun turnKey(g: PaceNoteGuidance): String {
            val alongRoute = g.remainingMeters - g.distanceToTurnMeters
            return "${g.note.callout}|${g.roadName}|${(alongRoute / 20.0).toLong()}"
        }
    }
}

/**
 * Posts the next turn as a heads-up notification that Android Auto shows on the car screen, for
 * when another app (music, messages) is in front of the map.
 */
class CarTurnNotifier(private val context: Context) {
    private val planner = TurnAlertPlanner()

    fun onGuidance(guidance: PaceNoteGuidance?, speedMph: Double, useMetric: Boolean) {
        if (guidance == null || guidance.offRoute) {
            if (guidance == null) clear()
            return
        }
        val key = TurnAlertPlanner.turnKey(guidance)
        val isExit = guidance.note.grade == PaceNoteGrade.EXIT
        if (!planner.shouldAlert(key, guidance.distanceToTurnMeters, speedMph, isExit)) return
        post(guidance, useMetric)
    }

    private fun post(g: PaceNoteGuidance, useMetric: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return
        runCatching {
            ensureChannel()
            val title = "${UnitFormatter.formatDistance(g.distanceToTurnMeters, useMetric)} · ${g.note.instruction}"
            val text = g.roadName ?: g.destinations ?: "Next turn"
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_rally_steering_wheel)
                .setContentTitle(title)
                .setContentText(text)
                .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setOnlyAlertOnce(false)
                .setAutoCancel(true)
                .setTimeoutAfter(20_000L)
                .extend(
                    CarAppExtender.Builder()
                        .setContentTitle(title)
                        .setContentText(text)
                        .setSmallIcon(R.drawable.ic_rally_steering_wheel)
                        .setImportance(NotificationManager.IMPORTANCE_HIGH)
                        .build()
                )
                .build()
            CarNotificationManager.from(context).notify(NOTIFICATION_ID, notification)
        }.onFailure { e -> Log.w("CarTurnNotifier", "Turn alert skipped: ${e.message}") }
    }

    fun clear() {
        planner.reset()
        runCatching { CarNotificationManager.from(context).cancel(NOTIFICATION_ID) }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Turn alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "The next turn, shown on the car screen shortly before it"
                setSound(null, null)
            }
        )
    }

    private companion object {
        const val CHANNEL_ID = "turn_alerts"
        const val NOTIFICATION_ID = 4711
    }
}
