package com.kudari.app.auto

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.car.app.CarContext
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.IncomingMapLinks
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
import com.kudari.app.navigation.MapLink
import com.kudari.app.tracking.CarStartSession
import com.kudari.app.ui.theme.AppUiStyle
import com.kudari.app.ui.theme.ThemeColorSource
import com.kudari.app.ui.theme.ThemePreferencesStore
import com.kudari.app.ui.viewmodel.KudariViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CarNavigateIntentTest {

    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

    private fun navIntent(uri: String?): Intent = Intent(CarContext.ACTION_NAVIGATE).apply {
        if (uri != null) data = Uri.parse(uri)
    }

    private fun place(name: String, displayName: String = "$name, Austin, TX", lat: Double = 30.39, lng: Double = -97.72) =
        DestinationSuggestion(
            displayName = displayName,
            shortName = name,
            lat = lat,
            lng = lng
        )

    private class FakeGps(context: Context) : GpsTelemetryManager(context) {
        val fixes = MutableSharedFlow<RawGpsFix>(extraBufferCapacity = 32)
        override fun observeLocationFixes(): Flow<RawGpsFix> = fixes
    }

    private class FakeRouting : TrafficAndRoutingService(null) {
        var searchResults: List<DestinationSuggestion> = emptyList()
        var lastFullSearch: Boolean? = null
        var lastQuery: String? = null
        var lastNearLat: Double? = null
        var lastNearLng: Double? = null
        var lastUserLat: Double? = null
        var lastUserLng: Double? = null

        override fun searchDestinationsProgressive(
            query: String,
            nearLat: Double?,
            nearLng: Double?,
            fullSearch: Boolean,
            onArea: ((com.kudari.app.data.AreaSearch.Match) -> Unit)?,
            userLat: Double?,
            userLng: Double?,
            viewRadiusMeters: Double?
        ): Flow<List<DestinationSuggestion>> = flow {
            lastQuery = query
            lastFullSearch = fullSearch
            lastNearLat = nearLat
            lastNearLng = nearLng
            lastUserLat = userLat
            lastUserLng = userLng
            emit(searchResults)
        }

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
        ): Result<List<RouteOption>> = Result.success(
            listOf(
                RouteOption(
                    id = "route_1",
                    name = "Fastest",
                    distanceMeters = 4_000.0,
                    durationSeconds = 240L,
                    trafficDelaySeconds = 0L,
                    congestionLevel = CongestionLevel.CLEAR,
                    points = listOf(GeoPointData(originLat, originLng), GeoPointData(destLat, destLng)),
                    recommended = true,
                    sourceLabel = "Test"
                )
            )
        )

        override suspend fun fetchNearbyOsmMarkers(lat: Double, lng: Double): Result<List<OsmRoadMarker>> =
            Result.success(emptyList())

        override suspend fun fetchNearbyMapPois(lat: Double, lng: Double): Result<List<MapPoiItem>> =
            Result.success(emptyList())
    }

    private var vmStore: ViewModelStore? = null
    private var db: KudariDatabase? = null

    @Before
    fun setUp() {
        CarStartSession.resetForTest()
        IncomingMapLinks.take()
        while (DriveAutoBridge.isCarSessionActive()) {
            DriveAutoBridge.carSessionEnded()
        }
        DriveAutoBridge.setStandaloneDriveActive(false)
        DriveAutoBridge.updateStandalone { AutoTelemetrySnapshot() }
    }

    @After
    fun tearDown() {
        CarStartSession.resetForTest()
        IncomingMapLinks.take()
        vmStore?.clear()
        vmStore = null
        db?.close()
        db = null
        while (DriveAutoBridge.isCarSessionActive()) {
            DriveAutoBridge.carSessionEnded()
        }
        DriveAutoBridge.setStandaloneDriveActive(false)
        DriveAutoBridge.updateStandalone { AutoTelemetrySnapshot() }
    }

    private fun createViewModelWithGps(routing: FakeRouting = FakeRouting()): Pair<KudariViewModel, FakeGps> {
        val database = Room.inMemoryDatabaseBuilder(app, KudariDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        db = database
        val prefs = LocalBackupPreferencesStore(app)
        val gps = FakeGps(app)
        val store = ViewModelStore().also { vmStore = it }
        val vm = ViewModelProvider(
            store,
            viewModelFactory {
                initializer {
                    KudariViewModel(
                        tripRepository = TripRepository(app, database.localTripDao(), prefs),
                        localPrefsStore = prefs,
                        trafficService = routing,
                        gpsManager = gps,
                        currentUserId = null,
                        liveIncidentService = LiveTrafficIncidentService(apiKey = ""),
                        liveTrafficTimeService = LiveTrafficTimeService(apiKey = ""),
                        savedPlacesStore = SavedPlacesStore(app)
                    )
                }
            }
        )[KudariViewModel::class.java]
        shadowOf(Looper.getMainLooper()).idle()
        return vm to gps
    }

    private fun createViewModel(routing: FakeRouting = FakeRouting()): KudariViewModel =
        createViewModelWithGps(routing).first

    @Test
    fun coordinatesLinkSetsDestinationStartsDriveAndIgnoresExtraParams() {
        val scope = TestScope(StandardTestDispatcher())
        val selected = mutableListOf<DestinationSuggestion>()
        val messages = mutableListOf<String>()
        val handler = CarNavigateIntentHandler(
            scope = scope,
            isPhoneReady = { true },
            needsPhoneSetup = { false },
            isStandaloneDriveActive = { false },
            hasActiveRoute = { false },
            searchProvider = { _, _, _, _ -> emptyFlow() },
            isOnlineProvider = { true },
            onSelectDestination = { selected += it },
            onOpenSearchResults = {},
            onShowMessage = { messages += it }
        )

        // Labeled coordinates with navigation + ignored params (mode, avoid, entry)
        assertTrue(
            handler.handleIntent(
                navIntent("geo:0,0?q=30.3912,-97.7201(Ebisu+Life+Store)&intent=navigation&mode=d&avoid=t&entry=v")
            )
        )
        assertEquals(1, selected.size)
        assertEquals("Ebisu Life Store", selected.first().shortName)
        assertEquals(30.3912, selected.first().lat, 1e-6)
        assertEquals(-97.7201, selected.first().lng, 1e-6)
        assertTrue(messages.isEmpty())

        // Plain coordinates with no label uses formatted coordinates
        assertTrue(handler.handleIntent(navIntent("geo:30.4000,-97.7500?intent=directions")))
        assertEquals(2, selected.size)
        assertEquals("30.40000, -97.75000", selected[1].shortName)
    }

    @Test
    fun wordsLinkUsesFullCarSearchAndPicksClearMatchFromFinalBatch() {
        val scope = TestScope(StandardTestDispatcher())
        val selected = mutableListOf<DestinationSuggestion>()
        val openedLists = mutableListOf<CarSearchUiState>()
        val messages = mutableListOf<String>()
        val requested = mutableListOf<Pair<String, Boolean>>()
        val exact = place("8557 Research Blvd", "8557 Research Blvd Ste 130, Austin TX 78758", 30.36, -97.72)
        val other = place("Research Blvd", "1000 Research Blvd, Austin TX", 30.35, -97.71)

        val handler = CarNavigateIntentHandler(
            scope = scope,
            isPhoneReady = { true },
            needsPhoneSetup = { false },
            isStandaloneDriveActive = { false },
            hasActiveRoute = { false },
            searchProvider = { q, full, _, _ ->
                requested += q to full
                flow {
                    // Progressive batches: MapLinkSearch.pick must inspect the FINAL batch.
                    emit(listOf(other))
                    emit(listOf(exact, other))
                }
            },
            isOnlineProvider = { true },
            onSelectDestination = { selected += it },
            onOpenSearchResults = { openedLists += it },
            onShowMessage = { messages += it }
        )

        assertTrue(handler.handleIntent(navIntent("geo:0,0?q=8557+Research+Blvd,+Austin&intent=navigation")))
        assertEquals(listOf(CAR_NAVIGATE_SEARCHING_MESSAGE), messages)
        scope.advanceUntilIdle()

        assertEquals(listOf("8557 Research Blvd, Austin" to true), requested)
        assertEquals(listOf(exact), selected)
        assertTrue(openedLists.isEmpty())
    }

    @Test
    fun unclearSearchOpensPrefilledSearchScreenAndHandlesOfflineAndNothingFound() {
        val scope = TestScope(StandardTestDispatcher())
        val selected = mutableListOf<DestinationSuggestion>()
        val opened = mutableListOf<CarSearchUiState>()
        var online = true
        val coffeeA = place("Joe's Coffee", "242 W 2nd St, Austin, TX", 30.265, -97.745)
        val coffeeB = place("Houndstooth Coffee", "401 Congress Ave, Austin, TX", 30.266, -97.743)

        val handler = CarNavigateIntentHandler(
            scope = scope,
            isPhoneReady = { true },
            needsPhoneSetup = { false },
            isStandaloneDriveActive = { false },
            hasActiveRoute = { false },
            searchProvider = { q, _, _, _ ->
                flow {
                    when (q) {
                        "coffee" -> emit(listOf(coffeeA, coffeeB))
                        else -> emit(emptyList())
                    }
                }
            },
            isOnlineProvider = { online },
            onSelectDestination = { selected += it },
            onOpenSearchResults = { opened += it },
            onShowMessage = {}
        )

        // Multiple results without a house number -> opens car search screen with words filled in & results listed
        assertTrue(handler.handleIntent(navIntent("geo:0,0?q=coffee")))
        scope.advanceUntilIdle()

        assertTrue(selected.isEmpty())
        assertEquals(1, opened.size)
        val listState = opened.first()
        assertEquals("coffee", listState.query)
        assertFalse(listState.loading)
        assertEquals(listOf(coffeeA, coffeeB), listState.results)
        assertNull(listState.message)

        // Verify SearchTemplate built from that state has initial search text & results listed
        val template = CarSearchScreen.buildTemplate(
            state = listState,
            phoneAvailable = true,
            snap = AutoTelemetrySnapshot(),
            listLimit = 6,
            onQueryChanged = {},
            onQuerySubmitted = {},
            onDestinationPicked = {},
            initialSearchText = listState.query,
            showKeyboardByDefault = false
        ) as SearchTemplate
        assertEquals("coffee", template.initialSearchText)
        assertFalse(template.isShowKeyboardByDefault)
        val rows = template.itemList!!.items.map { it as Row }
        assertEquals(listOf("Joe's Coffee", "Houndstooth Coffee"), rows.map { it.title!!.toString() })

        // Nothing found while online
        online = true
        assertTrue(handler.handleIntent(navIntent("geo:0,0?q=nowhereplace")))
        scope.advanceUntilIdle()
        assertEquals(CAR_SEARCH_NOTHING_FOUND_MESSAGE, opened.last().message)

        // Offline shows plain offline message
        online = false
        assertTrue(handler.handleIntent(navIntent("geo:0,0?q=nowhereplace")))
        scope.advanceUntilIdle()
        assertEquals(CAR_SEARCH_OFFLINE_MESSAGE, opened.last().message)
    }

    @Test
    fun addAStopKeepsActiveRouteAndShowsMessageOrNavigatesWhenNoRouteRunning() {
        val scope = TestScope(StandardTestDispatcher())
        val selected = mutableListOf<DestinationSuggestion>()
        val messages = mutableListOf<String>()
        var routeActive = true
        var searchCalls = 0

        val handler = CarNavigateIntentHandler(
            scope = scope,
            isPhoneReady = { true },
            needsPhoneSetup = { false },
            isStandaloneDriveActive = { false },
            hasActiveRoute = { routeActive },
            searchProvider = { _, _, _, _ ->
                searchCalls++
                flow { emit(listOf(place("Shell Gas", "100 Main St"))) }
            },
            isOnlineProvider = { true },
            onSelectDestination = { selected += it },
            onOpenSearchResults = {},
            onShowMessage = { messages += it }
        )

        // With a route already running: keep route, do NOT search/select, show plain message
        assertTrue(handler.handleIntent(navIntent("geo:0,0?q=gas+station&intent=add_a_stop")))
        scope.advanceUntilIdle()
        assertTrue(selected.isEmpty())
        assertEquals(0, searchCalls)
        assertEquals(listOf(CAR_ADD_STOP_UNSUPPORTED_MESSAGE), messages)

        // With no route running: treat add_a_stop as a normal destination
        routeActive = false
        assertTrue(handler.handleIntent(navIntent("geo:0,0?q=gas+station&intent=add_a_stop")))
        scope.advanceUntilIdle()
        assertEquals(1, searchCalls)
        assertEquals(1, selected.size)
        assertEquals("Shell Gas", selected.first().shortName)
    }

    @Test
    fun requestBeforeViewModelReadyRunsOnceWhenReadyAndDropsOnSessionDestroy() {
        val scope = TestScope(StandardTestDispatcher())
        var ready = false
        val selected = mutableListOf<DestinationSuggestion>()

        val handler = CarNavigateIntentHandler(
            scope = scope,
            isPhoneReady = { ready },
            needsPhoneSetup = { false },
            isStandaloneDriveActive = { false },
            hasActiveRoute = { false },
            searchProvider = { _, _, _, _ -> emptyFlow() },
            isOnlineProvider = { true },
            onSelectDestination = { selected += it },
            onOpenSearchResults = {},
            onShowMessage = {}
        )

        // Arrives before ViewModel is ready -> queued
        assertTrue(handler.handleIntent(navIntent("geo:30.39,-97.72")))
        assertTrue(handler.hasPendingRequestForTest())
        assertTrue(selected.isEmpty())

        // Ready fires -> executes ONCE
        ready = true
        handler.onPhoneReadyChanged()
        assertFalse(handler.hasPendingRequestForTest())
        assertEquals(1, selected.size)

        // Subsequent readiness callbacks NEVER run it a second time
        handler.onPhoneReadyChanged()
        handler.onPhoneReadyChanged()
        assertEquals(1, selected.size)

        // Queued request dropped when session ends
        ready = false
        assertTrue(handler.handleIntent(navIntent("geo:30.40,-97.73")))
        assertTrue(handler.hasPendingRequestForTest())
        handler.onSessionDestroyed()
        assertFalse(handler.hasPendingRequestForTest())
        ready = true
        handler.onPhoneReadyChanged()
        assertEquals(1, selected.size)
    }

    @Test
    fun newestRequestOrScreenPickWinsOverOlderPendingOrInFlightSearch() {
        val scope = TestScope(StandardTestDispatcher())
        var ready = false
        val selected = mutableListOf<DestinationSuggestion>()
        val slowFirstGate = CompletableDeferred<Unit>()
        val slowPlace = place("Slow Diner")
        val fastPlace = place("Fast Tacos")

        val handler = CarNavigateIntentHandler(
            scope = scope,
            isPhoneReady = { ready },
            needsPhoneSetup = { false },
            isStandaloneDriveActive = { false },
            hasActiveRoute = { false },
            searchProvider = { q, _, _, _ ->
                when (q) {
                    "slow diner" -> flow {
                        slowFirstGate.await()
                        emit(listOf(slowPlace))
                    }
                    "fast tacos" -> flow { emit(listOf(fastPlace)) }
                    else -> emptyFlow()
                }
            },
            isOnlineProvider = { true },
            onSelectDestination = { selected += it },
            onOpenSearchResults = {},
            onShowMessage = {}
        )

        // 1. Two requests before ViewModel ready -> only the newest runs
        assertTrue(handler.handleIntent(navIntent("geo:30.10,-97.10")))
        assertTrue(handler.handleIntent(navIntent("geo:30.20,-97.20")))
        ready = true
        handler.onPhoneReadyChanged()
        assertEquals(1, selected.size)
        assertEquals(30.20, selected.first().lat, 1e-6)

        // 2. Newer intent arrives while a search is running -> newest wins
        assertTrue(handler.handleIntent(navIntent("geo:0,0?q=slow+diner")))
        scope.advanceUntilIdle()
        assertTrue(handler.handleIntent(navIntent("geo:0,0?q=fast+tacos")))
        scope.advanceUntilIdle()
        slowFirstGate.complete(Unit)
        scope.advanceUntilIdle()
        assertEquals(2, selected.size)
        assertEquals(fastPlace, selected.last())

        // 3. Manual pick on screen arrives while a search is running -> cancels search
        val gate2 = CompletableDeferred<Unit>()
        val handler2 = CarNavigateIntentHandler(
            scope = scope,
            isPhoneReady = { true },
            needsPhoneSetup = { false },
            isStandaloneDriveActive = { false },
            hasActiveRoute = { false },
            searchProvider = { _, _, _, _ ->
                flow {
                    gate2.await()
                    emit(listOf(slowPlace))
                }
            },
            isOnlineProvider = { true },
            onSelectDestination = { selected += it },
            onOpenSearchResults = {},
            onShowMessage = {}
        )
        assertTrue(handler2.handleIntent(navIntent("geo:0,0?q=slow+diner")))
        scope.advanceUntilIdle()
        handler2.onManualDestinationPicked()
        gate2.complete(Unit)
        scope.advanceUntilIdle()
        assertEquals(2, selected.size)
    }

    @Test
    fun badEmptyAndUnknownIntentsDoNothingAndSetupOrStandaloneShowsPlainMessage() {
        val scope = TestScope(StandardTestDispatcher())
        val selected = mutableListOf<DestinationSuggestion>()
        val opened = mutableListOf<CarSearchUiState>()
        val messages = mutableListOf<String>()
        var setupMissing = false
        var standalone = false

        val handler = CarNavigateIntentHandler(
            scope = scope,
            isPhoneReady = { !setupMissing && !standalone },
            needsPhoneSetup = { setupMissing },
            isStandaloneDriveActive = { standalone },
            hasActiveRoute = { false },
            searchProvider = { _, _, _, _ -> emptyFlow() },
            isOnlineProvider = { true },
            onSelectDestination = { selected += it },
            onOpenSearchResults = { opened += it },
            onShowMessage = { messages += it }
        )

        // Bad, empty, null, and unknown intents are all ignored quietly
        assertFalse(handler.handleIntent(null))
        assertFalse(handler.handleIntent(Intent(Intent.ACTION_MAIN)))
        assertFalse(handler.handleIntent(Intent(Intent.ACTION_VIEW, Uri.parse("geo:30.39,-97.72"))))
        assertFalse(handler.handleIntent(navIntent(null)))
        assertFalse(handler.handleIntent(navIntent("")))
        assertFalse(handler.handleIntent(navIntent("geo:0,0")))
        assertFalse(handler.handleIntent(navIntent("geo:0,0?q=")))
        assertFalse(handler.handleIntent(navIntent("geo:95,10")))
        assertFalse(handler.handleIntent(navIntent("https://example.com/?q=coffee")))
        assertTrue(selected.isEmpty())
        assertTrue(opened.isEmpty())
        assertTrue(messages.isEmpty())

        // Missing setup/location shows setup message
        setupMissing = true
        assertTrue(handler.handleIntent(navIntent("geo:30.39,-97.72")))
        assertEquals(listOf(CAR_SETUP_REQUIRED_MESSAGE), messages)
        assertTrue(selected.isEmpty())

        // Standalone car drive active shows phone-required message without stopping standalone drive
        setupMissing = false
        standalone = true
        assertTrue(handler.handleIntent(navIntent("geo:30.39,-97.72")))
        assertEquals(listOf(CAR_SETUP_REQUIRED_MESSAGE, CAR_PHONE_REQUIRED_MESSAGE), messages)
        assertTrue(standalone)
        assertTrue(selected.isEmpty())
    }

    @Test
    fun wordsIntentViaViewModelLeavesPhoneSearchBoxUnchanged() {
        val coffeeA = place("Joe's Coffee", "242 W 2nd St, Austin, TX", 30.265, -97.745)
        val coffeeB = place("Houndstooth Coffee", "401 Congress Ave, Austin, TX", 30.266, -97.743)
        val fakeRoast = place("Car Roast", "123 Roast Rd, Austin, TX", 30.38, -97.74)
        val routing = FakeRouting().apply { searchResults = listOf(coffeeA, coffeeB) }
        val vm = createViewModel(routing = routing)

        // Phone user is typing something else in the phone search box
        vm.onDestinationQueryChanged("existing phone typing")
        shadowOf(Looper.getMainLooper()).idle()
        val beforeSuggestions = vm.session.value.destinationSuggestions
        val beforeSearching = vm.session.value.searchingDestinations
        val beforeVoice = vm.session.value.voiceSearch

        val opened = mutableListOf<CarSearchUiState>()
        val scope = TestScope(StandardTestDispatcher())
        val handler = CarNavigateIntentHandler(
            scope = scope,
            isPhoneReady = { DriveAutoBridge.phoneDrivesCar() },
            needsPhoneSetup = { false },
            isStandaloneDriveActive = { false },
            hasActiveRoute = { false },
            searchProvider = { q, full, nearLat, nearLng ->
                DriveAutoBridge.searchDestinationsForCar(q, full, nearLat, nearLng)
            },
            isOnlineProvider = { DriveAutoBridge.isOnlineForCarSearch() },
            onSelectDestination = { DriveAutoBridge.dispatchSelectDestination(it) },
            onOpenSearchResults = { opened += it },
            onShowMessage = {}
        )

        // 1. Ambiguous words search opens car list without modifying phone search box or voice search
        assertTrue(handler.handleIntent(navIntent("geo:0,0?q=coffee")))
        scope.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(true, routing.lastFullSearch)
        assertEquals("coffee", routing.lastQuery)
        assertEquals(1, opened.size)
        assertEquals(listOf(coffeeA, coffeeB), opened.first().results)
        assertEquals("existing phone typing", vm.session.value.destinationQuery)
        assertEquals(beforeSuggestions, vm.session.value.destinationSuggestions)
        assertEquals(beforeSearching, vm.session.value.searchingDestinations)
        assertEquals(beforeVoice, vm.session.value.voiceSearch)

        // 2. Clear words match picks the destination and starts recording without touching voice search
        routing.searchResults = listOf(fakeRoast)
        assertTrue(handler.handleIntent(navIntent("geo:0,0?q=car+roast")))
        scope.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(true, routing.lastFullSearch)
        assertEquals("car roast", routing.lastQuery)
        assertEquals(fakeRoast, vm.session.value.selectedDestination)
        assertEquals(RecordingState.RECORDING, vm.session.value.recordingState)
        assertEquals(beforeVoice, vm.session.value.voiceSearch)
    }

    @Test
    fun wordsLinkWithSpotUsesSpotAsSearchCenterWhileKeepingCarLocationForDistances() {
        val starbucks = place("Starbucks", "500 Congress Ave, Austin, TX", 30.201, -97.701)
        val routing = FakeRouting().apply { searchResults = listOf(starbucks) }
        val (vm, gps) = createViewModelWithGps(routing = routing)
        vm.onLocationPermissionResult(true)
        shadowOf(Looper.getMainLooper()).idle()

        // Car is at (30.30, -97.75); the link asks for Starbucks near (30.20, -97.70)
        gps.fixes.tryEmit(
            RawGpsFix(
                GeoPointData(lat = 30.30, lng = -97.75, timestampMs = System.currentTimeMillis()),
                accuracyMeters = 5f,
                hasHardwareSpeed = true
            )
        )
        shadowOf(Looper.getMainLooper()).idle()

        val scope = TestScope(StandardTestDispatcher())
        val handler = CarNavigateIntentHandler(
            scope = scope,
            isPhoneReady = { DriveAutoBridge.phoneDrivesCar() },
            needsPhoneSetup = { false },
            isStandaloneDriveActive = { false },
            hasActiveRoute = { false },
            searchProvider = { q, full, nearLat, nearLng ->
                DriveAutoBridge.searchDestinationsForCar(q, full, nearLat, nearLng)
            },
            isOnlineProvider = { DriveAutoBridge.isOnlineForCarSearch() },
            onSelectDestination = { DriveAutoBridge.dispatchSelectDestination(it) },
            onOpenSearchResults = {},
            onShowMessage = {}
        )

        assertTrue(handler.handleIntent(navIntent("geo:30.20,-97.70?q=Starbucks")))
        scope.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        // Search center is the link's spot, while userLat/userLng stay the car's location for distances
        assertEquals(30.20, routing.lastNearLat!!, 1e-6)
        assertEquals(-97.70, routing.lastNearLng!!, 1e-6)
        assertEquals(30.30, routing.lastUserLat!!, 1e-6)
        assertEquals(-97.75, routing.lastUserLng!!, 1e-6)

        // Normal car search (without link spot) still searches around the car
        kotlinx.coroutines.runBlocking {
            DriveAutoBridge.searchDestinationsForCar("Starbucks", fullSearch = false).collect {}
        }
        assertEquals(30.30, routing.lastNearLat!!, 1e-6)
        assertEquals(-97.75, routing.lastNearLng!!, 1e-6)
        assertEquals(30.30, routing.lastUserLat!!, 1e-6)
        assertEquals(-97.75, routing.lastUserLng!!, 1e-6)
    }

    @Test
    fun carSearchScreenKeepsInitialSearchTextAndKeyboardSettingFixedAcrossRefreshes() {
        val coffeeA = place("Joe's Coffee", "242 W 2nd St, Austin, TX", 30.265, -97.745)
        val routing = FakeRouting().apply { searchResults = listOf(coffeeA) }
        createViewModel(routing = routing)

        val session = KudariCarSession()
        val attachMethod = android.content.ContextWrapper::class.java
            .getDeclaredMethod("attachBaseContext", Context::class.java)
        attachMethod.isAccessible = true
        attachMethod.invoke(session.carContext, app)

        val noOpDone = object : androidx.car.app.OnDoneCallback {}

        // 1. Opened empty for typing: initialSearchText stays null and keyboard stays enabled even after results arrive
        val typingScreen = CarSearchScreen(
            carContext = session.carContext,
            onDestinationPicked = {}
        )
        val initialTemplate = typingScreen.onGetTemplate() as SearchTemplate
        assertNull(initialTemplate.initialSearchText)
        assertTrue(initialTemplate.isShowKeyboardByDefault)

        // Driver submits a query and results arrive -> refresh MUST NOT set initialSearchText or hide keyboard
        initialTemplate.searchCallbackDelegate.sendSearchSubmitted("coffee", noOpDone)
        shadowOf(Looper.getMainLooper()).idle()
        val refreshedTemplate = typingScreen.onGetTemplate() as SearchTemplate
        assertNull(refreshedTemplate.initialSearchText)
        assertTrue(refreshedTemplate.isShowKeyboardByDefault)
        assertEquals(1, refreshedTemplate.itemList!!.items.size)

        // 2. Opened prefilled from a voice/app intent: keeps initialSearchText and keyboard=false across refreshes
        val prefilledScreen = CarSearchScreen(
            carContext = session.carContext,
            onDestinationPicked = {},
            initialState = CarSearchUiState(query = "coffee", loading = false, results = listOf(coffeeA))
        )
        val prefilledFirst = prefilledScreen.onGetTemplate() as SearchTemplate
        assertEquals("coffee", prefilledFirst.initialSearchText)
        assertFalse(prefilledFirst.isShowKeyboardByDefault)

        prefilledFirst.searchCallbackDelegate.sendSearchSubmitted("tacos", noOpDone)
        shadowOf(Looper.getMainLooper()).idle()
        val prefilledAfter = prefilledScreen.onGetTemplate() as SearchTemplate
        assertEquals("coffee", prefilledAfter.initialSearchText)
        assertFalse(prefilledAfter.isShowKeyboardByDefault)
    }

    @Test
    fun kudariCarSessionHandlesNavigateIntentInOnCreateScreenAndOnNewIntent() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        ThemePreferencesStore(app).completeSetup(AppUiStyle.RALLY, ThemeColorSource.KUDARI)
        val vm = createViewModel()

        val session = KudariCarSession()
        // Attach the Robolectric Application as base context on Session's CarContext so onCreateScreen runs.
        val attachMethod = android.content.ContextWrapper::class.java
            .getDeclaredMethod("attachBaseContext", Context::class.java)
        attachMethod.isAccessible = true
        attachMethod.invoke(session.carContext, app)

        // 1. Navigate intent delivered in onCreateScreen
        session.onCreateScreen(navIntent("geo:0,0?q=30.3912,-97.7201(First+Stop)"))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("First Stop", vm.session.value.selectedDestination?.shortName)
        assertEquals(RecordingState.RECORDING, vm.session.value.recordingState)

        // 2. Second navigate intent delivered in onNewIntent replaces destination cleanly
        session.onNewIntent(navIntent("geo:0,0?q=30.4200,-97.7800(Second+Stop)"))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Second Stop", vm.session.value.selectedDestination?.shortName)
        assertEquals(RecordingState.RECORDING, vm.session.value.recordingState)

        // 3. Unknown intent in onNewIntent is ignored quietly without clearing destination
        session.onNewIntent(Intent(Intent.ACTION_MAIN))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Second Stop", vm.session.value.selectedDestination?.shortName)

        session.onDestroy(session)
    }

    @Test
    fun phoneStillAcceptsOldViewLinksAndAlsoAcceptsCarNavigateAction() {
        // Old ACTION_VIEW geo: link
        IncomingMapLinks.offer(Intent(Intent.ACTION_VIEW, Uri.parse("geo:30.3912,-97.7201")))
        assertEquals(MapLink.Coordinates(30.3912, -97.7201), IncomingMapLinks.take())
        assertNull(IncomingMapLinks.take())

        // Old ACTION_VIEW google.navigation: link
        IncomingMapLinks.offer(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=8557+Research+Blvd&mode=d")))
        assertEquals(MapLink.Search("8557 Research Blvd"), IncomingMapLinks.take())

        // New CarContext.ACTION_NAVIGATE geo: link accepted by phone fallback too
        IncomingMapLinks.offer(Intent(CarContext.ACTION_NAVIGATE, Uri.parse("geo:0,0?q=Barton+Springs")))
        assertEquals(MapLink.Search("Barton Springs"), IncomingMapLinks.take())

        // Unrelated action and non-map scheme still ignored
        IncomingMapLinks.offer(Intent(Intent.ACTION_SEND, Uri.parse("geo:30.39,-97.72")))
        assertNull(IncomingMapLinks.take())
        IncomingMapLinks.offer(Intent(CarContext.ACTION_NAVIGATE, Uri.parse("https://example.com")))
        assertNull(IncomingMapLinks.take())

        // Manifest registers MainActivity for androidx.car.app.action.NAVIGATE + geo:
        val resolved = app.packageManager.queryIntentActivities(
            Intent(CarContext.ACTION_NAVIGATE, Uri.parse("geo:30.39,-97.72")),
            0
        )
        assertTrue(
            "Expected MainActivity to resolve androidx.car.app.action.NAVIGATE geo: intent",
            resolved.any { it.activityInfo.name.endsWith("MainActivity") }
        )
    }
}
