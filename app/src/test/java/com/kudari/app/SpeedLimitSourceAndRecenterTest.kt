package com.kudari.app

import com.kudari.app.data.TrafficAndRoutingService
import com.kudari.app.ui.components.recenterHeading
import com.kudari.app.ui.components.shortestBearingDelta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedLimitSourceAndRecenterTest {

    @Test
    fun `recenter turns the short way to the car heading`() {
        assertEquals(20.0, shortestBearingDelta(350.0, 10.0), 1e-9)
        assertEquals(-20.0, shortestBearingDelta(10.0, 350.0), 1e-9)
        assertEquals(-90.0, shortestBearingDelta(180.0, 90.0), 1e-9)
        assertEquals(185.0, recenterHeading(null, 185.0, 0f)!!, 1e-9)
        assertEquals(90.0, recenterHeading(null, 0.0, 90f)!!, 1e-9)
        assertNull(recenterHeading(null, 0.0, 0f))
        // The last direction of travel wins over a parked phone's drifting heading.
        assertEquals(270.0, recenterHeading(270.0, 40.0, 40f)!!, 1e-9)
        assertEquals(0.0, recenterHeading(360.0, 40.0, 40f)!!, 1e-9)
    }
}
