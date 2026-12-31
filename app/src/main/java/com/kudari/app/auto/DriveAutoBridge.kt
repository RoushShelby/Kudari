package com.kudari.app.auto

import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.model.GeoPointData
import com.kudari.app.model.MapPoiItem
import com.kudari.app.model.MapStyle
import com.kudari.app.model.OsmRoadMarker
import com.kudari.app.model.RecordingState
import com.kudari.app.model.RoadReport
import com.kudari.app.model.RouteLineColor
import com.kudari.app.model.RouteLineStyle
import com.kudari.app.model.RouteOption
import com.kudari.app.navigation.PaceNoteGuidance
import com.kudari.app.navigation.RouteControl
import com.kudari.app.ui.viewmodel.DriveSessionUiState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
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
    val rerouting: Boolean = false,
    val routeLoading: Boolean = false,
    val routeError: String? = null,
    val isTestDrive: Boolean = false,
    /** The rest of what the phone's map draws, so the car's map can draw the same. */
    val lineWidthDp: Float = 5.5f,
    val otherRoutes: List<RouteOption> = emptyList(),
    val routeControls: List<RouteControl> = emptyList(),
    val osmMarkers: List<OsmRoadMarker> = emptyList(),
    val roadReports: List<RoadReport> = emptyList(),
    val upcomingSpeedLimitMph: Int? = null,
    val showCurrentSpeed: Boolean = true
)

/** Saved places read from the phone ViewModel's single [com.kudari.app.data.SavedPlacesStore]. */
data class CarSavedPlaces(
    val home: DestinationSuggestion? = null,
    val favorites: List<DestinationSuggestion> = emptyList(),
    val recents: List<DestinationSuggestion> = emptyList()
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

    /** Home, favorites and recent places owned by the phone ViewModel's single SavedPlacesStore. */
    fun getSavedPlaces(): CarSavedPlaces = CarSavedPlaces()

    /**
     * Searches places for Android Auto without changing the phone's search box, suggestions,
     * or voice search. Emits progressive result lists as sources answer.
     */
    fun searchDestinationsForCar(
        query: String,
        fullSearch: Boolean,
        nearLat: Double? = null,
        nearLng: Double? = null
    ): Flow<List<DestinationSuggestion>> = emptyFlow()

    /** True when the phone reports an internet connection for online search. */
    fun isOnlineForCarSearch(): Boolean = true

    /** Sets the destination from the car, starting a drive only if none is running. */
    fun onAutoSelectDestination(destination: DestinationSuggestion) {}

    /** Ends the active route from the car without stopping the running drive. */
    fun onAutoClearDestinationRoute() {}

    /** Starts Android Auto's simulated test drive (only called from onAutoDriveEnabled). */
    fun onAutoStartTestDrive() {}

    /** Stops Android Auto's simulated test drive without saving anything. */
    fun onAutoStopTestDrive() {}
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

    private val _phoneSessionAttached = MutableStateFlow(false)
    val phoneSessionAttached: StateFlow<Boolean> = _phoneSessionAttached.asStateFlow()

    private val onPhoneHandlerDetached = AtomicReference<(() -> Unit)?>(null)

    fun setOnPhoneHandlerDetachedListener(listener: (() -> Unit)?) {
        onPhoneHandlerDetached.set(listener)
    }

    fun attachPhoneHandler(handler: AutoDriveCommandHandler) {
        activeCommandHandler.set(handler)
        _phoneSessionAttached.value = true
    }

    fun detachPhoneHandler(handler: AutoDriveCommandHandler) {
        if (activeCommandHandler.compareAndSet(handler, null)) {
            _phoneSessionAttached.value = false
            onPhoneHandlerDetached.get()?.invoke()
        }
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
            rerouting = state.rerouting,
            routeLoading = state.trafficLoading,
            routeError = state.routeError?.takeIf { state.selectedDestination != null },
            isTestDrive = state.isTestDrive,
            lineWidthDp = state.preferences.lineWidthDp.toFloat(),
            otherRoutes = state.routeOptions.filter { it !== activeRoute },
            routeControls = state.routeControls,
            osmMarkers = state.osmMarkers,
            roadReports = state.roadReports,
            upcomingSpeedLimitMph = state.upcomingSpeedLimitMph,
            showCurrentSpeed = state.showCurrentSpeedWhileDriving
        )
    }

    fun updateStandalone(transform: (AutoTelemetrySnapshot) -> AutoTelemetrySnapshot) {
        _snapshot.update(transform)
    }

    fun getSavedPlaces(): CarSavedPlaces {
        if (!phoneDrivesCar()) return CarSavedPlaces()
        return activeCommandHandler.get()?.getSavedPlaces() ?: CarSavedPlaces()
    }

    fun searchDestinationsForCar(
        query: String,
        fullSearch: Boolean,
        nearLat: Double? = null,
        nearLng: Double? = null
    ): Flow<List<DestinationSuggestion>> {
        if (!phoneDrivesCar()) return emptyFlow()
        return activeCommandHandler.get()?.searchDestinationsForCar(query, fullSearch, nearLat, nearLng)
            ?: emptyFlow()
    }

    fun isOnlineForCarSearch(): Boolean {
        if (!phoneDrivesCar()) return false
        return activeCommandHandler.get()?.isOnlineForCarSearch() ?: false
    }

    /** Picks a destination through the phone ViewModel. Returns false when the phone isn't driving the car. */
    fun dispatchSelectDestination(destination: DestinationSuggestion): Boolean {
        if (!phoneDrivesCar()) return false
        val handler = activeCommandHandler.get() ?: return false
        handler.onAutoSelectDestination(destination)
        return true
    }

    /** Clears the active route without stopping the drive. Returns false when the phone isn't driving the car. */
    fun dispatchClearDestinationRoute(): Boolean {
        if (!phoneDrivesCar()) return false
        val handler = activeCommandHandler.get() ?: return false
        handler.onAutoClearDestinationRoute()
        return true
    }

    /** Starts simulated test drive mode (only invoked from onAutoDriveEnabled). */
    fun dispatchStartTestDrive(): Boolean {
        if (!phoneDrivesCar()) return false
        val handler = activeCommandHandler.get() ?: return false
        handler.onAutoStartTestDrive()
        return true
    }

    /** Stops simulated test drive mode cleanly without saving anything. */
    fun dispatchStopTestDrive(): Boolean {
        val handler = activeCommandHandler.get() ?: return false
        handler.onAutoStopTestDrive()
        return true
    }

    /**
     * Dispatches Start/Stop from Android Auto's top-left button to the phone ViewModel if attached.
     * Returns true if handled by the phone ViewModel, false if CarSession should handle standalone.
     */
    fun dispatchToggleDrive(): Boolean {
        if (standaloneDriveActive.get()) return false
        val handler = activeCommandHandler.get() ?: return false
        val snap = _snapshot.value
        if (snap.recordingState == RecordingState.IDLE && !snap.isTestDrive) {
            handler.onAutoStartDrive()
        } else {
            handler.onAutoStopAndSaveDrive()
        }
        return true
    }
}
