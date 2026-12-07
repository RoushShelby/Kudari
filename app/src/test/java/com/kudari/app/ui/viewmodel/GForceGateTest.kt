package com.kudari.app.ui.viewmodel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GForceGateTest {
    @Test
    fun stoppedCarIgnoresGForce() {
        assertTrue(isStoppedForGForce(0.0))
        assertTrue(isStoppedForGForce(1.5))
        assertTrue(isStoppedForGForce(Double.NaN))
    }

    @Test
    fun movingCarCountsGForce() {
        assertFalse(isStoppedForGForce(2.0))
        assertFalse(isStoppedForGForce(35.0))
    }
}
