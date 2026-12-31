package com.kudari.app.bigupdate

import com.kudari.app.model.AutoDriveDetector
import com.kudari.app.model.DriveRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveRulesTest {
    @Test fun tinyDrivesAreNotSaved() {
        assertTrue(DriveRules.tooShortToSave(9, 500.0))
        assertTrue(DriveRules.tooShortToSave(120, 10.0))
        assertFalse(DriveRules.tooShortToSave(60, 800.0))
    }

    @Test fun screenStaysAwakeWhileDrivingAndShortlyAfter() {
        assertTrue(DriveRules.keepScreenAwake(true, false, 0L, 1_000L))
        assertTrue(DriveRules.keepScreenAwake(false, true, 0L, 1_000L))
        assertTrue(DriveRules.keepScreenAwake(false, false, 1_000L, 1_000L + 4 * 60_000L))
        assertFalse(DriveRules.keepScreenAwake(false, false, 1_000L, 1_000L + 6 * 60_000L))
        assertFalse(DriveRules.keepScreenAwake(false, false, 0L, 1_000L))
    }

    @Test fun bottomBarHidesWhenDrivingUnlessPeeking() {
        assertTrue(DriveRules.hideBottomBar(driveActive = true, speedMph = 0.0, peeking = false))
        assertTrue(DriveRules.hideBottomBar(driveActive = false, speedMph = 20.0, peeking = false))
        assertFalse(DriveRules.hideBottomBar(driveActive = false, speedMph = 2.0, peeking = false))
        assertFalse(DriveRules.hideBottomBar(driveActive = true, speedMph = 40.0, peeking = true))
    }

    private fun AutoDriveDetector.feed(speed: Double, seconds: Int, recording: Boolean, startMs: Long, paused: Boolean = false): Pair<AutoDriveDetector.Action, Long> {
        var t = startMs
        var last = AutoDriveDetector.Action.NONE
        repeat(seconds) {
            t += 1_000L
            val a = onFix(speed, speed * 0.44704, recording, paused, t)
            if (a != AutoDriveDetector.Action.NONE) last = a
        }
        return last to t
    }

    @Test fun startsAfterSustainedDriving() {
        val d = AutoDriveDetector()
        val (a, _) = d.feed(30.0, 25, recording = false, startMs = 0L)
        assertEquals(AutoDriveDetector.Action.START, a)
    }

    @Test fun walkingNeverStarts() {
        val d = AutoDriveDetector()
        val (a, _) = d.feed(4.0, 300, recording = false, startMs = 0L)
        assertEquals(AutoDriveDetector.Action.NONE, a)
    }

    @Test fun stopsAfterFiveMinutesParkedButNotAtALight() {
        val d = AutoDriveDetector()
        val (light, t) = d.feed(0.0, 90, recording = true, startMs = 0L)
        assertEquals(AutoDriveDetector.Action.NONE, light)
        val (_, t2) = d.feed(25.0, 10, recording = true, startMs = t)
        val (parked, _) = d.feed(0.0, 301, recording = true, startMs = t2)
        assertEquals(AutoDriveDetector.Action.STOP, parked)
    }

    @Test fun pausedDrivesAreNeverEnded() {
        val d = AutoDriveDetector()
        val (a, _) = d.feed(0.0, 900, recording = false, startMs = 0L, paused = true)
        assertEquals(AutoDriveDetector.Action.NONE, a)
    }

    @Test fun manualStopWhileMovingWaitsForAStop() {
        val d = AutoDriveDetector()
        d.onManualStop(30.0)
        val (a, t) = d.feed(30.0, 60, recording = false, startMs = 0L)
        assertEquals(AutoDriveDetector.Action.NONE, a)
        d.feed(0.0, 2, recording = false, startMs = t)
        val (again, _) = d.feed(30.0, 25, recording = false, startMs = t + 2_000L)
        assertEquals(AutoDriveDetector.Action.START, again)
    }

    @Test fun settingOffWithARouteReadyStartsWithinSeconds() {
        fun secondsToStart(speed: Double, routeReady: Boolean): Int? {
            val d = AutoDriveDetector()
            return (1..60).firstOrNull { s ->
                d.onFix(speed, speed * 0.44704, false, false, s * 1_000L, routeReady) == AutoDriveDetector.Action.START
            }
        }
        assertEquals(4, secondsToStart(10.0, routeReady = true))
        // Without a destination, and on foot with one, nothing changes.
        assertEquals(null, secondsToStart(10.0, routeReady = false))
        assertEquals(null, secondsToStart(4.0, routeReady = true))
    }

    @Test fun aNewDestinationStartsEvenRightAfterAManualStop() {
        val d = AutoDriveDetector()
        d.onManualStop(30.0)
        val started = (1..10).any {
            d.onFix(30.0, 13.4, false, false, it * 1_000L, routeReady = true) == AutoDriveDetector.Action.START
        }
        assertTrue(started)
    }
}

