package com.kudari.app.auto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarGpsAndLimitTest {

    @Test
    fun askForThePhoneOnlyAfterGpsStaysQuiet() {
        val w = CarGpsWatch()
        assertFalse(w.needsPhone(1L, driving = true, gpsAllowed = false, nowMs = 0L))
        assertFalse(w.needsPhone(1L, driving = true, gpsAllowed = false, nowMs = 14_000L))
        assertTrue(w.needsPhone(1L, driving = true, gpsAllowed = false, nowMs = 15_000L))
        // Dropping the old position is not a new fix.
        assertTrue(w.needsPhone(null, driving = true, gpsAllowed = false, nowMs = 15_500L))
        // A new fix clears it.
        assertFalse(w.needsPhone(2L, driving = true, gpsAllowed = false, nowMs = 16_000L))
    }

    @Test
    fun noFixAtAllCountsAsQuiet() {
        val w = CarGpsWatch()
        assertFalse(w.needsPhone(null, driving = true, gpsAllowed = false, nowMs = 0L))
        assertTrue(w.needsPhone(null, driving = true, gpsAllowed = false, nowMs = 20_000L))
    }

    @Test
    fun aTunnelWithGpsAllowedOrNoDriveNeverAsks() {
        val w = CarGpsWatch()
        w.needsPhone(1L, driving = true, gpsAllowed = true, nowMs = 0L)
        assertFalse(w.needsPhone(1L, driving = true, gpsAllowed = true, nowMs = 60_000L))
        assertFalse(w.needsPhone(1L, driving = false, gpsAllowed = false, nowMs = 120_000L))
        // The quiet time starts over once a drive starts.
        assertFalse(w.needsPhone(1L, driving = true, gpsAllowed = false, nowMs = 125_000L))
    }

    @Test
    fun aGuessedLimitIsMarkedLikeOnThePhone() {
        val guess = CarSpeedLimitSign.of(AutoTelemetrySnapshot(activeSpeedLimitMph = 35))
        assertEquals("EST.", guess.topLine)
        assertEquals("35", guess.value)
        assertTrue(guess.faded)

        val posted = CarSpeedLimitSign.of(AutoTelemetrySnapshot(activeSpeedLimitMph = 35, speedLimitFromRoadTag = true))
        assertEquals("SPEED", posted.topLine)
        assertFalse(posted.faded)
    }

    @Test
    fun speedingAndNoLimitAreWordedLikeOnThePhone() {
        val over = CarSpeedLimitSign.of(
            AutoTelemetrySnapshot(activeSpeedLimitMph = 35, speedLimitFromRoadTag = true, speedViolationActive = true)
        )
        assertEquals("OVER", over.topLine)
        assertFalse(over.faded)

        val offRoad = CarSpeedLimitSign.of(AutoTelemetrySnapshot(speedLimitOffRoad = true))
        assertEquals("--", offRoad.value)
        assertEquals("SPEED", offRoad.topLine)
        assertTrue(offRoad.faded)
    }
}
