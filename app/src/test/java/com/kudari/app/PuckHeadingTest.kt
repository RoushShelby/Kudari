package com.kudari.app

import com.kudari.app.ui.components.puckHeadingDeg
import org.junit.Assert.assertEquals
import org.junit.Test

class PuckHeadingTest {
    @Test
    fun `parked puck follows the phone compass`() {
        assertEquals(200f, puckHeadingDeg(speedMph = 0.0, gpsBearingDeg = 90f, compassDeg = 200f), 0f)
        assertEquals(200f, puckHeadingDeg(speedMph = 3.0, gpsBearingDeg = 90f, compassDeg = 200f), 0f)
    }

    @Test
    fun `moving puck follows the GPS course`() {
        assertEquals(90f, puckHeadingDeg(speedMph = 30.0, gpsBearingDeg = 90f, compassDeg = 200f), 0f)
    }

    @Test
    fun `no compass falls back to GPS`() {
        assertEquals(90f, puckHeadingDeg(speedMph = 0.0, gpsBearingDeg = 90f, compassDeg = null), 0f)
    }
}
