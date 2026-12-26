package com.kudari.app.tracking

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import androidx.annotation.MainThread
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.kudari.app.auto.DriveAutoBridge
import com.kudari.app.data.GoogleAccountStore
import com.kudari.app.model.RecordingState
import com.kudari.app.ui.theme.ThemePreferencesStore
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
 * Runs a drive that the car started, and keeps a headless [KudariViewModel] alive while Android
 * Auto is connected with the phone app closed. If the app is already in memory its own view model
 * runs the drive. Otherwise a single view model is made here for the signed-in account, and the
 * app picks up that same one via [viewModelFor] when opened mid-drive so the drive and route carry
 * on instead of starting over.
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
    private var carDriveWatchJob: Job? = null
    private var disconnectJob: Job? = null

    private var store: ViewModelStore? = null
    private var hosted: KudariViewModel? = null
    private var hostedUserId: String? = null

    /** True only when [hosted] was created for an Android Auto session (not Bluetooth/motion). */
    private var hostedForCarAuto = false

    /** True once the phone UI has existed or taken [hosted], so car disconnect won't end the drive. */
    private var phoneOpenedForHosted = false

    /** Guard so releasing our own store does not trigger replacement hosting. */
    private var releasing = false

    /** App screens that exist, maybe in the background. Closing and reopening can overlap briefly. */
    private var screens = 0
    private val uiAttached: Boolean get() = screens > 0

    /** Open Android Auto sessions that need a ViewModel kept alive. */
    private var carSessions = 0
    private val carSessionActive: Boolean get() = carSessions > 0
    private var carAppContext: Context? = null

    /** The app's screen is showing. */
    var uiVisible = false
        private set

    /** Test hook to supply a ViewModel built with fake services; null in production. */
    internal var viewModelFactoryOverride: ((Context, String?) -> KudariViewModel)? = null

    init {
        DriveAutoBridge.setOnPhoneHandlerDetachedListener {
            scope.launch { onPhoneSessionDetached() }
        }
    }

    /** True when location permission is granted (fine or coarse). */
    fun hasLocationPermission(context: Context): Boolean {
        val app = context.applicationContext
        val fine = ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    /** True when first-run setup has been completed on the phone. */
    fun isSetupDone(context: Context): Boolean =
        ThemePreferencesStore(context.applicationContext).settings.value.setupDone

    /** True when the driver still needs to open Kudari on the phone for setup or location permission. */
    fun needsPhoneSetup(context: Context): Boolean =
        !hasLocationPermission(context) || !isSetupDone(context)

    /** Starts recording from a Bluetooth or motion cue. False when nothing was started. */
    @MainThread
    fun begin(context: Context, cue: CarStartCue): Boolean {
        val app = context.applicationContext
        if (DriveAutoBridge.isStandaloneDriveActive()) return false
        if (!DriveAutoBridge.hasPhoneSession()) {
            if (!host(app, forCarAuto = false)) return false
        } else if (hosted != null) {
            // A Bluetooth or motion cue now owns this drive: unplugging USB must not stop it.
            hostedForCarAuto = false
        }
        if (!DriveAutoBridge.startFromCar(cue.startedMessage)) {
            if (!uiAttached && !carSessionActive) release()
            return false
        }
        CarStart.cancelAsk(app)
        watch(app, endWithoutGps = true)
        return true
    }

    /**
     * Called by Android Auto before [DriveAutoBridge.carSessionStarted]. Ensures a single
     * [KudariViewModel] is attached when the phone app is closed and setup/location are ready.
     * Returns true when a phone or hosted ViewModel is attached afterwards.
     */
    @MainThread
    fun onCarSessionStarted(context: Context): Boolean {
        val app = context.applicationContext
        carAppContext = app
        carSessions++
        return ensureHostForCar(app)
    }

    /**
     * Attempts to attach a headless ViewModel for an already-open car session (for example,
     * after a standalone car drive finishes or after the phone app's own ViewModel is destroyed).
     */
    @MainThread
    fun ensureHostForActiveCar(): Boolean {
        val app = carAppContext ?: return false
        if (!carSessionActive) return false
        return ensureHostForCar(app)
    }

    private fun ensureHostForCar(app: Context): Boolean {
        if (DriveAutoBridge.isStandaloneDriveActive()) return false
        if (DriveAutoBridge.hasPhoneSession()) {
            hosted?.let { vm ->
                if (carDriveWatchJob?.isActive != true) watchCarHostedDrives(app, vm)
            }
            return true
        }
        return host(app, forCarAuto = true)
    }

    /**
     * Called when an Android Auto session closes.
     * - Only a drive that is still recording may keep the hosted ViewModel alive after unplugging
     *   with no app screen attached; once that drive ends, [watch] stops the service and releases.
     * - [hostedForCarAuto] and [phoneOpenedForHosted] only decide whether unplugging ends a
     *   running drive (phone, Bluetooth, and motion drives carry on untouched).
     * - Whenever no app screen is attached and no drive is recording, waits for any in-progress
     *   save, stops the tracking service (unless a new drive started), and releases the ViewModel.
     */
    @MainThread
    fun onCarSessionEnded(context: Context) {
        val app = context.applicationContext
        carSessions = (carSessions - 1).coerceAtLeast(0)
        if (carSessionActive) return

        val vm = hosted ?: return
        if (uiAttached) return

        val recording = vm.session.value.recordingState != RecordingState.IDLE
        val shouldEndRunningDrive = recording &&
            ((hostedForCarAuto && !phoneOpenedForHosted) || vm.session.value.isTestDrive)

        if (recording && !shouldEndRunningDrive) {
            // A phone, Bluetooth, or motion drive is still running: keep it going and ensure
            // watchDrive() stops the service and releases once it finishes.
            watchDrive(app)
            return
        }

        if (shouldEndRunningDrive) {
            watchJob?.cancel()
            watchJob = null
            vm.stopAndSaveDrive()
        }

        if (vm.session.value.savingTrip) {
            disconnectJob?.cancel()
            disconnectJob = scope.launch {
                withTimeoutOrNull(SAVE_WAIT_MS) { vm.session.first { !it.savingTrip } }
                if (!DriveAutoBridge.isDriveRunning()) {
                    DriveTrackingService.stop(app)
                }
                if (!carSessionActive && !uiAttached && hosted === vm &&
                    vm.session.value.recordingState == RecordingState.IDLE
                ) {
                    release()
                }
            }
        } else {
            if (!DriveAutoBridge.isDriveRunning()) {
                DriveTrackingService.stop(app)
            }
            if (!carSessionActive && !uiAttached && hosted === vm &&
                vm.session.value.recordingState == RecordingState.IDLE
            ) {
                release()
            }
        }
    }

    private fun onPhoneSessionDetached() {
        if (releasing) return
        if (!uiAttached && carSessionActive && !DriveAutoBridge.hasPhoneSession() && !DriveAutoBridge.isStandaloneDriveActive()) {
            carAppContext?.let { host(it, forCarAuto = true) }
        }
    }

    private fun host(app: Context, forCarAuto: Boolean): Boolean {
        if (needsPhoneSetup(app)) return false
        if (hosted != null || store != null) release()
        val userId = GoogleAccountStore.init(app).account.value?.id
        val newStore = ViewModelStore()
        val factoryOverride = viewModelFactoryOverride
        val vm = if (factoryOverride != null) {
            ViewModelProvider(
                newStore,
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T =
                        factoryOverride(app, userId) as T
                }
            )[KudariViewModel::class.java]
        } else {
            ViewModelProvider(newStore, kudariViewModelFactory(app, userId))[KudariViewModel::class.java]
        }
        vm.onLocationPermissionResult(true)
        hosted = vm
        store = newStore
        hostedUserId = userId
        hostedForCarAuto = forCarAuto
        phoneOpenedForHosted = uiAttached
        if (forCarAuto) {
            watchCarHostedDrives(app, vm)
        }
        return true
    }

    private fun watchCarHostedDrives(app: Context, vm: KudariViewModel) {
        carDriveWatchJob?.cancel()
        carDriveWatchJob = scope.launch {
            var wasRecording = false
            vm.session.collect { st ->
                val recording = st.recordingState != RecordingState.IDLE
                if (recording && !wasRecording) {
                    // Android may refuse foreground service starts from the background; carry on safely.
                    runCatching { DriveTrackingService.start(app) }
                    watchDrive(app)
                }
                wasRecording = recording
            }
        }
    }

    /** The view model of a drive or car session started with the app closed, for the app to carry on with. */
    @MainThread
    fun viewModelFor(userId: String?): KudariViewModel? {
        val vm = hosted ?: return null
        if (hostedUserId == userId) {
            phoneOpenedForHosted = true
            return vm
        }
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
        if (hosted != null) {
            phoneOpenedForHosted = true
        }
    }

    @MainThread
    fun onUiVisible(visible: Boolean) {
        uiVisible = visible
    }

    /**
     * A screen is gone. If that closed the app, a drive still recording or an open car session
     * keeps the hosted view model alive; if the phone app's own view model went away while the car
     * is still connected, a new hosted view model is created for the car.
     */
    @MainThread
    fun onUiDestroyed(recreating: Boolean) {
        screens = (screens - 1).coerceAtLeast(0)
        if (!uiAttached && !recreating) {
            if (!keepsDriveWithoutScreen() && !carSessionActive) {
                release()
            } else if (carSessionActive && !DriveAutoBridge.hasPhoneSession() && !DriveAutoBridge.isStandaloneDriveActive()) {
                carAppContext?.let { host(it, forCarAuto = true) }
            }
        }
    }

    private fun release() {
        releasing = true
        try {
            carDriveWatchJob?.cancel()
            carDriveWatchJob = null
            disconnectJob?.cancel()
            disconnectJob = null
            store?.clear()
            store = null
            hosted = null
            hostedUserId = null
            hostedForCarAuto = false
            phoneOpenedForHosted = false
        } finally {
            releasing = false
        }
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
            if (!uiVisible && !carSessionActive) DriveAutoBridge.pauseSensorsAfterDrive()
            DriveTrackingService.stop(app)
            if (!uiAttached && !carSessionActive) release()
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

    internal fun hostedViewModelForTest(): KudariViewModel? = hosted

    @MainThread
    internal fun resetForTest() {
        watchJob?.cancel()
        watchJob = null
        carSessions = 0
        screens = 0
        uiVisible = false
        carAppContext = null
        viewModelFactoryOverride = null
        release()
    }
}
