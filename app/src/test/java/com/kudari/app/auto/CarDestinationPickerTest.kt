package com.kudari.app.auto

import android.content.Context
import android.os.Looper
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CarDestinationPickerTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val origin = GeoPointData(lat = 30.30, lng = -97.75, timestampMs = System.currentTimeMillis())

    private fun place(name: String, lat: Double, lng: Double, label: String? = null, distMeters: Double? = null) =
        DestinationSuggestion(
            displayName = "$name St, Austin, TX",
            shortName = name,
            lat = lat,
            lng = lng,
            distanceMeters = distMeters,
            label = label
        )

    private class FakeGps(context: Context) : GpsTelemetryManager(context) {
        val fixes = MutableSharedFlow<RawGpsFix>(extraBufferCapacity = 32)
        override fun observeLocationFixes(): Flow<RawGpsFix> = fixes
    }

    private class FakeRouting : TrafficAndRoutingService(null) {
        var gate: CompletableDeferred<Unit>? = null
        var failRoute = false
        var failRouteMessage = "HTTP 503 upstream timeout"
        var emptyRoute = false
        var searchResults: List<DestinationSuggestion> = emptyList()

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
        ): Result<List<RouteOption>> {
            gate?.await()
            if (failRoute) return Result.failure(IOException(failRouteMessage))
            if (emptyRoute) return Result.success(emptyList())
            val pts = listOf(GeoPointData(originLat, originLng), GeoPointData(destLat, destLng))
            return Result.success(
                listOf(
                    RouteOption(
                        id = "route_1",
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

    private var vmStore: ViewModelStore? = null
    private var db: KudariDatabase? = null

    @After
    fun tearDown() {
        vmStore?.clear()
        vmStore = null
        db?.close()
        db = null
        DriveAutoBridge.setStandaloneDriveActive(false)
        DriveAutoBridge.updateStandalone { AutoTelemetrySnapshot() }
    }

    private fun createViewModel(
        routing: FakeRouting = FakeRouting(),
        savedPlacesStore: SavedPlacesStore = SavedPlacesStore(context)
    ): Triple<com.kudari.app.ui.viewmodel.KudariViewModel, FakeGps, SavedPlacesStore> {
        val database = Room.inMemoryDatabaseBuilder(context, KudariDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        db = database
        val prefs = LocalBackupPreferencesStore(context)
        val gps = FakeGps(context)
        val store = ViewModelStore()
        vmStore = store
        val vm = ViewModelProvider(
            store,
            viewModelFactory {
                initializer {
                    com.kudari.app.ui.viewmodel.KudariViewModel(
                        tripRepository = TripRepository(context, database.localTripDao(), prefs),
                        localPrefsStore = prefs,
                        trafficService = routing,
                        gpsManager = gps,
                        currentUserId = null,
                        liveIncidentService = LiveTrafficIncidentService(apiKey = ""),
                        liveTrafficTimeService = LiveTrafficTimeService(apiKey = ""),
                        savedPlacesStore = savedPlacesStore
                    )
                }
            }
        )[com.kudari.app.ui.viewmodel.KudariViewModel::class.java]
        shadowOf(Looper.getMainLooper()).idle()
        return Triple(vm, gps, savedPlacesStore)
    }

    @Test
    fun quickPlacesShowsHomeThenFavoritesThenRecentsAndRespectsListLimit() {
        val home = place("100 Home", 30.31, -97.70)
        val fav1 = place("Office", 30.32, -97.71, label = "Work")
        val fav2 = place("Gym Club", 30.33, -97.72, label = "Gym")
        val fav3 = place("Coffee Roasters", 30.34, -97.73)
        val fav4 = place("Lookout", 30.35, -97.74)
        val rec1 = place("Taco Stand", 30.36, -97.75)
        val rec2 = place("Gas Stop", 30.37, -97.76)
        val rec3 = place("Park Trail", 30.38, -97.77)
        val saved = CarSavedPlaces(
            home = home,
            favorites = listOf(fav1, fav2, fav3, fav4),
            recents = listOf(fav1, rec1, rec2, rec3) // fav1 duplicate should not repeat
        )
        val snap = AutoTelemetrySnapshot(currentLocation = origin, useMetricUnits = false)

        val fullTemplate = CarPlacesScreen.buildTemplate(
            context = context,
            phoneAvailable = true,
            savedPlaces = saved,
            snap = snap,
            listLimit = 6,
            onDestinationPicked = {},
            onOpenSearch = {}
        ) as ListTemplate

        val titles6 = fullTemplate.singleList!!.items.map { (it as Row).title!!.toString() }
        // QuickPlaces.pick keeps 2 recent slots when many favorites exist: Home + 3 favs + 2 recents
        assertEquals(listOf("Home", "Work", "Gym", "Coffee Roasters", "Taco Stand", "Gas Stop"), titles6)

        // Smaller car list limit (e.g. 4 from ConstraintManager) is strictly respected
        val capped4 = CarPlacesScreen.buildTemplate(
            context = context,
            phoneAvailable = true,
            savedPlaces = saved,
            snap = snap,
            listLimit = 4,
            onDestinationPicked = {},
            onOpenSearch = {}
        ) as ListTemplate
        val titles4 = capped4.singleList!!.items.map { (it as Row).title!!.toString() }
        assertEquals(listOf("Home", "Work", "Taco Stand", "Gas Stop"), titles4)

        // Even listLimit = 1 never crashes QuickPlaces.pick
        val capped1 = CarPlacesScreen.buildTemplate(
            context = context,
            phoneAvailable = true,
            savedPlaces = saved,
            snap = snap,
            listLimit = 1,
            onDestinationPicked = {},
            onOpenSearch = {}
        ) as ListTemplate
        assertEquals(1, capped1.singleList!!.items.size)
        assertEquals("Home", (capped1.singleList!!.items.first() as Row).title!!.toString())
    }

    @Test
    fun phoneNotRunningShowsMessageAndDoesNotDispatch() {
        DriveAutoBridge.setStandaloneDriveActive(false)
        assertFalse(DriveAutoBridge.phoneDrivesCar())

        val placesTemplate = CarPlacesScreen.buildTemplate(
            context = context,
            phoneAvailable = false,
            savedPlaces = CarSavedPlaces(),
            snap = AutoTelemetrySnapshot(),
            listLimit = 6,
            onDestinationPicked = {},
            onOpenSearch = {}
        )
        assertTrue(placesTemplate is MessageTemplate)
        assertEquals(CAR_PHONE_REQUIRED_MESSAGE, (placesTemplate as MessageTemplate).message.toString())

        val searchTemplate = CarSearchScreen.buildTemplate(
            state = CarSearchUiState(),
            phoneAvailable = false,
            snap = AutoTelemetrySnapshot(),
            listLimit = 6,
            onQueryChanged = {},
            onQuerySubmitted = {},
            onDestinationPicked = {}
        )
        assertTrue(searchTemplate is MessageTemplate)
        assertEquals(CAR_PHONE_REQUIRED_MESSAGE, (searchTemplate as MessageTemplate).message.toString())

        assertFalse(DriveAutoBridge.dispatchSelectDestination(place("Lookout", 30.4, -97.7)))
        assertFalse(DriveAutoBridge.dispatchClearDestinationRoute())
    }

    @Test
    fun pickingDestinationStartsDriveWhenIdleAndKeepsRunningDriveWhenAlreadyRecording() {
        val routing = FakeRouting()
        val (vm, _, _) = createViewModel(routing = routing)
        val first = place("Summit", 30.40, -97.72)
        val second = place("Lake View", 30.45, -97.80)

        assertEquals(RecordingState.IDLE, vm.session.value.recordingState)
        assertTrue(DriveAutoBridge.phoneDrivesCar())

        // Picking while idle sets destination AND starts the drive
        assertTrue(DriveAutoBridge.dispatchSelectDestination(first))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(RecordingState.RECORDING, vm.session.value.recordingState)
        assertEquals(first, vm.session.value.selectedDestination)

        // Picking a second destination while already recording only changes the destination
        assertTrue(DriveAutoBridge.dispatchSelectDestination(second))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(RecordingState.RECORDING, vm.session.value.recordingState)
        assertEquals(second, vm.session.value.selectedDestination)

        // Clearing the route from the car ends the route without stopping the running drive
        assertTrue(DriveAutoBridge.dispatchClearDestinationRoute())
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(RecordingState.RECORDING, vm.session.value.recordingState)
        assertNull(vm.session.value.selectedDestination)
        assertTrue(vm.session.value.routeOptions.isEmpty())
    }

    @Test
    fun oldSearchNeverReplacesNewerSearchAndStatesAreReported() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val slowFirstGate = CompletableDeferred<Unit>()
        val queriesRequested = mutableListOf<Pair<String, Boolean>>()
        var online = true
        val states = mutableListOf<CarSearchUiState>()

        val controller = CarDestinationSearchController(
            scope = scope,
            debounceMs = 300L,
            searchProvider = { query, full ->
                queriesRequested += query to full
                when (query) {
                    "coffee" -> flow {
                        slowFirstGate.await()
                        emit(listOf(place("Old Coffee", 30.1, -97.1, distMeters = 1_000.0)))
                    }
                    "tacos" -> flow {
                        emit(listOf(place("New Tacos", 30.2, -97.2, distMeters = 500.0)))
                    }
                    "empty" -> flow { emit(emptyList()) }
                    else -> emptyFlow()
                }
            },
            isOnlineProvider = { online },
            isPhoneAvailable = { true },
            onStateChanged = { states += it }
        )

        // Typing rapidly debounces: "co" is cancelled before 300ms when "coffee" arrives
        controller.onQueryChanged("co")
        scope.advanceTimeBy(150L)
        scope.runCurrent()
        assertTrue(queriesRequested.isEmpty())

        controller.onQueryChanged("coffee")
        scope.advanceTimeBy(300L)
        scope.runCurrent()
        assertEquals(listOf("coffee" to false), queriesRequested)
        assertTrue(controller.state.loading)

        // Newer search starts and completes BEFORE slow "coffee" search finishes
        controller.onQuerySubmitted("tacos")
        scope.runCurrent()
        assertEquals(listOf("New Tacos"), controller.state.results.map { it.shortName })
        assertFalse(controller.state.loading)

        // Even if the older search's deferred completes afterwards, it never overwrites "tacos"
        slowFirstGate.complete(Unit)
        scope.advanceUntilIdle()
        assertEquals(listOf("New Tacos"), controller.state.results.map { it.shortName })

        // Nothing found while online
        online = true
        controller.onQuerySubmitted("empty")
        scope.advanceUntilIdle()
        assertTrue(controller.state.results.isEmpty())
        assertEquals(CAR_SEARCH_NOTHING_FOUND_MESSAGE, controller.state.message)

        // Offline message when no connection
        online = false
        controller.onQuerySubmitted("empty")
        scope.advanceUntilIdle()
        assertEquals(CAR_SEARCH_OFFLINE_MESSAGE, controller.state.message)
    }

    @Test
    fun searchTemplateShowsTitleAddressDistanceLoadingLimitAndEmptyStates() {
        val snap = AutoTelemetrySnapshot(currentLocation = origin, useMetricUnits = false)
        val places = listOf(
            place("Joe's Coffee", 30.31, -97.75, distMeters = 1_609.344),
            place("Central Market", 30.32, -97.75, distMeters = 3_218.688),
            place("Barton Springs", 30.33, -97.75, distMeters = 4_828.032)
        )

        // Loading state sets isLoading without an ItemList
        val loadingTemplate = CarSearchScreen.buildTemplate(
            state = CarSearchUiState(query = "coffee", loading = true),
            phoneAvailable = true,
            snap = snap,
            listLimit = 2,
            onQueryChanged = {},
            onQuerySubmitted = {},
            onDestinationPicked = {}
        ) as SearchTemplate
        assertTrue(loadingTemplate.isLoading)
        assertNull(loadingTemplate.itemList)

        // Results state caps to listLimit and shows title, address, and distance
        val resultsTemplate = CarSearchScreen.buildTemplate(
            state = CarSearchUiState(query = "coffee", loading = false, results = places),
            phoneAvailable = true,
            snap = snap,
            listLimit = 2,
            onQueryChanged = {},
            onQuerySubmitted = {},
            onDestinationPicked = {}
        ) as SearchTemplate
        assertFalse(resultsTemplate.isLoading)
        val rows = resultsTemplate.itemList!!.items.map { it as Row }
        assertEquals(2, rows.size)
        assertEquals("Joe's Coffee", rows[0].title!!.toString())
        assertEquals(listOf("Joe's Coffee St, Austin, TX", "1.00 mi"), rows[0].texts.map { it.toString() })

        // Offline message
        val offlineTemplate = CarSearchScreen.buildTemplate(
            state = CarSearchUiState(query = "coffee", loading = false, message = CAR_SEARCH_OFFLINE_MESSAGE),
            phoneAvailable = true,
            snap = snap,
            listLimit = 6,
            onQueryChanged = {},
            onQuerySubmitted = {},
            onDestinationPicked = {}
        ) as SearchTemplate
        assertEquals(CAR_SEARCH_OFFLINE_MESSAGE, offlineTemplate.itemList!!.noItemsMessage!!.toString())
    }

    @Test
    fun newDestinationMidDriveShowsLoadingCardWithoutEndingNavigationAndStopsOnError() {
        val dest = place("New Summit", 30.42, -97.70)
        // Right after picking a new destination during a drive, route & paceNote are empty while loading
        val loadingSnap = AutoTelemetrySnapshot(
            recordingState = RecordingState.RECORDING,
            selectedDestination = dest,
            activeRoute = null,
            paceNote = null,
            rerouting = false,
            routeLoading = true,
            routeError = null
        )

        assertTrue(CarTripBuilder.isRouteLoading(loadingSnap))
        assertTrue(CarTripBuilder.shouldGuide(loadingSnap, activelyNavigating = true))
        val loadingTrip = CarTripBuilder.buildTrip(context, loadingSnap)
        assertTrue(loadingTrip.isLoading)
        assertNull(CarTripBuilder.templateDestinationEstimate(loadingSnap))

        // NavigationTemplate with all 4 buttons (1 titled + 3 icon-only) + loading RoutingInfo builds cleanly
        val navTemplate = NavigationTemplate.Builder()
            .setActionStrip(
                ActionStrip.Builder()
                    .addAction(
                        Action.Builder()
                            .setTitle("Stop")
                            .setIcon(CarIcon.Builder(IconCompat.createWithResource(context, R.drawable.ic_auto_stop)).setTint(CarColor.RED).build())
                            .setOnClickListener {}
                            .build()
                    )
                    .addAction(
                        Action.Builder()
                            .setIcon(CarIcon.Builder(IconCompat.createWithResource(context, R.drawable.ic_auto_search)).build())
                            .setOnClickListener {}
                            .build()
                    )
                    .addAction(
                        Action.Builder()
                            .setIcon(CarIcon.Builder(IconCompat.createWithResource(context, R.drawable.ic_auto_recenter)).build())
                            .setOnClickListener {}
                            .build()
                    )
                    .addAction(
                        Action.Builder()
                            .setIcon(CarIcon.Builder(IconCompat.createWithResource(context, R.drawable.ic_auto_clear_route)).setTint(CarColor.RED).build())
                            .setOnClickListener {}
                            .build()
                    )
                    .build()
            )
            .setNavigationInfo(RoutingInfo.Builder().setLoading(true).build())
            .build()
        assertNotNull(navTemplate.navigationInfo)
        assertEquals(4, navTemplate.actionStrip!!.actions.size)

        // If routing fails, loading stops cleanly and guidance ends
        val errorSnap = loadingSnap.copy(routeLoading = false, routeError = "No drivable routes found.")
        assertFalse(CarTripBuilder.isRouteLoading(errorSnap))
        assertFalse(CarTripBuilder.shouldGuide(errorSnap, activelyNavigating = true))
    }

    @Test
    fun carSearchDoesNotModifyPhoneSearchBoxOrVoiceSearchState() {
        val fakeCoffee = place("Car Coffee", 30.35, -97.72, distMeters = 1_200.0)
        val routing = FakeRouting().apply { searchResults = listOf(fakeCoffee) }
        val (vm, _, savedStore) = createViewModel(routing = routing)
        savedStore.setHome(place("123 Home Rd", 30.31, -97.70))
        shadowOf(Looper.getMainLooper()).idle()

        vm.onDestinationQueryChanged("existing phone typing")
        shadowOf(Looper.getMainLooper()).idle()
        val beforeSuggestions = vm.session.value.destinationSuggestions
        val beforeSearching = vm.session.value.searchingDestinations
        val beforeVoice = vm.session.value.voiceSearch

        // Actually collect the car search flow so fake results flow through KudariViewModel
        val collected = mutableListOf<List<DestinationSuggestion>>()
        kotlinx.coroutines.runBlocking {
            DriveAutoBridge.searchDestinationsForCar("coffee", fullSearch = false).collect { batch ->
                collected += batch
            }
        }
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(collected.isNotEmpty())
        assertEquals(listOf("Car Coffee"), collected.last().map { it.shortName })
        assertEquals("existing phone typing", vm.session.value.destinationQuery)
        assertEquals(beforeSuggestions, vm.session.value.destinationSuggestions)
        assertEquals(beforeSearching, vm.session.value.searchingDestinations)
        assertEquals(beforeVoice, vm.session.value.voiceSearch)
    }

    @Test
    fun carDestinationPickReclaimsNavigationAfterHostHandoverButRoutineRefreshDoesNot() {
        val handover = CarNavigationHandover()
        var voiceSuppressed = false
        var starts = 0
        var ends = 0

        // Start navigating normally
        assertTrue(
            handover.syncGuiding(
                guiding = true,
                setVoiceSuppressed = { voiceSuppressed = it },
                startNavigation = { starts++; true },
                endNavigation = { ends++; true }
            )
        )
        assertTrue(handover.activelyNavigating)
        assertEquals(1, starts)

        // Another navigation app takes over
        handover.onHostStoppedNavigation { voiceSuppressed = it }
        assertFalse(handover.activelyNavigating)
        assertTrue(handover.navigationHandedOff)
        assertTrue(voiceSuppressed)

        // Routine route refresh while still guiding must NOT take navigation back
        assertFalse(
            handover.syncGuiding(
                guiding = true,
                setVoiceSuppressed = { voiceSuppressed = it },
                startNavigation = { starts++; true },
                endNavigation = { ends++; true }
            )
        )
        assertFalse(handover.activelyNavigating)
        assertTrue(handover.navigationHandedOff)
        assertTrue(voiceSuppressed)
        assertEquals(1, starts)

        // Picking a destination on the car clears handover, restores voice, and restarts navigation
        assertTrue(
            handover.onCarDestinationPicked(
                shouldGuide = true,
                setVoiceSuppressed = { voiceSuppressed = it },
                startNavigation = { starts++; true }
            )
        )
        assertTrue(handover.activelyNavigating)
        assertFalse(handover.navigationHandedOff)
        assertFalse(voiceSuppressed)
        assertEquals(2, starts)
        assertEquals(0, ends)
    }

    @Test
    fun phoneSearchErrorsAndTypingDoNotAffectCarRouteErrorAndRouteErrorsUsePlainText() {
        val routing = FakeRouting().apply {
            searchResults = emptyList()
            failRoute = true
            failRouteMessage = "HTTP 503 raw stack detail"
        }
        val (vm, gps, _) = createViewModel(routing = routing)
        val dest = place("Hill Country", 30.42, -97.80)

        // 1. Picking a destination with no GPS gives plain "Waiting for GPS"
        assertTrue(DriveAutoBridge.dispatchSelectDestination(dest))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Waiting for GPS", DriveAutoBridge.snapshot.value.routeError)
        assertFalse(CarTripBuilder.isRouteLoading(DriveAutoBridge.snapshot.value))

        // 2. Typing on the phone clears trafficError, but MUST NOT clear routeError or bring loading back
        vm.onDestinationQueryChanged("coffee")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Waiting for GPS", DriveAutoBridge.snapshot.value.routeError)
        assertFalse(CarTripBuilder.isRouteLoading(DriveAutoBridge.snapshot.value))

        // 3. Give GPS lock, then trigger a routing failure -> plain text, never raw exception message
        vm.onLocationPermissionResult(true)
        shadowOf(Looper.getMainLooper()).idle()
        gps.fixes.tryEmit(RawGpsFix(origin, accuracyMeters = 5f, hasHardwareSpeed = true))
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(DriveAutoBridge.dispatchSelectDestination(dest))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Can't get directions right now", DriveAutoBridge.snapshot.value.routeError)
        assertFalse(DriveAutoBridge.snapshot.value.routeError.orEmpty().contains("503"))

        // 4. Empty route list -> plain "No route found"
        routing.failRoute = false
        routing.emptyRoute = true
        assertTrue(DriveAutoBridge.dispatchSelectDestination(dest))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("No route found", DriveAutoBridge.snapshot.value.routeError)

        // 5. While a new route is loading, a phone place search returning nothing does NOT write car routeError
        val routeGate = CompletableDeferred<Unit>()
        routing.emptyRoute = false
        routing.gate = routeGate
        assertTrue(DriveAutoBridge.dispatchSelectDestination(place("Lake", 30.45, -97.82)))
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(DriveAutoBridge.snapshot.value.routeError)
        assertTrue(CarTripBuilder.isRouteLoading(DriveAutoBridge.snapshot.value))

        vm.onDestinationQueryChanged("zzzznowhere")
        vm.searchDestinations()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(vm.session.value.trafficError.orEmpty().contains("No nearby places found"))
        assertNull(DriveAutoBridge.snapshot.value.routeError)
        assertTrue(CarTripBuilder.isRouteLoading(DriveAutoBridge.snapshot.value))

        routeGate.complete(Unit)
        shadowOf(Looper.getMainLooper()).idle()

        // 6. Clearing destination or ending drive clears routeError
        routing.emptyRoute = true
        routing.gate = null
        assertTrue(DriveAutoBridge.dispatchSelectDestination(dest))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("No route found", DriveAutoBridge.snapshot.value.routeError)

        assertTrue(DriveAutoBridge.dispatchClearDestinationRoute())
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(vm.session.value.routeError)
        assertNull(DriveAutoBridge.snapshot.value.routeError)
    }
}
