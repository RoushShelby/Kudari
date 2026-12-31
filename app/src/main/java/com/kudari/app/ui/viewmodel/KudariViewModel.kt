package com.kudari.app.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kudari.app.auto.AutoDriveCommandHandler
import com.kudari.app.auto.DriveAutoBridge
import com.kudari.app.data.DriveConsentRequiredException
import com.kudari.app.data.GpsTelemetryManager
import com.kudari.app.data.LocalBackupPreferencesStore
import com.kudari.app.data.RawGpsFix
import com.kudari.app.data.SavedPlacesStore
import com.kudari.app.data.TrafficAndRoutingService
import com.kudari.app.data.TripRepository
import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.model.DriveTrip
import com.kudari.app.model.DriverPreferences
import com.kudari.app.model.GeoPointData
import com.kudari.app.model.MapPoiItem
import com.kudari.app.model.MapStyle
import com.kudari.app.model.MinuteUpdateItem
import com.kudari.app.model.OsmRoadMarker
import com.kudari.app.data.LiveTrafficIncidentService
import com.kudari.app.data.LiveTrafficTimeService
import com.kudari.app.model.RecordingState
import com.kudari.app.model.RoadReport
import com.kudari.app.model.EnforcementAlerts
import com.kudari.app.model.RoadReportType
import com.kudari.app.model.RouteLineColor
import com.kudari.app.model.RouteLineStyle
import com.kudari.app.model.RouteOption
import com.kudari.app.model.RouteTrafficWarning
import com.kudari.app.model.RoutePointSample
import com.kudari.app.model.SpeedSample
import com.kudari.app.model.UnitFormatter
import com.kudari.app.navigation.MapLink
import com.kudari.app.navigation.MapLinkSearch
import com.kudari.app.navigation.PaceNoteGuidance
import com.kudari.app.navigation.VoicePromptPlanner
import com.kudari.app.navigation.VoiceDirectionStyle
import com.kudari.app.audio.VoiceAnnouncer
import com.kudari.app.tracking.FixStep
import com.kudari.app.navigation.RouteProgressTracker
import com.kudari.app.navigation.formatStageTime
import com.kudari.app.model.Timestamp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

enum class PlannerField { START, DESTINATION }

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

/** A spoken search: a few results to tap, kept apart from the typed search and its keyboard. */
data class VoiceSearchState(
    val query: String,
    val searching: Boolean = true,
    val results: List<DestinationSuggestion> = emptyList(),
    val error: String? = null
)

