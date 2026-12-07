package com.kudari.app

import com.kudari.app.auto.AutoDriveCommandHandler
import com.kudari.app.auto.DriveAutoBridge
import com.kudari.app.model.RecordingState
import com.kudari.app.ui.viewmodel.DriveSessionUiState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A drive Android Auto started on its own survives the phone app opening mid-drive. */
class CarDriveHandoffTest {
  private val phone = object : AutoDriveCommandHandler {
    var stops = 0
    override fun onAutoStartDrive() = Unit
    override fun onAutoStopAndSaveDrive() { stops++ }
  }

  @After fun reset() {
    DriveAutoBridge.detachPhoneHandler(phone)
    DriveAutoBridge.setStandaloneDriveActive(false)
    DriveAutoBridge.updateStandalone { it.copy(recordingState = RecordingState.IDLE) }
  }

  @Test fun phoneOpeningMidCarDriveDoesNotOverwriteOrStopIt() {
    DriveAutoBridge.setStandaloneDriveActive(true)
    DriveAutoBridge.updateStandalone { it.copy(recordingState = RecordingState.RECORDING, elapsedSeconds = 120) }

    DriveAutoBridge.attachPhoneHandler(phone)
    DriveAutoBridge.publishFromPhoneSession(DriveSessionUiState()) // phone starts idle

    assertEquals(RecordingState.RECORDING, DriveAutoBridge.snapshot.value.recordingState)
    assertEquals(120L, DriveAutoBridge.snapshot.value.elapsedSeconds)
    assertFalse(DriveAutoBridge.phoneDrivesCar())
    assertFalse(DriveAutoBridge.dispatchToggleDrive()) // the car handles Stop itself
    assertEquals(0, phone.stops)
  }

  @Test fun phoneDrivesCarAgainAfterCarDriveEnds() {
    DriveAutoBridge.attachPhoneHandler(phone)
    DriveAutoBridge.setStandaloneDriveActive(false)
    assertTrue(DriveAutoBridge.phoneDrivesCar())
  }
}
