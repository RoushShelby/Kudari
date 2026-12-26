package com.kudari.app.auto

import android.Manifest
import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.MessageTemplate
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.R
import com.kudari.app.data.GpsTelemetryManager
import com.kudari.app.data.KudariDatabase
import com.kudari.app.data.LiveTrafficIncidentService
import com.kudari.app.data.LiveTrafficTime
import com.kudari.app.data.LiveTrafficTimeService
import com.kudari.app.data.LocalBackupPreferencesStore
import com.kudari.app.data.RawGpsFix
import com.kudari.app.data.SavedPlacesStore
import com.kudari.app.data.TrafficAndRoutingService
import com.kudari.app.data.TripRepository
import com.kudari.app.model.CongestionLevel
import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.model.GeoPointData
import com.kudari.app.model.MapPoiItem
import com.kudari.app.model.OsmRoadMarker
import com.kudari.app.model.RecordingState
import com.kudari.app.model.RoadReport
import com.kudari.app.model.RouteOption
import com.kudari.app.tracking.CarStartCue
import com.kudari.app.tracking.CarStartSession
import com.kudari.app.tracking.DriveTrackingService
import com.kudari.app.ui.theme.AppUiStyle
import com.kudari.app.ui.theme.ThemeColorSource
import com.kudari.app.ui.theme.ThemePreferencesStore
import com.kudari.app.ui.viewmodel.KudariViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CarHeadlessSessionTest {

    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

    private val origin = GeoPointData(lat = 30.3000, lng = -97.7500, timestampMs = System.currentTimeMillis())

    private fun place(name: String, lat: Double = 30.40, lng: Double = -97.72) =
        DestinationSuggestion(
            displayName = "$name St, Austin, TX",
            shortName = name,
            lat = lat,
            lng = lng
        )

    private class FakeGps(context: Context) : GpsTelemetryManager(context) {
        val fixes = MutableSharedFlow<RawGpsFix>(extraBufferCapacity = 32)
        override fun observeLocationFixes(): Flow<RawGpsFix> = fixes
    }

    private class FakeRouting : TrafficAndRoutingService(null) {
        var fetchCalls = 0
        var failRoute = false

        override suspend fun fetchBestRoutes(
            originLat: Double,
            originLng: Double,
            destLat: Double,
            destLng: Double,
            activeReports: List<RoadReport>,
            viaPoints: List<GeoPointData>,
            avoidTolls: Boolean,
            liveIncidents: List<OsmRoadMarker>,
            liveTrafficTime: (suspend (slot: Int, points: List<GeoPointData>, freeFlowSeconds: Long) -> LiveTrafficTime?)?,
            originHeading: Int?
        ): Result<List<RouteOption>> {
            fetchCalls++
            if (failRoute) return Result.failure(IOException("network error"))
            val pts = listOf(GeoPointData(originLat, originLng), GeoPointData(destLat, destLng))
            return Result.success(
                listOf(
                    RouteOption(
                        id = "route_$fetchCalls",
                        name = "Fastest",
                        distanceMeters = 5_000.0,
                        durationSeconds = 300L,
                        trafficDelaySeconds = 0L,
                        congestionLevel = CongestionLevel.CLEAR,
                        points = pts,
                        recommended = true,
                        sourceLabel = "Test"
                    )
                )
            )
        }

        override suspend fun fetchNearbyOsmMarkers(lat: Double, lng: Double): Result<List<OsmRoadMarker>> =
            Result.success(emptyList())

        override suspend fun fetchNearbyMapPois(lat: Double, lng: Double): Result<List<MapPoiItem>> =
            Result.success(emptyList())
    }

    private var db: KudariDatabase? = null
    private var saveScope: CoroutineScope? = null
    private var extraPhoneStore: ViewModelStore? = null

    @Before
    fun setUp() {
        CarStartSession.resetForTest()
        while (DriveAutoBridge.isCarSessionActive()) {
            DriveAutoBridge.carSessionEnded()
        }
        DriveAutoBridge.setStandaloneDriveActive(false)
        DriveAutoBridge.updateStandalone { AutoTelemetrySnapshot() }
        // Start each test with clean preferences and no permissions granted yet.
        app.getSharedPreferences("kudari_theme_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        LocalBackupPreferencesStore(app).setAutoDriveDetection(true)
        shadowOf(app).denyPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
    }

    @After
    fun tearDown() {
        CarStartSession.resetForTest()
        extraPhoneStore?.clear()
        extraPhoneStore = null
        while (DriveAutoBridge.isCarSessionActive()) {
            DriveAutoBridge.carSessionEnded()
        }
        DriveAutoBridge.setStandaloneDriveActive(false)
        DriveAutoBridge.updateStandalone { AutoTelemetrySnapshot() }
        saveScope?.cancel()
        saveScope = null
        db?.close()
        db = null
    }

    private fun preparePhoneReady() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        ThemePreferencesStore(app).completeSetup(AppUiStyle.RALLY, ThemeColorSource.KUDARI)
    }

    private fun buildTestViewModel(
        routing: FakeRouting,
        gps: FakeGps,
        database: KudariDatabase,
        scope: CoroutineScope
    ): KudariViewModel {
        val prefs = LocalBackupPreferencesStore(app)
        return KudariViewModel(
            tripRepository = TripRepository(app, database.localTripDao(), prefs),
            localPrefsStore = prefs,
            trafficService = routing,
            gpsManager = gps,
            currentUserId = null,
            liveIncidentService = LiveTrafficIncidentService(apiKey = ""),
            liveTrafficTimeService = LiveTrafficTimeService(apiKey = ""),
            savedPlacesStore = SavedPlacesStore(app),
            saveScope = scope
        )
    }

    private fun installFactory(
        routing: FakeRouting = FakeRouting(),
        databaseExecutor: Executor? = null,
        onCreated: () -> Unit = {}
    ): Triple<FakeRouting, FakeGps, KudariDatabase> {
        val database = Room.inMemoryDatabaseBuilder(app, KudariDatabase::class.java)
            .allowMainThreadQueries()
            .apply { if (databaseExecutor != null) setTransactionExecutor(databaseExecutor) }
            .build()
        db = database
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        saveScope = scope
        val gps = FakeGps(app)
        CarStartSession.viewModelFactoryOverride = { _, _ ->
            onCreated()
            buildTestViewModel(routing, gps, database, scope)
        }
        return Triple(routing, gps, database)
    }

    private fun idleMain() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun pluggingInWithAppClosedCreatesSingleViewModelAndReusesOnSecondCheck() {
        preparePhoneReady()
        var created = 0
        installFactory { created++ }

        assertTrue(CarStartSession.onCarSessionStarted(app))
        DriveAutoBridge.carSessionStarted()
        idleMain()

        assertEquals(1, created)
        assertNotNull(CarStartSession.hostedViewModelForTest())
        assertTrue(DriveAutoBridge.phoneDrivesCar())

        // Calling ensureHostForActiveCar again does NOT create a second ViewModel.
        assertTrue(CarStartSession.ensureHostForActiveCar())
        assertEquals(1, created)
    }

    @Test
    fun pluggingInWithPhoneAppAlreadyOpenMakesZeroNewViewModels() {
        preparePhoneReady()
        var hostedCreated = 0
        val (routing, gps, database) = installFactory { hostedCreated++ }
        val scope = saveScope!!

        // Phone UI opens and creates its own ViewModel (not hosted by CarStartSession).
        CarStartSession.onUiCreated()
        val phoneStore = ViewModelStore().also { extraPhoneStore = it }
        val phoneVm = ViewModelProvider(
            phoneStore,
            viewModelFactory { initializer { buildTestViewModel(routing, gps, database, scope) } }
        )[KudariViewModel::class.java]
        idleMain()

        assertTrue(DriveAutoBridge.phoneDrivesCar())
        assertNull(CarStartSession.hostedViewModelForTest())

        // Car plugs in: reuses the phone app's ViewModel without creating a new one.
        assertTrue(CarStartSession.onCarSessionStarted(app))
        DriveAutoBridge.carSessionStarted()
        idleMain()

        assertEquals(0, hostedCreated)
        assertNull(CarStartSession.hostedViewModelForTest())
        assertTrue(DriveAutoBridge.phoneDrivesCar())
        assertNotNull(phoneVm)
    }

    @Test
    fun phoneViewModelGoingAwayWhileCarConnectedCreatesNewHostedViewModel() {
        preparePhoneReady()
        var hostedCreated = 0
        val (routing, gps, database) = installFactory { hostedCreated++ }
        val scope = saveScope!!

        // Phone app is open with its own ViewModel, then car plugs in.
        CarStartSession.onUiCreated()
        val phoneStore = ViewModelStore().also { extraPhoneStore = it }
        ViewModelProvider(
            phoneStore,
            viewModelFactory { initializer { buildTestViewModel(routing, gps, database, scope) } }
        )[KudariViewModel::class.java]
        idleMain()

        assertTrue(CarStartSession.onCarSessionStarted(app))
        DriveAutoBridge.carSessionStarted()
        idleMain()
        assertEquals(0, hostedCreated)

        // Phone app closes and destroys its ViewModel while the car is still connected.
        CarStartSession.onUiDestroyed(recreating = false)
        phoneStore.clear()
        idleMain()

        assertEquals(1, hostedCreated)
        assertNotNull(CarStartSession.hostedViewModelForTest())
        assertTrue(DriveAutoBridge.phoneDrivesCar())
    }

    @Test
    fun openingPhoneAppMidDriveTakesOverSameViewModelAndUnpluggingKeepsDriveRunning() {
        preparePhoneReady()
        val (_, gps, _) = installFactory()

        assertTrue(CarStartSession.onCarSessionStarted(app))
        DriveAutoBridge.carSessionStarted()
        idleMain()

        val hostedVm = CarStartSession.hostedViewModelForTest()
        assertNotNull(hostedVm)

        // Give GPS lock and pick a destination from the car (starts drive + computes route).
        gps.fixes.tryEmit(RawGpsFix(origin, accuracyMeters = 5f, hasHardwareSpeed = true))
        idleMain()
        val dest = place("Summit")
        assertTrue(DriveAutoBridge.dispatchSelectDestination(dest))
        idleMain()

        assertEquals(RecordingState.RECORDING, hostedVm!!.session.value.recordingState)
        assertEquals(dest, hostedVm.session.value.selectedDestination)
        assertEquals(1, hostedVm.session.value.routeOptions.size)

        // Driver opens Kudari on the phone mid-drive -> gets the exact same ViewModel.
        CarStartSession.onUiCreated()
        val handedVm = CarStartSession.viewModelFor(null)
        assertSame(hostedVm, handedVm)
        assertEquals(RecordingState.RECORDING, handedVm!!.session.value.recordingState)
        assertEquals(dest, handedVm.session.value.selectedDestination)

        // Unplugging the car afterwards does NOT stop the drive or release the ViewModel.
        DriveAutoBridge.carSessionEnded()
        CarStartSession.onCarSessionEnded(app)
        idleMain()

        assertEquals(RecordingState.RECORDING, handedVm.session.value.recordingState)
        assertSame(hostedVm, CarStartSession.hostedViewModelForTest())
    }

    @Test
    fun endingDriveWhileStillPluggedInKeepsHostedViewModelAlive() {
        preparePhoneReady()
        installFactory()

        assertTrue(CarStartSession.onCarSessionStarted(app))
        DriveAutoBridge.carSessionStarted()
        idleMain()

        val hostedVm = CarStartSession.hostedViewModelForTest()!!
        // Auto start and stop is on by default, so plugging in already starts the drive.
        assertEquals(RecordingState.RECORDING, hostedVm.session.value.recordingState)

        // Stop the drive while still plugged in.
        assertTrue(DriveAutoBridge.dispatchToggleDrive())
        idleMain()
        assertEquals(RecordingState.IDLE, hostedVm.session.value.recordingState)

        // Hosted ViewModel stays alive and the car still has phone-backed search/directions.
        assertSame(hostedVm, CarStartSession.hostedViewModelForTest())
        assertTrue(DriveAutoBridge.phoneDrivesCar())

        // Driver can start another drive on the same hosted ViewModel.
        assertTrue(DriveAutoBridge.dispatchToggleDrive())
        idleMain()
        assertEquals(RecordingState.RECORDING, hostedVm.session.value.recordingState)
    }

    @Test
    fun unpluggingCarHostedDriveWithPhoneNeverOpenedEndsSavesOnceAndReleases() {
        preparePhoneReady()
        val (_, gps, database) = installFactory()

        assertTrue(CarStartSession.onCarSessionStarted(app))
        DriveAutoBridge.carSessionStarted()
        idleMain()

        val hostedVm = CarStartSession.hostedViewModelForTest()!!
        // Auto-start-on-plug-in already started the drive; drive > 50m over > 10s so it saves.
        assertEquals(RecordingState.RECORDING, hostedVm.session.value.recordingState)

        val t0 = System.currentTimeMillis()
        gps.fixes.tryEmit(
            RawGpsFix(
                GeoPointData(lat = 30.3000, lng = -97.7500, speedMph = 30.0, timestampMs = t0),
                accuracyMeters = 5f,
                hasHardwareSpeed = true
            )
        )
        idleMain()

        // Advance Robolectric main looper 12 seconds so the 1 Hz trip clock reaches >= 10s.
        repeat(12) { sec ->
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            val lat = 30.3000 + (sec + 1) * 0.0002 // ~22m per second -> ~265m total
            gps.fixes.tryEmit(
                RawGpsFix(
                    GeoPointData(lat = lat, lng = -97.7500, speedMph = 30.0, timestampMs = t0 + (sec + 1) * 1000L),
                    accuracyMeters = 5f,
                    hasHardwareSpeed = true
                )
            )
            idleMain()
        }

        assertTrue(hostedVm.session.value.elapsedSeconds >= 10L)
        assertTrue(hostedVm.session.value.distanceMeters >= 50.0)

        // Unplug the car with the phone screen never opened.
        DriveAutoBridge.carSessionEnded()
        CarStartSession.onCarSessionEnded(app)
        idleMain()
        // Wait for TripRepository's Dispatchers.IO save and the main-thread disconnect cleanup.
        val deadlineMs = System.currentTimeMillis() + 5_000L
        while (CarStartSession.hostedViewModelForTest() != null && System.currentTimeMillis() < deadlineMs) {
            Thread.sleep(10L)
            idleMain()
        }

        assertEquals(RecordingState.IDLE, hostedVm.session.value.recordingState)
        assertFalse(hostedVm.session.value.savingTrip)
        assertNull(CarStartSession.hostedViewModelForTest())
        assertFalse(DriveAutoBridge.phoneDrivesCar())

        val savedTrips = runBlocking { database.localTripDao().getAllTrips() }
        assertEquals(1, savedTrips.size)
    }

    @Test
    fun bluetoothDriveSurvivesCarPlugInAndUnplugUntouched() {
        preparePhoneReady()
        var created = 0
        installFactory { created++ }

        // Bluetooth auto-start begins a drive before Android Auto connects.
        assertTrue(CarStartSession.begin(app, CarStartCue.BLUETOOTH))
        idleMain()
        val btVm = CarStartSession.hostedViewModelForTest()!!
        assertEquals(1, created)
        assertEquals(RecordingState.RECORDING, btVm.session.value.recordingState)

        // Car USB plugs in -> shares the same ViewModel (no second VM).
        assertTrue(CarStartSession.onCarSessionStarted(app))
        DriveAutoBridge.carSessionStarted()
        idleMain()
        assertEquals(1, created)

        // Car USB unplugs -> Bluetooth drive MUST keep recording untouched.
        DriveAutoBridge.carSessionEnded()
        CarStartSession.onCarSessionEnded(app)
        idleMain()

        assertEquals(RecordingState.RECORDING, btVm.session.value.recordingState)
        assertSame(btVm, CarStartSession.hostedViewModelForTest())
    }

    @Test
    fun missingLocationOrUnfinishedSetupMakesZeroViewModelsAndShowsSetupMessage() {
        var created = 0
        installFactory { created++ }

        // 1. Neither location permission nor first-run setup done.
        assertTrue(CarStartSession.needsPhoneSetup(app))
        assertFalse(CarStartSession.onCarSessionStarted(app))
        assertEquals(0, created)
        assertNull(CarStartSession.hostedViewModelForTest())
        CarStartSession.onCarSessionEnded(app)

        // 2. Location granted, but first-run setup not finished.
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertTrue(CarStartSession.needsPhoneSetup(app))
        assertFalse(CarStartSession.onCarSessionStarted(app))
        assertEquals(0, created)
        CarStartSession.onCarSessionEnded(app)

        // 3. First-run setup finished, but location permission missing.
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        ThemePreferencesStore(app).completeSetup(AppUiStyle.RALLY, ThemeColorSource.KUDARI)
        assertTrue(CarStartSession.needsPhoneSetup(app))
        assertFalse(CarStartSession.onCarSessionStarted(app))
        assertEquals(0, created)
        CarStartSession.onCarSessionEnded(app)

        // 4. Car templates show the plain setup message cleanly.
        val navTemplate = NavigationTemplate.Builder()
            .setActionStrip(
                ActionStrip.Builder()
                    .addAction(
                        Action.Builder()
                            .setTitle("Start")
                            .setIcon(
                                CarIcon.Builder(IconCompat.createWithResource(app, R.drawable.ic_auto_start))
                                    .setTint(CarColor.GREEN)
                                    .build()
                            )
                            .setOnClickListener {}
                            .build()
                    )
                    .build()
            )
            .setNavigationInfo(MessageInfo.Builder(CAR_SETUP_REQUIRED_MESSAGE).build())
            .build()
        val msgInfo = navTemplate.navigationInfo as MessageInfo
        assertEquals(CAR_SETUP_REQUIRED_MESSAGE, msgInfo.title!!.toString())

        val placesTemplate = CarPlacesScreen.buildTemplate(
            context = app,
            phoneAvailable = false,
            savedPlaces = CarSavedPlaces(),
            snap = AutoTelemetrySnapshot(),
            listLimit = 6,
            onDestinationPicked = {},
            onOpenSearch = {},
            unavailableMessage = CAR_SETUP_REQUIRED_MESSAGE
        ) as MessageTemplate
        assertEquals(CAR_SETUP_REQUIRED_MESSAGE, placesTemplate.message.toString())

        val searchTemplate = CarSearchScreen.buildTemplate(
            state = CarSearchUiState(),
            phoneAvailable = false,
            snap = AutoTelemetrySnapshot(),
            listLimit = 6,
            onQueryChanged = {},
            onQuerySubmitted = {},
            onDestinationPicked = {},
            unavailableMessage = CAR_SETUP_REQUIRED_MESSAGE
        ) as MessageTemplate
        assertEquals(CAR_SETUP_REQUIRED_MESSAGE, searchTemplate.message.toString())
    }

    @Test
    fun destinationPickedBeforeGpsLockRetriesRouteOnceOnFirstGoodFix() {
        preparePhoneReady()
        val (routing, gps, _) = installFactory()

        assertTrue(CarStartSession.onCarSessionStarted(app))
        DriveAutoBridge.carSessionStarted()
        idleMain()

        val vm = CarStartSession.hostedViewModelForTest()!!
        val dest = place("Canyon Overlook")

        // Pick destination before any GPS fix arrives -> "Waiting for GPS", no route request yet.
        assertTrue(DriveAutoBridge.dispatchSelectDestination(dest))
        idleMain()
        assertEquals("Waiting for GPS", vm.session.value.routeError)
        assertEquals(0, routing.fetchCalls)

        // Poor-accuracy fix (> 100m) does NOT count as a good GPS fix for the retry.
        gps.fixes.tryEmit(RawGpsFix(origin, accuracyMeters = 250f, hasHardwareSpeed = true))
        idleMain()
        assertEquals(0, routing.fetchCalls)

        // First good fix triggers the route retry right away ONCE.
        gps.fixes.tryEmit(RawGpsFix(origin, accuracyMeters = 8f, hasHardwareSpeed = true))
        idleMain()
        assertEquals(1, routing.fetchCalls)
        assertEquals(1, vm.session.value.routeOptions.size)
        assertNull(vm.session.value.routeError)

        // Subsequent good fixes do NOT re-trigger routing.
        gps.fixes.tryEmit(
            RawGpsFix(
                origin.copy(lat = 30.3005, timestampMs = origin.timestampMs + 1000L),
                accuracyMeters = 6f,
                hasHardwareSpeed = true
            )
        )
        idleMain()
        assertEquals(1, routing.fetchCalls)
    }

    @Test
    fun failedGpsRetryDoesNotLoopOnLaterFixes() {
        preparePhoneReady()
        val routing = FakeRouting().apply { failRoute = true }
        val (_, gps, _) = installFactory(routing = routing)

        assertTrue(CarStartSession.onCarSessionStarted(app))
        DriveAutoBridge.carSessionStarted()
        idleMain()

        val vm = CarStartSession.hostedViewModelForTest()!!
        assertTrue(DriveAutoBridge.dispatchSelectDestination(place("Ridge")))
        idleMain()
        assertEquals("Waiting for GPS", vm.session.value.routeError)
        assertEquals(0, routing.fetchCalls)

        // First good fix retries once (and fails).
        gps.fixes.tryEmit(RawGpsFix(origin, accuracyMeters = 8f, hasHardwareSpeed = true))
        idleMain()
        assertEquals(1, routing.fetchCalls)
        assertEquals("Can't get directions right now", vm.session.value.routeError)

        // More good fixes must NOT loop and retry again.
        gps.fixes.tryEmit(
            RawGpsFix(
                origin.copy(lat = 30.3005, timestampMs = origin.timestampMs + 1000L),
                accuracyMeters = 6f,
                hasHardwareSpeed = true
            )
        )
        idleMain()
        assertEquals(1, routing.fetchCalls)
    }

    @Test
    fun standaloneCarDriveBlocksHeadlessViewModelUntilStandaloneFinishes() {
        preparePhoneReady()
        var created = 0
        installFactory { created++ }

        // Standalone car drive is already recording: must NOT create a ViewModel or run two drives.
        DriveAutoBridge.setStandaloneDriveActive(true)
        assertFalse(CarStartSession.onCarSessionStarted(app))
        assertEquals(0, created)
        assertNull(CarStartSession.hostedViewModelForTest())

        // Once the standalone drive stops and saves, a headless ViewModel can take over.
        DriveAutoBridge.setStandaloneDriveActive(false)
        assertTrue(CarStartSession.ensureHostForActiveCar())
        idleMain()
        assertEquals(1, created)
        assertNotNull(CarStartSession.hostedViewModelForTest())
        assertTrue(DriveAutoBridge.phoneDrivesCar())
    }

    @Test
    fun unpluggingAfterPhoneOpenedClosedAndDriveEndedReleasesViewModel() {
        preparePhoneReady()
        installFactory()

        // 1a: plug in with Kudari closed -> open phone -> close phone -> end drive -> unplug.
        assertTrue(CarStartSession.onCarSessionStarted(app))
        DriveAutoBridge.carSessionStarted()
        idleMain()
        val hostedVm = CarStartSession.hostedViewModelForTest()!!
        assertEquals(RecordingState.RECORDING, hostedVm.session.value.recordingState)

        CarStartSession.onUiCreated()
        assertSame(hostedVm, CarStartSession.viewModelFor(null))
        CarStartSession.onUiDestroyed(recreating = false)
        idleMain()
        assertSame(hostedVm, CarStartSession.hostedViewModelForTest())

        // End the drive while still plugged in.
        assertTrue(DriveAutoBridge.dispatchToggleDrive())
        idleMain()
        assertEquals(RecordingState.IDLE, hostedVm.session.value.recordingState)
        assertSame(hostedVm, CarStartSession.hostedViewModelForTest())

        // Unplug with no screen attached and no drive running -> MUST release ViewModel.
        DriveAutoBridge.carSessionEnded()
        CarStartSession.onCarSessionEnded(app)
        idleMain()

        assertNull(CarStartSession.hostedViewModelForTest())
        assertFalse(DriveAutoBridge.phoneDrivesCar())
    }

    @Test
    fun unpluggingAfterBluetoothCueAndDriveEndedWhilePluggedInReleasesViewModel() {
        preparePhoneReady()
        LocalBackupPreferencesStore(app).setAutoDriveDetection(false)
        installFactory()

        // 1b: plug in -> Bluetooth cue arrives (hostedForCarAuto becomes false) -> end drive -> unplug.
        assertTrue(CarStartSession.onCarSessionStarted(app))
        DriveAutoBridge.carSessionStarted()
        idleMain()
        val hostedVm = CarStartSession.hostedViewModelForTest()!!
        assertEquals(RecordingState.IDLE, hostedVm.session.value.recordingState)

        assertTrue(CarStartSession.begin(app, CarStartCue.BLUETOOTH))
        idleMain()
        assertEquals(RecordingState.RECORDING, hostedVm.session.value.recordingState)

        // End the drive while still plugged in.
        assertTrue(DriveAutoBridge.dispatchToggleDrive())
        idleMain()
        assertEquals(RecordingState.IDLE, hostedVm.session.value.recordingState)
        assertSame(hostedVm, CarStartSession.hostedViewModelForTest())

        // Unplug with no screen attached and no drive running -> MUST release ViewModel.
        DriveAutoBridge.carSessionEnded()
        CarStartSession.onCarSessionEnded(app)
        idleMain()

        assertNull(CarStartSession.hostedViewModelForTest())
        assertFalse(DriveAutoBridge.phoneDrivesCar())
    }

    @Test
    fun quickReconnectBeforeSaveFinishesStillStopsTrackingServiceWhenNoNewDriveStarts() {
        preparePhoneReady()
        LocalBackupPreferencesStore(app).setAutoDriveDetection(false)
        // Holds database work while the gate is closed, so the save is certain to still be running.
        val gate = AtomicReference(CountDownLatch(0))
        val pool = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
        val (_, gps, _) = installFactory(
            databaseExecutor = { work ->
                val heldBy = gate.get()
                pool.execute {
                    heldBy.await(10, TimeUnit.SECONDS)
                    work.run()
                }
            }
        )

        assertTrue(CarStartSession.onCarSessionStarted(app))
        DriveAutoBridge.carSessionStarted()
        idleMain()
        val hostedVm = CarStartSession.hostedViewModelForTest()!!

        // Start a drive manually and drive > 50m over > 10s so stopAndSaveDrive enters savingTrip.
        assertTrue(DriveAutoBridge.dispatchToggleDrive())
        idleMain()
        assertEquals(RecordingState.RECORDING, hostedVm.session.value.recordingState)

        val t0 = System.currentTimeMillis()
        gps.fixes.tryEmit(
            RawGpsFix(
                GeoPointData(lat = 30.3000, lng = -97.7500, speedMph = 30.0, timestampMs = t0),
                accuracyMeters = 5f,
                hasHardwareSpeed = true
            )
        )
        idleMain()
        repeat(12) { sec ->
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            val lat = 30.3000 + (sec + 1) * 0.0002
            gps.fixes.tryEmit(
                RawGpsFix(
                    GeoPointData(lat = lat, lng = -97.7500, speedMph = 30.0, timestampMs = t0 + (sec + 1) * 1000L),
                    accuracyMeters = 5f,
                    hasHardwareSpeed = true
                )
            )
            idleMain()
        }

        // Drain any prior stopped-service intents.
        while (shadowOf(app).nextStoppedService != null) { /* drain */ }

        // Unplug -> starts saving the drive (savingTrip = true synchronously).
        val saveHeld = CountDownLatch(1)
        gate.set(saveHeld)
        DriveAutoBridge.carSessionEnded()
        CarStartSession.onCarSessionEnded(app)
        assertTrue(hostedVm.session.value.savingTrip)

        // Car reconnects BEFORE the save finishes, with auto-start turned off -> no new drive starts.
        assertTrue(CarStartSession.onCarSessionStarted(app))
        DriveAutoBridge.carSessionStarted()
        idleMain()
        assertEquals(RecordingState.IDLE, hostedVm.session.value.recordingState)

        // Let the save go through, wait for it to finish and let main-thread disconnectJob run.
        saveHeld.countDown()
        val deadlineMs = System.currentTimeMillis() + 5_000L
        while (hostedVm.session.value.savingTrip && System.currentTimeMillis() < deadlineMs) {
            Thread.sleep(10L)
            idleMain()
        }
        idleMain()

        assertFalse(hostedVm.session.value.savingTrip)
        assertSame(hostedVm, CarStartSession.hostedViewModelForTest())

        // DriveTrackingService MUST have been stopped even though the car reconnected mid-save.
        val stoppedClasses = mutableListOf<String>()
        while (true) {
            val intent = shadowOf(app).nextStoppedService ?: break
            intent.component?.className?.let { stoppedClasses += it }
        }
        assertTrue(
            "Expected DriveTrackingService to be stopped, got $stoppedClasses",
            stoppedClasses.contains(DriveTrackingService::class.java.name)
        )
    }
}
