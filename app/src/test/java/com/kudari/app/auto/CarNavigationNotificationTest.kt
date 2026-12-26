package com.kudari.app.auto

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.car.app.notification.CarAppExtender
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.MainActivity
import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.model.RecordingState
import com.kudari.app.navigation.PaceDirection
import com.kudari.app.navigation.PaceNote
import com.kudari.app.navigation.PaceNoteGrade
import com.kudari.app.navigation.PaceNoteGuidance
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CarNavigationNotificationTest {

    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

    private val nm: NotificationManager
        get() = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun turnGuidance(
        distanceToTurnMeters: Double,
        roadName: String? = "Lime Creek Rd",
        grade: PaceNoteGrade = PaceNoteGrade.THREE,
        direction: PaceDirection = PaceDirection.LEFT,
        remainingMeters: Double = 2_000.0,
        offRoute: Boolean = false
    ) = PaceNoteGuidance(
        note = PaceNote(grade, direction, if (grade == PaceNoteGrade.FINISH) 0 else 90),
        distanceToTurnMeters = distanceToTurnMeters,
        roadName = roadName,
        remainingMeters = remainingMeters,
        offRoute = offRoute
    )

    private fun activeNavNotification(): Notification? =
        shadowOf(nm).getNotification(CarTurnNotifier.NOTIFICATION_ID)

    private fun isSilentNotification(n: Notification): Boolean =
        n.sound == null && n.vibrate == null && n.defaults == 0 &&
            (n.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        nm.cancelAll()
    }

    @After
    fun tearDown() {
        nm.cancelAll()
    }

    @Test
    fun oneNotificationIdOnlyAndQuietUpdatesAreSilentAndThrottled() {
        val notifier = CarTurnNotifier(app)

        // Far from turn (> 161 m street threshold): quiet ongoing notification.
        notifier.update(
            guiding = true,
            handedOff = false,
            guidance = turnGuidance(distanceToTurnMeters = 800.0),
            speedMph = 35.0,
            useMetric = false,
            nowMs = 1_000L
        )
        assertEquals(1, shadowOf(nm).size())
        val first = activeNavNotification()
        assertNotNull(first)
        assertTrue("Must be ongoing", (first!!.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertEquals(NotificationCompat.CATEGORY_NAVIGATION, first.category)
        assertEquals(CarTurnNotifier.TIMEOUT_MS, first.timeoutAfter)
        assertTrue("Quiet update must set ONLY_ALERT_ONCE", (first.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0)
        assertTrue("Quiet update must be silent", isSilentNotification(first))
        val firstExt = CarAppExtender(first)
        assertTrue(
            "Quiet update CarAppExtender importance must be below HIGH",
            firstExt.importance < NotificationManager.IMPORTANCE_HIGH
        )
        assertNotNull("Phone contentIntent must be set", first.contentIntent)
        val phoneIntent = shadowOf(first.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, phoneIntent.component?.className)
        assertNotNull("CarAppExtender contentIntent must be set", firstExt.contentIntent)

        val initialTitle = first.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

        // Within 1 second: throttled even when distance text changes.
        notifier.update(
            guiding = true,
            handedOff = false,
            guidance = turnGuidance(distanceToTurnMeters = 500.0),
            speedMph = 35.0,
            useMetric = false,
            nowMs = 1_500L
        )
        assertEquals(
            "Update within 1s must be throttled",
            initialTitle,
            activeNavNotification()?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        )

        // After 1 second: quiet update refreshes text on the SAME single notification id.
        notifier.update(
            guiding = true,
            handedOff = false,
            guidance = turnGuidance(distanceToTurnMeters = 500.0),
            speedMph = 35.0,
            useMetric = false,
            nowMs = 2_100L
        )
        assertEquals("Must still be only one notification id", 1, shadowOf(nm).size())
        val updated = activeNavNotification()!!
        assertFalse(initialTitle == updated.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertTrue("Quiet update stays silent", isSilentNotification(updated))
        assertTrue("Quiet update keeps ONLY_ALERT_ONCE", (updated.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0)
        assertTrue(CarAppExtender(updated).importance < NotificationManager.IMPORTANCE_HIGH)
    }

    @Test
    fun turnAlertsOnceAndHoldsHighImportanceForEightSecondsBeforeDroppingBackToQuiet() {
        val notifier = CarTurnNotifier(app)

        // Start far away: quiet.
        notifier.update(
            guiding = true,
            handedOff = false,
            guidance = turnGuidance(distanceToTurnMeters = 500.0, remainingMeters = 1_500.0),
            speedMph = 35.0,
            useMetric = false,
            nowMs = 1_000L
        )
        assertTrue(CarAppExtender(activeNavNotification()!!).importance < NotificationManager.IMPORTANCE_HIGH)

        // Cross 161 m threshold -> alerts ONCE with HIGH importance and alerting allowed.
        notifier.update(
            guiding = true,
            handedOff = false,
            guidance = turnGuidance(distanceToTurnMeters = 150.0, remainingMeters = 1_150.0),
            speedMph = 35.0,
            useMetric = false,
            nowMs = 2_500L
        )
        assertEquals(1, shadowOf(nm).size())
        val alertNotif = activeNavNotification()!!
        assertEquals(NotificationManager.IMPORTANCE_HIGH, CarAppExtender(alertNotif).importance)
        assertEquals("Pop-up must allow alert (ONLY_ALERT_ONCE cleared)", 0, alertNotif.flags and Notification.FLAG_ONLY_ALERT_ONCE)

        // 2 seconds later (same turn, distance shrinks): stays HIGH so heads-up isn't closed,
        // but MUST set ONLY_ALERT_ONCE and silent so the same turn never alerts twice.
        notifier.update(
            guiding = true,
            handedOff = false,
            guidance = turnGuidance(distanceToTurnMeters = 110.0, remainingMeters = 1_110.0),
            speedMph = 35.0,
            useMetric = false,
            nowMs = 4_500L
        )
        val heldNotif = activeNavNotification()!!
        assertEquals(NotificationManager.IMPORTANCE_HIGH, CarAppExtender(heldNotif).importance)
        assertTrue("Follow-up during 8s hold must set ONLY_ALERT_ONCE", (heldNotif.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0)
        assertTrue("Follow-up during 8s hold must be silent", isSilentNotification(heldNotif))

        // After 8 seconds (nowMs = 2_500 + 8_000 = 10_500): drops back to quiet importance below HIGH.
        notifier.update(
            guiding = true,
            handedOff = false,
            guidance = turnGuidance(distanceToTurnMeters = 60.0, remainingMeters = 1_060.0),
            speedMph = 35.0,
            useMetric = false,
            nowMs = 10_600L
        )
        val quietAgain = activeNavNotification()!!
        assertTrue(
            "Importance must drop below HIGH after 8s hold",
            CarAppExtender(quietAgain).importance < NotificationManager.IMPORTANCE_HIGH
        )
        assertTrue(isSilentNotification(quietAgain))
        assertTrue((quietAgain.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0)
    }

    @Test
    fun nothingPostedAfterHandoffAndReturnsWhenNavigationTakenBack() {
        val notifier = CarTurnNotifier(app)
        val handover = CarNavigationHandover()
        assertTrue(handover.syncGuiding(guiding = true, setVoiceSuppressed = {}, startNavigation = { true }, endNavigation = { true }))

        notifier.update(
            guiding = true,
            handedOff = handover.navigationHandedOff,
            guidance = turnGuidance(distanceToTurnMeters = 500.0),
            speedMph = 35.0,
            useMetric = false,
            nowMs = 1_000L
        )
        assertNotNull(activeNavNotification())

        // Another navigation app takes over -> clear immediately, suppress both quiet updates and turn pop-ups.
        handover.onHostStoppedNavigation(setVoiceSuppressed = {})
        assertTrue(handover.navigationHandedOff)
        notifier.update(
            guiding = true,
            handedOff = handover.navigationHandedOff,
            guidance = turnGuidance(distanceToTurnMeters = 120.0), // inside pop-up threshold!
            speedMph = 35.0,
            useMetric = false,
            nowMs = 2_000L
        )
        assertNull("Notification must be removed on handoff", activeNavNotification())

        // Another update while still handed off -> still nothing posted.
        notifier.update(
            guiding = true,
            handedOff = handover.navigationHandedOff,
            guidance = turnGuidance(distanceToTurnMeters = 80.0),
            speedMph = 35.0,
            useMetric = false,
            nowMs = 4_000L
        )
        assertNull("Nothing may be posted while handed off", activeNavNotification())

        // Driver picks a destination in Kudari -> takes navigation back -> notification returns!
        handover.onCarDestinationPicked(shouldGuide = true, setVoiceSuppressed = {}, startNavigation = { true })
        assertFalse(handover.navigationHandedOff)
        notifier.update(
            guiding = true,
            handedOff = handover.navigationHandedOff,
            guidance = turnGuidance(distanceToTurnMeters = 400.0, roadName = "Bee Cave Rd"),
            speedMph = 35.0,
            useMetric = false,
            nowMs = 6_000L
        )
        val restored = activeNavNotification()
        assertNotNull("Notification must return once navigation is taken back", restored)
        assertEquals("Bee Cave Rd", restored?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString())
    }

    @Test
    fun removedInEveryEndCaseGuidingEndedRouteClearedDestinationReachedDriveStoppedAndSessionDestroyed() {
        val notifier = CarTurnNotifier(app)
        fun showActive(t: Long) {
            notifier.update(
                guiding = true,
                handedOff = false,
                guidance = turnGuidance(distanceToTurnMeters = 400.0),
                speedMph = 35.0,
                useMetric = false,
                nowMs = t
            )
            assertNotNull(activeNavNotification())
        }

        // 1. Guiding ends
        showActive(1_000L)
        notifier.update(guiding = false, handedOff = false, guidance = turnGuidance(400.0), speedMph = 35.0, useMetric = false, nowMs = 2_000L)
        assertNull("Removed when guiding ends", activeNavNotification())

        // 2. Route cleared (selectedDestination == null -> shouldGuide == false)
        showActive(3_000L)
        val clearedSnap = AutoTelemetrySnapshot(recordingState = RecordingState.RECORDING, selectedDestination = null, paceNote = null)
        val guidingCleared = CarTripBuilder.shouldGuide(clearedSnap, activelyNavigating = true)
        assertFalse(guidingCleared)
        notifier.update(guiding = guidingCleared, handedOff = false, guidance = null, speedMph = 35.0, useMetric = false, nowMs = 4_000L)
        assertNull("Removed when route is cleared", activeNavNotification())

        // 3. Destination reached (FINISH within arrival threshold)
        showActive(5_000L)
        notifier.update(
            guiding = true,
            handedOff = false,
            guidance = turnGuidance(
                distanceToTurnMeters = 5.0,
                roadName = null,
                grade = PaceNoteGrade.FINISH,
                direction = PaceDirection.STRAIGHT,
                remainingMeters = 5.0
            ),
            speedMph = 8.0,
            useMetric = false,
            nowMs = 6_000L
        )
        assertNull("Removed when destination is reached", activeNavNotification())

        // 4. Drive stops (IDLE -> shouldGuide == false)
        showActive(7_000L)
        val stoppedSnap = AutoTelemetrySnapshot(
            recordingState = RecordingState.IDLE,
            selectedDestination = DestinationSuggestion("Dest", "Dest", 30.3, -97.7),
            paceNote = turnGuidance(300.0)
        )
        val guidingStopped = CarTripBuilder.shouldGuide(stoppedSnap, activelyNavigating = true)
        assertFalse(guidingStopped)
        notifier.update(guiding = guidingStopped, handedOff = false, guidance = stoppedSnap.paceNote, speedMph = 0.0, useMetric = false, nowMs = 8_000L)
        assertNull("Removed when drive stops", activeNavNotification())

        // 5. Car session destroyed -> clear()
        showActive(9_000L)
        notifier.clear()
        assertNull("Removed when car session is destroyed", activeNavNotification())
    }

    @Test
    fun gpsWobbleAtTheDestinationNeverPopsTheArrivalUpAgain() {
        val notifier = CarTurnNotifier(app)
        fun finishAt(meters: Double, t: Long) = notifier.update(
            guiding = true,
            handedOff = false,
            guidance = turnGuidance(
                distanceToTurnMeters = meters,
                roadName = null,
                grade = PaceNoteGrade.FINISH,
                direction = PaceDirection.STRAIGHT,
                remainingMeters = meters
            ),
            speedMph = 5.0,
            useMetric = false,
            nowMs = t
        )

        finishAt(120.0, 1_000L)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, CarAppExtender(activeNavNotification()!!).importance)
        finishAt(10.0, 12_000L)
        assertNull("Removed on arrival", activeNavNotification())

        // Parked: the position wanders in and out of the arrival distance.
        finishAt(22.0, 14_000L)
        assertNull("Stays away while parked at the destination", activeNavNotification())
        finishAt(12.0, 16_000L)
        finishAt(40.0, 18_000L)
        assertNull("Stays away while parked at the destination", activeNavNotification())

        // Driving off again shows it, without a second pop-up for the same arrival.
        finishAt(90.0, 30_000L)
        assertTrue(CarAppExtender(activeNavNotification()!!).importance < NotificationManager.IMPORTANCE_HIGH)
    }

    @Test
    fun reroutingFindingRouteTestDrivePrefixAndKeepaliveRefresh() {
        val notifier = CarTurnNotifier(app)

        // Finding route during test drive
        notifier.update(
            guiding = true,
            handedOff = false,
            guidance = null,
            speedMph = 0.0,
            useMetric = false,
            routeLoading = true,
            destinationName = "Coffee",
            isTestDrive = true,
            nowMs = 1_000L
        )
        val loading = activeNavNotification()!!
        assertEquals("Finding route", loading.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertTrue(loading.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()!!.startsWith("Test drive"))

        // Rerouting during test drive
        notifier.update(
            guiding = true,
            handedOff = false,
            guidance = turnGuidance(300.0, offRoute = true),
            speedMph = 25.0,
            useMetric = false,
            rerouting = true,
            destinationName = "Coffee",
            isTestDrive = true,
            nowMs = 2_500L
        )
        val rerouting = activeNavNotification()!!
        assertEquals("Rerouting", rerouting.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertTrue(rerouting.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()!!.startsWith("Test drive"))

        // Normal turn during test drive starts text with "Test drive"
        notifier.update(
            guiding = true,
            handedOff = false,
            guidance = turnGuidance(400.0, roadName = "Lime Creek Rd"),
            speedMph = 35.0,
            useMetric = false,
            isTestDrive = true,
            nowMs = 4_000L
        )
        val testTurn = activeNavNotification()!!
        val testText = testTurn.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()!!
        assertTrue("Test drive text must start with 'Test drive' (got '$testText')", testText.startsWith("Test drive"))
        assertTrue(testText.contains("Lime Creek Rd"))

        // Keepalive refresh after 60s re-posts silently so the 2-minute timeout never expires.
        nm.cancelAll()
        notifier.refreshIfDue(nowMs = 30_000L) // too early (< 60s)
        assertNull(activeNavNotification())
        notifier.refreshIfDue(nowMs = 64_500L) // >= 60s since 4_000L
        val refreshed = activeNavNotification()
        assertNotNull("Keepalive should refresh notification at 1 minute", refreshed)
        assertTrue(isSilentNotification(refreshed!!))
    }

    @Test
    fun noNotificationPermissionDoesNothingAndDoesNotCrash() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notifier = CarTurnNotifier(app)

        notifier.update(
            guiding = true,
            handedOff = false,
            guidance = turnGuidance(distanceToTurnMeters = 100.0),
            speedMph = 35.0,
            useMetric = false,
            nowMs = 1_000L
        )
        assertEquals("Must post nothing without permission", 0, shadowOf(nm).size())
        notifier.refreshIfDue(nowMs = 70_000L)
        assertEquals("Keepalive must post nothing without permission", 0, shadowOf(nm).size())
    }

    @Test
    fun carNotificationTapIntentDoesNotChangeRoute() {
        val notifier = CarTurnNotifier(app)
        notifier.update(
            guiding = true,
            handedOff = false,
            guidance = turnGuidance(distanceToTurnMeters = 400.0),
            speedMph = 35.0,
            useMetric = false,
            nowMs = 1_000L
        )
        val carIntent = CarAppExtender(activeNavNotification()!!).contentIntent
        assertNotNull(carIntent)
        val innerIntent = shadowOf(carIntent!!).savedIntent
        assertEquals(Intent.ACTION_MAIN, innerIntent.action)
        assertNull("Car tap intent must carry no geo URI so it never changes the route", innerIntent.data)
    }
}
