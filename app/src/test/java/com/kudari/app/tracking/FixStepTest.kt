package com.kudari.app.tracking

import com.kudari.app.data.RawGpsFix
import com.kudari.app.model.GeoPointData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a pair of GPS positions adds to a drive. */
class FixStepTest {
    private fun fix(metersNorth: Double, atSeconds: Double, accuracy: Float = 5f) = RawGpsFix(
        point = GeoPointData(30.0 + metersNorth / 111_195.0, -97.0, timestampMs = 1_000_000L + (atSeconds * 1000).toLong()),
        accuracyMeters = accuracy,
        hasHardwareSpeed = false
    )

    private val start = fix(0.0, 0.0)

    @Test fun normalDrivingCounts() {
        val step = FixStep.between(start, fix(20.0, 1.0))
        assertEquals(20.0, step.meters, 0.1)
        assertEquals(44.7, step.derivedSpeedMph!!, 0.5)
    }

    @Test fun standingStillAddsNothing() {
        val step = FixStep.between(start, fix(1.0, 1.0))
        assertEquals(0.0, step.meters, 0.0)
        assertNull(step.derivedSpeedMph)
    }

    @Test fun aCorrectedPositionIsNotATopSpeed() {
        val jump = FixStep.between(start, fix(400.0, 1.0))
        assertEquals(0.0, jump.meters, 0.0)
        assertNull(jump.derivedSpeedMph)
        // A rough position moves the car a little, but says nothing about its speed.
        assertNull(FixStep.between(start, fix(50.0, 1.0, accuracy = 60f)).derivedSpeedMph)
        assertNull(FixStep.between(start, fix(50.0, 0.3)).derivedSpeedMph)
    }

    @Test fun aTunnelCountsButAnotherTownDoesNot() {
        assertEquals(1_800.0, FixStep.between(start, fix(1_800.0, 60.0)).meters, 5.0)
        assertEquals(0.0, FixStep.between(start, fix(1_800.0, 5.0)).meters, 0.0)
        assertEquals(0.0, FixStep.between(start, fix(20_000.0, 1_200.0)).meters, 0.0)
    }

    @Test fun aLatePositionIsSkipped() {
        val now = fix(100.0, 5.0)
        assertTrue(FixStep.isLate(now, fix(40.0, 2.0)))
        assertFalse(FixStep.isLate(now, now))
        assertFalse(FixStep.isLate(now, fix(120.0, 6.0)))
        // The clock was set back: that is no reason to ignore GPS.
        assertFalse(FixStep.isLate(fix(0.0, 3_600.0), now))
    }
}
