package com.kudari.app.auto

import com.kudari.app.data.rethrowIfCancellation
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.util.Log
import androidx.car.app.AppManager
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Template
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.NavigationManagerCallback
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
import androidx.car.app.validation.HostValidator
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.kudari.app.R
import com.kudari.app.data.GoogleAccountStore
import com.kudari.app.data.GpsTelemetryManager
import com.kudari.app.data.RawGpsFix
import com.kudari.app.data.TrafficAndRoutingService
import com.kudari.app.model.MapStyle
import com.kudari.app.AppContainer
import com.kudari.app.model.RecordingState
import com.kudari.app.model.RouteLineColor
import com.kudari.app.model.RouteLineStyle
import com.kudari.app.model.RoutePointSample
import com.kudari.app.model.SpeedSample
import com.kudari.app.tracking.CarStartSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class KudariCarAppService : CarAppService() {

    override fun createHostValidator(): HostValidator {
        // Only local debug builds accept any host; every shipped build checks Google's host allowlist.
        return if (com.kudari.app.BuildConfig.BUILD_TYPE == "debug") {
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        } else {
            HostValidator.Builder(applicationContext)
                .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
                .build()
        }
    }

    override fun onCreateSession(): Session = KudariCarSession()
}

class KudariCarSession : Session(), DefaultLifecycleObserver {

    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var surfaceRenderer: KudariCarSurfaceRenderer
    private lateinit var mainScreen: KudariCarScreen

    // Standalone telemetry collectors used when Android Auto launches without the phone UI open
    private var standaloneGpsJob: Job? = null
    private var standaloneTimerJob: Job? = null
    private var standaloneLimitJob: Job? = null
    private var standalonePoiJob: Job? = null
    private var bridgeObserverJob: Job? = null
    private var phoneAttachedObserverJob: Job? = null

    internal val navigateHandler by lazy {
        CarNavigateIntentHandler(
            scope = sessionScope,
            isPhoneReady = { DriveAutoBridge.phoneDrivesCar() },
            needsPhoneSetup = { CarStartSession.needsPhoneSetup(carContext) },
            isStandaloneDriveActive = { DriveAutoBridge.isStandaloneDriveActive() },
            hasActiveRoute = {
                val s = DriveAutoBridge.snapshot.value
                s.selectedDestination != null || s.activeRoute != null
            },
            searchProvider = { query, full, nearLat, nearLng ->
                DriveAutoBridge.searchDestinationsForCar(query, full, nearLat, nearLng)
            },
            isOnlineProvider = { DriveAutoBridge.isOnlineForCarSearch() },
            onSelectDestination = { place -> applyCarDestinationPick(place) },
            onOpenSearchResults = { state -> handleOpenSearch(initialState = state) },
            onShowMessage = { msg ->
                runCatching { CarToast.makeText(carContext, msg, CarToast.LENGTH_LONG).show() }
            }
        )
    }

    private var prevStandaloneFix: RawGpsFix? = null
    private var standaloneSpeedSum = 0.0
    private var standaloneSpeedCount = 0L
    private var standaloneMaxSpeed = 0.0
    private var standaloneViolations = 0L
    private var standaloneMaxExcess = 0.0
    private var standaloneSpeedingSecs = 0L
    private var standaloneWasViolating = false
    private val standaloneSamples = mutableListOf<SpeedSample>()

    override fun onCreateScreen(intent: Intent): Screen {
        lifecycle.addObserver(this)
        // Ask CarStartSession for a headless ViewModel BEFORE DriveAutoBridge.carSessionStarted()
        // so an existing phone ViewModel is reused and auto-start-on-plug-in works when closed.
        CarStartSession.onCarSessionStarted(carContext.applicationContext)
        DriveAutoBridge.carSessionStarted()
        surfaceRenderer = KudariCarSurfaceRenderer(carContext)
        try {
            carContext.getCarService(AppManager::class.java).setSurfaceCallback(surfaceRenderer)
        } catch (e: Throwable) {
            Log.w("KudariCarSession", "setSurfaceCallback warning: ${e.message}")
        }

        mainScreen = KudariCarScreen(
            carContext = carContext,
            onToggleStartStop = { handleStartStopToggle() },
            onOpenDestinations = { handleOpenDestinations() },
            onClearRoute = { handleClearRoute() },
            onRecenter = { surfaceRenderer.recenterOnGps() },
            onHostStoppedNavigation = { hostStoppedNavigation() },
            onAutoDriveEnabledCallback = { handleAutoDriveEnabled() }
        )

        handleCarIntent(intent)
        return mainScreen
    }

