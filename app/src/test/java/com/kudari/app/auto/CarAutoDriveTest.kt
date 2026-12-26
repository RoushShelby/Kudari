package com.kudari.app.auto

import android.Manifest
import android.app.Application
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Looper
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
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
import com.kudari.app.model.RoadReportType
import com.kudari.app.model.RouteOption
import com.kudari.app.model.RoutePointSample
import com.kudari.app.navigation.RouteManeuver
import com.kudari.app.tracking.CarStartSession
import com.kudari.app.ui.viewmodel.KudariViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor
import java.time.Duration
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CarAutoDriveTest {

    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

    private class FakeGps(context: Context) : GpsTelemetryManager(context) {
        val fixes = MutableSharedFlow<RawGpsFix>(extraBufferCapacity = 64)
        override fun observeLocationFixes(): Flow<RawGpsFix> = fixes
    }

    private class FakeRouting(
        var routesToReturn: List<RouteOption>
    ) : TrafficAndRoutingService(null) {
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
        ): Result<List<RouteOption>> = Result.success(routesToReturn)

        override suspend fun fetchNearbyOsmMarkers(lat: Double, lng: Double): Result<List<OsmRoadMarker>> =
            Result.success(emptyList())

        override suspend fun fetchNearbyMapPois(lat: Double, lng: Double): Result<List<MapPoiItem>> =
            Result.success(emptyList())
    }

    private data class Harness(
        val vm: KudariViewModel,
        val store: ViewModelStore,
        val db: KudariDatabase,
        val repo: TripRepository,
        val gps: FakeGps,
        val routing: FakeRouting,
        val saveScope: CoroutineScope
    ) {
        fun close() {
            store.clear()
            saveScope.cancel()
            db.close()
        }
    }

    private fun createHarness(routes: List<RouteOption>): Harness {
        val db = Room.inMemoryDatabaseBuilder(app, KudariDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = LocalBackupPreferencesStore(app)
        val repo = TripRepository(app, db.localTripDao(), prefs)
        val gps = FakeGps(app)
        val routing = FakeRouting(routes)
        val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val store = ViewModelStore()
        val vm = ViewModelProvider(
            store,
            viewModelFactory {
                initializer {
                    KudariViewModel(
                        tripRepository = repo,
                        localPrefsStore = prefs,
                        trafficService = routing,
                        gpsManager = gps,
                        currentUserId = null,
                        savedPlacesStore = SavedPlacesStore(app),
                        liveIncidentService = LiveTrafficIncidentService(""),
                        saveScope = saveScope,
                        liveTrafficTimeService = LiveTrafficTimeService("")
                    )
                }
            }
        )[KudariViewModel::class.java]
        vm.onLocationPermissionResult(true)
        idle()
        return Harness(vm, store, db, repo, gps, routing, saveScope)
    }

    private fun idle(seconds: Long = 0L) {
        if (seconds > 0L) {
            repeat(seconds.toInt()) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            }
        } else {
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun waitForSave(vm: KudariViewModel) {
        val deadlineMs = System.currentTimeMillis() + 5_000L
        while (vm.session.value.savingTrip && System.currentTimeMillis() < deadlineMs) {
            Thread.sleep(10L)
            idle()
        }
        idle()
    }

    private fun place(name: String, lat: Double, lng: Double) = DestinationSuggestion(
        displayName = "$name, Austin, TX",
        shortName = name,
        lat = lat,
        lng = lng
    )

    private fun attachCarContext(session: KudariCarSession) {
        val attachMethod = android.content.ContextWrapper::class.java
            .getDeclaredMethod("attachBaseContext", Context::class.java)
        attachMethod.isAccessible = true
        attachMethod.invoke(session.carContext, app)
    }

    /** Builds a multi-turn route (~650 m total) with two named turns. */
    private fun multiTurnRoute(id: String = "test_route"): RouteOption {
        val p0 = GeoPointData(30.3000, -97.7500)
        val p1 = GeoPointData(30.3020, -97.7500)
        val p2 = GeoPointData(30.3020, -97.7523)
        val p3 = GeoPointData(30.3040, -97.7523)
        val d1 = CarAutoDriveSimulator.haversineMeters(p0.lat, p0.lng, p1.lat, p1.lng)
        val d2 = d1 + CarAutoDriveSimulator.haversineMeters(p1.lat, p1.lng, p2.lat, p2.lng)
        val d3 = d2 + CarAutoDriveSimulator.haversineMeters(p2.lat, p2.lng, p3.lat, p3.lng)
        return RouteOption(
            id = id,
            name = "Test route",
            distanceMeters = d3,
            durationSeconds = 60L,
            trafficDelaySeconds = 0L,
            congestionLevel = CongestionLevel.CLEAR,
            points = listOf(p0, p1, p2, p3),
            recommended = true,
            sourceLabel = "Test",
            maneuvers = listOf(
                RouteManeuver(
                    lat = p1.lat,
                    lng = p1.lng,
                    type = "turn",
                    modifier = "left",
                    bearingBefore = 0,
                    bearingAfter = 270,
                    roadName = "Lime Creek Rd",
                    distanceFromStartMeters = d1
                ),
                RouteManeuver(
                    lat = p2.lat,
                    lng = p2.lng,
                    type = "turn",
                    modifier = "right",
                    bearingBefore = 270,
                    bearingAfter = 0,
                    roadName = "Ranch Rd 2222",
                    distanceFromStartMeters = d2
                ),
                RouteManeuver(
                    lat = p3.lat,
                    lng = p3.lng,
                    type = "arrive",
                    modifier = null,
                    bearingBefore = 0,
                    bearingAfter = 0,
                    roadName = null,
                    distanceFromStartMeters = d3
                )
            )
        )
    }

    /** Short route (~280 m) that still drives > 16 seconds so it passes checkpoint and min-save thresholds. */
    private fun arrivalRoute(
        startLat: Double = 30.5000,
        startLng: Double = -97.5000,
        lengthDegLat: Double = 0.0026
    ): RouteOption {
        val p0 = GeoPointData(startLat, startLng)
        val p1 = GeoPointData(startLat + lengthDegLat, startLng)
        val dist = CarAutoDriveSimulator.haversineMeters(p0.lat, p0.lng, p1.lat, p1.lng)
        return RouteOption(
            id = "arrival_route",
            name = "Arrival",
            distanceMeters = dist,
            durationSeconds = 25L,
            trafficDelaySeconds = 0L,
            congestionLevel = CongestionLevel.CLEAR,
            points = listOf(p0, p1),
            recommended = true,
            sourceLabel = "Test"
        )
    }

    private fun savedTrips(repo: TripRepository) = runBlocking {
        repo.observeTrips(userId = null, cloudBackupEnabled = false).first()
    }

    private fun resetBridge() {
        while (DriveAutoBridge.isCarSessionActive()) {
            DriveAutoBridge.carSessionEnded()
        }
        DriveAutoBridge.setStandaloneDriveActive(false)
        DriveAutoBridge.updateStandalone { AutoTelemetrySnapshot() }
    }

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        CarStartSession.resetForTest()
        resetBridge()
    }

    @After
    fun tearDown() {
        CarStartSession.resetForTest()
        resetBridge()
    }

    // 1. Pure-Kotlin simulator: follows route, slows for sharp corner, right bearing, mid-route update, finishes cleanly.
    @Test
    fun simulatorFollowsRouteSlowsForSharpCornerHandlesRouteChangeAndArrives() {
        val p0 = GeoPointData(30.3000, -97.7500)
        val corner = GeoPointData(30.30315, -97.7500)
        val p2 = GeoPointData(30.30315, -97.7463)
        val sim = CarAutoDriveSimulator(listOf(p0, corner, p2))

        var t = 1_000_000L
        var maxStraightSpeed = 0.0
        var minCornerSpeed = Double.MAX_VALUE
        var sawNorthBearing = false
        var sawEastBearing = false
        val cornerDist = CarAutoDriveSimulator.haversineMeters(p0.lat, p0.lng, corner.lat, corner.lng)

        var arrived = false
        var steps = 0
        while (!arrived && steps < 120) {
            val res = sim.nextFix(t)
            t += 1_000L
            steps++
            assertEquals(CarAutoDriveSimulator.DEFAULT_ACCURACY_METERS, res.fix.accuracyMeters, 0.01f)
            assertTrue(res.fix.hasHardwareSpeed)
            if (sim.alongMeters in 100.0..(cornerDist - 80.0)) {
                maxStraightSpeed = maxOf(maxStraightSpeed, res.fix.point.speedMph)
                if (res.fix.point.bearing <= 5f || res.fix.point.bearing >= 355f) sawNorthBearing = true
            }
            if (abs(sim.alongMeters - cornerDist) <= 25.0) {
                minCornerSpeed = minOf(minCornerSpeed, res.fix.point.speedMph)
            }
            if (sim.alongMeters > cornerDist + 40.0 && !res.arrived) {
                if (abs(res.fix.point.bearing - 90f) <= 5f) sawEastBearing = true
            }
            arrived = res.arrived
        }
        assertTrue("Simulator should arrive at destination", arrived)
        assertTrue("Should reach steady cruise speed on straight ($maxStraightSpeed)", maxStraightSpeed >= 34.0)
        assertTrue("Should slow down for 90° turn (corner=$minCornerSpeed, straight=$maxStraightSpeed)", minCornerSpeed < maxStraightSpeed - 12.0)
        assertTrue("Should report North bearing on first leg", sawNorthBearing)
        assertTrue("Should report East bearing after 90° turn", sawEastBearing)

        // Route change mid-trip carries on from the pretend car's spot.
        val sim2 = CarAutoDriveSimulator(listOf(p0, corner, p2))
        var t2 = 2_000_000L
        repeat(10) { sim2.nextFix(t2); t2 += 1_000L }
        val spotBefore = sim2.currentPoint!!
        val rerouted = listOf(
            p0,
            GeoPointData(spotBefore.lat, spotBefore.lng),
            GeoPointData(spotBefore.lat, spotBefore.lng + 0.0030)
        )
        sim2.updateRoute(rerouted)
        val afterUpdate = sim2.nextFix(t2)
        val jumpMeters = CarAutoDriveSimulator.haversineMeters(
            spotBefore.lat, spotBefore.lng,
            afterUpdate.fix.point.lat, afterUpdate.fix.point.lng
        )
        assertTrue("Route change should continue from pretend car's spot (jump=$jumpMeters m)", jumpMeters < 35.0)
        assertTrue("New leg bearing should head East (~90°), got ${afterUpdate.fix.point.bearing}", abs(afterUpdate.fix.point.bearing - 90f) < 10f)
    }

    // 2. Guidance advances to the next turn through handleNewGpsFix / updateRouteGuidance.
    @Test
    fun testDriveAdvancesGuidanceToNextTurn() {
        val route = multiTurnRoute()
        val h = createHarness(listOf(route))
        try {
            val dest = place("Ranch Finish", route.points.last().lat, route.points.last().lng)
            h.gps.fixes.tryEmit(RawGpsFix(route.points.first().copy(timestampMs = System.currentTimeMillis()), 5f, true))
            idle()
            h.vm.selectDestination(dest)
            idle()

            assertTrue(DriveAutoBridge.dispatchStartTestDrive())
            idle()
            assertTrue(h.vm.session.value.isTestDrive)
            assertEquals(RecordingState.RECORDING, h.vm.session.value.recordingState)

            val firstRoad = h.vm.session.value.paceNote?.roadName
            assertEquals("Lime Creek Rd", firstRoad)

            var sawSecondRoad = false
            repeat(35) {
                idle(1)
                if (h.vm.session.value.paceNote?.roadName == "Ranch Rd 2222") {
                    sawSecondRoad = true
                }
            }
            assertTrue("Guidance must advance to the next turn (Ranch Rd 2222)", sawSecondRoad)
        } finally {
            h.close()
        }
    }

    // 3. Zero saved trips across Stop, parked detection, unplugging, arrival, sign-out & onCleared — even past 15s checkpoint.
    @Test
    fun testDriveNeverSavesAcrossAllEndingsEvenPastCheckpoint() {
        // (a) Stop button after >= 16 s & > 50 m (past CHECKPOINT_EVERY_SECONDS = 15s and MIN_SAVE_SECONDS = 10s).
        run {
            val route = multiTurnRoute("r_stop")
            val h = createHarness(listOf(route))
            try {
                h.gps.fixes.tryEmit(RawGpsFix(route.points.first().copy(timestampMs = System.currentTimeMillis()), 5f, true))
                idle()
                h.vm.selectDestination(place("Dest", route.points.last().lat, route.points.last().lng))
                idle()
                DriveAutoBridge.dispatchStartTestDrive()
                idle(17)
                assertTrue("Test drive must run past checkpoint threshold", h.vm.session.value.elapsedSeconds >= 16L)
                assertTrue("Test drive must cover > 50m", h.vm.session.value.distanceMeters > 50.0)
                // Road report must also be blocked during a test drive.
                h.vm.submitRoadReport(RoadReportType.HAZARD, "cone")
                assertTrue(h.vm.session.value.roadReports.isEmpty())

                assertTrue(DriveAutoBridge.dispatchToggleDrive())
                idle(1)
                assertEquals(RecordingState.IDLE, h.vm.session.value.recordingState)
                assertFalse(h.vm.session.value.isTestDrive)
                assertEquals("Stop must save zero trips", 0, savedTrips(h.repo).size)
            } finally {
                h.close()
            }
        }

        // (b) Parked detection (auto = true) after >= 16 s.
        run {
            val route = multiTurnRoute("r_park")
            val h = createHarness(listOf(route))
            try {
                h.gps.fixes.tryEmit(RawGpsFix(route.points.first().copy(timestampMs = System.currentTimeMillis()), 5f, true))
                idle()
                h.vm.selectDestination(place("Dest", route.points.last().lat, route.points.last().lng))
                idle()
                DriveAutoBridge.dispatchStartTestDrive()
                idle(17)
                h.vm.stopAndSaveDrive(auto = true)
                idle(1)
                assertEquals(RecordingState.IDLE, h.vm.session.value.recordingState)
                assertFalse(h.vm.session.value.isTestDrive)
                assertEquals("Parked detection must save zero trips", 0, savedTrips(h.repo).size)
            } finally {
                h.close()
            }
        }

        // (c) Unplugging / car session destroyed after >= 16 s.
        run {
            val route = multiTurnRoute("r_unplug")
            val h = createHarness(listOf(route))
            try {
                h.gps.fixes.tryEmit(RawGpsFix(route.points.first().copy(timestampMs = System.currentTimeMillis()), 5f, true))
                idle()
                h.vm.selectDestination(place("Dest", route.points.last().lat, route.points.last().lng))
                idle()
                DriveAutoBridge.dispatchStartTestDrive()
                idle(17)
                DriveAutoBridge.dispatchStopTestDrive()
                idle(1)
                assertEquals(RecordingState.IDLE, h.vm.session.value.recordingState)
                assertFalse(h.vm.session.value.isTestDrive)
                assertEquals("Unplugging must save zero trips", 0, savedTrips(h.repo).size)
            } finally {
                h.close()
            }
        }

        // (d) Arrival at destination after >= 16 s.
        run {
            val route = arrivalRoute()
            val h = createHarness(listOf(route))
            try {
                h.gps.fixes.tryEmit(RawGpsFix(route.points.first().copy(timestampMs = System.currentTimeMillis()), 5f, true))
                idle()
                h.vm.selectDestination(place("Arrive", route.points.last().lat, route.points.last().lng))
                idle()
                DriveAutoBridge.dispatchStartTestDrive()
                idle(35)
                assertEquals("Arrival should end test drive", RecordingState.IDLE, h.vm.session.value.recordingState)
                assertFalse("Arrival should clear test drive flag", h.vm.session.value.isTestDrive)
                assertEquals("Arrival must save zero trips", 0, savedTrips(h.repo).size)
            } finally {
                h.close()
            }
        }

        // (e) ViewModel cleared (sign-out / app closed) mid-test-drive after >= 16 s.
        run {
            val route = multiTurnRoute("r_clear")
            val h = createHarness(listOf(route))
            try {
                h.gps.fixes.tryEmit(RawGpsFix(route.points.first().copy(timestampMs = System.currentTimeMillis()), 5f, true))
                idle()
                h.vm.selectDestination(place("Dest", route.points.last().lat, route.points.last().lng))
                idle()
                DriveAutoBridge.dispatchStartTestDrive()
                idle(17)
                h.store.clear()
                idle(1)
                assertEquals("onCleared must save zero trips", 0, savedTrips(h.repo).size)
            } finally {
                h.saveScope.cancel()
                h.db.close()
            }
        }
    }

    // 4. Real drive already running is saved ONCE with ONLY its real points before test drive starts with the same destination.
    @Test
    fun realDriveAlreadyRunningIsSavedOnceWithOnlyRealPointsBeforeTestDriveStarts() {
        val pretendRoute = arrivalRoute(startLat = 30.5000, startLng = -97.5000, lengthDegLat = 0.0050)
        val h = createHarness(listOf(pretendRoute))
        try {
            val dest = place("Coffee", pretendRoute.points.last().lat, pretendRoute.points.last().lng)
            val baseTime = System.currentTimeMillis()
            h.gps.fixes.tryEmit(RawGpsFix(GeoPointData(30.1000, -97.1000, speedMph = 25.0, bearing = 0f, timestampMs = baseTime), 5f, true))
            idle()
            h.vm.selectDestination(dest)
            idle()
            h.vm.startDrive()
            idle()

            // Record 12 seconds & > 100 m of real driving.
            for (i in 1..12) {
                h.gps.fixes.tryEmit(
                    RawGpsFix(
                        GeoPointData(
                            lat = 30.1000 + i * 0.00015,
                            lng = -97.1000,
                            speedMph = 30.0,
                            bearing = 0f,
                            timestampMs = baseTime + i * 1_000L
                        ),
                        accuracyMeters = 5f,
                        hasHardwareSpeed = true
                    )
                )
                idle(1)
            }
            assertEquals(RecordingState.RECORDING, h.vm.session.value.recordingState)
            assertFalse(h.vm.session.value.isTestDrive)

            // Turn on test drive while real drive is recording!
            assertTrue(DriveAutoBridge.dispatchStartTestDrive())
            idle(5)

            assertTrue("Test drive should now be running", h.vm.session.value.isTestDrive)
            assertEquals("Test drive should keep the same destination", dest.shortName, h.vm.session.value.selectedDestination?.shortName)
            assertEquals(RecordingState.RECORDING, h.vm.session.value.recordingState)
            assertTrue((h.vm.session.value.currentLocation?.lat ?: 0.0) > 30.45)

            // End test drive and make sure the prior real drive's save finished.
            DriveAutoBridge.dispatchStopTestDrive()
            waitForSave(h.vm)

            val trips = savedTrips(h.repo)
            assertEquals("Real drive must be saved exactly once (test drive never saved)", 1, trips.size)
            val savedPoints = trips.first().routePoints.map { RoutePointSample.fromMap(it) }
            assertTrue("Saved real trip must have real points", savedPoints.isNotEmpty())
            assertTrue(
                "Saved real trip must contain ONLY real points (~30.10), zero pretend points (~30.50)",
                savedPoints.all { it.lat in 30.05..30.15 && it.lng in -97.15..-97.05 }
            )
        } finally {
            h.close()
        }
    }

    // 5. Real GPS fixes and hardware motion sensors are ignored during test drive.
    @Test
    fun realGpsAndMotionSensorsAreIgnoredDuringTestDrive() {
        val sensorManager = app.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val linearAccel = ShadowSensor.newInstance(Sensor.TYPE_LINEAR_ACCELERATION)
        shadowOf(sensorManager).addSensor(linearAccel)

        val route = multiTurnRoute()
        val h = createHarness(listOf(route))
        try {
            h.gps.fixes.tryEmit(RawGpsFix(route.points.first().copy(timestampMs = System.currentTimeMillis()), 5f, true))
            idle()
            h.vm.selectDestination(place("Dest", route.points.last().lat, route.points.last().lng))
            idle()
            DriveAutoBridge.dispatchStartTestDrive()
            idle(2)

            // Emit a faraway real GPS fix and huge hardware accelerometer spike while test drive runs.
            h.gps.fixes.tryEmit(
                RawGpsFix(
                    GeoPointData(40.0000, -80.0000, speedMph = 99.0, bearing = 180f, timestampMs = System.currentTimeMillis() + 60_000L),
                    accuracyMeters = 3f,
                    hasHardwareSpeed = true
                )
            )
            val spike = SensorEventBuilder.newBuilder()
                .setSensor(linearAccel)
                .setValues(floatArrayOf(20.0f, 15.0f, 0.0f))
                .setTimestamp(System.nanoTime())
                .build()
            shadowOf(sensorManager).sendSensorEventToListeners(spike)
            idle()

            val loc = h.vm.session.value.currentLocation
            assertNotNull(loc)
            assertTrue("Real GPS fix must be ignored during test drive (lat=${loc?.lat})", loc!!.lat in 30.29..30.32)
            assertTrue(
                "Hardware motion sensor spike must be ignored (latG=${h.vm.session.value.currentLateralG})",
                abs(h.vm.session.value.currentLateralG) < 1.2
            )
        } finally {
            h.close()
        }
    }

    // 6. After test drive ends, pretend state is forgotten and next real drive starts from real GPS and saves cleanly.
    @Test
    fun afterTestDriveEndsPretendStateIsForgottenAndNextRealDriveSavesNormally() {
        val pretendRoute = arrivalRoute(startLat = 30.5000, startLng = -97.5000, lengthDegLat = 0.0050)
        val h = createHarness(listOf(pretendRoute))
        try {
            h.gps.fixes.tryEmit(RawGpsFix(pretendRoute.points.first().copy(timestampMs = System.currentTimeMillis()), 5f, true))
            idle()
            h.vm.selectDestination(place("TestDest", pretendRoute.points.last().lat, pretendRoute.points.last().lng))
            idle()

            DriveAutoBridge.dispatchStartTestDrive()
            idle(5)
            DriveAutoBridge.dispatchStopTestDrive()
            idle()

            // Pretend location, speed, and path must be completely forgotten.
            assertNull(h.vm.session.value.currentLocation)
            assertEquals(0.0, h.vm.session.value.currentSpeedMph, 0.01)
            assertTrue(h.vm.session.value.trackedPath.isEmpty())
            assertFalse(h.vm.session.value.isTestDrive)

            // Real GPS resumes at a completely different spot (30.20, -97.80).
            val baseTime = System.currentTimeMillis() + 10_000L
            h.gps.fixes.tryEmit(RawGpsFix(GeoPointData(30.2000, -97.8000, speedMph = 20.0, bearing = 90f, timestampMs = baseTime), 5f, true))
            idle()
            assertEquals(30.2000, h.vm.session.value.currentLocation!!.lat, 0.0001)

            h.vm.startDrive()
            for (i in 1..12) {
                h.gps.fixes.tryEmit(
                    RawGpsFix(
                        GeoPointData(
                            lat = 30.2000,
                            lng = -97.8000 + i * 0.00015,
                            speedMph = 28.0,
                            bearing = 90f,
                            timestampMs = baseTime + i * 1_000L
                        ),
                        accuracyMeters = 5f,
                        hasHardwareSpeed = true
                    )
                )
                idle(1)
            }
            h.vm.stopAndSaveDrive()
            // The save can finish before this line runs, so check what was saved, not "still saving".
            assertEquals(RecordingState.IDLE, h.vm.session.value.recordingState)
            waitForSave(h.vm)

            val trips = savedTrips(h.repo)
            assertEquals("Next real drive must save normally (${h.vm.session.value.statusMessage})", 1, trips.size)
            val savedPoints = trips.first().routePoints.map { RoutePointSample.fromMap(it) }
            assertTrue(
                "Next real drive must only contain real GPS points (~30.20, -97.80)",
                savedPoints.all { it.lat in 30.19..30.21 && it.lng in -97.81..-97.79 }
            )
        } finally {
            h.close()
        }
    }

    // 7. No destination set: waits cleanly with "Test drive" shown, then starts when destination is picked and route is ready.
    @Test
    fun testModeWaitsWithoutDestinationAndStartsWhenRouteReady() {
        val route = multiTurnRoute()
        val h = createHarness(listOf(route))
        val session = KudariCarSession()
        attachCarContext(session)
        try {
            h.gps.fixes.tryEmit(RawGpsFix(route.points.first().copy(timestampMs = System.currentTimeMillis()), 5f, true))
            idle()

            assertTrue(DriveAutoBridge.dispatchStartTestDrive())
            idle()

            assertTrue(h.vm.session.value.isTestDrive)
            assertEquals(RecordingState.IDLE, h.vm.session.value.recordingState)
            assertTrue(DriveAutoBridge.snapshot.value.isTestDrive)

            // Verify "Test drive" appears on NavigationTemplate while waiting.
            val screen = KudariCarScreen(session.carContext, onToggleStartStop = {}, onRecenter = {})
            val navTemplate = screen.onGetTemplate() as NavigationTemplate
            val msgInfo = navTemplate.navigationInfo as? MessageInfo
            assertNotNull("NavigationTemplate should show MessageInfo while waiting in test drive", msgInfo)
            assertEquals("Test drive", msgInfo?.title?.toString())

            // Pick a destination via the car bridge: test drive starts as soon as the route arrives.
            assertTrue(DriveAutoBridge.dispatchSelectDestination(place("Dest", route.points.last().lat, route.points.last().lng)))
            idle(2)

            assertTrue(h.vm.session.value.isTestDrive)
            assertEquals(RecordingState.RECORDING, h.vm.session.value.recordingState)
            assertTrue("Pretend car should be moving along route", h.vm.session.value.distanceMeters > 0.0)
        } finally {
            session.onDestroy(session)
            h.close()
        }
    }

    // 8. Turning test mode on twice runs only one test without restarting.
    @Test
    fun turningTestModeOnTwiceRunsOnlyOneTest() {
        val route = multiTurnRoute()
        val h = createHarness(listOf(route))
        try {
            h.gps.fixes.tryEmit(RawGpsFix(route.points.first().copy(timestampMs = System.currentTimeMillis()), 5f, true))
            idle()
            h.vm.selectDestination(place("Dest", route.points.last().lat, route.points.last().lng))
            idle()

            DriveAutoBridge.dispatchStartTestDrive()
            idle(4)
            val distBefore = h.vm.session.value.distanceMeters
            assertTrue(distBefore > 20.0)

            // Second trigger must be a no-op (not restart at 0 or spawn a second loop).
            DriveAutoBridge.dispatchStartTestDrive()
            idle(1)
            val distAfter = h.vm.session.value.distanceMeters
            assertTrue("Distance must continue smoothly without reset ($distBefore -> $distAfter)", distAfter > distBefore)
            assertTrue("Single loop should advance ~1 second of travel, not double", (distAfter - distBefore) < 25.0)
        } finally {
            h.close()
        }
    }

    // 9. No ViewModel attached: shows "Open Kudari on your phone..." and does nothing else.
    @Test
    fun onAutoDriveEnabledWithoutViewModelShowsPhoneMessageAndDoesNothing() {
        var started = false
        var shown: String? = null
        handleCarAutoDriveEnabled(
            phoneDrivesCar = false,
            needsPhoneSetup = false,
            onStartTestDrive = { started = true },
            onShowMessage = { shown = it }
        )
        assertFalse(started)
        assertEquals(CAR_PHONE_REQUIRED_MESSAGE, shown)
        assertTrue(shown!!.startsWith("Open Kudari on your phone"))

        var setupMsg: String? = null
        handleCarAutoDriveEnabled(
            phoneDrivesCar = false,
            needsPhoneSetup = true,
            onStartTestDrive = { started = true },
            onShowMessage = { setupMsg = it }
        )
        assertFalse(started)
        assertEquals(CAR_SETUP_REQUIRED_MESSAGE, setupMsg)
    }

    // 10. Mid-test route change continues along the new route from the pretend car's spot.
    @Test
    fun midTestRouteChangeContinuesFromPretendCarsSpot() {
        val northRoute = RouteOption(
            id = "route_north",
            name = "North",
            distanceMeters = 500.0,
            durationSeconds = 50L,
            trafficDelaySeconds = 0L,
            congestionLevel = CongestionLevel.CLEAR,
            points = listOf(GeoPointData(30.3000, -97.7500), GeoPointData(30.3045, -97.7500)),
            recommended = true,
            sourceLabel = "Test"
        )
        val eastAltRoute = RouteOption(
            id = "route_east",
            name = "East Alt",
            distanceMeters = 500.0,
            durationSeconds = 55L,
            trafficDelaySeconds = 0L,
            congestionLevel = CongestionLevel.CLEAR,
            points = listOf(
                GeoPointData(30.3000, -97.7500),
                GeoPointData(30.3006, -97.7500),
                GeoPointData(30.3006, -97.7450)
            ),
            recommended = false,
            sourceLabel = "Test"
        )
        val h = createHarness(listOf(northRoute, eastAltRoute))
        try {
            h.gps.fixes.tryEmit(RawGpsFix(northRoute.points.first().copy(timestampMs = System.currentTimeMillis()), 5f, true))
            idle()
            h.vm.selectDestination(place("East", 30.3006, -97.7450))
            idle()

            DriveAutoBridge.dispatchStartTestDrive()
            idle(5)
            val spotBeforeSwitch = h.vm.session.value.currentLocation!!
            assertTrue("Car should have moved North from start", spotBeforeSwitch.lat > 30.3003)

            // Switch to alternate route mid-test.
            h.vm.selectRouteOption(1)
            idle(5)
            val spotAfterSwitch = h.vm.session.value.currentLocation!!
            assertTrue(
                "Car should continue East along new route without resetting to start (lng=${spotAfterSwitch.lng})",
                spotAfterSwitch.lng > -97.7495
            )
            assertTrue(
                "Car should stay near the switch latitude instead of jumping back to 30.3000 (lat=${spotAfterSwitch.lat})",
                spotAfterSwitch.lat >= 30.3004
            )
        } finally {
            h.close()
        }
    }
}
