package com.kudari.app.ui.viewmodel

import com.kudari.app.auto.DriveAutoBridge
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundGpsTest {

    @Test
    fun `gps pauses in the background only when idle with no car screen`() {
        assertTrue(shouldPauseSensorsInBackground(recording = false, carSessionActive = false, sensorsRunning = true))
        assertFalse(shouldPauseSensorsInBackground(recording = true, carSessionActive = false, sensorsRunning = true))
        assertFalse(shouldPauseSensorsInBackground(recording = false, carSessionActive = true, sensorsRunning = true))
        assertFalse(shouldPauseSensorsInBackground(recording = false, carSessionActive = false, sensorsRunning = false))
    }

    @Test
    fun `car session count never goes below zero`() {
        DriveAutoBridge.carSessionEnded()
        assertFalse(DriveAutoBridge.isCarSessionActive())
        DriveAutoBridge.carSessionStarted()
        assertTrue(DriveAutoBridge.isCarSessionActive())
        DriveAutoBridge.carSessionEnded()
        DriveAutoBridge.carSessionEnded()
        assertFalse(DriveAutoBridge.isCarSessionActive())
    }
}