    override fun onNewIntent(intent: Intent) {
        handleCarIntent(intent)
    }

    private fun handleCarIntent(intent: Intent?) {
        navigateHandler.handleIntent(intent)
    }

    override fun onStart(owner: LifecycleOwner) {
        if (bridgeObserverJob?.isActive != true) {
            startBridgeSync()
        }
        if (standaloneGpsJob?.isActive != true) {
            startStandaloneTelemetryIfNeeded()
        }
    }

    override fun onCarConfigurationChanged(newConfiguration: Configuration) {
        if (::surfaceRenderer.isInitialized) {
            surfaceRenderer.onDarkModeChanged()
        }
    }

    override fun onDestroy(owner: LifecycleOwner) {
        navigateHandler.onSessionDestroyed()
        DriveAutoBridge.dispatchStopTestDrive()
        setActivelyNavigating(false)
        DriveAutoBridge.carSessionEnded()
        // Car unplugged mid-drive: save what was recorded instead of dropping it.
        if (DriveAutoBridge.isStandaloneDriveActive()) stopStandaloneDrive()
        CarStartSession.onCarSessionEnded(carContext.applicationContext)
        bridgeObserverJob?.cancel()
        phoneAttachedObserverJob?.cancel()
        runCatching { turnNotifier.clear() }
        standaloneGpsJob?.cancel()
        standaloneTimerJob?.cancel()
        standaloneLimitJob?.cancel()
        standalonePoiJob?.cancel()
        if (::surfaceRenderer.isInitialized) {
            surfaceRenderer.destroy()
        }
        sessionScope.cancel()
    }

    private val navigationHandover = CarNavigationHandover()
    private val tripUpdateThrottle = CarTripUpdateThrottle()

    private fun hostStoppedNavigation() {
        navigationHandover.onHostStoppedNavigation { suppressed ->
            runCatching { AppContainer.get(carContext).voiceSpeaker.suppressed = suppressed }
        }
        tripUpdateThrottle.reset()
    }

    /**
     * Tells Android Auto when turn-by-turn guidance is running. The car only treats Kudari as the
     * active navigation app (and plays its voice directions through the car speakers) between
     * navigationStarted and navigationEnded.
     */
    private fun setActivelyNavigating(navigating: Boolean) {
        val changed = navigationHandover.syncGuiding(
            guiding = navigating,
            setVoiceSuppressed = { suppressed ->
                runCatching { AppContainer.get(carContext).voiceSpeaker.suppressed = suppressed }
            },
            startNavigation = {
                runCatching {
                    carContext.getCarService(NavigationManager::class.java).navigationStarted()
                }.onFailure { e ->
                    Log.w("KudariCarSession", "Navigation start failed: ${e.message}")
                }.isSuccess
            },
            endNavigation = {
                runCatching {
                    carContext.getCarService(NavigationManager::class.java).navigationEnded()
                }.onFailure { e ->
                    Log.w("KudariCarSession", "Navigation end failed: ${e.message}")
                }.isSuccess
            }
        )
        if (changed) tripUpdateThrottle.reset()
    }

    private fun updateCarTripIfDue(snap: AutoTelemetrySnapshot, nowMs: Long) {
        if (!navigationHandover.activelyNavigating || navigationHandover.navigationHandedOff) return
        if (!tripUpdateThrottle.shouldSend(nowMs)) return
        runCatching {
            val trip = CarTripBuilder.buildTrip(carContext, snap)
            carContext.getCarService(NavigationManager::class.java).updateTrip(trip)
        }.onFailure { e -> Log.w("KudariCarSession", "Trip update failed: ${e.message}") }
    }

    private val turnNotifier by lazy { CarTurnNotifier(carContext) }

