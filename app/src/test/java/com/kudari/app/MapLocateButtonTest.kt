package com.kudari.app

import com.kudari.app.ui.screens.locateButtonShowsCompass
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapLocateButtonTest {
    @Test
    fun `north-up map shows recenter`() {
        assertFalse(locateButtonShowsCompass(headingUpFollow = false, bearingDeg = 0.0))
        assertFalse(locateButtonShowsCompass(headingUpFollow = false, bearingDeg = 0.3))
        assertFalse(locateButtonShowsCompass(headingUpFollow = false, bearingDeg = 359.8))
    }

    @Test
    fun `rotated north-up map shows compass`() {
        assertTrue(locateButtonShowsCompass(headingUpFollow = false, bearingDeg = 45.0))
        assertTrue(locateButtonShowsCompass(headingUpFollow = false, bearingDeg = 300.0))
    }

    @Test
    fun `driving view always shows recenter`() {
        assertFalse(locateButtonShowsCompass(headingUpFollow = true, bearingDeg = 0.0))
        assertFalse(locateButtonShowsCompass(headingUpFollow = true, bearingDeg = 120.0))
    }
}
