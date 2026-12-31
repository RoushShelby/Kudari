package com.kudari.app.ui.viewmodel

import android.content.Context
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.auto.DriveAutoBridge
import com.kudari.app.data.GpsTelemetryManager
import com.kudari.app.data.KudariDatabase
import com.kudari.app.data.LiveTrafficIncidentService
import com.kudari.app.data.LiveTrafficTime
import com.kudari.app.data.LiveTrafficTimeService
import com.kudari.app.data.LocalBackupPreferencesStore
import com.kudari.app.data.RawGpsFix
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException

/** Whole drives through the real view model, with made-up GPS and routes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DriveFlowTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, KudariDatabase::class.java)
        .allowMainThreadQueries().build()
    private val prefs = LocalBackupPreferencesStore(context)

    private class FakeGps(context: Context) : GpsTelemetryManager(context) {
        val fixes = MutableSharedFlow<RawGpsFix>(extraBufferCapacity = 64)
        override fun observeLocationFixes(): Flow<RawGpsFix> = fixes
    }

    /** Answers with a straight road north, then across to the destination. */
    private class FakeRoutes : TrafficAndRoutingService(null) {
        var offline = false
        val askedForTolls = mutableListOf<Boolean>()

        override suspend fun fetchBestRoutes(
            originLat: Double, originLng: Double, destLat: Double, destLng: Double,
            activeReports: List<RoadReport>, viaPoints: List<GeoPointData>, avoidTolls: Boolean,
            liveIncidents: List<OsmRoadMarker>,
            liveTrafficTime: (suspend (slot: Int, points: List<GeoPointData>, freeFlowSeconds: Long) -> LiveTrafficTime?)?,
            originHeading: Int?
        ): Result<List<RouteOption>> {
            askedForTolls += avoidTolls
            if (offline) return Result.failure(IOException("offline"))
            // Without tolls it is another road.
            val lng = if (avoidTolls) originLng - 0.02 else originLng
            val points = listOf(
                GeoPointData(originLat, originLng), GeoPointData(originLat, lng),
                GeoPointData(destLat, lng), GeoPointData(destLat, destLng)
            )
            val meters = points.zipWithNext { a, b -> GpsTelemetryManager.haversineMeters(a.lat, a.lng, b.lat, b.lng) }.sum()
            return Result.success(
                listOf(
                    RouteOption(
                        id = "osrm_0", name = "Test", distanceMeters = meters, durationSeconds = (meters / 20).toLong(),
                        trafficDelaySeconds = 0, congestionLevel = CongestionLevel.entries.first(),
                        points = points, recommended = true, sourceLabel = "Test"
                    )
                )
            )
        }

        override suspend fun fetchNearbyOsmMarkers(lat: Double, lng: Double): Result<List<OsmRoadMarker>> = Result.success(emptyList())
        override suspend fun fetchNearbyMapPois(lat: Double, lng: Double): Result<List<MapPoiItem>> = Result.success(emptyList())
    }

    private val gps = FakeGps(context)
    private val routes = FakeRoutes()
    private val store = ViewModelStore()
    private val vm = ViewModelProvider(
        store,
        viewModelFactory {
            initializer {
                KudariViewModel(
                    tripRepository = TripRepository(context, db.localTripDao(), prefs),
                    localPrefsStore = prefs,
                    trafficService = routes,
                    gpsManager = gps,
                    currentUserId = null,
                    liveIncidentService = LiveTrafficIncidentService(apiKey = ""),
                    liveTrafficTimeService = LiveTrafficTimeService(apiKey = "")
                )
            }
        }
    )[KudariViewModel::class.java]

    private val north = DestinationSuggestion(displayName = "North", shortName = "North", lat = 30.1, lng = -97.0)
    private val east = DestinationSuggestion(displayName = "East", shortName = "East", lat = 30.05, lng = -96.9)
    private var clock = System.currentTimeMillis()

    @After fun close() {
        store.clear()
        db.close()
    }

    private fun waitFor(what: String, done: () -> Boolean) {
        repeat(500) {
            shadowOf(Looper.getMainLooper()).idle()
            if (done()) return
            Thread.sleep(10)
        }
        throw AssertionError("Never happened: $what")
    }

    private fun drive(lat: Double, mph: Double = 45.0, seconds: Long = 1) {
        clock += seconds * 1_000
        gps.fixes.tryEmit(
            RawGpsFix(GeoPointData(lat, -97.0, speedMph = mph, bearing = 1f, timestampMs = clock), 5f, hasHardwareSpeed = true)
        )
        waitFor("a fix at $lat") { vm.session.value.currentLocation?.lat == lat }
    }

    private fun startDriveTo(place: DestinationSuggestion) {
        vm.onLocationPermissionResult(true)
        shadowOf(Looper.getMainLooper()).idle()
        drive(30.0)
        vm.selectDestination(place)
        waitFor("a route") { vm.session.value.routeOptions.isNotEmpty() }
        vm.startDrive()
        drive(30.0002)
        drive(30.0004)
    }

    private fun shownRouteEnd() = vm.session.value.routeOptions.firstOrNull()?.points?.last()?.let { it.lat to it.lng }

    @Test fun directionsMissedForLackOfSignalAreAskedForAgain() {
        startDriveTo(north)
        routes.offline = true
        vm.selectDestination(east)
        waitFor("the error") { vm.session.value.trafficError != null }
        assertEquals("Couldn't get directions to East. Trying again.", vm.session.value.statusMessage)
        routes.offline = false
        val asked = routes.askedForTolls.size
        repeat(12) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1)) }
        waitFor("the route") { shownRouteEnd() == 30.05 to -96.9 }
        // Once it is there, nothing keeps asking.
        repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1)) }
        assertEquals(asked + 1, routes.askedForTolls.size)
    }

    @Test fun aNewPlaceMidDriveReplacesTheRoute() {
        startDriveTo(north)
        assertEquals(30.1 to -97.0, shownRouteEnd())
        vm.selectDestination(east)
        waitFor("the new route") { !vm.session.value.trafficLoading && vm.session.value.routeOptions.isNotEmpty() }
        assertEquals(30.05 to -96.9, shownRouteEnd())
        // And the minute refresh keeps that one.
        drive(30.0006)
        val asked = routes.askedForTolls.size
        vm.refreshTrafficNow()
        waitFor("a refresh") { routes.askedForTolls.size > asked && !vm.session.value.trafficLoading }
        assertEquals(30.05 to -96.9, shownRouteEnd())
    }

    @Test fun theOldRouteIsNotFollowedWhenTheNewOneCannotLoad() {
        startDriveTo(north)
        routes.offline = true
        vm.selectDestination(east)
        waitFor("the error") { vm.session.value.trafficError != null }
        drive(30.0006)
        assertNull(shownRouteEnd())
        assertNull(vm.session.value.paceNote)
    }

    /** Up to the end of the route to [north], then slowly in. */
    private fun arriveAtNorth() {
        startDriveTo(north)
        for (i in 1..9) drive(30.0 + i * 0.01)
        drive(30.0999, mph = 8.0)
    }

    @Test fun lookingForParkingDoesNotReroute() {
        arriveAtNorth()
        val asked = routes.askedForTolls.size
        // Around the back of the building, well past the end of the route.
        for (i in 1..8) drive(30.1 + i * 0.0002, mph = 9.0)
        assertEquals(asked, routes.askedForTolls.size)
        assertFalse(vm.session.value.rerouting)
        assertFalse(vm.session.value.paceNote?.offRoute == true)
        assertEquals(north, vm.session.value.selectedDestination)
    }

    @Test fun drivingPastTheDestinationStillReroutes() {
        startDriveTo(north)
        for (i in 1..9) drive(30.0 + i * 0.01)
        drive(30.0999)
        val asked = routes.askedForTolls.size
        for (i in 1..6) drive(30.1 + i * 0.0006)
        waitFor("a reroute") { routes.askedForTolls.size > asked }
    }

    @Test fun drivingOffAfterParkingEndsTheDirectionsButNotTheDrive() {
        arriveAtNorth()
        drive(30.1002, mph = 0.0)
        drive(30.10021, mph = 0.0, seconds = 130)
        for (i in 1..4) drive(30.1002 + i * 0.001, mph = 30.0)
        assertNull(vm.session.value.selectedDestination)
        assertTrue(vm.session.value.routeOptions.isEmpty())
        assertEquals("Directions to North ended.", vm.session.value.statusMessage)
        assertEquals(RecordingState.RECORDING, vm.session.value.recordingState)
    }

    @Test fun avoidingTollsMidDriveReplacesTheRoute() {
        startDriveTo(north)
        vm.updatePreferences { it.copy(avoidTolls = true) }
        waitFor("the toll-free route") { routes.askedForTolls.last() && !vm.session.value.trafficLoading }
        assertTrue(vm.session.value.routeOptions.first().points.any { it.lng < -97.01 })
        vm.updatePreferences { it.copy(avoidTolls = false) }
    }

    @Test fun stopTwiceSavesOnceAndAQuickStartStays() {
        startDriveTo(north)
        vm.stopAndSaveDrive()
        assertEquals(RecordingState.IDLE, vm.session.value.recordingState)
        vm.stopAndSaveDrive()
        vm.startDrive()
        waitFor("the first drive to be dealt with") { !vm.session.value.savingTrip }
        assertEquals(RecordingState.RECORDING, vm.session.value.recordingState)
        assertNull(vm.session.value.lastSavedTrip)
    }

    private fun pass(seconds: Int) = repeat(seconds) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1)) }

    @Test fun aRouteLeftOpenInTheBackgroundIsNotRefreshed() {
        vm.onLocationPermissionResult(true)
        shadowOf(Looper.getMainLooper()).idle()
        drive(30.0)
        vm.selectDestination(north)
        waitFor("a route") { vm.session.value.routeOptions.isNotEmpty() }
        val asked = routes.askedForTolls.size
        vm.onAppVisibilityChanged(false)
        pass(200)
        assertEquals(asked, routes.askedForTolls.size)
        // Back on screen it is brought up to date within seconds.
        vm.onAppVisibilityChanged(true)
        pass(6)
        waitFor("a refresh") { routes.askedForTolls.size > asked }
    }

    @Test fun anotherAccountTakesOverTheCarScreen() {
        startDriveTo(north)
        vm.onAccountLeft()
        assertEquals(RecordingState.IDLE, vm.session.value.recordingState)
        assertFalse(DriveAutoBridge.hasPhoneSession())
        vm.onAccountShown()
        assertTrue(DriveAutoBridge.hasPhoneSession())
    }
}