    private fun startBridgeSync() {
        bridgeObserverJob?.cancel()
        var lastRecordingState: RecordingState = DriveAutoBridge.snapshot.value.recordingState
        var lastHasDestination: Boolean = DriveAutoBridge.snapshot.value.selectedDestination != null
        var lastPhoneDrivesCar: Boolean = DriveAutoBridge.phoneDrivesCar()
        var lastIsTestDrive: Boolean = DriveAutoBridge.snapshot.value.isTestDrive
        var lastRouteErrorShown: String? = null
        val templateRefreshTracker = CarTemplateRefreshTracker()
        bridgeObserverJob = sessionScope.launch {
            DriveAutoBridge.snapshot.collect { snap ->
                if (::surfaceRenderer.isInitialized) {
                    surfaceRenderer.updateSnapshot(snap)
                }
                val guiding = CarTripBuilder.shouldGuide(snap, navigationHandover.activelyNavigating)
                setActivelyNavigating(guiding)
                val nowElapsedMs = android.os.SystemClock.elapsedRealtime()
                val nowWallMs = System.currentTimeMillis()
                if (guiding) {
                    updateCarTripIfDue(snap, nowElapsedMs)
                }
                // Tell the driver if routing for a picked destination fails.
                val routeErr = snap.routeError
                if (routeErr != null && snap.selectedDestination != null) {
                    if (routeErr != lastRouteErrorShown) {
                        lastRouteErrorShown = routeErr
                        runCatching {
                            CarToast.makeText(carContext, routeErr, CarToast.LENGTH_LONG).show()
                        }
                    }
                } else {
                    lastRouteErrorShown = null
                }
                // Pop the next turn up on the car screen ~0.1 mi out (0.5 mi on freeways).
                turnNotifier.onGuidance(if (guiding) snap.paceNote else null, snap.currentSpeedMph, snap.useMetricUnits)
                // Refresh the turn-by-turn card and destination estimate when the turn, remaining
                // distance, route preview, loading state, or arrival minute changes, at most once a second.
                val hasDestination = snap.selectedDestination != null
                val phoneDrives = DriveAutoBridge.phoneDrivesCar()
                val urgentChange = snap.recordingState != lastRecordingState ||
                    hasDestination != lastHasDestination ||
                    phoneDrives != lastPhoneDrivesCar ||
                    snap.isTestDrive != lastIsTestDrive
                val contentChanged = if (urgentChange) {
                    templateRefreshTracker.recordImmediateRefresh(snap, guiding, nowElapsedMs, nowWallMs)
                    true
                } else {
                    templateRefreshTracker.shouldRefresh(snap, guiding, nowElapsedMs, nowWallMs)
                }
                if (urgentChange || contentChanged) {
                    lastRecordingState = snap.recordingState
                    lastHasDestination = hasDestination
                    lastPhoneDrivesCar = phoneDrives
                    lastIsTestDrive = snap.isTestDrive
                    if (::mainScreen.isInitialized &&
                        lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
                    ) {
                        runCatching { mainScreen.invalidate() }
                    }
                }
            }
        }
        phoneAttachedObserverJob?.cancel()
        phoneAttachedObserverJob = sessionScope.launch {
            DriveAutoBridge.phoneSessionAttached.collect { attached ->
                if (attached) {
                    navigateHandler.onPhoneReadyChanged()
                    if (::mainScreen.isInitialized &&
                        lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
                    ) {
                        runCatching { mainScreen.invalidate() }
                    }
                }
            }
        }
    }

