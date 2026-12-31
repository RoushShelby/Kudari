package com.kudari.app.auto

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.car.app.notification.CarAppExtender
import androidx.car.app.notification.CarNotificationManager
import androidx.car.app.notification.CarPendingIntent
import androidx.core.app.NotificationCompat
import com.kudari.app.MainActivity
import com.kudari.app.R
import com.kudari.app.model.UnitFormatter
import com.kudari.app.navigation.CalloutTiming
import com.kudari.app.navigation.PaceNoteGrade
import com.kudari.app.navigation.PaceNoteGuidance
import com.kudari.app.navigation.VoicePromptPlanner

/**
 * When to pop up a turn on the car screen: once per turn, about 0.1 mi before it on streets and
 * 0.5 mi before it on freeways (driving 50 mph or faster, or the turn is an exit). Never later than
 * the spoken turn call, which comes earlier at speed or when the driver picked earlier callouts.
 * Pure logic so it is unit tested.
 */
class TurnAlertPlanner {
    private var alertedTurn: String? = null

    /** True when this turn should pop up now. [turnKey] identifies the turn along the route. */
    fun shouldAlert(
        turnKey: String,
        distanceToTurnMeters: Double,
        speedMph: Double,
        isExit: Boolean,
        timing: CalloutTiming = CalloutTiming.NORMAL
    ): Boolean {
        if (turnKey == alertedTurn) return false
        val freeway = isExit || speedMph >= FREEWAY_MPH
        val spokenCall = VoicePromptPlanner.callStages(useMetric = false, speedMph = speedMph, timing = timing).last().second
        val threshold = maxOf(if (freeway) FREEWAY_ALERT_METERS else STREET_ALERT_METERS, spokenCall)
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
 * Manages Kudari's single ongoing Android Auto navigation notification (id 4711, channel turn_alerts).
 *
 * - Keeps one ongoing navigation notification alive while Kudari is guiding so Android Auto shows
 *   the next turn in the rail when another app is in front.
 * - Quiet updates are silent (`setSilent(true)`, `setOnlyAlertOnce(true)`, importance below high)
 *   and throttled to at most once a second when the text changes.
 * - When [TurnAlertPlanner] triggers a turn pop-up, posts once at high importance and allowed to
 *   alert, then holds high importance with `setOnlyAlertOnce(true)` and `setSilent(true)` for
 *   [HIGH_IMPORTANCE_HOLD_MS] so subsequent quiet updates don't close the heads-up card.
 * - Clears and suppresses all posts whenever another navigation app has taken over ([handedOff]).
 * - Uses a 2-minute timeout refreshed at least once a minute while guiding so it can't linger if
 *   the process is killed.
 */
class CarTurnNotifier(
    private val context: Context,
    private val calloutTiming: () -> CalloutTiming = { CalloutTiming.NORMAL }
) {
    private val planner = TurnAlertPlanner()

    private var showing = false
    private var lastContentKey: String? = null
    private var lastTitle: String? = null
    private var lastText: String? = null
    private var lastPostedMs: Long = Long.MIN_VALUE
    private var lastPostedHigh: Boolean = false
    private var highImportanceUntilMs: Long = Long.MIN_VALUE
    /** At the destination. Stays set until the car clearly leaves, so GPS wobble can't bring the turn back. */
    private var arrived = false

    fun update(
        guiding: Boolean,
        handedOff: Boolean,
        guidance: PaceNoteGuidance?,
        speedMph: Double,
        useMetric: Boolean,
        rerouting: Boolean = false,
        routeLoading: Boolean = false,
        destinationName: String? = null,
        isTestDrive: Boolean = false,
        nowMs: Long = SystemClock.elapsedRealtime()
    ) {
        if (!guiding || handedOff) {
            clear()
            return
        }

        arrived = guidance != null &&
            guidance.note.grade == PaceNoteGrade.FINISH &&
            !guidance.offRoute &&
            !rerouting &&
            guidance.remainingMeters <= (if (arrived) LEFT_DESTINATION_METERS else ARRIVED_THRESHOLD_METERS)
        if (arrived) {
            // The planner keeps its memory: the arrival must not pop up a second time.
            hide()
            return
        }

        if (!hasNotificationPermission()) return

        val title: String
        val baseText: String
        val alertNow: Boolean
        when {
            rerouting || (guidance != null && guidance.offRoute) -> {
                title = "Rerouting"
                baseText = destinationName?.takeIf { it.isNotBlank() } ?: "Recalculating route"
                alertNow = false
            }
            guidance != null -> {
                title = "${UnitFormatter.formatDistance(guidance.distanceToTurnMeters, useMetric)} · ${guidance.note.instruction}"
                baseText = guidance.roadName?.takeIf { it.isNotBlank() }
                    ?: guidance.destinations?.takeIf { it.isNotBlank() }
                    ?: "Next turn"
                val key = TurnAlertPlanner.turnKey(guidance)
                val isExit = guidance.note.grade == PaceNoteGrade.EXIT
                alertNow = planner.shouldAlert(key, guidance.distanceToTurnMeters, speedMph, isExit, calloutTiming())
            }
            routeLoading -> {
                title = "Finding route"
                baseText = destinationName?.takeIf { it.isNotBlank() } ?: "Calculating directions"
                alertNow = false
            }
            else -> {
                title = "Finding route"
                baseText = destinationName?.takeIf { it.isNotBlank() } ?: "Calculating directions"
                alertNow = false
            }
        }
        val text = if (isTestDrive) "Test drive · $baseText" else baseText

        if (alertNow) {
            highImportanceUntilMs = nowMs + HIGH_IMPORTANCE_HOLD_MS
            post(title = title, text = text, highImportance = true, allowAlert = true)
            recordPosted(title, text, nowMs, highImportance = true)
            return
        }

        val keepHigh = nowMs < highImportanceUntilMs
        val contentKey = "$title|$text"
        val textChanged = !showing || contentKey != lastContentKey
        val importanceChanged = showing && keepHigh != lastPostedHigh
        val keepaliveDue = showing && (nowMs - lastPostedMs >= KEEPALIVE_REFRESH_MS)

        if (!textChanged && !importanceChanged && !keepaliveDue) return
        if (showing && !keepaliveDue && (nowMs - lastPostedMs < MIN_UPDATE_INTERVAL_MS)) return

        post(title = title, text = text, highImportance = keepHigh, allowAlert = false)
        recordPosted(title, text, nowMs, highImportance = keepHigh)
    }

    /**
     * Refreshes the ongoing notification at least once a minute while guiding so the 2-minute
     * timeout never expires during long straight stretches or traffic jams.
     */
    fun refreshIfDue(nowMs: Long = SystemClock.elapsedRealtime()) {
        if (!showing) return
        if (nowMs - lastPostedMs < KEEPALIVE_REFRESH_MS) return
        if (!hasNotificationPermission()) return
        val title = lastTitle ?: return
        val text = lastText ?: return
        val keepHigh = nowMs < highImportanceUntilMs
        post(title = title, text = text, highImportance = keepHigh, allowAlert = false)
        recordPosted(title, text, nowMs, highImportance = keepHigh)
    }

    fun clear() {
        planner.reset()
        arrived = false
        hide()
    }

    private fun hide() {
        showing = false
        lastContentKey = null
        lastTitle = null
        lastText = null
        lastPostedMs = Long.MIN_VALUE
        lastPostedHigh = false
        highImportanceUntilMs = Long.MIN_VALUE
        runCatching { CarNotificationManager.from(context).cancel(NOTIFICATION_ID) }
    }

    private fun recordPosted(title: String, text: String, nowMs: Long, highImportance: Boolean) {
        showing = true
        lastTitle = title
        lastText = text
        lastContentKey = "$title|$text"
        lastPostedMs = nowMs
        lastPostedHigh = highImportance
    }

    private fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.POST_NOTIFICATIONS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    private fun post(
        title: String,
        text: String,
        highImportance: Boolean,
        allowAlert: Boolean
    ) {
        runCatching {
            ensureChannel()
            val openPhoneApp = PendingIntent.getActivity(
                context,
                PHONE_TAP_REQUEST_CODE,
                Intent(context, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                ),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val carTapIntent = Intent(Intent.ACTION_MAIN)
                .setComponent(ComponentName(context, KudariCarAppService::class.java))
            val openCarApp = runCatching {
                CarPendingIntent.getCarApp(
                    context,
                    CAR_TAP_REQUEST_CODE,
                    carTapIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT
                )
            }.getOrNull()

            val carExtender = CarAppExtender.Builder()
                .setContentTitle(title)
                .setContentText(text)
                .setSmallIcon(R.drawable.ic_rally_steering_wheel)
                .setImportance(
                    if (highImportance) NotificationManager.IMPORTANCE_HIGH
                    else NotificationManager.IMPORTANCE_DEFAULT
                )
                .apply {
                    if (openCarApp != null) setContentIntent(openCarApp)
                }
                .build()

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_rally_steering_wheel)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(openPhoneApp)
                .setOngoing(true)
                .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
                .setPriority(
                    if (highImportance) NotificationCompat.PRIORITY_HIGH
                    else NotificationCompat.PRIORITY_DEFAULT
                )
                .setSilent(!allowAlert)
                .setOnlyAlertOnce(!allowAlert)
                .setTimeoutAfter(TIMEOUT_MS)
                .extend(carExtender)

            CarNotificationManager.from(context).notify(NOTIFICATION_ID, notification)
        }.onFailure { e -> Log.w("CarTurnNotifier", "Turn notification skipped: ${e.message}") }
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

    internal companion object {
        const val CHANNEL_ID = "turn_alerts"
        const val NOTIFICATION_ID = 4711
        const val MIN_UPDATE_INTERVAL_MS = 1_000L
        const val HIGH_IMPORTANCE_HOLD_MS = 8_000L
        const val KEEPALIVE_REFRESH_MS = 60_000L
        /** How often to look whether a refresh is due, well inside [TIMEOUT_MS]. */
        const val KEEPALIVE_CHECK_MS = 15_000L
        const val TIMEOUT_MS = 120_000L
        const val ARRIVED_THRESHOLD_METERS = 15.0
        const val LEFT_DESTINATION_METERS = 60.0
        private const val PHONE_TAP_REQUEST_CODE = 4711
        private const val CAR_TAP_REQUEST_CODE = 4712
    }
}
