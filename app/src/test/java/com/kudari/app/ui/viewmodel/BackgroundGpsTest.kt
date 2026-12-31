package com.kudari.app.ui.viewmodel

import com.kudari.app.auto.AutoDriveCommandHandler
import com.kudari.app.auto.DriveAutoBridge
import org.junit.Assert.assertEquals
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

    @Test
    fun `unplugging the car lets a phone app that is not showing turn its gps off`() {
        var paused = 0
        val phone = object : AutoDriveCommandHandler {
            override fun onAutoStartDrive() = Unit
            override fun onAutoStopAndSaveDrive() = Unit
            override fun onDriveEndedInBackground() {
                // The phone app only turns GPS off once no car screen is open.
                assertFalse(DriveAutoBridge.isCarSessionActive())
                paused++
            }
        }
        DriveAutoBridge.attachPhoneHandler(phone)
        try {
            DriveAutoBridge.carSessionStarted()
            DriveAutoBridge.carSessionStarted()
            DriveAutoBridge.carSessionEnded(appShowing = false)
            assertEquals("another car screen is still open", 0, paused)
            DriveAutoBridge.carSessionEnded(appShowing = false)
            assertEquals(1, paused)

            DriveAutoBridge.carSessionStarted()
            DriveAutoBridge.carSessionEnded(appShowing = true)
            assertEquals("the app is showing its map", 1, paused)
        } finally {
            DriveAutoBridge.detachPhoneHandler(phone)
        }
    }
}