    private fun startStandaloneTelemetryIfNeeded() {
        val hasFine = ContextCompat.checkSelfPermission(
            carContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            carContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return

        val gpsManager = GpsTelemetryManager(carContext)
        val trafficService = TrafficAndRoutingService(carContext)

        standaloneGpsJob?.cancel()
        standaloneGpsJob = sessionScope.launch {
            gpsManager.observeLocationFixes().collect { fix ->
                // If the phone ViewModel is actively feeding the bridge, defer to it
                if (DriveAutoBridge.phoneDrivesCar()) return@collect

                val prev = prevStandaloneFix
                var speedMph = fix.point.speedMph
                var deltaMeters = 0.0
                if (prev != null) {
                    val dtSec = ((fix.point.timestampMs - prev.point.timestampMs) / 1000.0).coerceAtLeast(0.25)
                    val dist = GpsTelemetryManager.haversineMeters(
                        prev.point.lat, prev.point.lng,
                        fix.point.lat, fix.point.lng
                    )
                    if (dist >= 1.5 && dist < 500.0) {
                        deltaMeters = dist
                        if (!fix.hasHardwareSpeed) {
                            speedMph = ((dist / dtSec) * 2.23693629).coerceIn(0.0, 220.0)
                        }
                    }
                }
                val enriched = fix.point.copy(speedMph = speedMph)
                prevStandaloneFix = fix.copy(point = enriched)

                if (com.kudari.app.model.SpeedLimits.ENABLED && standaloneLimitJob?.isActive != true) {
                    standaloneLimitJob = launch {
                        val reading = com.kudari.app.AppContainer.get(carContext).speedLimitEngine.onFix(
                            lat = enriched.lat,
                            lng = enriched.lng,
                            speedMph = speedMph,
                            bearingDeg = enriched.bearing,
                            accuracyMeters = fix.accuracyMeters
                        )
                        val mph = reading.mph
                        if (!DriveAutoBridge.phoneDrivesCar() && mph != null) {
                            DriveAutoBridge.updateStandalone {
                                it.copy(
                                    activeSpeedLimitMph = mph,
                                    speedLimitFromRoadTag = reading.isPostedOrInferred,
                                    speedLimitOffRoad = false
                                )
                            }
                        }
                    }
                }
                if (standalonePoiJob?.isActive != true) {
                    standalonePoiJob = launch {
                        val res = trafficService.fetchNearbyMapPois(enriched.lat, enriched.lng)
                        res.getOrNull()?.let { pois ->
                            if (!DriveAutoBridge.phoneDrivesCar()) {
                                DriveAutoBridge.updateStandalone { it.copy(nearbyPois = pois) }
                            }
                        }
                    }
                }

                DriveAutoBridge.updateStandalone { snap ->
                    val limit = snap.activeSpeedLimitMph.toDouble()
                    val excess = (speedMph - limit).coerceAtLeast(0.0)
                    // Only a posted limit counts as speeding; estimates never do.
                    val violating = com.kudari.app.model.SpeedLimits.ENABLED && snap.speedLimitFromRoadTag &&
                        speedMph > limit + 1.5
                    var newDist = snap.distanceMeters
                    var newPath = snap.trackedPath
                    if (snap.recordingState == RecordingState.RECORDING) {
                        newDist += deltaMeters
                        if (newPath.isEmpty() || deltaMeters >= 2.0) {
                            newPath = (newPath + enriched).takeLast(7_200)
                        }
                        standaloneSpeedSum += speedMph
                        standaloneSpeedCount += 1L
                        standaloneMaxSpeed = maxOf(standaloneMaxSpeed, speedMph)
                        if (violating) {
                            standaloneMaxExcess = maxOf(standaloneMaxExcess, excess)
                            if (!standaloneWasViolating) standaloneViolations += 1L
                        }
                        standaloneWasViolating = violating
                    } else {
                        standaloneWasViolating = false
                    }
                    snap.copy(
                        hasLocationPermission = true,
                        currentLocation = enriched,
                        currentSpeedMph = speedMph,
                        speedViolationActive = violating,
                        distanceMeters = newDist,
                        trackedPath = newPath
                    )
                }
            }
        }

        standaloneTimerJob?.cancel()
        standaloneTimerJob = sessionScope.launch {
            var nextTickMs = android.os.SystemClock.elapsedRealtime() + 1000L
            while (isActive) {
                delay((nextTickMs - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L))
                nextTickMs += 1000L
                if (android.os.SystemClock.elapsedRealtime() - nextTickMs > 5_000L) {
                    nextTickMs = android.os.SystemClock.elapsedRealtime() + 1000L
                }
                if (DriveAutoBridge.phoneDrivesCar()) continue
                val snap = DriveAutoBridge.snapshot.value
                if (snap.recordingState == RecordingState.RECORDING) {
                    val nextElapsed = snap.elapsedSeconds + 1L
                    if (snap.speedViolationActive) standaloneSpeedingSecs += 1L
                    standaloneSamples.add(
                        SpeedSample(
                            elapsedSeconds = nextElapsed,
                            speedMph = snap.currentSpeedMph,
                            speedLimitMph = snap.activeSpeedLimitMph.toDouble(),
                            accelerationMs2 = 0.0,
                            limitKnown = com.kudari.app.model.SpeedLimits.isKnown(
                                fromRoadTag = snap.speedLimitFromRoadTag,
                                offRoad = snap.speedLimitOffRoad,
                                manualOverride = false
                            )
                        )
                    )
                    if (standaloneSamples.size > 14_400) standaloneSamples.removeAt(0)
                    DriveAutoBridge.updateStandalone { it.copy(elapsedSeconds = nextElapsed) }
                }
            }
        }
    }

    private fun handleAutoDriveEnabled() {
        handleCarAutoDriveEnabled(
            phoneDrivesCar = DriveAutoBridge.phoneDrivesCar(),
            needsPhoneSetup = CarStartSession.needsPhoneSetup(carContext),
            onStartTestDrive = { DriveAutoBridge.dispatchStartTestDrive() },
            onShowMessage = { msg ->
                runCatching {
                    CarToast.makeText(carContext, msg, CarToast.LENGTH_LONG).show()
                }
            }
        )
    }

    private fun handleStartStopToggle() {
        // 1. If the phone ViewModel is attached, execute directly through it so both UIs stay synced
        val wasTestDrive = DriveAutoBridge.snapshot.value.isTestDrive
        if (DriveAutoBridge.dispatchToggleDrive()) {
            val nowRecording = DriveAutoBridge.snapshot.value.recordingState != RecordingState.IDLE
            val toastText = when {
                wasTestDrive -> "Test drive stopped"
                nowRecording -> "Drive recording started"
                else -> "Drive stopped & saved"
            }
            runCatching {
                CarToast.makeText(carContext, toastText, CarToast.LENGTH_SHORT).show()
            }
            return
        }

        // 2. Otherwise handle Start / Stop standalone directly inside Android Auto
        val snap = DriveAutoBridge.snapshot.value
        if (snap.recordingState == RecordingState.IDLE) {
            standaloneSpeedSum = 0.0
            standaloneSpeedCount = 0L
            standaloneMaxSpeed = snap.currentSpeedMph
            standaloneViolations = 0L
            standaloneMaxExcess = 0.0
            standaloneSpeedingSecs = 0L
            standaloneWasViolating = false
            standaloneSamples.clear()
            DriveAutoBridge.setStandaloneDriveActive(true)
            DriveAutoBridge.updateStandalone {
                it.copy(
                    recordingState = RecordingState.RECORDING,
                    distanceMeters = 0.0,
                    elapsedSeconds = 0L,
                    trackedPath = it.currentLocation?.let { loc -> listOf(loc) } ?: emptyList()
                )
            }
            runCatching {
                CarToast.makeText(carContext, "Drive recording started", CarToast.LENGTH_SHORT).show()
            }
        } else {
            stopStandaloneDrive()
            // Standalone drive is finished and saved; a headless ViewModel can now take over if ready.
            CarStartSession.ensureHostForActiveCar()
            runCatching {
                CarToast.makeText(carContext, "Drive stopped & saved", CarToast.LENGTH_SHORT).show()
            }
        }
    }

    private fun handleOpenDestinations() {
        if (!::mainScreen.isInitialized) return
        val sm = mainScreen.screenManager
        runCatching {
            if (sm.stackSize >= CAR_MAX_SCREEN_STACK_DEPTH) {
                sm.popToRoot()
            }
            sm.push(
                CarPlacesScreen(
                    carContext = carContext,
                    onDestinationPicked = { place -> handleManualDestinationPicked(place) },
                    onOpenSearch = { handleOpenSearch() }
                )
            )
        }.onFailure { e -> Log.w("KudariCarSession", "Open destinations failed: ${e.message}") }
    }

    private fun handleOpenSearch(initialState: CarSearchUiState = CarSearchUiState()) {
        if (!::mainScreen.isInitialized) return
        val sm = mainScreen.screenManager
        runCatching {
            val prefilled = initialState.query.isNotEmpty() ||
                initialState.results.isNotEmpty() ||
                initialState.message != null
            if (prefilled && sm.stackSize > 1) {
                sm.popToRoot()
            } else if (sm.stackSize >= CAR_MAX_SCREEN_STACK_DEPTH) {
                sm.popToRoot()
            }
            sm.push(
                CarSearchScreen(
                    carContext = carContext,
                    onDestinationPicked = { place -> handleManualDestinationPicked(place) },
                    initialState = initialState
                )
            )
        }.onFailure { e -> Log.w("KudariCarSession", "Open search failed: ${e.message}") }
    }

    private fun handleManualDestinationPicked(place: com.kudari.app.model.DestinationSuggestion) {
        navigateHandler.onManualDestinationPicked()
        applyCarDestinationPick(place)
    }

    private fun applyCarDestinationPick(place: com.kudari.app.model.DestinationSuggestion) {
        val handled = DriveAutoBridge.dispatchSelectDestination(place)
        if (handled) {
            val snap = DriveAutoBridge.snapshot.value
            val started = navigationHandover.onCarDestinationPicked(
                shouldGuide = CarTripBuilder.shouldGuide(snap, navigationHandover.activelyNavigating),
                setVoiceSuppressed = { suppressed ->
                    runCatching { AppContainer.get(carContext).voiceSpeaker.suppressed = suppressed }
                },
                startNavigation = {
                    runCatching {
                        carContext.getCarService(NavigationManager::class.java).navigationStarted()
                    }.onFailure { e ->
                        Log.w("KudariCarSession", "Navigation restart after pick failed: ${e.message}")
                    }.isSuccess
                }
            )
            if (started) {
                tripUpdateThrottle.reset()
                updateCarTripIfDue(snap, android.os.SystemClock.elapsedRealtime())
            }
        }
        if (::mainScreen.isInitialized) {
            runCatching { mainScreen.screenManager.popToRoot() }
        }
        if (!handled) {
            runCatching {
                CarToast.makeText(carContext, CAR_PHONE_REQUIRED_MESSAGE, CarToast.LENGTH_LONG).show()
            }
        }
    }

    private fun handleClearRoute() {
        if (DriveAutoBridge.dispatchClearDestinationRoute()) {
            runCatching {
                CarToast.makeText(carContext, "Route ended", CarToast.LENGTH_SHORT).show()
            }
        }
    }

    /** Ends the car's own drive and saves it (app-scoped, so it survives the session closing). */
    private fun stopStandaloneDrive() {
        val finishedSnap = DriveAutoBridge.snapshot.value
        val capturedSamples = standaloneSamples.toList()
        DriveAutoBridge.setStandaloneDriveActive(false)
        // The save uses finishedSnap, so clear the finished drive's trail from the car map now.
        DriveAutoBridge.updateStandalone {
            it.copy(recordingState = RecordingState.IDLE, trackedPath = emptyList())
        }
        saveStandaloneTrip(finishedSnap, capturedSamples)
    }

    private fun saveStandaloneTrip(
        snap: AutoTelemetrySnapshot,
        samples: List<SpeedSample>
    ) {
        val appCtx = carContext.applicationContext
        val container = com.kudari.app.AppContainer.get(appCtx)
        // App scope, not sessionScope: unplugging the car ends the session and must not cancel the save.
        container.appScope.launch {
            try {
                val localPrefsStore = container.backupPrefsStore
                val repo = container.tripRepository

                val userId = GoogleAccountStore.current(appCtx)?.id
                val backupActive = !userId.isNullOrBlank() && localPrefsStore.backupSettings.value.cloudBackupEnabled
                val timeLabel = SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date())
                val avgSpeed = if (standaloneSpeedCount > 0L) standaloneSpeedSum / standaloneSpeedCount else snap.currentSpeedMph

                repo.saveTrip(
                    userId = userId,
                    cloudBackupEnabled = backupActive,
                    title = "Auto Drive — $timeLabel",
                    destinationLabel = snap.selectedDestination?.shortName.orEmpty(),
                    distanceMeters = snap.distanceMeters,
                    durationSeconds = snap.elapsedSeconds,
                    maxSpeedMph = standaloneMaxSpeed,
                    avgSpeedMph = avgSpeed,
                    avgAccelerationMs2 = 0.0,
                    maxAccelerationMs2 = 0.0,
                    speedLimitViolations = standaloneViolations,
                    maxExcessSpeedMph = standaloneMaxExcess,
                    speedingDurationSeconds = standaloneSpeedingSecs,
                    mapStyle = MapStyle.MODERN,
                    lineStyle = RouteLineStyle.NEON_SOLID,
                    lineColor = RouteLineColor.AMBER,
                    trafficSummary = "Android Auto Live GPS Drive",
                    speedSamples = samples.ifEmpty {
                        listOf(
                            SpeedSample(
                                elapsedSeconds = snap.elapsedSeconds.coerceAtLeast(1L),
                                speedMph = snap.currentSpeedMph,
                                speedLimitMph = snap.activeSpeedLimitMph.toDouble(),
                                accelerationMs2 = 0.0,
                                limitKnown = com.kudari.app.model.SpeedLimits.isKnown(
                                    fromRoadTag = snap.speedLimitFromRoadTag,
                                    offRoad = snap.speedLimitOffRoad,
                                    manualOverride = false
                                )
                            )
                        )
                    },
                    routePoints = snap.trackedPath.map { RoutePointSample(it.lat, it.lng, it.speedMph) }
                )
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.w("KudariCarSession", "Standalone trip save failed: ${e.message}")
            }
        }
    }
}

