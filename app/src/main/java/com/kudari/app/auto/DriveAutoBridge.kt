package com.kudari.app.auto

import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.model.GeoPointData
import com.kudari.app.model.MapPoiItem
import com.kudari.app.model.MapStyle
import com.kudari.app.model.RecordingState
import com.kudari.app.model.RouteLineColor
import com.kudari.app.model.RouteLineStyle
import com.kudari.app.model.RouteOption
import com.kudari.app.navigation.PaceNoteGuidance
import com.kudari.app.ui.viewmodel.DriveSessionUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Live telemetry snapshot mirrored between the handheld phone UI and the Android Auto head unit.
 */
data class AutoTelemetrySnapshot(
    val hasLocationPermission: Boolean = false,
    val currentLocation: GeoPointData? = null,
    val recordingState: RecordingState = RecordingState.IDLE,
    val currentSpeedMph: Double = 0.0,
    val activeSpeedLimitMph: Int = 45,
    /** In a parking lot or off road: no limit is shown. */
    val speedLimitOffRoad: Boolean = false,
    /** The limit is posted (or carried from the same road), not an estimate. */
    val speedLimitFromRoadTag: Boolean = false,
    val speedViolationActive: Boolean = false,
    val distanceMeters: Double = 0.0,
    val elapsedSeconds: Long = 0L,
    val useMetricUnits: Boolean = false,
    val mapStyle: MapStyle = MapStyle.MODERN,
    val lineStyle: RouteLineStyle = RouteLineStyle.NEON_SOLID,
    val lineColor: RouteLineColor = RouteLineColor.AMBER,
    val trackedPath: List<GeoPointData> = emptyList(),
    val activeRoute: RouteOption? = null,
    val selectedDestination: DestinationSuggestion? = null,
    val nearbyPois: List<MapPoiItem> = emptyList(),
    val paceNote: PaceNoteGuidance? = null,
    val rerouting: Boolean = false
)

interface AutoDriveCommandHandler {
    fun onAutoStartDrive()
    fun onAutoStopAndSaveDrive()

    /** Android Auto opened while the phone app is attached: the phone must keep feeding GPS. */
    fun onCarSessionStarted() {}

    /**
     * The car's Bluetooth connected or driving was sensed, maybe with the app in the background.
     * Returns true when a drive is recording afterwards.
     */
    fun onStartFromCar(message: String): Boolean = false

    /** A drive ended while the app wasn't showing: GPS and motion sensors can stop. */
    fun onDriveEndedInBackground() {}
}

/**
 * Process-wide reactive bridge synchronizing phone telemetry/routes with Android Auto.
 * When the phone ViewModel is active, commands from Android Auto route directly through it;
 * when Android Auto runs standalone, the CarSession updates this bridge directly.
 */
object DriveAutoBridge {
    private val _snapshot = MutableStateFlow(AutoTelemetrySnapshot())
    val snapshot: StateFlow<AutoTelemetrySnapshot> = _snapshot.asStateFlow()

    private val activeCommandHandler = AtomicReference<AutoDriveCommandHandler?>(null)

    // True while Android Auto is recording a drive it started on its own. The phone app must not
    // overwrite or stop that drive if it opens mid-drive; the car keeps it until the driver stops.
    private val standaloneDriveActive = AtomicBoolean(false)

    fun hasPhoneSession(): Boolean = activeCommandHandler.get() != null

    /**
     * True while the phone or the car records a drive. A view model that went away mid-drive can
     * leave its last snapshot behind, so the snapshot alone doesn't say.
     */
    fun isDriveRunning(): Boolean =
        (hasPhoneSession() || standaloneDriveActive.get()) && _snapshot.value.recordingState != RecordingState.IDLE

    fun startFromCar(message: String): Boolean = activeCommandHandler.get()?.onStartFromCar(message) == true

    /** Ends and saves the phone's drive, for the notification button and the no-GPS cut-off. */
    fun stopPhoneDrive() {
        activeCommandHandler.get()?.onAutoStopAndSaveDrive()
    }