data class DriveSessionUiState(
    val hasLocationPermission: Boolean = false,
    val gpsStatusLabel: String = "Awaiting GPS Permission",
    val gpsAccuracyMeters: Float = 0f,
    val currentLocation: GeoPointData? = null,
    val recordingState: RecordingState = RecordingState.IDLE,
    val currentSpeedMph: Double = 0.0,
    val avgSpeedMph: Double = 0.0,
    val maxSpeedMph: Double = 0.0,
    val currentAccelMs2: Double = 0.0,
    val avgAccelMs2: Double = 0.0,
    val maxAccelMs2: Double = 0.0,
    val currentLateralG: Double = 0.0,
    val currentLongitudinalG: Double = 0.0,
    val currentGForce: Double = 0.0,
    val avgGForce: Double = 0.0,
    val maxGForce: Double = 0.0,
    val distanceMeters: Double = 0.0,
    val elapsedSeconds: Long = 0L,
    val activeSpeedLimitMph: Int = 45,
    val activeRoadName: String? = null,
    val speedLimitFromRoadTag: Boolean = false,
    /** Off road, away from any road or parking lot: there is no limit, so none is shown. */
    val speedLimitOffRoad: Boolean = false,
    val manualSpeedLimitOverride: Int? = null,
    val speedViolationActive: Boolean = false,
    val excessSpeedMph: Double = 0.0,
    val violationCount: Long = 0L,
    val maxExcessSpeedMph: Double = 0.0,
    val speedingDurationSeconds: Long = 0L,
    val trackedPath: List<GeoPointData> = emptyList(),
    val speedSamples: List<SpeedSample> = emptyList(),
    val preferences: DriverPreferences = DriverPreferences(),
    val destinationQuery: String = "",
    val destinationSuggestions: List<DestinationSuggestion> = emptyList(),
    val searchingDestinations: Boolean = false,
    val selectedDestination: DestinationSuggestion? = null,
    val routeOptions: List<RouteOption> = emptyList(),
    val selectedRouteIndex: Int = 0,
    /** Traffic lights and stop signs on the selected route, in driving order. */
    val routeControls: List<com.kudari.app.navigation.RouteControl> = emptyList(),
    /** Junctions with traffic lights around the car, with or without a route. */
    val nearbyLights: List<com.kudari.app.navigation.LightJunction> = emptyList(),
    val trafficLoading: Boolean = false,
    val trafficError: String? = null,
    /** Plain route-only error for Android Auto; never written or cleared by phone place search. */
    val routeError: String? = null,
    val lastTrafficRefreshLabel: String = "Not fetched yet",
    val secondsUntilNextUpdate: Int = 60,
    val latestMinuteUpdate: MinuteUpdateItem? = null,
    val minuteUpdateHistory: List<MinuteUpdateItem> = emptyList(),
    val savingTrip: Boolean = false,
    val statusMessage: String? = null,
    val lastSavedTrip: DriveTrip? = null,
    val vibrationPulseId: Long = 0L,
    val roadReports: List<RoadReport> = emptyList(),
    val osmMarkers: List<OsmRoadMarker> = emptyList(),
    val nearbyPois: List<MapPoiItem> = emptyList(),
    val currentUserId: String = "",
    val isSignedIn: Boolean = false,
    val cloudBackupEnabled: Boolean = false,
    val showCurrentSpeedWhileDriving: Boolean = true,
    /** Spoken turn-by-turn directions; the mute button on the drive screen flips this. */
    val voiceDirectionsEnabled: Boolean = true,
    /** Directions, alerts only, or off; alerts are read unless it is off. */
    val voiceMode: com.kudari.app.navigation.VoiceMode = com.kudari.app.navigation.VoiceMode.DIRECTIONS,
    val unsyncedLocalCount: Int = 0,
    val backingUpLocalDrives: Boolean = false,
    /** Next rally pace note on the active route (turn, distance to it, road name). */
    val paceNote: PaceNoteGuidance? = null,
    val rerouting: Boolean = false,
    /** Lower or higher posted limit a short way ahead, shown before the sign is reached. */
    val upcomingSpeedLimitMph: Int? = null,
    /** Custom stage start and finish set by long-pressing the map. */
    val customStart: GeoPointData? = null,
    val customFinish: GeoPointData? = null,
    val stageStartedAtMs: Long? = null,
    val lastStageTimeMs: Long? = null,
    /** The running stage went over a posted limit, so it won't be timed unless the driver opted in. */
    val stageOverLimit: Boolean = false,
    /** Readable label for the custom start ("Dropped pin", a searched place...). */
    val customStartLabel: String? = null,
    /** Two-field start/destination planner is showing in place of the single search bar. */
    val routePlannerOpen: Boolean = false,
    val plannerActiveField: PlannerField = PlannerField.START,
    val startQuery: String = "",
    val recentPlaces: List<DestinationSuggestion> = emptyList(),
    val favoritePlaces: List<DestinationSuggestion> = emptyList(),
    val homePlace: DestinationSuggestion? = null,
    /** Set when Google needs the driver to re-approve Drive access (e.g. after 7-day test expiry). */
    val driveConsentIntent: android.app.PendingIntent? = null,
    /** Where the shown speed limit came from (posted sign, same road, or an estimate). */
    val speedLimitSource: com.kudari.app.speedlimit.LimitSource = com.kudari.app.speedlimit.LimitSource.NONE,
    /** "Showing results for McDonald's" when the typed name looked like a typo. */
    val searchCorrection: String? = null,
    /** Saved rally stages. */
    val savedStages: List<com.kudari.app.data.SavedStage> = emptyList(),
    /** The saved stage being run or previewed (its start and finish match the set lines). */
    val activeStageId: String? = null,
    /** Live time against the stage's best run: negative is ahead. Null without a best run. */
    val ghostDeltaMs: Long? = null,
    /** Best time on the active stage, if it has one. */
    val stageBestMs: Long? = null,
    /** Seconds the running stage has spent more than 3 mph over a posted limit. */
    val stageOverLimitSeconds: Int = 0,
    /** True while the drive was started automatically (auto start and stop). */
    val autoStartedDrive: Boolean = false,
    /** The last place asked for out loud while moving, and what was found. */
    val voiceSearch: VoiceSearchState? = null,
    /** True while Android Auto's reviewer test drive (`onAutoDriveEnabled`) is active. */
    val isTestDrive: Boolean = false
) {
    /** A rally stage is set: both a start line and a finish line. */
    val stageMode: Boolean get() = customStart != null && customFinish != null

    /** A destination is picked and its route has arrived, so directions can start. */
    val routeReady: Boolean
        get() = selectedDestination != null && (routeOptions.getOrNull(selectedRouteIndex)?.points?.size ?: 0) >= 2

    /** The sign shows a real limit (not the default, an off-road "--" or an EST. guess). */
    fun hasKnownSpeedLimit(): Boolean = com.kudari.app.model.SpeedLimits.isKnown(
        fromRoadTag = speedLimitFromRoadTag,
        offRoad = speedLimitOffRoad,
        manualOverride = manualSpeedLimitOverride != null
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
class KudariViewModel(
    private val tripRepository: TripRepository,
    private val localPrefsStore: LocalBackupPreferencesStore,
    private val trafficService: TrafficAndRoutingService,
    private val gpsManager: GpsTelemetryManager,
    private val currentUserId: String?,
    private val savedPlacesStore: SavedPlacesStore? = null,
    private val liveIncidentService: LiveTrafficIncidentService = LiveTrafficIncidentService(),
    // App-lifetime scope for saving a finished drive, so closing the screen cannot cancel the save.
    private val saveScope: CoroutineScope? = null,
    // Reads directions aloud; null in tests and previews.
    private val voiceAnnouncer: VoiceAnnouncer? = null,
    // Live traffic drive times (TomTom), so the ETA counts rush hour and crashes.
    private val liveTrafficTimeService: LiveTrafficTimeService = LiveTrafficTimeService(),
    // Rebuilt speed limit system; null in tests (no limits are looked up).
    private val speedLimitEngine: com.kudari.app.speedlimit.SpeedLimitEngine? = null,
    // Saved rally stages and best runs; null in tests.
    private val stageStore: com.kudari.app.data.StageStore? = null,
    // Where places seen on the map are kept between launches.
    private val placeIndexFile: java.io.File? = null,
    // Looks up the traffic lights and stop signs on a route; null in tests.
    private val routeControlsService: com.kudari.app.data.RouteControlsService? = null
) : ViewModel() {

    private val autoDrive = com.kudari.app.model.AutoDriveDetector()
    private var ghost: com.kudari.app.data.GhostRun? = null
    private var stageOverLimitWarned = false
    private var lastPoiCellKey: String? = null

    // Crashes and jams already announced for the current destination, so each is said once.
    private var trafficAlertDestKey: String? = null
    private val announcedTrafficAlertIds = mutableSetOf<String>()

    private val voicePlanner = VoicePromptPlanner()

    // A finished drive whose save failed. Kept so the drive is retried, never wiped by the next start.
    private var pendingSave: (suspend () -> Result<DriveTrip>)? = null
    private var pendingSaveBackupActive = false
    // Trip row of the drive being recorded; checkpoints and the final save all write to it.
    @Volatile private var activeDriveId: String? = null
    private val saveMutex = Mutex()

    private val _session = MutableStateFlow(
        DriveSessionUiState(
            currentUserId = currentUserId.orEmpty(),
            isSignedIn = !currentUserId.isNullOrBlank(),
            cloudBackupEnabled = !currentUserId.isNullOrBlank() && localPrefsStore.backupSettings.value.cloudBackupEnabled,
            showCurrentSpeedWhileDriving = localPrefsStore.backupSettings.value.showCurrentSpeedWhileDriving,
            voiceDirectionsEnabled = localPrefsStore.backupSettings.value.voiceDirectionsEnabled,
            voiceMode = localPrefsStore.backupSettings.value.voiceMode
        )
    )
    val session: StateFlow<DriveSessionUiState> = _session.asStateFlow()

    val tripsState: StateFlow<UiState<List<DriveTrip>>> = localPrefsStore.backupSettings
        .map { !currentUserId.isNullOrBlank() && it.cloudBackupEnabled }
        .flatMapLatest { backupActive ->
            tripRepository.observeTrips(currentUserId, backupActive)
                .map<List<DriveTrip>, UiState<List<DriveTrip>>> { UiState.Success(it) }
                .catch { error ->
                    if (error is CancellationException) throw error
                    Log.w(TAG, "Error observing trips", error)
                    emit(UiState.Error(error.message ?: "Unable to load trip history"))
                }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    private var gpsJob: Job? = null
    private var sensorJob: Job? = null
    private var timerJob: Job? = null
    private var speedLimitLookupJob: Job? = null
    private var nearbyLightsJob: Job? = null
    private var osmMarkersLookupJob: Job? = null
    private var liveIncidentsLookupJob: Job? = null
    private var lastLiveIncidentsFetchMs = 0L
    // Map markers come from two places: OpenStreetMap (cameras, roadwork) and live
    // TomTom incidents (crashes, jams, closures). Both feed session.osmMarkers.
    private var osmOnlyMarkers: List<OsmRoadMarker> = emptyList()
    private var liveIncidentMarkers: List<OsmRoadMarker> = emptyList()
    private var nearbyPoisLookupJob: Job? = null
    private var destinationSearchJob: Job? = null
    private var voiceSearchJob: Job? = null

    private var previousFix: RawGpsFix? = null
    private var hardwareAccelAvailable = false
    private var lastGpsLatG = 0.0
    private var lastGpsLonG = 0.0
    private var speedSum = 0.0
    private var speedCount = 0L
    private var accelSum = 0.0
    private var accelCount = 0L
    private var consecutiveViolationTicks = 0
    private var wasViolatingLastTick = false
    private var lastVibrationMs = 0L

    // Turn-by-turn route following & auto rerouting
    private var routeTracker: RouteProgressTracker? = null
    private var trackedRoute: RouteOption? = null
    private var lastRouteAlongMeters: Double? = null
    /** How far the car is from the route being followed. */
    private var lastRouteOffsetMeters = 0.0
    private var offRouteTicks = 0
    private val arrivalWatch = com.kudari.app.navigation.ArrivalWatch()
    /** True from reaching the destination until driving off again: no rerouting back to it. */
    private var atDestination = false
    /** Where this drive went, once its directions have ended there. */
    private var arrivedPlace: DestinationSuggestion? = null
    private var lastRerouteMs = 0L
    private var rerouteJob: Job? = null
    private var routeControlsJob: Job? = null
    /** The route session.routeControls was worked out for. */
    private var routeControlsRoute: RouteOption? = null
    private var userPickedAlternate = false
    /** What the routes on screen were asked for. A route is only kept over a fresh one for the same. */
    private var shownRouteRequest: RouteRequest? = null
    private var routeRequestCount = 0
    private var shownRouteRequestNumber = 0
    private var travelHeading = com.kudari.app.navigation.TravelHeading()

    // Android Auto reviewer test drive mode (only started by onAutoDriveEnabled, never saved).
    @Volatile private var testDriveModeEnabled = false
    @Volatile private var testDriveRecording = false
    private var testDriveJob: Job? = null

    // Destination picked before GPS lock arrived: retry its route once on the first good fix.
    private var pendingRouteWaitingForGps: DestinationSuggestion? = null

    // Speed limit timing: a short grace after the limit drops before speeding is flagged.
    private var limitDropGraceUntilMs = 0L

    // Rolling window accumulators for every-minute update summaries
    /** Every point for the first 2 hours of moving, then evenly fewer: the start is never cut off. */
    private val pathHistory = com.kudari.app.tracking.EvenHistory<GeoPointData>(maxCount = 7_200)
    /** One a second for the first 4 hours. */
    private val sampleHistory = com.kudari.app.tracking.EvenHistory<SpeedSample>(maxCount = 14_400)
    private var minuteCounter = 0
    private var minuteWindowStartDistance = 0.0
    private var minuteWindowSpeedSum = 0.0
    private var minuteWindowSpeedCount = 0
    private var minuteWindowAccelSum = 0.0
    private var minuteWindowAccelCount = 0
    private var minuteWindowViolations = 0

    private val autoCommandHandler = object : AutoDriveCommandHandler {
        override fun onAutoStartDrive() {
            startDrive()
        }

        override fun onAutoStopAndSaveDrive() {
            stopAndSaveDrive()
        }

        override fun onCarSessionStarted() {
            resumeSensorsIfPaused()
            // S8: plugging into Android Auto starts recording when auto start and stop is on.
            val st = _session.value
            if (localPrefsStore.backupSettings.value.autoDriveDetection &&
                st.hasLocationPermission &&
                st.recordingState == RecordingState.IDLE &&
                !DriveAutoBridge.isStandaloneDriveActive()
            ) {
                startDrive()
                _session.update { it.copy(autoStartedDrive = true, statusMessage = "Android Auto connected: drive started") }
            }
        }

        override fun onStartFromCar(message: String): Boolean = startDriveFromCar(message)

        override fun onDriveEndedInBackground() = onAppVisibilityChanged(false)

        override fun getSavedPlaces(): com.kudari.app.auto.CarSavedPlaces = com.kudari.app.auto.CarSavedPlaces(
            home = savedPlacesStore?.home?.value ?: _session.value.homePlace,
            favorites = savedPlacesStore?.favorites?.value ?: _session.value.favoritePlaces,
            recents = savedPlacesStore?.recents?.value ?: _session.value.recentPlaces
        )

        override fun searchDestinationsForCar(
            query: String,
            fullSearch: Boolean,
            nearLat: Double?,
            nearLng: Double?
        ): Flow<List<DestinationSuggestion>> {
            val trimmed = query.trim()
            if (trimmed.length < 2) return emptyFlow()
            val home = savedPlacesStore?.home?.value ?: _session.value.homePlace
            val favorites = savedPlacesStore?.favorites?.value ?: _session.value.favoritePlaces
            val loc = _session.value.currentLocation
            val searchNearLat = if (nearLat != null && nearLng != null) nearLat else loc?.lat
            val searchNearLng = if (nearLat != null && nearLng != null) nearLng else loc?.lng
            val savedHits = SavedPlacesStore.withSaved(trimmed, home, favorites, emptyList())
            return flow {
                if (savedHits.isNotEmpty()) emit(savedHits)
                trafficService.searchDestinationsProgressive(
                    query = trimmed,
                    nearLat = searchNearLat,
                    nearLng = searchNearLng,
                    fullSearch = fullSearch,
                    userLat = loc?.lat,
                    userLng = loc?.lng
                ).collect { found ->
                    emit(SavedPlacesStore.withSaved(trimmed, home, favorites, found))
                }
            }
        }

        override fun isOnlineForCarSearch(): Boolean = trafficService.isOnline()

        override fun onAutoSelectDestination(destination: DestinationSuggestion) {
            val wasIdle = _session.value.recordingState == RecordingState.IDLE
            selectDestination(destination)
            if (wasIdle && !testDriveModeEnabled) {
                startDrive()
            }
        }

        override fun onAutoClearDestinationRoute() {
            clearDestinationRoute()
        }

        override fun onAutoStartTestDrive() {
            startAutoTestDrive()
        }

        override fun onAutoStopTestDrive() {
            stopTestDrive(statusMessage = "Test drive ended")
        }
    }

    // After a start from the car, the first fix can be where the phone was hours ago.
    private var checkFirstFixAge = false

    /**
     * S8: starts a drive because the car's Bluetooth connected or driving was sensed. Returns true
     * when a drive is recording afterwards, whether it started now or was already running.
     */
    fun startDriveFromCar(message: String): Boolean {
        if (_session.value.recordingState == RecordingState.IDLE) {
            val lastFixAt = _session.value.currentLocation?.timestampMs
            if (lastFixAt != null && isOldFix(lastFixAt)) {
                previousFix = null
                _session.update { it.copy(currentLocation = null, currentSpeedMph = 0.0) }
            }
            checkFirstFixAge = true
            resumeSensorsIfPaused()
            startDrive()
            // An earlier drive still waiting to be saved is retried by startDrive instead.
            if (_session.value.recordingState != RecordingState.IDLE) {
                _session.update { it.copy(autoStartedDrive = true, statusMessage = message) }
            }
        }
        return _session.value.recordingState != RecordingState.IDLE
    }

    // Signed in or out since: another account's view model runs the drive screen now.
    @Volatile private var setAside = false

    /**
     * The driver signed in or out, so another view model takes over while this one waits for its
     * account to come back. Its drive is saved for the account it started under, and it stops using
     * GPS and telling the car screen about itself.
     */
    fun onAccountLeft() {
        stopAndSaveDrive()
        setAside = true
        DriveAutoBridge.detachPhoneHandler(autoCommandHandler)
        if (gpsJob?.isActive == true || sensorJob?.isActive == true) {
            gpsJob?.cancel()
            sensorJob?.cancel()
            sensorsPausedInBackground = true
        }
    }

    /** This account's drive screen is showing (again). */
    fun onAccountShown() {
        if (!setAside) return
        setAside = false
        DriveAutoBridge.attachPhoneHandler(autoCommandHandler)
        DriveAutoBridge.publishFromPhoneSession(_session.value)
        resumeSensorsIfPaused()
    }

    private fun isOldFix(timestampMs: Long): Boolean = System.currentTimeMillis() - timestampMs > OLD_FIX_MS

    init {
        DriveAutoBridge.attachPhoneHandler(autoCommandHandler)
        viewModelScope.launch {
            _session.collect { state ->
                if (!setAside) DriveAutoBridge.publishFromPhoneSession(state)
            }
        }
        observeBackupSettingsAndUnsyncedCount()
        observeUserPreferences()
        observeCommunityRoadReports()
        observeSavedPlaces()
        observeStages()
        retryPendingBackupsAtStart()
        removeTinyDrivesAtStart()
        startMasterClockLoop()
        viewModelScope.launch {
            localPrefsStore.backupSettings.collect { s ->
                com.kudari.app.model.SpeedLimits.enabled = s.showSpeedLimits
                if (!s.showSpeedLimits) {
                    _session.update { it.copy(speedViolationActive = false, excessSpeedMph = 0.0, upcomingSpeedLimitMph = null) }
                }
            }
        }
    }

    private fun observeStages() {
        val store = stageStore ?: return
        viewModelScope.launch {
            store.stages.collect { list ->
                _session.update { it.copy(savedStages = list.sortedBy { s -> s.name.lowercase(Locale.US) }) }
                refreshActiveStage()
            }
        }
    }

    /** Matches the set start and finish lines to a saved stage, for its name and best time. */
    private fun refreshActiveStage() {
        val st = _session.value
        val start = st.customStart
        val finish = st.customFinish
        val match = if (start != null && finish != null) stageStore?.find(start, finish) else null
        _session.update { it.copy(activeStageId = match?.id, stageBestMs = match?.bestTimeMs) }
    }

    /** Drives under 10 seconds or 50 meters (saved by older versions) are removed once at start. */
    private fun removeTinyDrivesAtStart() {
        val backupActive = !currentUserId.isNullOrBlank() && localPrefsStore.backupSettings.value.cloudBackupEnabled
        viewModelScope.launch {
            val trips = runCatching {
                tripRepository.observeTrips(currentUserId, backupActive).first()
            }.getOrNull() ?: return@launch
            trips.filter {
                com.kudari.app.model.DriveRules.tooShortToSave(it.durationSeconds, it.distanceMeters) &&
                    !it.title.endsWith("(unfinished)")
            }.forEach { trip ->
                tripRepository.deleteTrip(currentUserId, backupActive, trip.id)
            }
        }
    }

    // --- Saved rally stages ---

    /** Saves the current start and finish lines as a named stage. */
    fun saveCurrentStage(name: String) {
        val store = stageStore ?: return
        val st = _session.value
        val start = st.customStart ?: return
        val finish = st.customFinish ?: return
        val existing = store.find(start, finish)
        val stage = existing?.copy(name = name.ifBlank { existing.name })
            ?: com.kudari.app.data.SavedStage(
                id = UUID.randomUUID().toString(),
                name = name.ifBlank { "Stage ${st.savedStages.size + 1}" },
                start = start,
                finish = finish
            )
        store.save(stage)
        _session.update { it.copy(statusMessage = "Saved stage \"${stage.name}\"") }
        refreshActiveStage()
    }

    /** Loads a saved stage: sets its start and finish lines and routes through it. */
    fun loadStage(stage: com.kudari.app.data.SavedStage) {
        stageVia = stage.via
        _session.update {
            it.copy(
                routePlannerOpen = true,
                customStart = stage.start,
                customStartLabel = stage.name + " start",
                customFinish = stage.finish,
                stageStartedAtMs = null,
                lastStageTimeMs = null
            )
        }
        selectDestination(
            DestinationSuggestion(
                displayName = stage.name + " finish",
                shortName = stage.name,
                lat = stage.finish.lat,
                lng = stage.finish.lng,
                category = "Custom stage"
            )
        )
        refreshActiveStage()
    }

    fun deleteStage(id: String) {
        stageStore?.delete(id)
    }

    fun renameStage(id: String, name: String) {
        stageStore?.rename(id, name)
    }

    /**
     * Imports a GPX track or route as a saved stage. [read] gives the file's text, or null when it
     * can't be read. A long track takes seconds to read, so none of it runs on the main thread.
     */
    fun importStageGpx(fallbackName: String, read: () -> String?) {
        viewModelScope.launch {
            var problem = "Couldn't read that file."
            val stage = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val xml = runCatching(read).getOrNull()
                if (xml.isNullOrBlank()) return@withContext null
                problem = "That file has no GPX track or route to import."
                com.kudari.app.data.GpxCodec.parse(xml)?.let { com.kudari.app.data.GpxCodec.toStage(it, fallbackName) }
            }
            stage?.let { stageStore?.save(it) }
            val message = if (stage != null) "Imported stage \"${stage.name}\"" else problem
            _session.update { it.copy(statusMessage = message) }
        }
    }

    /** Points the stage route must pass through (GPX imports), cleared when the stage changes. */
    private var stageVia: List<GeoPointData> = emptyList()

    /** Drives whose Drive backup failed earlier are uploaded again each time the app starts. */
    private fun retryPendingBackupsAtStart() {
        val backupOn = localPrefsStore.backupSettings.value.cloudBackupEnabled
        if (currentUserId.isNullOrBlank() || !backupOn) return
        viewModelScope.launch {
            tripRepository.retryPendingBackups(currentUserId, backupOn).onFailure { err ->
                val waiting = _session.value.unsyncedLocalCount
                if (waiting > 0 && _session.value.statusMessage == null) {
                    _session.update {
                        it.copy(
                            statusMessage = "$waiting drive${if (waiting == 1) " is" else "s are"} not backed up to Google Drive yet. " +
                                "Open Settings to back up now."
                        )
                    }
                }
                Log.w(TAG, "Backup retry at start failed: ${err.message}")
            }
        }
    }

    private fun observeSavedPlaces() {
        val store = savedPlacesStore ?: return
        viewModelScope.launch {
            store.recents.collect { list -> _session.update { it.copy(recentPlaces = list) } }
        }
        viewModelScope.launch {
            store.favorites.collect { list -> _session.update { it.copy(favoritePlaces = list) } }
        }
        viewModelScope.launch {
            store.home.collect { home -> _session.update { it.copy(homePlace = home) } }
        }
    }

    /** Saves [place] as Home, or clears Home when [place] already is it. */
    fun toggleHome(place: DestinationSuggestion) {
        val store = savedPlacesStore ?: return
        if (SavedPlacesStore.isHome(store.home.value, place)) {
            store.clearHome()
            _session.update { it.copy(statusMessage = "Home removed") }
        } else {
            // Keep the real name so the saved home still says where it is.
            val base = if (place.category == SavedPlacesStore.HOME_CATEGORY) {
                place.copy(shortName = place.displayName.substringBefore(',').ifBlank { place.shortName }, category = null)
            } else {
                place
            }
            store.setHome(base)
            _session.update { it.copy(statusMessage = "Saved ${base.shortName} as Home. Type \"home\" to route there.") }
        }
    }

    fun clearHome() {
        savedPlacesStore?.clearHome()
    }

    fun toggleFavorite(place: DestinationSuggestion) {
        val nowFav = savedPlacesStore?.toggleFavorite(place) ?: return
        _session.update {
            it.copy(statusMessage = if (nowFav) "Saved ${place.shortName} to favorites" else "Removed ${place.shortName} from favorites")
        }
    }

    /**
     * Gives a place the driver's own label ("Work"), or removes it when [label] is blank. The place
     * is saved to favourites if it wasn't, and the picked destination shows the new label at once.
     */
    fun setPlaceLabel(place: DestinationSuggestion, label: String?) {
        val store = savedPlacesStore ?: return
        val clean = SavedPlacesStore.cleanLabel(label)
        store.setLabel(place, clean)
        _session.update { s ->
            val dest = s.selectedDestination
            s.copy(
                selectedDestination = if (dest != null && SavedPlacesStore.samePlace(dest, place)) dest.copy(label = clean) else dest,
                statusMessage = if (clean != null) "Labeled ${place.shortName} as \"$clean\"" else "Label removed from ${place.shortName}"
            )
        }
    }

    fun clearRecentPlaces() {
        savedPlacesStore?.clearRecents()
    }

    // --- Two-field route planner (start + destination) ---

    fun openRoutePlanner(field: PlannerField = PlannerField.START) {
        _session.update { it.copy(routePlannerOpen = true, plannerActiveField = field, destinationSuggestions = emptyList()) }
    }

    fun closeRoutePlanner() {
        destinationSearchJob?.cancel()
        _session.update {
            it.copy(
                routePlannerOpen = false,
                startQuery = "",
                customStart = null,
                customStartLabel = null,
                stageStartedAtMs = null,
                destinationSuggestions = emptyList(),
                searchingDestinations = false
            )
        }
        // Route again from the live position now the custom start is gone.
        if (_session.value.selectedDestination != null) {
            viewModelScope.launch { refreshTrafficRoutesInternal(silent = false) }
        }
    }

    fun setPlannerActiveField(field: PlannerField) {
        _session.update { it.copy(plannerActiveField = field) }
    }

    /** A long-press on the map fills whichever planner field is active, then moves on to the next. */
    fun onMapLongPress(lat: Double, lng: Double) {
        val state = _session.value
        val field = if (!state.routePlannerOpen) PlannerField.START else state.plannerActiveField
        _session.update { it.copy(routePlannerOpen = true) }
        if (field == PlannerField.START) {
            setCustomStart(lat, lng, "Dropped pin")
            _session.update { it.copy(plannerActiveField = PlannerField.DESTINATION) }
        } else {
            setCustomFinish(lat, lng)
        }
    }

    fun onStartQueryChanged(
        query: String,
        fallbackLat: Double? = null,
        fallbackLng: Double? = null,
        viewRadiusMeters: Double? = null
    ) {
        _session.update {
            it.copy(
                startQuery = query,
                plannerActiveField = PlannerField.START,
                destinationSuggestions = if (query.trim().length < 2) emptyList() else it.destinationSuggestions
            )
        }
        destinationSearchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            _session.update { it.copy(searchingDestinations = false) }
            return
        }
        destinationSearchJob = viewModelScope.launch {
            delay(180L)
            executeDestinationSearch(trimmed, fallbackLat, fallbackLng, showEmptyError = false, viewRadiusMeters = viewRadiusMeters)
        }
    }

    /** Use the live GPS position as the start again. */
    fun useCurrentLocationAsStart() {
        _session.update {
            it.copy(customStart = null, customStartLabel = null, startQuery = "", stageStartedAtMs = null)
        }
        if (_session.value.selectedDestination != null) {
            viewModelScope.launch { refreshTrafficRoutesInternal(silent = false) }
        }
    }

    /** Picks a search result or saved place for whichever planner field is active. */
    fun selectPlace(picked: DestinationSuggestion) {
        val state = _session.value
        // A saved place keeps the driver's label wherever it was picked from (search, map, recents).
        val savedLabel = picked.label ?: state.favoritePlaces.firstOrNull { SavedPlacesStore.samePlace(it, picked) }?.label
        val place = if (savedLabel != picked.label) picked.copy(label = savedLabel) else picked
        if (state.routePlannerOpen && state.plannerActiveField == PlannerField.START) {
            savedPlacesStore?.addRecent(place)
            destinationSearchJob?.cancel()
            _session.update {
                it.copy(destinationSuggestions = emptyList(), searchingDestinations = false, plannerActiveField = PlannerField.DESTINATION)
            }
            setCustomStart(place.lat, place.lng, place.shortName)
        } else {
            selectDestination(place)
        }
    }

    /** Swaps start and destination. "Your location" swaps with the live GPS position. */
    fun swapPlannerFields() {
        val state = _session.value
        val dest = state.selectedDestination ?: return
        val start = state.customStart
        val startLabel = state.customStartLabel ?: "Start"
        val newStartLabel = dest.shortName
        if (start != null) {
            _session.update {
                it.copy(customStart = GeoPointData(dest.lat, dest.lng), customStartLabel = newStartLabel, stageStartedAtMs = null)
            }
            selectDestination(
                DestinationSuggestion(
                    displayName = startLabel,
                    shortName = startLabel,
                    lat = start.lat,
                    lng = start.lng,
                    category = if (startLabel == "Dropped pin") "Custom stage" else null
                )
            )
            if (startLabel == "Dropped pin") _session.update { it.copy(customFinish = GeoPointData(start.lat, start.lng)) }
        } else {
            val gps = state.currentLocation ?: return
            _session.update {
                it.copy(customStart = GeoPointData(dest.lat, dest.lng), customStartLabel = newStartLabel, stageStartedAtMs = null)
            }
            selectDestination(
                DestinationSuggestion(displayName = "Your location", shortName = "Your location", lat = gps.lat, lng = gps.lng)
            )
        }
    }

    private fun observeBackupSettingsAndUnsyncedCount() {
        viewModelScope.launch {
            localPrefsStore.backupSettings.collect { settings ->
                val backupActive = !currentUserId.isNullOrBlank() && settings.cloudBackupEnabled
                _session.update {
                    it.copy(
                        cloudBackupEnabled = backupActive,
                        showCurrentSpeedWhileDriving = settings.showCurrentSpeedWhileDriving,
                        voiceDirectionsEnabled = settings.voiceDirectionsEnabled,
                        voiceMode = settings.voiceMode
                    )
                }
            }
        }
        viewModelScope.launch {
            tripRepository.observeUnsyncedLocalCount().collect { count ->
                _session.update { it.copy(unsyncedLocalCount = count) }
            }
        }
    }

    private fun observeCommunityRoadReports() {
        viewModelScope.launch {
            tripRepository.observeActiveRoadReports(currentUserId)
                .catch { error ->
                    if (error is CancellationException) throw error
                    Log.w(TAG, "Road reports stream warning: ${error.message}")
                }
                .collect { reports ->
                    val sorted = EnforcementAlerts.visible(reports.sortedByDescending { it.createdAt?.seconds ?: 0L }) {
                        RoadReportType.fromKey(it.reportType)
                    }
                    _session.update { it.copy(roadReports = sorted) }
                }
        }
    }

    private fun observeUserPreferences() {
        viewModelScope.launch {
            localPrefsStore.backupSettings
                .map { !currentUserId.isNullOrBlank() && it.cloudBackupEnabled }
                .flatMapLatest { backupActive ->
                    tripRepository.observePreferences(currentUserId, backupActive)
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    Log.w(TAG, "Preferences stream warning: ${error.message}")
                }
                .collect { prefs ->
                    _session.update { state ->
                        val activeLimit = state.manualSpeedLimitOverride
                            ?: if (state.speedLimitFromRoadTag) state.activeSpeedLimitMph
                            else prefs.defaultSpeedLimitMph.toInt()
                        state.copy(
                            preferences = prefs,
                            activeSpeedLimitMph = activeLimit
                        )
                    }
                }
        }
    }

    fun onLocationPermissionResult(granted: Boolean) {
        _session.update {
            it.copy(
                hasLocationPermission = granted,
                gpsStatusLabel = if (granted) "Acquiring Live GPS..." else "GPS Permission Denied"
            )
        }
        if (granted) {
            startLiveSensors()
        } else {
            gpsJob?.cancel()
            sensorJob?.cancel()
        }
    }

    // True while GPS and motion sensors are off because the app went to the background idle.
    private var sensorsPausedInBackground = false

    /**
     * Called when the app becomes visible or goes to the background. In the background with no
     * drive running and no Android Auto screen open, GPS and motion sensors stop to save battery;
     * they start again when the app comes back.
     */
    fun onAppVisibilityChanged(visible: Boolean) {
        if (visible) {
            resumeSensorsIfPaused()
            return
        }
        placeIndexFile?.let { f ->
            viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { com.kudari.app.data.LocalPlaceIndex.save(f) }
        }
        if (!shouldPauseSensorsInBackground(
                recording = _session.value.recordingState != RecordingState.IDLE,
                carSessionActive = DriveAutoBridge.isCarSessionActive(),
                sensorsRunning = gpsJob?.isActive == true || sensorJob?.isActive == true
            )
        ) return
        gpsJob?.cancel()
        sensorJob?.cancel()
        sensorsPausedInBackground = true
    }

    private fun resumeSensorsIfPaused() {
        if (!sensorsPausedInBackground) return
        sensorsPausedInBackground = false
        if (_session.value.hasLocationPermission) startLiveSensors()
        // The route on screen is as old as the time away: refresh it once GPS has had a moment.
        if (_session.value.selectedDestination != null) {
            _session.update { it.copy(secondsUntilNextUpdate = minOf(it.secondsUntilNextUpdate, 4)) }
        }
    }

    private fun startLiveSensors() {
        if (gpsJob?.isActive != true) {
            gpsJob = viewModelScope.launch {
                gpsManager.observeLocationFixes().collect { fix ->
                    if (!testDriveRecording) {
                        handleNewGpsFix(fix)
                    }
                }
            }
        }
        if (sensorJob?.isActive != true) {
            sensorJob = viewModelScope.launch {
                gpsManager.observeGForce().collect { sample ->
                    if (testDriveRecording) return@collect
                    hardwareAccelAvailable = true
                    // Blend GPS kinematic G-vector lightly with hardware sensor so Traction Circle stays accurate regardless of phone mount tilt
                    val blendedLatG = if (abs(lastGpsLatG) > 0.06) {
                        (sample.lateralG * 0.65 + lastGpsLatG * 0.35).coerceIn(-2.5, 2.5)
                    } else {
                        sample.lateralG
                    }
                    val blendedLonG = if (abs(lastGpsLonG) > 0.06) {
                        (sample.longitudinalG * 0.65 + lastGpsLonG * 0.35).coerceIn(-2.5, 2.5)
                    } else {
                        sample.longitudinalG
                    }
                    handleGForceReading(
                        accelMs2 = sample.magnitudeMs2,
                        lateralG = blendedLatG,
                        longitudinalG = blendedLonG
                    )
                }
            }
        }
    }

    private fun handleGForceReading(
        accelMs2: Double,
        lateralG: Double,
        longitudinalG: Double
    ) {
        // Stopped: any G reading is the phone being picked up, flipped or set down, not the car.
        // Show zero and keep it out of the trip's average and peak.
        // Not driving: G-force isn't tracked or shown until a drive starts.
        val notDriving = _session.value.recordingState != RecordingState.RECORDING
        val stopped = notDriving || isStoppedForGForce(_session.value.currentSpeedMph)
        val clampedMs2 = if (stopped) 0.0 else accelMs2.coerceIn(0.0, 25.0)
        val clampedLatG = if (stopped) 0.0 else lateralG.coerceIn(-2.5, 2.5)
        val clampedLonG = if (stopped) 0.0 else longitudinalG.coerceIn(-2.5, 2.5)
        val totalG = kotlin.math.hypot(clampedLatG, clampedLonG)
            .coerceAtLeast(UnitFormatter.ms2ToG(clampedMs2))
            .coerceIn(0.0, 2.5)
        val effectiveMs2 = maxOf(clampedMs2, totalG * UnitFormatter.GRAVITY_MS2).coerceIn(0.0, 25.0)

        val state = _session.value
        if (state.recordingState == RecordingState.RECORDING && !stopped) {
            accelSum += effectiveMs2
            accelCount += 1L
            minuteWindowAccelSum += effectiveMs2
            minuteWindowAccelCount += 1
            val avgMs2 = if (accelCount > 0L) accelSum / accelCount else 0.0
            val maxMs2 = maxOf(state.maxAccelMs2, effectiveMs2)
            _session.update {
                it.copy(
                    currentAccelMs2 = effectiveMs2,
                    avgAccelMs2 = avgMs2,
                    maxAccelMs2 = maxMs2,
                    currentLateralG = clampedLatG,
                    currentLongitudinalG = clampedLonG,
                    currentGForce = totalG,
                    avgGForce = UnitFormatter.ms2ToG(avgMs2),
                    maxGForce = UnitFormatter.ms2ToG(maxMs2)
                )
            }
        } else {
            _session.update {
                it.copy(
                    currentAccelMs2 = effectiveMs2,
                    currentLateralG = clampedLatG,
                    currentLongitudinalG = clampedLonG,
                    currentGForce = totalG
                )
            }
        }
    }

    private fun handleNewGpsFix(fix: RawGpsFix, fromTestDrive: Boolean = false) {
        if (testDriveRecording && !fromTestDrive) return
        if (!testDriveRecording && fromTestDrive) return
        if (!fromTestDrive && checkFirstFixAge) {
            checkFirstFixAge = false
            if (isOldFix(fix.point.timestampMs)) return
        }
        val prev = previousFix
        if (prev != null && FixStep.isLate(prev, fix)) return
        var computedSpeedMph = fix.point.speedMph
        var computedBearing = fix.point.bearing
        var deltaMeters = 0.0
        var derivedAccelMs2: Double? = null
        var derivedLatG = 0.0
        var derivedLonG = 0.0

        if (prev != null) {
            val dtSec = ((fix.point.timestampMs - prev.point.timestampMs) / 1000.0).coerceAtLeast(0.25)
            val step = FixStep.between(prev, fix)
            if (step.meters > 0.0) {
                deltaMeters = step.meters
                if (!fix.hasHardwareSpeed) computedSpeedMph = step.derivedSpeedMph ?: prev.point.speedMph
                if (computedBearing <= 0f) {
                    computedBearing = computeBearingDegrees(
                        prev.point.lat, prev.point.lng,
                        fix.point.lat, fix.point.lng
                    )
                }
            }

            // Always compute GPS kinematic Lon G (dv/dt) and Lat G (v * yawRate)
            val prevMs = prev.point.speedMph / 2.23693629
            val currMs = computedSpeedMph / 2.23693629
            val lonMs2 = ((currMs - prevMs) / dtSec).coerceIn(-18.0, 18.0)
            derivedLonG = (lonMs2 / UnitFormatter.GRAVITY_MS2).coerceIn(-2.0, 2.0)

            val avgSpeedMs = (prevMs + currMs) * 0.5
            if (avgSpeedMs > 1.5 && prev.point.bearing > 0f && computedBearing > 0f) {
                var dBearing = (computedBearing - prev.point.bearing).toDouble()
                while (dBearing > 180.0) dBearing -= 360.0
                while (dBearing < -180.0) dBearing += 360.0
                val yawRateRadPerSec = Math.toRadians(dBearing) / dtSec
                val latMs2 = (avgSpeedMs * yawRateRadPerSec).coerceIn(-18.0, 18.0)
                derivedLatG = (latMs2 / UnitFormatter.GRAVITY_MS2).coerceIn(-2.0, 2.0)
            }

            lastGpsLatG = derivedLatG
            lastGpsLonG = derivedLonG

            if (!hardwareAccelAvailable) {
                derivedAccelMs2 = kotlin.math.hypot(
                    derivedLatG * UnitFormatter.GRAVITY_MS2,
                    derivedLonG * UnitFormatter.GRAVITY_MS2
                )
            }
        }

        val enrichedPoint = fix.point.copy(
            speedMph = computedSpeedMph,
            bearing = computedBearing
        )
        previousFix = fix.copy(point = enrichedPoint)
        travelHeading.onFix(enrichedPoint)

        if (derivedAccelMs2 != null) {
            handleGForceReading(
                accelMs2 = derivedAccelMs2,
                lateralG = derivedLatG,
                longitudinalG = derivedLonG
            )
        }

        // Follow the active route first so the speed-limit lookahead can use the road ahead.
        updateRouteGuidance(enrichedPoint, fix.accuracyMeters)

        // Speed limit for the road the car is on (rebuilt system: road matching on cached map data).
        val currentState = _session.value
        val engine = speedLimitEngine
        if (engine != null && com.kudari.app.model.SpeedLimits.ENABLED &&
            currentState.manualSpeedLimitOverride == null && speedLimitLookupJob?.isActive != true
        ) {
            speedLimitLookupJob = viewModelScope.launch {
                val moving = computedSpeedMph >= 4.0 && computedBearing > 0f
                val ahead = pointAheadOf(enrichedPoint, computedBearing, 1_200.0, moving)
                val reading = engine.onFix(
                    lat = enrichedPoint.lat,
                    lng = enrichedPoint.lng,
                    speedMph = computedSpeedMph,
                    bearingDeg = computedBearing,
                    accuracyMeters = fix.accuracyMeters,
                    aheadLat = ahead.lat,
                    aheadLng = ahead.lng
                )
                if (_session.value.manualSpeedLimitOverride == null && com.kudari.app.model.SpeedLimits.ENABLED) {
                    _session.update { st -> applySpeedLimitReading(st, reading) }
                }
            }
        }

        updateNearbyLights(enrichedPoint, computedSpeedMph, computedBearing)

        // Fetch live keyless OSM Overpass speed cameras & road construction markers nearby
        if (osmMarkersLookupJob?.isActive != true) {
            osmMarkersLookupJob = viewModelScope.launch {
                val res = trafficService.fetchNearbyOsmMarkers(enrichedPoint.lat, enrichedPoint.lng)
                res.getOrNull()?.let { markers ->
                    osmOnlyMarkers = markers
                    publishRoadMarkers()
                }
            }
        }

        // Fetch live licensed traffic incidents (crashes, jams, closures, hazards) nearby
        val nowMs = System.currentTimeMillis()
        if (liveIncidentService.isEnabled &&
            liveIncidentsLookupJob?.isActive != true &&
            nowMs - lastLiveIncidentsFetchMs >= LiveTrafficIncidentService.CACHE_TTL_MS
        ) {
            lastLiveIncidentsFetchMs = nowMs
            liveIncidentsLookupJob = viewModelScope.launch {
                val res = liveIncidentService.fetchNearby(enrichedPoint.lat, enrichedPoint.lng)
                res.getOrNull()?.let { markers ->
                    liveIncidentMarkers = markers
                    publishRoadMarkers()
                }
            }
        }

        // Fetch live OSM food places, auto parts stores, fuel stations & local shops nearby
        // Places come per ~3 km cell: the screen only updates when the car enters a new cell (not
        // on every fix), and the cell ahead is loaded early so its places are ready on arrival.
        val poiCell = trafficService.poiCellKey(enrichedPoint.lat, enrichedPoint.lng)
        if (poiCell != lastPoiCellKey && nearbyPoisLookupJob?.isActive != true) {
            nearbyPoisLookupJob = viewModelScope.launch {
                val res = trafficService.fetchNearbyMapPois(enrichedPoint.lat, enrichedPoint.lng)
                res.getOrNull()?.let { pois ->
                    lastPoiCellKey = poiCell
                    if (!fromTestDrive) com.kudari.app.data.LocalPlaceIndex.remember(pois)
                    _session.update { it.copy(nearbyPois = pois) }
                }
                if (computedSpeedMph >= 10.0 && computedBearing > 0f) {
                    val ahead = pointAheadOf(enrichedPoint, computedBearing, 2_500.0, true)
                    if (trafficService.cachedPois(ahead.lat, ahead.lng) == null) {
                        trafficService.fetchNearbyMapPois(ahead.lat, ahead.lng).getOrNull()?.let {
                            if (!fromTestDrive) com.kudari.app.data.LocalPlaceIndex.remember(it)
                        }
                    }
                }
            }
        }

        // Auto start and stop: begin a drive once the car is clearly driving, end it after a long stop.
        if (localPrefsStore.backupSettings.value.autoDriveDetection &&
            _session.value.hasLocationPermission &&
            (!testDriveModeEnabled || fromTestDrive)
        ) {
            val rs = _session.value.recordingState
            when (autoDrive.onFix(
                speedMph = computedSpeedMph,
                movedMeters = deltaMeters,
                recording = rs == RecordingState.RECORDING,
                paused = rs == RecordingState.PAUSED,
                nowMs = fix.point.timestampMs,
                routeReady = _session.value.routeReady
            )) {
                com.kudari.app.model.AutoDriveDetector.Action.START -> {
                    if (!fromTestDrive) {
                        val goingTo = _session.value.selectedDestination?.title?.takeIf { _session.value.routeReady }
                        startDrive()
                        val started = goingTo?.let { "On the way to $it: drive started" } ?: "Driving detected: drive started"
                        _session.update { it.copy(autoStartedDrive = true, statusMessage = started) }
                    }
                }
                com.kudari.app.model.AutoDriveDetector.Action.STOP -> {
                    stopAndSaveDrive(auto = true)
                }
                com.kudari.app.model.AutoDriveDetector.Action.NONE -> Unit
            }
        }

        // Ghost: distance along the running stage, and the live gap to the best run.
        val stageStartedAt = _session.value.stageStartedAtMs
        val ghostRun = ghost
        if (!fromTestDrive && stageStartedAt != null && ghostRun != null) {
            val delta = ghostRun.onProgress(deltaMeters, System.currentTimeMillis() - stageStartedAt)
            if (delta != _session.value.ghostDeltaMs) _session.update { it.copy(ghostDeltaMs = delta) }
        }

        val pathSoFar = _session.value.trackedPath
        val longerPath = if (_session.value.recordingState == RecordingState.RECORDING && (pathSoFar.isEmpty() || deltaMeters >= 2.0)) {
            pathHistory.add(pathSoFar, enrichedPoint)
        } else {
            null
        }

        _session.update { state ->
            val limit = state.activeSpeedLimitMph.toDouble()
            val noLimitHere = state.speedLimitOffRoad && state.manualSpeedLimitOverride == null
            val excess = if (noLimitHere || !com.kudari.app.model.SpeedLimits.ENABLED) 0.0
                else (computedSpeedMph - limit).coerceAtLeast(0.0)
            // Require 1.5 mph grace tolerance & 2 consecutive GPS ticks to prevent false alarms at zone transitions.
            // Right after the limit drops, give the driver a few seconds to slow down before flagging.
            val inDropGrace = System.currentTimeMillis() < limitDropGraceUntilMs
            // Only a posted limit (from map data, TomTom or the driver) counts as speeding. A limit
            // guessed from the road type is shown as an estimate and never flags the driver.
            val postedLimit = state.manualSpeedLimitOverride != null ||
                (state.speedLimitFromRoadTag && !state.speedLimitOffRoad)
            // Speed limits are off: speeding is never flagged.
            val rawExceeding = com.kudari.app.model.SpeedLimits.ENABLED &&
                postedLimit && computedSpeedMph > limit + 1.5 && !inDropGrace
            if (rawExceeding) {
                consecutiveViolationTicks += 1
            } else {
                consecutiveViolationTicks = 0
            }
            val isViolating = consecutiveViolationTicks >= 2

            var newDistance = state.distanceMeters
            var newPath = state.trackedPath
            var newMaxSpeed = state.maxSpeedMph
            var newAvgSpeed = state.avgSpeedMph
            var newViolationCount = state.violationCount
            var newMaxExcess = state.maxExcessSpeedMph
            var newVibId = state.vibrationPulseId

            if (state.recordingState == RecordingState.RECORDING) {
                newDistance += deltaMeters
                newPath = longerPath ?: newPath
                speedSum += computedSpeedMph
                speedCount += 1L
                minuteWindowSpeedSum += computedSpeedMph
                minuteWindowSpeedCount += 1
                newAvgSpeed = if (speedCount > 0L) speedSum / speedCount else computedSpeedMph
                newMaxSpeed = maxOf(state.maxSpeedMph, computedSpeedMph)

                if (isViolating) {
                    newMaxExcess = maxOf(state.maxExcessSpeedMph, excess)
                    if (!wasViolatingLastTick) {
                        newViolationCount += 1L
                        minuteWindowViolations += 1
                    }
                    val now = System.currentTimeMillis()
                    if (state.preferences.vibrationAlertEnabled && now - lastVibrationMs >= 4000L) {
                        lastVibrationMs = now
                        newVibId += 1L
                    }
                }
                wasViolatingLastTick = isViolating
            } else {
                wasViolatingLastTick = false
            }

            val accuracyLabel = if (fix.accuracyMeters > 0f) {
                "GPS Lock • ±${fix.accuracyMeters.toInt()}m"
            } else {
                "GPS Lock Active"
            }

            state.copy(
                gpsStatusLabel = accuracyLabel,
                gpsAccuracyMeters = fix.accuracyMeters,
                currentLocation = enrichedPoint,
                currentSpeedMph = computedSpeedMph,
                avgSpeedMph = newAvgSpeed,
                maxSpeedMph = newMaxSpeed,
                distanceMeters = newDistance,
                speedViolationActive = isViolating,
                excessSpeedMph = excess,
                violationCount = newViolationCount,
                maxExcessSpeedMph = newMaxExcess,
                trackedPath = newPath,
                vibrationPulseId = newVibId,
                stageOverLimit = state.stageOverLimit || (isViolating && state.stageStartedAtMs != null)
            )
        }

        // First good fix after a destination was picked without GPS: fetch its route right away, once.
        val waitingDest = pendingRouteWaitingForGps
        val afterFix = _session.value
        val goodAccuracy = fix.accuracyMeters <= 0f || fix.accuracyMeters <= 100f
        if (waitingDest != null &&
            goodAccuracy &&
            afterFix.selectedDestination == waitingDest &&
            afterFix.routeOptions.isEmpty() &&
            !afterFix.trafficLoading
        ) {
            pendingRouteWaitingForGps = null
            viewModelScope.launch {
                refreshTrafficRoutesInternal(silent = false)
            }
        }
    }

    private fun applySpeedLimitReading(
        st: DriveSessionUiState,
        reading: com.kudari.app.speedlimit.SpeedLimitReading
    ): DriveSessionUiState {
        val mph = reading.mph
        if (mph == null) {
            consecutiveViolationTicks = 0
            return st.copy(
                speedLimitOffRoad = true,
                speedLimitFromRoadTag = false,
                speedLimitSource = reading.source,
                activeRoadName = reading.roadName,
                upcomingSpeedLimitMph = null,
                excessSpeedMph = 0.0,
                speedViolationActive = false
            )
        }
        val posted = reading.isPostedOrInferred
        if (mph < st.activeSpeedLimitMph && st.speedLimitFromRoadTag) {
            // Give the driver a few seconds to slow down after a lower limit starts.
            limitDropGraceUntilMs = System.currentTimeMillis() + 5_000L
        }
        val stillExceeding = posted && st.currentSpeedMph > mph + 1.5
        if (!stillExceeding) consecutiveViolationTicks = 0
        return st.copy(
            activeSpeedLimitMph = mph,
            activeRoadName = reading.roadName,
            speedLimitFromRoadTag = posted,
            speedLimitOffRoad = false,
            speedLimitSource = reading.source,
            upcomingSpeedLimitMph = null,
            excessSpeedMph = (st.currentSpeedMph - mph).coerceAtLeast(0.0),
            speedViolationActive = if (!stillExceeding) false else st.speedViolationActive
        )
    }

    /**
     * Shows the traffic lights around the car. They come in the road tiles the speed limits use, so
     * they cost no extra request; with speed limits off or set by hand the same tiles are loaded here.
     */
    private fun updateNearbyLights(here: GeoPointData, speedMph: Double, bearing: Float) {
        val store = speedLimitEngine?.store ?: return
        if (nearbyLightsJob?.isActive == true) return
        val ahead = pointAheadOf(here, bearing, 1_200.0, moving = speedMph >= 4.0 && bearing > 0f)
        nearbyLightsJob = viewModelScope.launch {
            val lights = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                store.ensureAround(here.lat, here.lng)
                store.ensureAround(ahead.lat, ahead.lng)
                com.kudari.app.navigation.NearbyLights.junctions(store.loadedLights())
            }
            // The same list object stays while nothing new loaded, so the map has nothing to redraw.
            if (lights != _session.value.nearbyLights) _session.update { it.copy(nearbyLights = lights) }
        }
    }

    /** A point [meters] ahead: along the active route when following one, else along the heading. */
    private fun pointAheadOf(origin: GeoPointData, bearing: Float, meters: Double, moving: Boolean): GeoPointData {
        if (meters <= 0.5 || !moving) return origin
        val tracker = routeTracker
        val along = lastRouteAlongMeters
        if (tracker != null && along != null && offRouteTicks == 0) {
            tracker.pointAhead(along, meters)?.let { return it }
        }
        val rad = Math.toRadians(bearing.toDouble())
        val dLat = meters * kotlin.math.cos(rad) / 111_320.0
        val dLng = meters * kotlin.math.sin(rad) /
            (111_320.0 * kotlin.math.cos(Math.toRadians(origin.lat))).coerceAtLeast(1.0)
        return GeoPointData(lat = origin.lat + dLat, lng = origin.lng + dLng)
    }

    /**
     * Follows the driver along the selected route: picks the next rally pace note, runs the custom
     * stage timer, and reroutes automatically after a few fixes clearly off the route.
     */
    private fun updateRouteGuidance(point: GeoPointData, accuracyMeters: Float) {
        val state = _session.value
        updateStageTimer(point, state)

        val activeRoute = state.routeOptions.getOrNull(state.selectedRouteIndex)
        // Directions only run once the driver presses Start Drive; before that the route is a preview.
        val driving = state.recordingState != RecordingState.IDLE
        if (!driving || state.selectedDestination == null || activeRoute == null || activeRoute.points.size < 2) {
            routeTracker = null
            trackedRoute = null
            lastRouteAlongMeters = null
            offRouteTicks = 0
            arrivalWatch.reset()
            atDestination = false
            voicePlanner.reset()
            if (state.paceNote != null) _session.update { it.copy(paceNote = null) }
            return
        }
        if (activeRoute !== trackedRoute) {
            // A rally stage calls every corner in the road, like real pace notes.
            routeTracker = RouteProgressTracker(activeRoute.points, activeRoute.maneuvers, stageCorners = state.stageMode)
            trackedRoute = activeRoute
            if (activeRoute === routeControlsRoute) routeTracker?.controls = state.routeControls
            offRouteTicks = 0
        }
        val tracker = routeTracker ?: return
        val match = tracker.match(point) ?: return

        offRouteTicks = when {
            tracker.hasLeft(match, point, accuracyMeters) -> offRouteTicks + 1
            match.offsetMeters < 25.0 -> 0
            else -> offRouteTicks
        }
        val destination = state.selectedDestination
        val arrival = if (state.stageMode) {
            com.kudari.app.navigation.ArrivalWatch.State.DRIVING
        } else {
            arrivalWatch.onFix(
                point = point,
                placeLat = destination.lat,
                placeLng = destination.lng,
                routeEnd = activeRoute.points.last(),
                remainingMeters = tracker.totalMeters - match.alongMeters,
                offsetMeters = match.offsetMeters
            )
        }
        if (arrival == com.kudari.app.navigation.ArrivalWatch.State.LEFT) {
            atDestination = false
            arrivedPlace = destination
            clearDestinationRoute()
            _session.update { it.copy(statusMessage = "Directions to ${destination.shortName} ended.") }
            return
        }
        atDestination = arrival == com.kudari.app.navigation.ArrivalWatch.State.ARRIVED
        // Looking for a parking spot isn't being lost.
        val parkingNearby = atDestination && match.offsetMeters >= com.kudari.app.navigation.ArrivalWatch.ON_ROUTE_METERS
        if (atDestination) offRouteTicks = 0
        val offRoute = offRouteTicks >= 3
        if (!offRoute && !parkingNearby) lastRouteAlongMeters = match.alongMeters
        lastRouteOffsetMeters = match.offsetMeters

        val guidance = tracker.guidanceAt(lastRouteAlongMeters ?: match.alongMeters, offRoute)
        _session.update { it.copy(paceNote = guidance) }
        if (!parkingNearby) announce(guidance, point.speedMph, state)

        val now = System.currentTimeMillis()
        val arrived = tracker.totalMeters - match.alongMeters < 35.0 && !offRoute
        if (offRoute && !arrived && rerouteJob?.isActive != true && now - lastRerouteMs >= 12_000L) {
            lastRerouteMs = now
            rerouteJob = viewModelScope.launch {
                _session.update { it.copy(rerouting = true) }
                userPickedAlternate = false
                refreshTrafficRoutesInternal(silent = true, isReroute = true)
                _session.update { it.copy(rerouting = false, secondsUntilNextUpdate = 60) }
            }
        }
    }

    /** Speaks the next direction when it is due, as rally pace notes or casual sentences (Settings > Driving). */
    private fun announce(guidance: PaceNoteGuidance?, speedMph: Double, state: DriveSessionUiState) {
        val announcer = voiceAnnouncer ?: return
        val settings = localPrefsStore.backupSettings.value
        // Rally stages are always read as pace notes; normal routes use the driver's chosen style.
        val rally = state.stageMode || settings.voiceDirectionStyle == VoiceDirectionStyle.PACE_NOTES
        // The planner still runs while muted, so unmuting doesn't replay a corner already passed.
        val phrase = voicePlanner.next(guidance, speedMph, state.preferences.useMetricUnits, rally, settings.calloutTiming) ?: return
        if (state.voiceDirectionsEnabled) announcer.speak(phrase, rally)
    }

    /** Turns spoken directions on or off; muting cuts off anything mid-sentence. */
    fun setVoiceDirectionsEnabled(enabled: Boolean) {
        setVoiceMode(if (enabled) com.kudari.app.navigation.VoiceMode.DIRECTIONS else com.kudari.app.navigation.VoiceMode.OFF)
    }

    /** Directions, alerts only, or off. Anything mid-sentence stops when directions go quiet. */
    fun setVoiceMode(mode: com.kudari.app.navigation.VoiceMode) {
        localPrefsStore.setVoiceMode(mode)
        _session.update { it.copy(voiceMode = mode, voiceDirectionsEnabled = mode.speaksDirections) }
        if (!mode.speaksDirections) voiceAnnouncer?.stop()
    }

    /** The drive screen's speaker button: Directions, then Alerts only, then Off. */
    fun cycleVoiceMode() {
        val next = _session.value.voiceMode.next()
        setVoiceMode(next)
        _session.update { it.copy(statusMessage = "Voice: ${next.label}") }
    }

    /** Where the car went during the running stage, for the best-against-latest replay. */
    private val stageTrace = ArrayList<com.kudari.app.data.TracePoint>()

    private fun updateStageTimer(point: GeoPointData, state: DriveSessionUiState) {
        if (state.isTestDrive || testDriveRecording) return
        val start = state.customStart ?: return
        val now = System.currentTimeMillis()
        val dStart = GpsTelemetryManager.haversineMeters(point.lat, point.lng, start.lat, start.lng)
        if (state.stageStartedAtMs == null) {
            if (dStart <= 30.0 && point.speedMph >= 2.0) {
                val saved = state.customFinish?.let { f -> stageStore?.find(start, f) }
                ghost = com.kudari.app.data.GhostRun(saved?.bestSplitsMs.orEmpty())
                stageTrace.clear()
                stageTrace += com.kudari.app.data.TracePoint(point.lat, point.lng, 0L)
                stageOverLimitWarned = false
                _session.update {
                    it.copy(
                        stageStartedAtMs = now,
                        stageOverLimit = false,
                        stageOverLimitSeconds = 0,
                        ghostDeltaMs = null,
                        activeStageId = saved?.id,
                        stageBestMs = saved?.bestTimeMs
                    )
                }
                if (state.voiceDirectionsEnabled) voiceAnnouncer?.speak("Go!", true)
                // Past the start line: route straight to the finish from here.
                if (state.customFinish != null) {
                    viewModelScope.launch { refreshTrafficRoutesInternal(silent = true, isReroute = true) }
                }
            }
            return
        }
        val finish = state.customFinish ?: return
        stageTrace += com.kudari.app.data.TracePoint(point.lat, point.lng, now - state.stageStartedAtMs)
        val dFinish = GpsTelemetryManager.haversineMeters(point.lat, point.lng, finish.lat, finish.lng)
        if (dFinish <= 30.0 && now - state.stageStartedAtMs > 5_000L) {
            val (timeMs, message) = stageFinish(
                stageMs = now - state.stageStartedAtMs,
                overLimit = state.stageOverLimit,
                timeOverLimit = localPrefsStore.backupSettings.value.timeStagesOverLimit
            )
            // Saved stage: keep the run, and a new best becomes the ghost for next time.
            var finalMessage = message
            val stageId = state.activeStageId
            val splits = ghost?.recordedSplits.orEmpty()
            if (timeMs != null && stageId != null) {
                val before = state.stageBestMs
                stageStore?.recordRun(stageId, timeMs, splits, stageTrace.toList())
                finalMessage = when {
                    before == null -> "$message. First time on this stage."
                    timeMs < before -> "$message. New best by ${formatStageTime(before - timeMs)}!"
                    else -> "$message (+${formatStageTime(timeMs - before)} on your best)"
                }
            }
            ghost = null
            _session.update {
                it.copy(
                    stageStartedAtMs = null,
                    lastStageTimeMs = timeMs,
                    stageOverLimit = false,
                    stageOverLimitSeconds = 0,
                    ghostDeltaMs = null,
                    statusMessage = finalMessage
                )
            }
            if (state.voiceDirectionsEnabled && timeMs != null) {
                voiceAnnouncer?.speak("Stage time ${spokenStageTime(timeMs)}.", true)
            }
        }
    }

    // --- Custom Stage Start / Finish (long-press on the map) ---

    fun setCustomStart(lat: Double, lng: Double, label: String = "Dropped pin") {
        stageVia = emptyList()
        _session.update {
            it.copy(
                customStart = GeoPointData(lat, lng),
                customStartLabel = label,
                startQuery = "",
                stageStartedAtMs = null
            )
        }
        refreshActiveStage()
        if (_session.value.selectedDestination != null) {
            viewModelScope.launch { refreshTrafficRoutesInternal(silent = false) }
        }
    }

    fun setCustomFinish(lat: Double, lng: Double) {
        stageVia = emptyList()
        val finish = GeoPointData(lat, lng)
        val here = _session.value.currentLocation
        val dist = here?.let { GpsTelemetryManager.haversineMeters(it.lat, it.lng, lat, lng) }
        _session.update { it.copy(customFinish = finish) }
        selectDestination(
            DestinationSuggestion(
                displayName = String.format(Locale.US, "Stage finish (%.5f, %.5f)", lat, lng),
                shortName = "Dropped pin",
                lat = lat,
                lng = lng,
                distanceMeters = dist,
                category = "Custom stage"
            )
        )
        refreshActiveStage()
    }

    fun clearCustomStage() {
        stageVia = emptyList()
        val hadFinish = _session.value.customFinish != null
        _session.update {
            it.copy(customStart = null, customStartLabel = null, customFinish = null, stageStartedAtMs = null)
        }
        if (hadFinish) clearDestinationRoute()
    }

    private fun computeBearingDegrees(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Float {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLambda = Math.toRadians(lng2 - lng1)
        val y = kotlin.math.sin(dLambda) * kotlin.math.cos(phi2)
        val x = kotlin.math.cos(phi1) * kotlin.math.sin(phi2) -
            kotlin.math.sin(phi1) * kotlin.math.cos(phi2) * kotlin.math.cos(dLambda)
        return (((Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0)).toFloat()
    }

    /**
     * Master 1-second timer driving:
     * 1. Elapsed trip time & 1-Hz speed/G-force samples for post-driving speeding & traction circle graphs
     * 2. Every-minute (60-second) live telemetry + real-time traffic & best-route updates
     */
    private fun startMasterClockLoop() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            // Drift-free 1 Hz tick: schedule against absolute deadlines so the trip clock advances
            // exactly once per real second instead of slipping by the loop's own processing time.
            var nextTickMs = android.os.SystemClock.elapsedRealtime() + 1000L
            while (isActive) {
                delay((nextTickMs - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L))
                nextTickMs += 1000L
                val lateBy = android.os.SystemClock.elapsedRealtime() - nextTickMs
                if (lateBy > 5_000L) nextTickMs = android.os.SystemClock.elapsedRealtime() + 1000L
                val state = _session.value
                val recording = state.recordingState == RecordingState.RECORDING
                // A route left open in an app nobody is looking at needs no fresh traffic.
                val hasRoute = state.selectedDestination != null && !sensorsPausedInBackground
                checkStageSpeeding(state)

                if (recording) {
                    val nextElapsed = state.elapsedSeconds + 1L
                    val nextSpeedingSecs = if (state.speedViolationActive) {
                        state.speedingDurationSeconds + 1L
                    } else {
                        state.speedingDurationSeconds
                    }
                    val sample = SpeedSample(
                        elapsedSeconds = nextElapsed,
                        speedMph = state.currentSpeedMph,
                        speedLimitMph = state.activeSpeedLimitMph.toDouble(),
                        accelerationMs2 = state.currentAccelMs2,
                        lateralG = state.currentLateralG,
                        longitudinalG = state.currentLongitudinalG,
                        limitKnown = state.hasKnownSpeedLimit()
                    )
                    val samples = sampleHistory.add(state.speedSamples, sample)
                    _session.update {
                        it.copy(
                            elapsedSeconds = nextElapsed,
                            speedingDurationSeconds = nextSpeedingSecs,
                            speedSamples = samples
                        )
                    }
                    if (nextElapsed % CHECKPOINT_EVERY_SECONDS == 0L) checkpointDrive()
                }

                if (recording || hasRoute) {
                    val nextCountdown = state.secondsUntilNextUpdate - 1
                    if (nextCountdown <= 0) {
                        _session.update { it.copy(secondsUntilNextUpdate = 60) }
                        triggerMinuteUpdate()
                    } else {
                        _session.update { it.copy(secondsUntilNextUpdate = nextCountdown) }
                    }
                } else if (state.secondsUntilNextUpdate != 60) {
                    _session.update { it.copy(secondsUntilNextUpdate = 60) }
                }
            }
        }
    }

    /**
     * Speeding during a stage run no longer ends it: the screen edges glow red while over the
     * limit (drawn by the map screen), and one warning is given after [STAGE_WARN_SECONDS] over
     * a posted limit. What it means for the result is unchanged: unless the driver opted in to
     * timing runs over the limit, the run finishes untimed. Estimated limits never count.
     */
    private fun checkStageSpeeding(state: DriveSessionUiState) {
        if (state.stageStartedAtMs == null || !com.kudari.app.model.SpeedLimits.ENABLED) return
        val posted = state.manualSpeedLimitOverride != null || (state.speedLimitFromRoadTag && !state.speedLimitOffRoad)
        if (!posted || state.currentSpeedMph <= state.activeSpeedLimitMph + STAGE_OVER_MPH) return
        val seconds = state.stageOverLimitSeconds + 1
        if (seconds >= STAGE_WARN_SECONDS && !stageOverLimitWarned) {
            stageOverLimitWarned = true
            val timed = localPrefsStore.backupSettings.value.timeStagesOverLimit
            _session.update {
                it.copy(
                    stageOverLimitSeconds = seconds,
                    statusMessage = if (timed) {
                        "Over the posted limit. Slow down."
                    } else {
                        "Over the posted limit: this run will finish without a time."
                    }
                )
            }
            if (state.voiceMode.speaksAlerts) voiceAnnouncer?.speak("Over the limit.", true)
        } else {
            _session.update { it.copy(stageOverLimitSeconds = seconds) }
        }
    }

    fun triggerMinuteUpdate() {
        viewModelScope.launch {
            val stateBefore = _session.value
            // Pull fresh real-time traffic & best route if destination is active
            // (not once there: a fresh route from the parking lot would only lead back to it).
            if (stateBefore.selectedDestination != null && !atDestination) {
                refreshTrafficRoutesInternal(silent = true)
            }

            val updated = _session.value
            minuteCounter += 1
            val distDelta = (updated.distanceMeters - minuteWindowStartDistance).coerceAtLeast(0.0)
            minuteWindowStartDistance = updated.distanceMeters

            val winAvgSpeed = if (minuteWindowSpeedCount > 0) {
                minuteWindowSpeedSum / minuteWindowSpeedCount
            } else {
                updated.currentSpeedMph
            }
            val winAvgAccel = if (minuteWindowAccelCount > 0) {
                minuteWindowAccelSum / minuteWindowAccelCount
            } else {
                updated.currentAccelMs2
            }
            val winViolations = minuteWindowViolations

            minuteWindowSpeedSum = 0.0
            minuteWindowSpeedCount = 0
            minuteWindowAccelSum = 0.0
            minuteWindowAccelCount = 0
            minuteWindowViolations = 0

            val bestRoute = updated.routeOptions.firstOrNull { it.recommended }
                ?: updated.routeOptions.firstOrNull()
            val trafficStatus = if (bestRoute != null) {
                val delayMin = (bestRoute.trafficDelaySeconds / 60L).coerceAtLeast(0L)
                if (delayMin > 0L) {
                    "${bestRoute.congestionLevel.label} (+${delayMin}m delay)"
                } else {
                    "${bestRoute.congestionLevel.label} • Optimal"
                }
            } else {
                "Free-Drive Mode • Live GPS"
            }

            val bestRouteSummary = if (bestRoute != null) {
                val alt = updated.routeOptions.getOrNull(1)
                val savedNote = if (alt != null && alt.durationSeconds > bestRoute.durationSeconds + 60L) {
                    " • Saves ${(alt.durationSeconds - bestRoute.durationSeconds) / 60L} min vs alt"
                } else {
                    ""
                }
                "${bestRoute.name}: ${UnitFormatter.formatEta(bestRoute.durationSeconds)} (${UnitFormatter.formatDistance(bestRoute.distanceMeters, updated.preferences.useMetricUnits)})$savedNote"
            } else {
                "Set a destination on Traffic tab for live route optimization"
            }

            val timeLabel = SimpleDateFormat("h:mm a", Locale.US).format(Date())
            val item = MinuteUpdateItem(
                id = System.currentTimeMillis(),
                minuteMark = minuteCounter,
                timeLabel = timeLabel,
                distanceDeltaMeters = distDelta,
                avgSpeedMph = winAvgSpeed,
                avgAccelMs2 = winAvgAccel,
                violationsCount = winViolations,
                trafficStatus = trafficStatus,
                bestRouteSummary = bestRouteSummary
            )

            _session.update {
                it.copy(
                    secondsUntilNextUpdate = 60,
                    latestMinuteUpdate = item,
                    minuteUpdateHistory = (listOf(item) + it.minuteUpdateHistory).take(60)
                )
            }
        }
    }

    fun dismissLatestMinuteBanner() {
        _session.update { it.copy(latestMinuteUpdate = null) }
    }

    fun startDrive() {
        if (_session.value.recordingState != RecordingState.IDLE) return
        if (testDriveModeEnabled) {
            startTestDriveRecording()
            return
        }
        if (pendingSave != null) {
            retryPendingSave()
            return
        }
        activeDriveId = TripRepository.newTripId()
        autoDrive.reset()
        speedSum = 0.0
        speedCount = 0L
        accelSum = 0.0
        accelCount = 0L
        consecutiveViolationTicks = 0
        wasViolatingLastTick = false
        minuteCounter = 0
        minuteWindowStartDistance = 0.0
        minuteWindowSpeedSum = 0.0
        minuteWindowSpeedCount = 0
        minuteWindowAccelSum = 0.0
        minuteWindowAccelCount = 0
        minuteWindowViolations = 0
        arrivedPlace = null

        // Where the phone was a while ago isn't where the drive starts.
        val startPoint = _session.value.currentLocation?.takeUnless { isOldFix(it.timestampMs) }
        _session.update {
            it.copy(
                recordingState = RecordingState.RECORDING,
                isTestDrive = false,
                avgSpeedMph = 0.0,
                maxSpeedMph = it.currentSpeedMph,
                avgAccelMs2 = 0.0,
                maxAccelMs2 = it.currentAccelMs2,
                avgGForce = 0.0,
                maxGForce = it.currentGForce,
                distanceMeters = 0.0,
                elapsedSeconds = 0L,
                violationCount = 0L,
                maxExcessSpeedMph = 0.0,
                speedingDurationSeconds = 0L,
                trackedPath = if (startPoint != null) listOf(startPoint) else emptyList(),
                speedSamples = emptyList(),
                secondsUntilNextUpdate = 60,
                lastSavedTrip = null,
                autoStartedDrive = false,
                statusMessage = "Drive started"
            )
        }
        // Directions begin now: show the first pace note without waiting for the next GPS fix.
        _session.value.currentLocation?.let { updateRouteGuidance(it, _session.value.gpsAccuracyMeters) }
    }

    fun pauseDrive() {
        if (_session.value.recordingState == RecordingState.RECORDING) {
            _session.update { it.copy(recordingState = RecordingState.PAUSED) }
        }
    }

    fun resumeDrive() {
        if (_session.value.recordingState == RecordingState.PAUSED) {
            _session.update { it.copy(recordingState = RecordingState.RECORDING) }
        }
    }

    /**
     * Ends the drive. Directions to the destination end with it (ending the drive means the trip is
     * over). Drives under 10 seconds or 50 meters aren't kept. [auto] is true when auto stop ended it.
     */
    fun stopAndSaveDrive(auto: Boolean = false) {
        val state = _session.value
        if (testDriveModeEnabled || testDriveRecording || state.isTestDrive) {
            stopTestDrive(statusMessage = if (auto) "Test drive ended" else "Test drive stopped")
            return
        }
        if (state.recordingState == RecordingState.IDLE) return
        val driveId = activeDriveId
        if (!auto) autoDrive.onManualStop(state.currentSpeedMph)
        val tooShort = com.kudari.app.model.DriveRules.tooShortToSave(state.elapsedSeconds, state.distanceMeters)

        // Ending the drive ends navigation too, so the route doesn't reopen afterwards.
        clearDestinationRoute()
        _session.update {
            it.copy(
                routePlannerOpen = false,
                startQuery = "",
                customStart = null,
                customStartLabel = null,
                customFinish = null,
                stageStartedAtMs = null,
                ghostDeltaMs = null,
                activeStageId = null,
                stageBestMs = null,
                // Ended right here, not once the save gets going: a second tap on Stop would save the
                // drive again, and a quick Start would be ended by it. The save works from `state`,
                // so the live map can drop the finished drive's trail too.
                savingTrip = !tooShort,
                recordingState = RecordingState.IDLE,
                trackedPath = emptyList(),
                autoStartedDrive = false,
                routeError = null
            )
        }
        stageVia = emptyList()
        ghost = null
        pendingRouteWaitingForGps = null
        voiceAnnouncer?.stop()

        (saveScope ?: viewModelScope).launch {
            if (tooShort) {
                saveMutex.withLock {
                    // Drop the autosave row a checkpoint may already have written.
                    if (driveId != null) {
                        val backupActive = !currentUserId.isNullOrBlank() && localPrefsStore.backupSettings.value.cloudBackupEnabled
                        tripRepository.deleteTrip(currentUserId, backupActive, driveId)
                    }
                    if (activeDriveId == driveId) activeDriveId = null
                }
                _session.update { it.copy(statusMessage = "Drive too short to save") }
                return@launch
            }

            val (save, backupActive) = driveSave(state, driveId, checkpoint = false) ?: return@launch
            saveMutex.withLock {
                finishSave(retryOnce { save() }, save, backupActive)
                if (activeDriveId == driveId) activeDriveId = null
            }
            if (auto && pendingSave == null) _session.update { it.copy(statusMessage = "Parked: drive ended and saved") }
        }
    }

    /**
     * Starts Android Auto's reviewer test drive (`onAutoDriveEnabled`). If a real drive is running,
     * ends and saves that real drive first with only its real points, then drives along the route
     * with simulated 1 Hz fixes without ever saving a trip, checkpoint, stage run, or report.
     */
    private fun startAutoTestDrive() {
        if (testDriveModeEnabled) return
        val before = _session.value
        val hadRealDrive = before.recordingState != RecordingState.IDLE && !before.isTestDrive
        val carryDest = before.selectedDestination
        val carryRoutes = before.routeOptions
        val carryRouteIdx = before.selectedRouteIndex
        if (hadRealDrive) {
            stopAndSaveDrive()
        }
        testDriveModeEnabled = true
        _session.update { st ->
            st.copy(
                isTestDrive = true,
                selectedDestination = if (hadRealDrive) carryDest else st.selectedDestination,
                routeOptions = if (hadRealDrive) carryRoutes else st.routeOptions,
                selectedRouteIndex = if (hadRealDrive) carryRouteIdx else st.selectedRouteIndex,
                routeError = null,
                statusMessage = if (carryDest != null) "Test drive starting" else "Test drive: pick a destination"
            )
        }
        if (hadRealDrive && carryDest != null && carryRoutes.isEmpty()) {
            viewModelScope.launch { refreshTrafficRoutesInternal(silent = false) }
        }
        testDriveJob?.cancel()
        testDriveJob = viewModelScope.launch {
            var simulator: com.kudari.app.auto.CarAutoDriveSimulator? = null
            var simulatedRoute: RouteOption? = null
            var simTimeMs = 0L
            while (isActive && testDriveModeEnabled) {
                val readyState = _session.first { st ->
                    !testDriveModeEnabled || (
                        st.selectedDestination != null &&
                            (st.routeOptions.getOrNull(st.selectedRouteIndex) ?: st.routeOptions.firstOrNull())
                                ?.points?.size?.let { it >= 2 } == true
                    )
                }
                if (!testDriveModeEnabled) break
                val activeRoute = readyState.routeOptions.getOrNull(readyState.selectedRouteIndex)
                    ?: readyState.routeOptions.firstOrNull()
                if (activeRoute == null || activeRoute.points.size < 2) continue

                if (simulator == null) {
                    simulator = com.kudari.app.auto.CarAutoDriveSimulator(activeRoute.points)
                    simulatedRoute = activeRoute
                    startTestDriveRecording()
                    simTimeMs = maxOf(
                        System.currentTimeMillis(),
                        (previousFix?.point?.timestampMs ?: 0L) + 1_000L
                    )
                    val firstStep = simulator.nextFix(simTimeMs)
                    handleNewGpsFix(firstStep.fix, fromTestDrive = true)
                    if (firstStep.arrived) {
                        stopTestDrive(statusMessage = "Test drive finished")
                        break
                    }
                } else if (activeRoute !== simulatedRoute) {
                    simulator.updateRoute(activeRoute.points)
                    simulatedRoute = activeRoute
                }

                delay(1_000L)
                if (!testDriveModeEnabled) break

                val latest = _session.value
                if (latest.selectedDestination == null) {
                    simulator = null
                    simulatedRoute = null
                    continue
                }
                val latestRoute = latest.routeOptions.getOrNull(latest.selectedRouteIndex)
                    ?: latest.routeOptions.firstOrNull()
                if (latestRoute == null || latestRoute.points.size < 2) continue
                if (latestRoute !== simulatedRoute) {
                    simulator.updateRoute(latestRoute.points)
                    simulatedRoute = latestRoute
                }

                simTimeMs += 1_000L
                val step = simulator.nextFix(simTimeMs)
                handleNewGpsFix(step.fix, fromTestDrive = true)
                if (step.arrived) {
                    stopTestDrive(statusMessage = "Test drive finished")
                    break
                }
            }
        }
    }

    private fun startTestDriveRecording() {
        testDriveRecording = true
        activeDriveId = null
        previousFix = null
        travelHeading = com.kudari.app.navigation.TravelHeading()
        lastGpsLatG = 0.0
        lastGpsLonG = 0.0
        autoDrive.reset()
        speedSum = 0.0
        speedCount = 0L
        accelSum = 0.0
        accelCount = 0L
        consecutiveViolationTicks = 0
        wasViolatingLastTick = false
        minuteCounter = 0
        minuteWindowStartDistance = 0.0
        minuteWindowSpeedSum = 0.0
        minuteWindowSpeedCount = 0
        minuteWindowAccelSum = 0.0
        minuteWindowAccelCount = 0
        minuteWindowViolations = 0

        _session.update {
            it.copy(
                recordingState = RecordingState.RECORDING,
                isTestDrive = true,
                currentLocation = null,
                currentSpeedMph = 0.0,
                avgSpeedMph = 0.0,
                maxSpeedMph = 0.0,
                avgAccelMs2 = 0.0,
                maxAccelMs2 = 0.0,
                avgGForce = 0.0,
                maxGForce = 0.0,
                currentAccelMs2 = 0.0,
                currentLateralG = 0.0,
                currentLongitudinalG = 0.0,
                currentGForce = 0.0,
                distanceMeters = 0.0,
                elapsedSeconds = 0L,
                violationCount = 0L,
                maxExcessSpeedMph = 0.0,
                speedingDurationSeconds = 0L,
                trackedPath = emptyList(),
                speedSamples = emptyList(),
                secondsUntilNextUpdate = 60,
                lastSavedTrip = null,
                autoStartedDrive = false,
                statusMessage = "Test drive"
            )
        }
    }

    /** Ends a test drive without saving anything, forgets pretend GPS state, and returns to real GPS. */
    private fun stopTestDrive(statusMessage: String) {
        if (!testDriveModeEnabled && !testDriveRecording && !_session.value.isTestDrive) return
        val jobToCancel = testDriveJob
        testDriveJob = null
        testDriveModeEnabled = false
        testDriveRecording = false

        previousFix = null
        travelHeading = com.kudari.app.navigation.TravelHeading()
        lastGpsLatG = 0.0
        lastGpsLonG = 0.0
        autoDrive.reset()
        stageVia = emptyList()
        ghost = null
        pendingRouteWaitingForGps = null
        voiceAnnouncer?.stop()

        clearDestinationRoute()
        _session.update {
            it.copy(
                recordingState = RecordingState.IDLE,
                isTestDrive = false,
                currentLocation = null,
                currentSpeedMph = 0.0,
                avgSpeedMph = 0.0,
                maxSpeedMph = 0.0,
                avgAccelMs2 = 0.0,
                maxAccelMs2 = 0.0,
                avgGForce = 0.0,
                maxGForce = 0.0,
                currentAccelMs2 = 0.0,
                currentLateralG = 0.0,
                currentLongitudinalG = 0.0,
                currentGForce = 0.0,
                distanceMeters = 0.0,
                elapsedSeconds = 0L,
                violationCount = 0L,
                maxExcessSpeedMph = 0.0,
                speedingDurationSeconds = 0L,
                trackedPath = emptyList(),
                speedSamples = emptyList(),
                paceNote = null,
                rerouting = false,
                routeError = null,
                autoStartedDrive = false,
                routePlannerOpen = false,
                startQuery = "",
                customStart = null,
                customStartLabel = null,
                customFinish = null,
                stageStartedAtMs = null,
                ghostDeltaMs = null,
                activeStageId = null,
                stageBestMs = null,
                statusMessage = statusMessage
            )
        }
        if (_session.value.hasLocationPermission) {
            startLiveSensors()
        }
        jobToCancel?.cancel()
    }

    /** Builds the save for [state]. Same [tripId] = same trip row, so checkpoints and the final save overwrite each other. */
    private fun driveSave(
        state: DriveSessionUiState,
        tripId: String?,
        checkpoint: Boolean
    ): Pair<suspend () -> Result<DriveTrip>, Boolean>? {
        if (state.isTestDrive) return null
        val timeStampLabel = SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date())
        val wentTo = state.selectedDestination ?: arrivedPlace
        val baseTitle = if (wentTo != null) {
            "Drive to ${wentTo.shortName}".take(90)
        } else {
            "Drive — $timeStampLabel"
        }
        // A checkpoint is replaced by the final save; it only survives if the app dies mid-drive.
        val title = if (checkpoint) "$baseTitle (unfinished)" else baseTitle
        val bestRoute = state.routeOptions.getOrNull(state.selectedRouteIndex)
            ?: state.routeOptions.firstOrNull()
        val trafficSummary = if (bestRoute != null) {
            val delayMin = bestRoute.trafficDelaySeconds / 60L
            "${bestRoute.congestionLevel.label} • ${delayMin}m delay (${bestRoute.sourceLabel})"
        } else {
            "Live GPS Free Drive"
        }

        val routeSamples = state.trackedPath.map {
            RoutePointSample(lat = it.lat, lng = it.lng, speedMph = it.speedMph)
        }
        val finalSamples = state.speedSamples.ifEmpty {
            listOf(
                SpeedSample(
                    elapsedSeconds = state.elapsedSeconds.coerceAtLeast(1L),
                    speedMph = state.currentSpeedMph,
                    speedLimitMph = state.activeSpeedLimitMph.toDouble(),
                    accelerationMs2 = state.currentAccelMs2,
                    lateralG = state.currentLateralG,
                    longitudinalG = state.currentLongitudinalG,
                    limitKnown = state.hasKnownSpeedLimit()
                )
            )
        }

        val backupActive = !checkpoint && !currentUserId.isNullOrBlank() &&
            localPrefsStore.backupSettings.value.cloudBackupEnabled
        val save: suspend () -> Result<DriveTrip> = { tripRepository.saveTrip(
            userId = currentUserId,
            cloudBackupEnabled = backupActive,
            title = title,
            destinationLabel = wentTo?.shortName.orEmpty(),
            distanceMeters = state.distanceMeters,
            durationSeconds = state.elapsedSeconds,
            maxSpeedMph = state.maxSpeedMph,
            avgSpeedMph = state.avgSpeedMph,
            avgAccelerationMs2 = state.avgAccelMs2,
            maxAccelerationMs2 = state.maxAccelMs2,
            speedLimitViolations = state.violationCount,
            maxExcessSpeedMph = state.maxExcessSpeedMph,
            speedingDurationSeconds = state.speedingDurationSeconds,
            mapStyle = MapStyle.fromKey(state.preferences.mapStyle),
            lineStyle = RouteLineStyle.fromKey(state.preferences.lineStyle),
            lineColor = RouteLineColor.fromKey(state.preferences.lineColorKey),
            trafficSummary = trafficSummary,
            speedSamples = finalSamples,
            routePoints = routeSamples,
            tripId = tripId
        ) }
        return save to backupActive
    }

    /** Saves the drive so far, so a crash or a swipe-away loses at most the last few seconds. */
    private fun checkpointDrive() {
        if (testDriveRecording || _session.value.isTestDrive) return
        val id = activeDriveId ?: return
        (saveScope ?: viewModelScope).launch {
            saveMutex.withLock {
                val state = _session.value
                if (state.recordingState == RecordingState.IDLE || state.isTestDrive || activeDriveId != id) return@withLock
                driveSave(state, id, checkpoint = true)?.first?.invoke()
            }
        }
    }

    /** Retries a drive whose save failed earlier. On success the next Start begins a new drive. */
    fun retryPendingSave() {
        val save = pendingSave ?: return
        if (_session.value.savingTrip) return
        (saveScope ?: viewModelScope).launch {
            _session.update { it.copy(savingTrip = true) }
            finishSave(save(), save, pendingSaveBackupActive)
        }
    }

    private suspend fun finishSave(
        result: Result<DriveTrip>,
        save: suspend () -> Result<DriveTrip>,
        backupActive: Boolean
    ) {
        result.fold(
            onSuccess = { saved ->
                pendingSave = null
                val savedWhere = if (backupActive) {
                    "Trip saved. Google Drive backup runs in the background."
                } else {
                    "Trip saved locally on this device!"
                }
                _session.update {
                    it.copy(
                        savingTrip = false,
                        // The next drive may be running already: its map must stay clear.
                        lastSavedTrip = saved.takeIf { _ -> it.recordingState == RecordingState.IDLE },
                        statusMessage = savedWhere
                    )
                }
            },
            onFailure = { error ->
                pendingSave = save
                pendingSaveBackupActive = backupActive
                _session.update {
                    it.copy(
                        savingTrip = false,
                        statusMessage = "Could not save trip (${error.localizedMessage ?: "unknown error"}). " +
                            "Your drive is kept: tap Start to try saving again."
                    )
                }
            }
        )
    }

    fun backupLocalDrivesNow() {
        val uid = currentUserId
        if (uid.isNullOrBlank()) {
            _session.update { it.copy(statusMessage = "Sign in with Google first to back up local drives.") }
            return
        }
        if (_session.value.backingUpLocalDrives) return
        viewModelScope.launch {
            _session.update { it.copy(backingUpLocalDrives = true) }
            val result = tripRepository.backupLocalTripsToCloud(uid)
            result.fold(
                onSuccess = { count ->
                    val msg = if (count > 0) {
                        "Backed up $count local drive${if (count == 1) "" else "s"} to Google Drive"
                    } else {
                        "All drives are already backed up"
                    }
                    _session.update {
                        it.copy(backingUpLocalDrives = false, statusMessage = msg)
                    }
                },
                onFailure = { err ->
                    _session.update {
                        it.copy(
                            backingUpLocalDrives = false,
                            driveConsentIntent = (err as? DriveConsentRequiredException)?.pendingIntent,
                            statusMessage = if (err is DriveConsentRequiredException) {
                                "Approve Google Drive access to finish the backup"
                            } else {
                                "Google Drive backup failed: ${err.localizedMessage ?: "Check connection"}"
                            }
                        )
                    }
                }
            )
        }
    }

    /**
     * Called after the driver picks a Google Drive backup folder: merges any drives already in that
     * folder and uploads everything on this device.
     */
    fun onDriveFolderSelected(folderLabel: String) {
        if (currentUserId.isNullOrBlank()) return
        viewModelScope.launch {
            _session.update { it.copy(backingUpLocalDrives = true) }
            val result = tripRepository.restoreFromDriveAndSync(applyRemotePreferences = true)
            _session.update { state ->
                state.copy(
                    backingUpLocalDrives = false,
                    statusMessage = result.fold(
                        onSuccess = { outcome ->
                            val restored = outcome.restored
                            val base = if (restored > 0) {
                                "Restored $restored drive${if (restored == 1) "" else "s"} from $folderLabel and backed up"
                            } else {
                                "Backing up to $folderLabel"
                            }
                            if (outcome.unreadable > 0) {
                                "$base. ${outcome.unreadable} drive${if (outcome.unreadable == 1) "" else "s"} in the backup " +
                                    "need a newer Kudari; they stay in Google Drive untouched."
                            } else {
                                base
                            }
                        },
                        onFailure = { err -> "Google Drive backup failed: ${err.localizedMessage ?: "Check connection"}" }
                    ),
                    driveConsentIntent = (result.exceptionOrNull() as? DriveConsentRequiredException)?.pendingIntent
                
                )
            }
        }
    }

    fun onDriveConsentHandled(granted: Boolean) {
        _session.update { it.copy(driveConsentIntent = null) }
        if (granted) backupLocalDrivesNow()
    }

    fun clearLastSavedTripNotice() {
        _session.update { it.copy(lastSavedTrip = null) }
    }

    fun clearStatusMessage() {
        _session.update { it.copy(statusMessage = null) }
    }

    /** Shows a short message in the snackbar. */
    fun showMessage(message: String) {
        _session.update { it.copy(statusMessage = message) }
    }

    fun setCalloutTiming(timing: com.kudari.app.navigation.CalloutTiming) {
        localPrefsStore.setCalloutTiming(timing)
    }

    // --- Customization Actions (Interchangeable Route Line & Map Styles) ---

    fun updatePreferences(transform: (DriverPreferences) -> DriverPreferences) {
        val previousAvoidTolls = _session.value.preferences.avoidTolls
        val updated = transform(_session.value.preferences).copy(
            userId = currentUserId ?: LocalBackupPreferencesStore.LOCAL_USER_ID
        )
        _session.update { state ->
            val newLimit = state.manualSpeedLimitOverride
                ?: if (state.speedLimitFromRoadTag) state.activeSpeedLimitMph
                else updated.defaultSpeedLimitMph.toInt()
            state.copy(
                preferences = updated,
                activeSpeedLimitMph = newLimit
            )
        }
        val tollsChanged = previousAvoidTolls != updated.avoidTolls
        val backupActive = !currentUserId.isNullOrBlank() && localPrefsStore.backupSettings.value.cloudBackupEnabled
        viewModelScope.launch {
            tripRepository.savePreferences(currentUserId, backupActive, updated)
        }
        if (tollsChanged && _session.value.selectedDestination != null) {
            viewModelScope.launch { refreshTrafficRoutesInternal(silent = false) }
        }
    }

    fun setManualSpeedLimit(limitMph: Int?) {
        val fallback = _session.value.preferences.defaultSpeedLimitMph.toInt()
        _session.update {
            it.copy(
                manualSpeedLimitOverride = limitMph,
                activeSpeedLimitMph = limitMph ?: fallback,
                speedLimitFromRoadTag = if (limitMph != null) false else it.speedLimitFromRoadTag
            )
        }
    }

    /**
     * The driver tapped the speed limit sign: look the limit up again from scratch (fresh road
     * data, a new TomTom answer, no saved correction). A manual limit, if picked, stays, and the
     * driver is told how to change it.
     */
    fun recheckSpeedLimit() {
        val engine = speedLimitEngine ?: return
        if (!com.kudari.app.model.SpeedLimits.ENABLED) return
        if (_session.value.manualSpeedLimitOverride != null) {
            _session.update { it.copy(statusMessage = "Using the limit you picked. Hold the sign to change it.") }
            return
        }
        val here = _session.value.currentLocation ?: run {
            _session.update { it.copy(statusMessage = "Waiting for GPS to check the speed limit") }
            return
        }
        val started = engine.recheck(here.lat, here.lng)
        _session.update {
            it.copy(
                statusMessage = if (started) "Checking the speed limit again… Hold the sign for options." else "Speed limit was just checked. Try again in a few seconds."
            )
        }
    }

    // --- Real-Time Traffic & Nearby-First Destination Search ---

    /**
     * [fallbackLat]/[fallbackLng] is the middle of the map on screen and [viewRadiusMeters] how much
     * of the map is showing: search looks there first, then farther out.
     */
    fun onDestinationQueryChanged(
        query: String,
        fallbackLat: Double? = null,
        fallbackLng: Double? = null,
        viewRadiusMeters: Double? = null
    ) {
        _session.update {
            it.copy(
                destinationQuery = query,
                trafficError = null,
                destinationSuggestions = if (query.trim().length < 2) emptyList() else it.destinationSuggestions
            )
        }
        destinationSearchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            _session.update { it.copy(searchingDestinations = false) }
            return
        }
        destinationSearchJob = viewModelScope.launch {
            delay(180L)
            executeDestinationSearch(trimmed, fallbackLat, fallbackLng, showEmptyError = false, viewRadiusMeters = viewRadiusMeters)
        }
    }

    fun searchDestinations(
        fallbackLat: Double? = null,
        fallbackLng: Double? = null,
        viewRadiusMeters: Double? = null
    ) {
        val query = _session.value.destinationQuery.trim()
        if (query.length < 2) return
        destinationSearchJob?.cancel()
        destinationSearchJob = viewModelScope.launch {
            executeDestinationSearch(query, fallbackLat, fallbackLng, showEmptyError = true, viewRadiusMeters = viewRadiusMeters)
        }
    }

    /** S11: looks up a spoken place near the car and keeps the best few, so they can be large. */
    fun searchByVoice(spoken: String) {
        val query = spoken.trim()
        voiceSearchJob?.cancel()
        if (query.length < 2) return
        _session.update { it.copy(voiceSearch = VoiceSearchState(query)) }
        voiceSearchJob = viewModelScope.launch {
            val state = _session.value
            val loc = state.currentLocation
            var best = SavedPlacesStore.withSaved(query, state.homePlace, state.favoritePlaces, emptyList())
            var failed = false
            try {
                trafficService.searchDestinationsProgressive(
                    query = query,
                    nearLat = loc?.lat,
                    nearLng = loc?.lng,
                    fullSearch = true,
                    userLat = loc?.lat,
                    userLng = loc?.lng
                ).collect { found ->
                    best = SavedPlacesStore.withSaved(query, state.homePlace, state.favoritePlaces, found)
                    _session.update { it.copy(voiceSearch = VoiceSearchState(query, results = best.take(VOICE_RESULTS))) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Voice search failed: ${e.message}")
                failed = true
            }
            val error = when {
                best.isNotEmpty() -> null
                !trafficService.isOnline() -> "You're offline. Saved places still work."
                failed -> "Search failed. Try again."
                else -> "Nothing found nearby."
            }
            _session.update {
                it.copy(voiceSearch = VoiceSearchState(query, searching = false, results = best.take(VOICE_RESULTS), error = error))
            }
        }
    }

    fun clearVoiceSearch() {
        voiceSearchJob?.cancel()
        _session.update { it.copy(voiceSearch = null) }
    }

    fun dismissDestinationSuggestions() {
        _session.update { it.copy(destinationSuggestions = emptyList(), searchingDestinations = false, searchCorrection = null) }
    }

    private suspend fun executeDestinationSearch(
        query: String,
        fallbackLat: Double?,
        fallbackLng: Double?,
        showEmptyError: Boolean,
        viewRadiusMeters: Double? = null
    ) {
        val home = _session.value.homePlace
        val favorites = _session.value.favoritePlaces
        val homeFirst = SavedPlacesStore.withSaved(query, home, favorites, emptyList())
        val nearForCorrection = _session.value.currentLocation
        // "gas station" asks for a type of place, so it is never read as a misspelled name.
        val correction = if (com.kudari.app.data.GeneralSearch.of(query) != null) {
            null
        } else {
            com.kudari.app.data.FuzzyPlaceMatcher.correction(
                query,
                com.kudari.app.data.LocalPlaceIndex.knownNames(nearForCorrection?.lat ?: fallbackLat, nearForCorrection?.lng ?: fallbackLng)
            )
        }
        _session.update {
            it.copy(
                searchCorrection = correction,
                searchingDestinations = true,
                trafficError = null,
                destinationSuggestions = if (homeFirst.isNotEmpty()) homeFirst else it.destinationSuggestions
            )
        }
        val loc = _session.value.currentLocation
        // Search the part of the map on screen first (the screen passes its middle), then outward.
        // While the map follows the car its middle is the car, so this is "near you" as before.
        val nearLat = if (fallbackLat != null && fallbackLng != null) fallbackLat else loc?.lat
        val nearLng = if (fallbackLat != null && fallbackLng != null) fallbackLng else loc?.lng
        var latest: List<DestinationSuggestion> = homeFirst
        try {
            // Suggestions appear as each source answers instead of after the slowest one.
            trafficService.searchDestinationsProgressive(
                query = query,
                nearLat = nearLat,
                nearLng = nearLng,
                fullSearch = showEmptyError,
                userLat = loc?.lat,
                userLng = loc?.lng,
                viewRadiusMeters = viewRadiusMeters,
                // "heb georgetown": tell the driver the search looked in Georgetown.
                onArea = { match ->
                    _session.update {
                        if (it.destinationQuery.trim() == query) {
                            it.copy(searchCorrection = "${match.placeLabel} near ${match.area.name}")
                        } else {
                            it
                        }
                    }
                }
            ).collect { found ->
                val suggestions = SavedPlacesStore.withSaved(query, home, favorites, found)
                latest = suggestions
                if (suggestions.isNotEmpty()) {
                    _session.update { it.copy(destinationSuggestions = suggestions) }
                }
            }
            _session.update {
                it.copy(
                    searchingDestinations = false,
                    destinationSuggestions = latest,
                    trafficError = if (showEmptyError && latest.isEmpty()) {
                        if (!trafficService.isOnline()) {
                            "You're offline. Search needs a connection; saved places still work."
                        } else {
                            "No nearby places found for \"$query\""
                        }
                    } else {
                        null
                    }
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _session.update {
                it.copy(
                    searchingDestinations = false,
                    trafficError = if (showEmptyError) {
                        if (!trafficService.isOnline()) {
                            "You're offline. Search needs a connection; saved places still work."
                        } else {
                            "Search failed: ${e.localizedMessage ?: "Check network"}"
                        }
                    } else {
                        null
                    }
                )
            }
        }
    }

    fun selectDestination(destination: DestinationSuggestion) {
        destinationSearchJob?.cancel()
        pendingRouteWaitingForGps = null
        if (destination.category != "Custom stage" && destination.shortName != "Your location") {
            savedPlacesStore?.addRecent(destination)
        }
        _session.update {
            userPickedAlternate = false
            // The last place's route goes at once: before a drive, setting off must never start it,
            // and during one its turns lead to the wrong place while the new route loads.
            val otherPlace = it.selectedDestination?.let { d -> d.lat != destination.lat || d.lng != destination.lng } != false
            val clear = it.recordingState == RecordingState.IDLE || otherPlace
            it.copy(
                selectedDestination = destination,
                customFinish = if (destination.category == "Custom stage") it.customFinish else null,
                destinationQuery = destination.shortName,
                destinationSuggestions = emptyList(),
                searchingDestinations = false,
                secondsUntilNextUpdate = 60,
                trafficError = null,
                routeError = null,
                routeOptions = if (clear) emptyList() else it.routeOptions,
                routeControls = if (clear) emptyList() else it.routeControls,
                paceNote = if (clear) null else it.paceNote,
                selectedRouteIndex = if (clear) 0 else it.selectedRouteIndex
            )
        }
        viewModelScope.launch {
            refreshTrafficRoutesInternal(silent = false)
        }
    }

    /**
     * Another app opened Kudari with a place ("Open with" on an address or a map link). A spot
     * becomes the destination at once. Words are searched like typed ones; the result is picked
     * when it is clearly the one ([MapLinkSearch.pick]), otherwise the list stays open.
     */
    fun openMapLink(link: MapLink) {
        // A tap on a result goes to the destination, not the planner's start field.
        if (_session.value.routePlannerOpen) {
            _session.update { it.copy(plannerActiveField = PlannerField.DESTINATION) }
        }
        when (link) {
            is MapLink.Coordinates -> {
                val title = link.label ?: MapLinkSearch.spotLabel(link.lat, link.lng)
                selectDestination(
                    DestinationSuggestion(displayName = title, shortName = title, lat = link.lat, lng = link.lng)
                )
            }
            is MapLink.Search -> {
                destinationSearchJob?.cancel()
                _session.update {
                    it.copy(
                        destinationQuery = link.query,
                        destinationSuggestions = emptyList(),
                        searchCorrection = null,
                        trafficError = null
                    )
                }
                destinationSearchJob = viewModelScope.launch {
                    executeDestinationSearch(
                        link.query,
                        link.nearLat,
                        link.nearLng,
                        showEmptyError = true
                    )
                    val state = _session.value
                    if (state.destinationQuery == link.query) {
                        MapLinkSearch.pick(link.query, state.destinationSuggestions)?.let { selectDestination(it) }
                    }
                }
            }
        }
    }

    fun selectRouteOption(index: Int) {
        _session.update { state ->
            val safeIdx = index.coerceIn(0, (state.routeOptions.size - 1).coerceAtLeast(0))
            userPickedAlternate = safeIdx != 0
            state.copy(selectedRouteIndex = safeIdx)
        }
        loadRouteControls()
    }

    /** Looks up the lights and stop signs on the selected route, for the map and the spoken turns. */
    private fun loadRouteControls() {
        val service = routeControlsService ?: return
        routeControlsJob?.cancel()
        val route = _session.value.let { it.routeOptions.getOrNull(it.selectedRouteIndex) }
        if (route == null) {
            routeControlsRoute = null
            _session.update { it.copy(routeControls = emptyList()) }
            return
        }
        routeControlsJob = viewModelScope.launch {
            fun show(controls: List<com.kudari.app.navigation.RouteControl>) {
                val now = _session.value
                if (now.routeOptions.getOrNull(now.selectedRouteIndex) !== route) return
                routeControlsRoute = route
                _session.update { it.copy(routeControls = controls) }
                if (trackedRoute === route) routeTracker?.controls = controls
            }
            // After a reroute most of the way is often known already: show that at once, then
            // look up only the new roads.
            var found = service.knownAlong(route.points)
            show(found.controls)
            if (found.complete) return@launch
            found = service.along(route.points)
            show(found.controls)
            // The map servers are often busy for a moment, most of all right after the app opens.
            for (waitMs in ROUTE_CONTROLS_RETRY_MS) {
                if (found.complete) break
                delay(waitMs)
                found = service.along(route.points)
                show(found.controls)
            }
        }
    }

    fun clearDestinationRoute() {
        pendingRouteWaitingForGps = null
        _session.update {
            it.copy(
                selectedDestination = null,
                routeOptions = emptyList(),
                selectedRouteIndex = 0,
                paceNote = null,
                customFinish = null,
                stageStartedAtMs = null,
                ghostDeltaMs = null,
                rerouting = false,
                destinationQuery = "",
                destinationSuggestions = emptyList(),
                trafficError = null,
                routeError = null
            )
        }
        loadRouteControls()
    }

    fun refreshTrafficNow() {
        viewModelScope.launch {
            refreshTrafficRoutesInternal(silent = false)
            _session.update { it.copy(secondsUntilNextUpdate = 60) }
        }
    }

    private suspend fun refreshTrafficRoutesInternal(silent: Boolean, isReroute: Boolean = false) {
        val dest = _session.value.selectedDestination ?: return
        val stateNow = _session.value
        val gps = stateNow.currentLocation
        val customStart = stateNow.customStart
        val stageRunning = stateNow.stageStartedAtMs != null

        // With a custom start line: drive to the start, then on to the finish. Without GPS,
        // preview the stage from its start line.
        val origin: GeoPointData
        val via: List<GeoPointData>
        when {
            customStart != null && !stageRunning && gps == null -> {
                origin = customStart
                via = stageVia
            }
            customStart != null && !stageRunning && gps != null &&
                GpsTelemetryManager.haversineMeters(gps.lat, gps.lng, customStart.lat, customStart.lng) > 60.0 -> {
                origin = gps
                via = listOf(customStart) + stageVia
            }
            gps != null -> {
                origin = gps
                via = if (stageRunning || customStart == null) stageVia.takeIf { stateNow.stageMode }.orEmpty() else emptyList()
            }
            else -> {
                pendingRouteWaitingForGps = dest
                if (!silent) {
                    _session.update {
                        it.copy(
                            trafficError = "Waiting for live GPS lock before computing traffic route.",
                            routeError = "Waiting for GPS"
                        )
                    }
                }
                return
            }
        }
        pendingRouteWaitingForGps = null

        if (!silent) {
            _session.update { it.copy(trafficLoading = true, trafficError = null, routeError = null) }
        }

        val request = RouteRequest(
            destLat = dest.lat,
            destLng = dest.lng,
            avoidTolls = stateNow.preferences.avoidTolls,
            customStart = customStart?.let { it.lat to it.lng },
            stageVia = stageVia
        )
        val requestNumber = ++routeRequestCount
        val previousRoute = stateNow.routeOptions.getOrNull(stateNow.selectedRouteIndex)
        val previousRemaining = routeTracker?.let { t ->
            lastRouteAlongMeters?.let { t.totalMeters - it }
        }

        // Live crashes and jams near both ends of the trip feed the ETA, not just the map.
        // Off the route, new directions come first: the traffic lookups took several seconds, with
        // the old turn still on screen. The alerts already known count, and the next minute's
        // refresh brings the rest.
        val liveIncidents = if (isReroute) liveIncidentMarkers else routeLiveIncidents(origin, dest.lat, dest.lng)
        val destKey = String.format(Locale.US, "%.4f_%.4f_%b", dest.lat, dest.lng, stateNow.preferences.avoidTolls)
        val fetchLiveTimes = !isReroute && liveTrafficTimeService.shouldFetch(destKey, force = !silent)
        if (fetchLiveTimes) liveTrafficTimeService.markFetched(destKey)

        val result = trafficService.fetchBestRoutes(
            originLat = origin.lat,
            originLng = origin.lng,
            destLat = dest.lat,
            destLng = dest.lng,
            activeReports = stateNow.roadReports,
            viaPoints = via,
            avoidTolls = stateNow.preferences.avoidTolls,
            liveIncidents = liveIncidents,
            liveTrafficTime = if (liveTrafficTimeService.isEnabled) {
                { slot, pts, freeFlow -> liveTrafficTimeService.forRoute(destKey, slot, pts, freeFlow, fetchLiveTimes) }
            } else {
                null
            },
            // Without it a route asked for right after a turn could start on the road just left.
            originHeading = if (origin === gps) travelHeading.near(gps) else null
        )
        // Another place was picked, or the route closed, while the router was answering.
        if (_session.value.selectedDestination != dest) {
            if (_session.value.selectedDestination == null) _session.update { it.copy(trafficLoading = false) }
            return
        }
        // A later request was answered first, such as one without tolls: this answer is out of date.
        if (requestNumber < shownRouteRequestNumber) return
        val sameRequest = request == shownRouteRequest
        val followed = if (isReroute || !sameRequest) null else keepFollowedRoute(result.getOrNull())
        // Working that out takes a moment too.
        if (_session.value.selectedDestination != dest || requestNumber < shownRouteRequestNumber) return

        result.fold(
            onSuccess = { fresh ->
                shownRouteRequest = request
                shownRouteRequestNumber = requestNumber
                val options = followed ?: fresh
                val refreshedAt = SimpleDateFormat("h:mm:ss a", Locale.US).format(Date())
                // Periodic refreshes keep the driver on the alternative they picked instead of
                // silently swapping routes under them; a real reroute always takes the best route.
                val keepIdx = if (followed == null && sameRequest && !isReroute && userPickedAlternate && previousRoute != null && options.size > 1) {
                    val target = previousRemaining ?: previousRoute.distanceMeters
                    options.indices.minByOrNull { kotlin.math.abs(options[it].distanceMeters - target) } ?: 0
                } else {
                    0
                }
                // Drop the old tracker so the next GPS fix re-matches against the new geometry.
                routeTracker = null
                trackedRoute = null
                lastRouteAlongMeters = null
                offRouteTicks = 0
                _session.update {
                    it.copy(
                        trafficLoading = false,
                        routeOptions = options,
                        selectedRouteIndex = keepIdx,
                        trafficError = if (options.isEmpty()) "No drivable routes found." else null,
                        routeError = if (options.isEmpty()) "No route found" else null,
                        lastTrafficRefreshLabel = refreshedAt
                    )
                }
                loadRouteControls()
                // Avoid tolls is on but every route found uses one: say so instead of
                // quietly sending the driver through a toll. Only once per route search.
                val tollWarning = stateNow.preferences.avoidTolls &&
                    options.getOrNull(keepIdx)?.tollAvoidanceUnavailable == true &&
                    (!silent || previousRoute?.tollAvoidanceUnavailable != true)
                if (tollWarning) {
                    _session.update {
                        it.copy(statusMessage = "No toll-free route found. This route uses a toll road.")
                    }
                }
                if (!tollWarning) {
                    warnAboutRouteTraffic(destKey, options.getOrNull(keepIdx), firstLook = !silent)
                }
                // Refresh the pace note right away rather than waiting for the next fix.
                _session.value.currentLocation?.let { loc ->
                    updateRouteGuidance(loc, _session.value.gpsAccuracyMeters)
                }
            },
            onFailure = { error ->
                _session.update {
                    it.copy(
                        trafficLoading = false,
                        trafficError = "Traffic routing unavailable: ${error.localizedMessage ?: "Network error"}",
                        routeError = if (!silent || it.routeOptions.isEmpty()) "Can't get directions right now" else it.routeError
                    )
                }
            }
        )
        if (result.isFailure) retryMissingRoute(dest, sayIt = !silent)
    }

    private var routeRetryJob: Job? = null
    private var routeRetryWaitMs = ROUTE_RETRY_FIRST_MS

    /**
     * Driving to [dest] with no route at all, such as a place picked where there is no signal: say so
     * once and keep asking, a little further apart each time, instead of waiting for the next minute.
     */
    private fun retryMissingRoute(dest: DestinationSuggestion, sayIt: Boolean) {
        fun stillMissing(): Boolean = _session.value.let {
            it.recordingState != RecordingState.IDLE && it.selectedDestination == dest && it.routeOptions.isEmpty()
        }
        if (!stillMissing()) return
        if (sayIt) {
            routeRetryWaitMs = ROUTE_RETRY_FIRST_MS
            _session.update { it.copy(statusMessage = "Couldn't get directions to ${dest.shortName}. Trying again.") }
        }
        routeRetryJob?.cancel()
        routeRetryJob = viewModelScope.launch {
            delay(routeRetryWaitMs)
            routeRetryWaitMs = (routeRetryWaitMs * 3 / 2).coerceAtMost(ROUTE_RETRY_LONGEST_MS)
            // Its own job, so that a failure can plan the next try without cancelling itself.
            if (stillMissing()) viewModelScope.launch { refreshTrafficRoutesInternal(silent = true) }
        }
    }

    /**
     * On a routine refresh in the middle of a drive: the route being followed, brought up to date,
     * with the other choices after it. Null when the fresh routes should be used as they are.
     */
    private suspend fun keepFollowedRoute(fresh: List<RouteOption>?): List<RouteOption>? {
        val state = _session.value
        if (fresh == null || state.recordingState == RecordingState.IDLE || offRouteTicks > 0) return null
        val route = trackedRoute?.takeIf { it === state.routeOptions.getOrNull(state.selectedRouteIndex) } ?: return null
        val along = lastRouteAlongMeters ?: return null
        val metersToTurn = state.paceNote?.distanceToTurnMeters
        val driverChose = userPickedAlternate
        val offset = lastRouteOffsetMeters
        val accuracy = state.gpsAccuracyMeters
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            com.kudari.app.navigation.RouteKeeper.afterRefresh(route, along, metersToTurn, fresh, driverChose, offset, accuracy)
        }
    }

    /** Live TomTom incidents around the start and, for longer trips, the destination. */
    private suspend fun routeLiveIncidents(origin: GeoPointData, destLat: Double, destLng: Double): List<OsmRoadMarker> {
        if (!liveIncidentService.isEnabled) return emptyList()
        val nearStart = liveIncidentService.fetchNearby(origin.lat, origin.lng).getOrNull() ?: liveIncidentMarkers
        val farTrip = GpsTelemetryManager.haversineMeters(origin.lat, origin.lng, destLat, destLng) > 15_000.0
        val nearEnd = if (farTrip) liveIncidentService.fetchNearby(destLat, destLng).getOrNull().orEmpty() else emptyList()
        return (nearStart + nearEnd).distinctBy { it.id }
    }

    /**
     * Tells the driver about crashes and jams on their route, once each, and about heavy traffic
     * when a route is first planned, on screen and by voice when voice directions are on.
     */
    private fun warnAboutRouteTraffic(destKey: String, route: RouteOption?, firstLook: Boolean) {
        if (route == null) return
        if (trafficAlertDestKey != destKey) {
            trafficAlertDestKey = destKey
            announcedTrafficAlertIds.clear()
        }
        val fresh = route.trafficAlerts.filter { it.id !in announcedTrafficAlertIds }
        announcedTrafficAlertIds += fresh.map { it.id }
        val delayMin = route.trafficDelaySeconds / 60L
        val message = RouteTrafficWarning.message(fresh, delayMin, firstLook) ?: return
        _session.update { it.copy(statusMessage = message.text) }
        val state = _session.value
        if (state.voiceMode.speaksAlerts) {
            val rally = localPrefsStore.backupSettings.value.voiceDirectionStyle == VoiceDirectionStyle.PACE_NOTES
            voiceAnnouncer?.speakAlert(message.spoken, rally)
        }
    }

    // --- Live Community Road Reports (Police, Accidents, Hazards, Jams, Speed Cams) ---

    fun submitRoadReport(type: RoadReportType, note: String) {
        if (testDriveRecording || _session.value.isTestDrive) {
            _session.update { it.copy(statusMessage = "Road reports are off during a test drive") }
            return
        }
        // Never pin a report at a made-up spot: without a GPS fix there is nowhere true to put it.
        val loc = _session.value.currentLocation
        if (loc == null) {
            _session.update { it.copy(statusMessage = "Waiting for GPS. Reports need your location to be pinned.") }
            return
        }
        val lat = TripRepository.fuzzCoordinate(loc.lat, -90.0, 90.0)
        val lng = TripRepository.fuzzCoordinate(loc.lng, -180.0, 180.0)
        val sanitizedNote = TripRepository.sanitizePlainText(note, 140)
        val uid = currentUserId
        if (uid.isNullOrBlank()) {
            val localReport = RoadReport(
                id = "local_rep_${UUID.randomUUID().toString().take(8)}",
                reporterId = LocalBackupPreferencesStore.LOCAL_USER_ID,
                reportType = type.name,
                lat = lat,
                lng = lng,
                note = sanitizedNote.ifBlank { "${type.displayName} reported on this phone" },
                confirmations = 1L,
                active = true,
                createdAt = Timestamp.now(),
                updatedAt = Timestamp.now()
            )
            _session.update {
                it.copy(
                    roadReports = listOf(localReport) + it.roadReports,
                    statusMessage = "${type.displayName} saved on this phone"
                )
            }
            return
        }
        viewModelScope.launch {
            val res = tripRepository.createRoadReport(
                userId = uid,
                type = type,
                lat = lat,
                lng = lng,
                note = sanitizedNote.ifBlank { "${type.displayName} reported on this phone" }
            )
            res.fold(
                onSuccess = {
                    _session.update {
                        it.copy(statusMessage = "${type.displayName} saved on this phone")
                    }
                    if (_session.value.selectedDestination != null) {
                        refreshTrafficRoutesInternal(silent = true)
                    }
                },
                onFailure = { err ->
                    _session.update {
                        it.copy(statusMessage = "Could not post report: ${err.localizedMessage}")
                    }
                }
            )
        }
    }

    fun confirmRoadReport(reportId: String) {
        if (currentUserId.isNullOrBlank() || reportId.startsWith("local_rep_")) {
            _session.update { state ->
                state.copy(
                    roadReports = state.roadReports.map { r ->
                        if (r.id == reportId) r.copy(confirmations = r.confirmations + 1L) else r
                    },
                    statusMessage = "Marker confirmed locally"
                )
            }
            return
        }
        viewModelScope.launch {
            val res = tripRepository.confirmRoadReport(reportId)
            res.fold(
                onSuccess = {
                    _session.update { it.copy(statusMessage = "Marker confirmed") }
                },
                onFailure = { err ->
                    _session.update { it.copy(statusMessage = "Could not confirm: ${err.localizedMessage}") }
                }
            )
        }
    }

    fun resolveRoadReport(reportId: String) {
        val uid = currentUserId
        if (uid.isNullOrBlank() || reportId.startsWith("local_rep_")) {
            _session.update { state ->
                state.copy(
                    roadReports = state.roadReports.filterNot { it.id == reportId },
                    statusMessage = "Local marker cleared"
                )
            }
            return
        }
        viewModelScope.launch {
            val res = tripRepository.resolveRoadReport(uid, reportId)
            res.fold(
                onSuccess = {
                    _session.update { it.copy(statusMessage = "Report marked cleared") }
                },
                onFailure = { err ->
                    _session.update { it.copy(statusMessage = "Could not clear report: ${err.localizedMessage}") }
                }
            )
        }
    }

    // --- Saved Trip Management ---

    fun renameTrip(tripId: String, newTitle: String) {
        val backupActive = !currentUserId.isNullOrBlank() && localPrefsStore.backupSettings.value.cloudBackupEnabled
        viewModelScope.launch {
            val res = tripRepository.renameTrip(currentUserId, backupActive, tripId, newTitle)
            if (res.isFailure) {
                _session.update {
                    it.copy(statusMessage = "Rename failed: ${res.exceptionOrNull()?.localizedMessage}")
                }
            }
        }
    }

    fun deleteTrip(tripId: String) {
        val backupActive = !currentUserId.isNullOrBlank() && localPrefsStore.backupSettings.value.cloudBackupEnabled
        viewModelScope.launch {
            val res = tripRepository.deleteTrip(currentUserId, backupActive, tripId)
            if (res.isFailure) {
                _session.update {
                    it.copy(statusMessage = "Delete failed: ${res.exceptionOrNull()?.localizedMessage}")
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        testDriveModeEnabled = false
        testDriveRecording = false
        testDriveJob?.cancel()
        testDriveJob = null
        placeIndexFile?.let { f -> (saveScope ?: viewModelScope).launch(kotlinx.coroutines.Dispatchers.IO) { com.kudari.app.data.LocalPlaceIndex.save(f) } }
        DriveAutoBridge.detachPhoneHandler(autoCommandHandler)
        gpsJob?.cancel()
        sensorJob?.cancel()
        timerJob?.cancel()
        speedLimitLookupJob?.cancel()
        nearbyLightsJob?.cancel()
        osmMarkersLookupJob?.cancel()
        liveIncidentsLookupJob?.cancel()
        nearbyPoisLookupJob?.cancel()
        destinationSearchJob?.cancel()
        // The voice is app-wide (Settings uses it too), so only silence it here.
        voiceAnnouncer?.stop()
    }

    private fun publishRoadMarkers() {
        val combined = EnforcementAlerts.visible(osmOnlyMarkers + liveIncidentMarkers) { it.type }
        _session.update { it.copy(osmMarkers = combined) }
    }

    /** What a route was asked for, leaving out where the car was at the time. */
    private data class RouteRequest(
        val destLat: Double,
        val destLng: Double,
        val avoidTolls: Boolean,
        val customStart: Pair<Double, Double>?,
        val stageVia: List<GeoPointData>
    )

    private companion object {
        const val TAG = "KudariVM"
        /** Faster than this, "no road nearby" is GPS drift rather than a parking lot. */
        const val OFF_ROAD_MAX_MPH = 30.0
        const val STAGE_OVER_MPH = 3.0
        /** Few enough to read and tap at a glance. */
        const val VOICE_RESULTS = 4
        /** A position older than this isn't where a drive starts. */
        const val OLD_FIX_MS = 30_000L
        const val STAGE_WARN_SECONDS = 10
        /** Wait before asking for missing directions again, and the longest that wait grows to. */
        const val ROUTE_RETRY_FIRST_MS = 10_000L
        const val ROUTE_RETRY_LONGEST_MS = 60_000L
    }
}

/** Below this speed the car counts as stopped and G-force readings are ignored. */
internal const val G_FORCE_MIN_SPEED_MPH = 2.0

/** True when the car is stopped, so a G-force reading is the phone moving, not the car. */
internal fun isStoppedForGForce(speedMph: Double): Boolean = !(speedMph >= G_FORCE_MIN_SPEED_MPH)

private const val CHECKPOINT_EVERY_SECONDS = 15L
/** Waits between tries at looking up a route's lights and stop signs. */
private val ROUTE_CONTROLS_RETRY_MS = listOf(2_000L, 4_000L, 8_000L, 15_000L, 30_000L, 60_000L)

/** Runs [block]; if it fails (not cancelled), waits [delayMs] and runs it once more. */
internal suspend fun <T> retryOnce(delayMs: Long = 2_000L, block: suspend () -> Result<T>): Result<T> {
    val first = block()
    if (first.isSuccess || first.exceptionOrNull() is CancellationException) return first
    delay(delayMs)
    return block()
}

/**
 * Result of crossing the stage finish: the time to show (null = not timed) and the status message.
 * Only a posted limit sets [overLimit]; going over an estimated limit never voids a run.
 */
internal fun stageFinish(stageMs: Long, overLimit: Boolean, timeOverLimit: Boolean): Pair<Long?, String> = when {
    !overLimit -> stageMs to "Stage complete: ${formatStageTime(stageMs)}"
    timeOverLimit -> stageMs to "Stage complete: ${formatStageTime(stageMs)} (went over the posted limit)"
    else -> null to "Stage finished but not timed: you went over the posted limit."
}

/** GPS stops in the background only when nothing needs it: no drive and no car screen. */
internal fun shouldPauseSensorsInBackground(
    recording: Boolean,
    carSessionActive: Boolean,
    sensorsRunning: Boolean
): Boolean = sensorsRunning && !recording && !carSessionActive

/** A stage time read aloud: "2 minutes 41.7 seconds". */
internal fun spokenStageTime(ms: Long): String {
    val minutes = ms / 60_000L
    val seconds = (ms % 60_000L) / 1000.0
    val secText = String.format(Locale.US, "%.1f", seconds).removeSuffix(".0")
    return if (minutes > 0) "$minutes minute${if (minutes == 1L) "" else "s"} $secText seconds" else "$secText seconds"
}