/**
 * Primary Android Auto NavigationTemplate Screen:
 *  - Top-Left Corner: Prominent Start / Stop button in the NavigationTemplate ActionStrip
 *  - Bottom-Left Corner: Always-visible Trip Time & Miles to Destination / Trip (drawn on Surface)
 *  - Bottom-Right Corner: Always-visible Speed Limit sign + Live Speed (drawn on Surface)
 */
class KudariCarScreen(
    carContext: CarContext,
    private val onToggleStartStop: () -> Unit,
    private val onOpenDestinations: () -> Unit = {},
    private val onClearRoute: () -> Unit = {},
    private val onRecenter: () -> Unit,
    private val onHostStoppedNavigation: () -> Unit = {},
    private val onAutoDriveEnabledCallback: () -> Unit = {}
) : Screen(carContext) {

    init {
        runCatching {
            val navManager = carContext.getCarService(NavigationManager::class.java)
            navManager.setNavigationManagerCallback(
                object : NavigationManagerCallback {
                    override fun onStopNavigation() {
                        // Another navigation app took over: stop guidance, but keep recording the drive.
                        onHostStoppedNavigation()
                    }

                    override fun onAutoDriveEnabled() {
                        onAutoDriveEnabledCallback()
                    }
                }
            )
        }.onFailure { e ->
            Log.w("KudariCarScreen", "NavigationManager callback setup skipped: ${e.message}")
        }
    }

    override fun onGetTemplate(): Template {
        val snap = DriveAutoBridge.snapshot.value
        val isRecording = snap.recordingState != RecordingState.IDLE || snap.isTestDrive

        // Top-Left ActionStrip: stay within NavigationTemplate limits (max 4 buttons, max 1 title).
        // NavigationTemplate ActionStrip disallows custom Action backgroundColor (throws IAE),
        // so we tint the CarIcon vibrant GREEN (Start) / RED (Stop) for strict host compatibility!
        val startStopIcon = CarIcon.Builder(
            IconCompat.createWithResource(
                carContext,
                if (isRecording) R.drawable.ic_auto_stop else R.drawable.ic_auto_start
            )
        )
            .setTint(if (isRecording) CarColor.RED else CarColor.GREEN)
            .build()

        val startStopAction = Action.Builder()
            .setTitle(if (isRecording) "Stop" else "Start")
            .setIcon(startStopIcon)
            .setOnClickListener { onToggleStartStop() }
            .build()

        val searchAction = Action.Builder()
            .setIcon(
                CarIcon.Builder(
                    IconCompat.createWithResource(carContext, R.drawable.ic_auto_search)
                ).build()
            )
            .setOnClickListener { onOpenDestinations() }
            .build()

        val recenterAction = Action.Builder()
            .setIcon(
                CarIcon.Builder(
                    IconCompat.createWithResource(carContext, R.drawable.ic_auto_recenter)
                ).build()
            )
            .setOnClickListener { onRecenter() }
            .build()

        val stripBuilder = ActionStrip.Builder()
            .addAction(startStopAction)
            .addAction(searchAction)
            .addAction(recenterAction)
        if (snap.selectedDestination != null && DriveAutoBridge.phoneDrivesCar()) {
            val clearRouteAction = Action.Builder()
                .setIcon(
                    CarIcon.Builder(
                        IconCompat.createWithResource(carContext, R.drawable.ic_auto_clear_route)
                    )
                        .setTint(CarColor.RED)
                        .build()
                )
                .setOnClickListener { onClearRoute() }
                .build()
            stripBuilder.addAction(clearRouteAction)
        }
        val actionStrip = stripBuilder.build()

        val builder = NavigationTemplate.Builder()
            .setActionStrip(actionStrip)

        // Turn-by-turn card and destination estimate shown natively by Android Auto.
        val guidance = snap.paceNote
        if (!DriveAutoBridge.phoneDrivesCar() &&
            !DriveAutoBridge.isStandaloneDriveActive() &&
            CarStartSession.needsPhoneSetup(carContext)
        ) {
            runCatching {
                builder.setNavigationInfo(
                    MessageInfo.Builder(CAR_SETUP_REQUIRED_MESSAGE).build()
                )
            }.onFailure { e -> Log.w("KudariCarScreen", "Setup message skipped: ${e.message}") }
        } else if (guidance != null && snap.recordingState != RecordingState.IDLE) {
            runCatching {
                builder.setNavigationInfo(
                    CarRoutingInfo.build(carContext, guidance, snap.useMetricUnits, snap.rerouting)
                )
            }.onFailure { e -> Log.w("KudariCarScreen", "Turn-by-turn card skipped: ${e.message}") }
        } else if ((snap.rerouting || CarTripBuilder.isRouteLoading(snap)) &&
            (snap.recordingState != RecordingState.IDLE || snap.isTestDrive)
        ) {
            runCatching {
                builder.setNavigationInfo(RoutingInfo.Builder().setLoading(true).build())
            }.onFailure { e -> Log.w("KudariCarScreen", "Route loading card skipped: ${e.message}") }
        } else if (snap.isTestDrive) {
            runCatching {
                builder.setNavigationInfo(
                    MessageInfo.Builder("Test drive")
                        .setText("Pick a destination to start")
                        .build()
                )
            }.onFailure { e -> Log.w("KudariCarScreen", "Test drive banner skipped: ${e.message}") }
        }
        CarTripBuilder.templateDestinationEstimate(snap)?.let { estimate ->
            runCatching {
                builder.setDestinationTravelEstimate(estimate)
            }.onFailure { e -> Log.w("KudariCarScreen", "Destination estimate skipped: ${e.message}") }
        }

        if (runCatching { carContext.carAppApiLevel }.getOrDefault(1) >= 2) {
            runCatching {
                val mapActionStrip = ActionStrip.Builder()
                    .addAction(Action.PAN)
                    .build()
                builder
                    .setMapActionStrip(mapActionStrip)
                    .setPanModeListener { _ -> }
            }
        }

        return builder.build()
    }
}

internal fun handleCarAutoDriveEnabled(
    phoneDrivesCar: Boolean,
    needsPhoneSetup: Boolean,
    onStartTestDrive: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    if (!phoneDrivesCar) {
        onShowMessage(if (needsPhoneSetup) CAR_SETUP_REQUIRED_MESSAGE else CAR_PHONE_REQUIRED_MESSAGE)
        return
    }
    onStartTestDrive()
}

