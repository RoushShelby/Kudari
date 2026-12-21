package com.kudari.app

import com.kudari.app.data.BehindCarFollow
import com.kudari.app.data.LiveMotionSmoother
import com.kudari.app.model.GeoPointData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BehindCarFollowTest {

    @Test
    fun `speedometer only while moving without a drive and nothing open`() {
        assertTrue(BehindCarFollow.speedometerOnly(isDriving = false, carMoving = true, hudPeek = false, overlayOpen = false))
        // Parked, a drive started, the driver tapped to see the controls, or search is open: full HUD.
        assertFalse(BehindCarFollow.speedometerOnly(isDriving = false, carMoving = false, hudPeek = false, overlayOpen = false))
        assertFalse(BehindCarFollow.speedometerOnly(isDriving = true, carMoving = true, hudPeek = false, overlayOpen = false))
        assertFalse(BehindCarFollow.speedometerOnly(isDriving = false, carMoving = true, hudPeek = true, overlayOpen = false))
        assertFalse(BehindCarFollow.speedometerOnly(isDriving = false, carMoving = true, hudPeek = false, overlayOpen = true))
    }

    @Test
    fun `driving view turns on when moving and holds through a stop`() {
        val f = BehindCarFollow(releaseAfterStoppedMs = 120_000L)
        assertFalse(f.onSpeed(4.0, 0L))
        assertTrue(f.onSpeed(25.0, 1_000L))
        // Red light: still behind the car.
        assertTrue(f.onSpeed(0.0, 2_000L))
        assertTrue(f.onSpeed(0.0, 100_000L))
        // Pulls away before the release time: the stop timer starts over.
        assertTrue(f.onSpeed(12.0, 110_000L))
        assertTrue(f.onSpeed(0.0, 120_000L))
        assertTrue(f.onSpeed(0.0, 239_000L))
        // Parked for two minutes: back to the normal map.
        assertFalse(f.onSpeed(0.0, 240_000L))
    }

    @Test
    fun `auto recenter waits for three idle seconds with nothing open`() {
        fun check(
            following: Boolean = false,
            behindCar: Boolean = true,
            overlayOpen: Boolean = false,
            fingerDown: Boolean = false,
            lastTouch: Long = 0L,
            now: Long = 3_000L
        ) = BehindCarFollow.shouldAutoRecenter(following, behindCar, true, overlayOpen, fingerDown, lastTouch, now)

        assertTrue(check())
        assertFalse(check(now = 2_999L))
        assertFalse(check(following = true))
        assertFalse(check(behindCar = false))
        assertFalse(check(overlayOpen = true))
        assertFalse(check(fingerDown = true, now = 60_000L))
    }

    @Test
    fun `travel heading ignores bearing noise while stopped`() {
        val s = LiveMotionSmoother()
        assertNull(s.travelBearingDeg)
        s.onFix(GeoPointData(40.0, -75.0, speedMph = 30.0, bearing = 270f), 0L)
        assertEquals(270.0, s.travelBearingDeg!!, 1e-6)
        // Stopped at a light, the phone reports a random bearing: direction of travel stays west.
        s.onFix(GeoPointData(40.0, -75.0001, speedMph = 0.5, bearing = 35f), 1_000L)
        assertEquals(270.0, s.travelBearingDeg!!, 1e-6)
        repeat(60) { i -> s.step(1_000L + (i + 1) * 16L) }
        assertTrue(s.bearingDeg > 260.0 && s.bearingDeg < 280.0)
        // A GPS dropout keeps it too.
        s.reset()
        assertEquals(270.0, s.travelBearingDeg!!, 1e-6)
    }
}
