package com.kudari.app.tracking

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.annotation.MainThread
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.kudari.app.auto.DriveAutoBridge
import com.kudari.app.data.GoogleAccountStore
import com.kudari.app.model.RecordingState
import com.kudari.app.ui.viewmodel.KudariViewModel
import com.kudari.app.ui.viewmodel.kudariViewModelFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs a drive that the car started. If the app is already in memory its own view model records
 * the drive. Otherwise a view model is made here, with no screen, and the app picks up that same
 * one when it is opened mid-drive, so the drive carries on instead of starting over.
 *
 * Everything here runs on the main thread.
 */
object CarStartSession {
    private const val TAG = "CarStartSession"
    private const val CHECK_EVERY_MS = 30_000L
    private const val START_WAIT_MS = 5_000L
    private const val SAVE_WAIT_MS = 30_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watchJob: Job? = null

    private var store: ViewModelStore? = null
    private var hosted: KudariViewModel? = null
    private var hostedUserId: String? = null

    /** App screens that exist, maybe in the background. Closing and reopening can overlap briefly. */
    private var screens = 0
    private val uiAttached: Boolean get() = screens > 0

    /** The app's screen is showing. */
    var uiVisible = false
        private set

    /** Starts recording. False when nothing was started and the service should close again. */
    @MainThread
    fun begin(context: Context, cue: CarStartCue): Boolean {
        val app = context.applicationContext
        if (DriveAutoBridge.isStandaloneDriveActive()) return false
        if (!DriveAutoBridge.hasPhoneSession()) host(app)
        if (!DriveAutoBridge.startFromCar(cue.startedMessage)) {
            if (!uiAttached) release()
            return false
        }
        CarStart.cancelAsk(app)
        watch(app, endWithoutGps = true)
        return true
    }

    private fun host(app: Context) {
        val userId = GoogleAccountStore.init(app).account.value?.id
        val newStore = ViewModelStore()
        hosted = ViewModelProvider(newStore, kudariViewModelFactory(app, userId))[KudariViewModel::class.java].also {
            it.onLocationPermissionResult(true)
        }
        store = newStore
        hostedUserId = userId
    }

    /** The view model of a drive started with the app closed, for the app to carry on with. */
    @MainThread
    fun viewModelFor(userId: String?): KudariViewModel? {
        val vm = hosted ?: return null
        if (hostedUserId == userId) return vm
        // Signed in or out since: save that drive for the account it started under.
        vm.stopAndSaveDrive()
        release()
        return null
    }

    /** True while a drive recorded here must outlive the app's screen. */
    @MainThread
    fun keepsDriveWithoutScreen(): Boolean =
        hosted?.session?.value?.let { it.recordingState != RecordingState.IDLE } == true

    @MainThread
    fun onUiCreated() {
        screens++
    }

    @MainThread
    fun onUiVisible(visible: Boolean) {
        uiVisible = visible
    }

    /**
     * A screen is gone. If that closed the app, a drive still recording carries on and otherwise
     * nothing is kept. [recreating] is true for a rotation, where a new screen follows.
     */
    @MainThread
    fun onUiDestroyed(recreating: Boolean) {
        screens = (screens - 1).coerceAtLeast(0)
        if (!uiAttached && !recreating && !keepsDriveWithoutScreen()) release()
    }

    private fun release() {
        store?.clear()
        store = null
        hosted = null
        hostedUserId = null
    }

    /** A drive the driver started: make sure the service ends with it. */
    @MainThread
    fun watchDrive(context: Context) {
        if (watchJob?.isActive != true) watch(context.applicationContext, endWithoutGps = false)
    }

    /**
     * Ends the service with the drive. The app's screen does that too, but it doesn't run while
     * the app is closed or in the background.
     */
    private fun watch(app: Context, endWithoutGps: Boolean) {
        watchJob?.cancel()
        watchJob = scope.launch {
            withTimeoutOrNull(START_WAIT_MS) {
                DriveAutoBridge.snapshot.first { it.recordingState != RecordingState.IDLE }
            }
            val noFixWatch = if (endWithoutGps) launch { stopWithoutGps() } else null
            do {
                DriveAutoBridge.snapshot.first { it.recordingState == RecordingState.IDLE }
                noFixWatch?.cancel()
                // Stay up until the drive is saved. The next drive may have started by then.
                hosted?.let { vm -> withTimeoutOrNull(SAVE_WAIT_MS) { vm.session.first { !it.savingTrip } } }
            } while (DriveAutoBridge.isDriveRunning())
            if (!uiVisible) DriveAutoBridge.pauseSensorsAfterDrive()
            DriveTrackingService.stop(app)
            if (!uiAttached) release()
        }
    }

    /** Parked detection needs GPS fixes. With none at all for a long time, end the drive here. */
    private suspend fun stopWithoutGps() {
        var lastFixMs: Long? = null
        var changedAt = SystemClock.elapsedRealtime()
        while (true) {
            delay(CHECK_EVERY_MS)
            val snap = DriveAutoBridge.snapshot.value
            val now = SystemClock.elapsedRealtime()
            val fixMs = snap.currentLocation?.timestampMs
            if (fixMs != lastFixMs || snap.recordingState != RecordingState.RECORDING) {
                lastFixMs = fixMs
                changedAt = now
            } else if (now - changedAt >= CarStartRules.NO_FIX_STOP_MS) {
                Log.i(TAG, "No GPS for a while, ending the drive")
                DriveAutoBridge.stopPhoneDrive()
                return
            }
        }
    }
}