    fun pauseSensorsAfterDrive() {
        activeCommandHandler.get()?.onDriveEndedInBackground()
    }

    // Open Android Auto sessions. While one is open the phone app keeps its GPS running even in the
    // background, because the car screen may be showing the phone's drive.
    private val carSessions = AtomicInteger(0)

    fun carSessionStarted() {
        carSessions.incrementAndGet()
        activeCommandHandler.get()?.onCarSessionStarted()
    }

    /**
     * The car was unplugged. When the phone app isn't [appShowing], its GPS was only on for the car
     * screen, and nothing else would turn it off. A drive still being recorded keeps it.
     */
    fun carSessionEnded(appShowing: Boolean = true) {
        val left = carSessions.updateAndGet { (it - 1).coerceAtLeast(0) }
        if (left == 0 && !appShowing) pauseSensorsAfterDrive()
    }

    fun isCarSessionActive(): Boolean = carSessions.get() > 0

    fun setStandaloneDriveActive(active: Boolean) = standaloneDriveActive.set(active)

    fun isStandaloneDriveActive(): Boolean = standaloneDriveActive.get()

    /** True when the phone ViewModel feeds the car; false while the car runs its own drive. */
    fun phoneDrivesCar(): Boolean = hasPhoneSession() && !standaloneDriveActive.get()

    fun attachPhoneHandler(handler: AutoDriveCommandHandler) {
        activeCommandHandler.set(handler)
    }

    fun detachPhoneHandler(handler: AutoDriveCommandHandler) {
        activeCommandHandler.compareAndSet(handler, null)
    }

    fun publishFromPhoneSession(state: DriveSessionUiState) {
        if (standaloneDriveActive.get()) return
        val activeRoute = state.routeOptions.getOrNull(state.selectedRouteIndex)
            ?: state.routeOptions.firstOrNull()
        _snapshot.value = AutoTelemetrySnapshot(
            hasLocationPermission = state.hasLocationPermission,
            currentLocation = state.currentLocation,
            recordingState = state.recordingState,
            currentSpeedMph = state.currentSpeedMph,
            activeSpeedLimitMph = state.activeSpeedLimitMph,
            speedLimitOffRoad = state.speedLimitOffRoad && state.manualSpeedLimitOverride == null,
            speedLimitFromRoadTag = state.speedLimitFromRoadTag || state.manualSpeedLimitOverride != null,
            speedViolationActive = state.speedViolationActive,
            distanceMeters = state.distanceMeters,
            elapsedSeconds = state.elapsedSeconds,
            useMetricUnits = state.preferences.useMetricUnits,
            mapStyle = MapStyle.fromKey(state.preferences.mapStyle),
            lineStyle = RouteLineStyle.fromKey(state.preferences.lineStyle),
            lineColor = RouteLineColor.fromKey(state.preferences.lineColorKey),
            trackedPath = state.trackedPath,
            activeRoute = activeRoute,
            selectedDestination = state.selectedDestination,
            nearbyPois = state.nearbyPois,
            paceNote = state.paceNote?.takeIf { state.selectedDestination != null },
            rerouting = state.rerouting
        )
    }

    fun updateStandalone(transform: (AutoTelemetrySnapshot) -> AutoTelemetrySnapshot) {
        _snapshot.update(transform)
    }

    /**
     * Dispatches Start/Stop from Android Auto's top-left button to the phone ViewModel if attached.
     * Returns true if handled by the phone ViewModel, false if CarSession should handle standalone.
     */
    fun dispatchToggleDrive(): Boolean {
        if (standaloneDriveActive.get()) return false
        val handler = activeCommandHandler.get() ?: return false
        val recording = _snapshot.value.recordingState
        if (recording == RecordingState.IDLE) {
            handler.onAutoStartDrive()
        } else {
            handler.onAutoStopAndSaveDrive()
        }
        return true
    }
}