class TurnAlertPlannerTest {
    @Test fun streetTurnsAlertAtATenthOfAMileOnce() {
        val p = com.kudari.app.auto.TurnAlertPlanner()
        assertFalse(p.shouldAlert("a", 300.0, 30.0, isExit = false))
        assertTrue(p.shouldAlert("a", 150.0, 30.0, isExit = false))
        assertFalse(p.shouldAlert("a", 100.0, 30.0, isExit = false))
        assertTrue(p.shouldAlert("b", 120.0, 25.0, isExit = false))
    }

    @Test fun freewayTurnsAlertAtHalfAMile() {
        val p = com.kudari.app.auto.TurnAlertPlanner()
        assertTrue(p.shouldAlert("x", 780.0, 65.0, isExit = false))
        assertTrue(p.shouldAlert("y", 700.0, 20.0, isExit = true))
        assertFalse(p.shouldAlert("z", 900.0, 70.0, isExit = false))
    }

    @Test fun turnsNeverPopUpAfterTheSpokenCall() {
        val timings = com.kudari.app.navigation.CalloutTiming.entries
        for (timing in timings) for (mph in listOf(10.0, 30.0, 49.0)) for (rally in listOf(true, false)) {
            val spoken = com.kudari.app.navigation.VoicePromptPlanner
                .callStages(useMetric = false, speedMph = mph, timing = timing, rally = rally).last().second
            assertTrue(
                "$timing at $mph mph",
                com.kudari.app.auto.TurnAlertPlanner().shouldAlert("a", spoken, mph, isExit = false, timing = timing)
            )
        }
        // Normal timing at 49 mph speaks about 219 m out, before the plain 0.1 mi.
        assertTrue(com.kudari.app.auto.TurnAlertPlanner().shouldAlert("a", 210.0, 49.0, isExit = false))
    }

    @Test fun openDriveSearchClosesWhenTheCarPullsAway() {
        // Stopped or creeping at a light: stays open.
        assertFalse(DriveRules.closeDriveSearch(searchOpen = true, passengerMode = false, speedMph = 0.0))
        assertFalse(DriveRules.closeDriveSearch(searchOpen = true, passengerMode = false, speedMph = 4.0))
        // Driving off: closes.
        assertTrue(DriveRules.closeDriveSearch(searchOpen = true, passengerMode = false, speedMph = 12.0))
        // A passenger can keep typing, and a closed search has nothing to close.
        assertFalse(DriveRules.closeDriveSearch(searchOpen = true, passengerMode = true, speedMph = 40.0))
        assertFalse(DriveRules.closeDriveSearch(searchOpen = false, passengerMode = false, speedMph = 40.0))
    }

    @Test fun driveSearchNeverShowsWhileMovingWithoutAPassenger() {
        assertTrue(DriveRules.driveSearchAllowed(passengerMode = false, speedMph = 0.0))
        assertTrue(DriveRules.driveSearchAllowed(passengerMode = false, speedMph = 4.0))
        assertFalse(DriveRules.driveSearchAllowed(passengerMode = false, speedMph = 20.0))
        assertTrue(DriveRules.driveSearchAllowed(passengerMode = true, speedMph = 60.0))
    }
}
