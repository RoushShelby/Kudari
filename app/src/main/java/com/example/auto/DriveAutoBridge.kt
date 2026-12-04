package com.example.auto

import com.example.model.DestinationSuggestion
import com.example.model.GeoPointData
import com.example.model.MapPoiItem
import com.example.model.MapStyle
import com.example.model.RecordingState
import com.example.model.RouteLineColor
import com.example.model.RouteLineStyle
import com.example.model.RouteOption
import com.example.navigation.PaceNoteGuidance
import com.example.ui.viewmodel.DriveSessionUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
    val speedViolationActive: Boolean = false,
    val distanceMeters: Double = 0.0,
    val elapsedSeconds: Long = 0L,
    val useMetricUnits: Boolean = false,
    val mapStyle: MapStyle = MapStyle.DAYLIGHT,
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

    fun hasPhoneSession(): Boolean = activeCommandHandler.get() != null

    fun attachPhoneHandler(handler: AutoDriveCommandHandler) {
        activeCommandHandler.set(handler)
    }

    fun detachPhoneHandler(handler: AutoDriveCommandHandler) {
        activeCommandHandler.compareAndSet(handler, null)
    }

    fun publishFromPhoneSession(state: DriveSessionUiState) {
        val activeRoute = state.routeOptions.getOrNull(state.selectedRouteIndex)
            ?: state.routeOptions.firstOrNull()
        _snapshot.value = AutoTelemetrySnapshot(
            hasLocationPermission = state.hasLocationPermission,
            currentLocation = state.currentLocation,
            recordingState = state.recordingState,
            currentSpeedMph = state.currentSpeedMph,
            activeSpeedLimitMph = state.activeSpeedLimitMph,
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
