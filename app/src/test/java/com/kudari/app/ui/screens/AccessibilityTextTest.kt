package com.kudari.app.ui.screens

import androidx.compose.ui.graphics.luminance
import com.kudari.app.ui.theme.HyperMint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityTextTest {

    @Test
    fun `speed limit sign is spoken with its unit and the over cue`() {
        assertEquals("Speed limit 45 mph", speedLimitSpoken(45, estimated = false, over = false, useMetric = false))
        assertEquals("Speed limit 45 mph, over the limit", speedLimitSpoken(45, estimated = false, over = true, useMetric = false))
        assertEquals("Estimated speed limit 25 mph", speedLimitSpoken(25, estimated = true, over = false, useMetric = false))
    }

    @Test
    fun `live speed is spoken as a speed, not a bare number`() {
        assertEquals("Speed 52 mph", liveSpeedSpoken(52.0, over = false, useMetric = false))
        assertEquals("Speed 52 mph, over the limit", liveSpeedSpoken(52.0, over = true, useMetric = false))
    }

    @Test
    fun `green text meets 4_5 to 1 contrast on white`() {
        val l = HyperMint.luminance()
        val ratio = (1.0 + 0.05) / (l + 0.05)
        assertTrue("contrast was $ratio", ratio >= 4.5)
    }
}
