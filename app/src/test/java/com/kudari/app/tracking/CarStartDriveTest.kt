package com.kudari.app.tracking

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.auto.DriveAutoBridge
import com.kudari.app.model.RecordingState
import com.kudari.app.ui.viewmodel.KudariViewModel
import com.kudari.app.ui.viewmodel.kudariViewModelFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A start from the car records through the same view model as the Start Drive button. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CarStartDriveTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val store = ViewModelStore()

    @After fun reset() = store.clear()

    @Test fun carStartsOneDriveAndLeavesARunningOneAlone() {
        val vm = ViewModelProvider(store, kudariViewModelFactory(context, null))[KudariViewModel::class.java]

        assertTrue(DriveAutoBridge.startFromCar(CarStartCue.BLUETOOTH.startedMessage))
        assertEquals(RecordingState.RECORDING, vm.session.value.recordingState)
        assertTrue(vm.session.value.autoStartedDrive)
        assertEquals(CarStartCue.BLUETOOTH.startedMessage, vm.session.value.statusMessage)

        // Driving is sensed a minute later: the drive that is running carries on.
        assertTrue(DriveAutoBridge.startFromCar(CarStartCue.MOTION.startedMessage))
        assertEquals(CarStartCue.BLUETOOTH.startedMessage, vm.session.value.statusMessage)
    }

    @Test fun nothingStartsWithoutAViewModel() {
        assertFalse(DriveAutoBridge.startFromCar(CarStartCue.MOTION.startedMessage))
        assertFalse(DriveAutoBridge.isDriveRunning())
    }
}
