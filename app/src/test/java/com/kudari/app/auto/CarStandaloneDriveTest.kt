package com.kudari.app.auto

import android.Manifest
import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.data.GpsTelemetryManager
import com.kudari.app.data.KudariDatabase
import com.kudari.app.data.LiveTrafficIncidentService
import com.kudari.app.data.LiveTrafficTimeService
import com.kudari.app.data.LocalBackupPreferencesStore
import com.kudari.app.data.RawGpsFix
import com.kudari.app.data.SavedPlacesStore
import com.kudari.app.data.TrafficAndRoutingService
import com.kudari.app.data.TripRepository
import com.kudari.app.model.GeoPointData
import com.kudari.app.model.MapPoiItem
import com.kudari.app.model.OsmRoadMarker
import com.kudari.app.model.RecordingState
import com.kudari.app.ui.viewmodel.KudariViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CarStandaloneDriveTest {

    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

    private fun fix(
        lat: Double,
        lng: Double,
        timestampMs: Long,
        speedMph: Double = 0.0,
        accuracyMeters: Float = 5f,
        hasHardwareSpeed: Boolean = true
    ) = RawGpsFix(
        point = GeoPointData(lat = lat, lng = lng, speedMph = speedMph, timestampMs = timestampMs),
        accuracyMeters = accuracyMeters,
        hasHardwareSpeed = hasHardwareSpeed
    )

    private class FakeGps(context: Context) : GpsTelemetryManager(context) {
        val fixes = MutableSharedFlow<RawGpsFix>(extraBufferCapacity = 64)
        override fun observeLocationFixes(): Flow<RawGpsFix> = fixes
    }

    private class NoOpRouting : TrafficAndRoutingService(null) {
        override suspend fun fetchNearbyOsmMarkers(lat: Double, lng: Double): Result<List<OsmRoadMarker>> =
            Result.success(emptyList())

        override suspend fun fetchNearbyMapPois(lat: Double, lng: Double): Result<List<MapPoiItem>> =
            Result.success(emptyList())
    }

    @Test
    fun gapOver500MetersAfterTunnelCounts() {
        val tracker = CarStandaloneDriveTracker()
        val t0 = 1_000_000L
        // Enter tunnel at 30.3000, exit 45s later ~900 m north (~45 mph).
        val first = tracker.onFix(fix(30.3000, -97.7500, t0, speedMph = 45.0))
        assertNotNull(first)
        assertEquals(0.0, first!!.deltaMeters, 0.001)

        val afterTunnel = tracker.onFix(fix(30.3081, -97.7500, t0 + 45_000L, speedMph = 45.0))
        assertNotNull(afterTunnel)
        assertTrue(
            "Tunnel gap > 500 m at believable speed must count (got ${afterTunnel!!.deltaMeters} m)",
            afterTunnel.deltaMeters > 800.0 && afterTunnel.deltaMeters < 1_000.0
        )
    }

    @Test
    fun impossibleJumpAddsZeroMeters() {
        val tracker = CarStandaloneDriveTracker()
        val t0 = 1_000_000L
        tracker.onFix(fix(30.3000, -97.7500, t0, speedMph = 30.0))

        // ~5.5 km jump in 1 second -> impossible (> 150 mph / > 220 mph).
        val jump = tracker.onFix(fix(30.3500, -97.7500, t0 + 1_000L, speedMph = 30.0))
        assertNotNull(jump)
        assertEquals("Impossible jump must add 0 m", 0.0, jump!!.deltaMeters, 0.001)
    }

    @Test
    fun standingStillAddsNothing() {
        val tracker = CarStandaloneDriveTracker()
        val t0 = 1_000_000L
        tracker.onFix(fix(30.300000, -97.750000, t0, speedMph = 0.0))

        // ~0.55 m GPS jitter (< 1.5 m threshold).
        val jitter = tracker.onFix(fix(30.300005, -97.750000, t0 + 1_000L, speedMph = 0.0))
        assertNotNull(jitter)
        assertEquals("Standing still jitter must add 0 m", 0.0, jitter!!.deltaMeters, 0.001)
    }

    @Test
    fun lateFixIsSkipped() {
        val tracker = CarStandaloneDriveTracker()
        val t0 = 1_000_000L
        tracker.onFix(fix(30.3000, -97.7500, t0 + 5_000L, speedMph = 30.0))

        // Arrived 3 seconds older than previous -> must be skipped cleanly.
        val late = tracker.onFix(fix(30.3010, -97.7500, t0 + 2_000L, speedMph = 30.0))
        assertNull("Late out-of-order fix must be skipped", late)

        // Next in-order fix measures from t0 + 5_000L (30.3000), not the skipped fix.
        val next = tracker.onFix(fix(30.3002, -97.7500, t0 + 6_000L, speedMph = 30.0))
        assertNotNull(next)
        assertTrue("Distance should reflect step from original fix (~22 m), got ${next!!.deltaMeters}", next.deltaMeters in 15.0..30.0)
    }

    @Test
    fun missingSpeedUsesDerivedSpeedOrPreviousSpeedLikePhone() {
        val tracker = CarStandaloneDriveTracker()
        val t0 = 1_000_000L

        // Fix 1 with known speed 35 mph.
        tracker.onFix(fix(30.3000, -97.7500, t0, speedMph = 35.0, accuracyMeters = 5f, hasHardwareSpeed = true))

        // Fix 2: no hardware speed, accurate (5 m), moved ~22.2 m in 1 s (~49.7 mph derived).
        val derived = tracker.onFix(fix(30.3002, -97.7500, t0 + 1_000L, speedMph = 0.0, accuracyMeters = 5f, hasHardwareSpeed = false))
        assertNotNull(derived)
        assertTrue("Should derive ~49.7 mph from accurate positions (got ${derived!!.speedMph})", derived.speedMph in 45.0..55.0)

        // Fix 3: no hardware speed, poor accuracy (40 m > 25 m -> derivedSpeedMph is null), must keep previous speed!
        val fallback = tracker.onFix(fix(30.3004, -97.7500, t0 + 2_000L, speedMph = 0.0, accuracyMeters = 40f, hasHardwareSpeed = false))
        assertNotNull(fallback)
        assertEquals("When derivedSpeedMph is null, must keep previous speed", derived.speedMph, fallback!!.speedMph, 0.001)
    }

    @Test
    fun sameFixesGiveExactSameDistanceAsPhoneViewModel() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val db = Room.inMemoryDatabaseBuilder(app, KudariDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = LocalBackupPreferencesStore(app)
        val repo = TripRepository(app, db.localTripDao(), prefs)
        val gps = FakeGps(app)
        val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val store = ViewModelStore()
        try {
            val vm = ViewModelProvider(
                store,
                viewModelFactory {
                    initializer {
                        KudariViewModel(
                            tripRepository = repo,
                            localPrefsStore = prefs,
                            trafficService = NoOpRouting(),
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
            shadowOf(Looper.getMainLooper()).idle()

            val t0 = System.currentTimeMillis()
            val sequence = listOf(
                fix(30.30000, -97.75000, t0, speedMph = 30.0, accuracyMeters = 5f),
                fix(30.30015, -97.75000, t0 + 1_000L, speedMph = 35.0, accuracyMeters = 5f),
                fix(30.300153, -97.75000, t0 + 2_000L, speedMph = 0.0, accuracyMeters = 5f), // jitter (< 1.5 m)
                fix(30.30005, -97.75000, t0 + 1_500L, speedMph = 30.0, accuracyMeters = 5f), // late fix (skipped)
                fix(30.30750, -97.75000, t0 + 42_000L, speedMph = 42.0, accuracyMeters = 8f), // tunnel gap (> 500 m)
                fix(30.40000, -97.75000, t0 + 43_000L, speedMph = 42.0, accuracyMeters = 8f), // impossible jump (0 m)
                fix(30.40020, -97.75000, t0 + 44_000L, speedMph = 0.0, accuracyMeters = 6f, hasHardwareSpeed = false)
            )

            vm.startDrive()
            shadowOf(Looper.getMainLooper()).idle()
            for (f in sequence) {
                gps.fixes.tryEmit(f)
                shadowOf(Looper.getMainLooper()).idle()
            }
            val phoneDistance = vm.session.value.distanceMeters
            val phoneSpeed = vm.session.value.currentSpeedMph

            val tracker = CarStandaloneDriveTracker()
            tracker.onStartDrive(0.0)
            var carDistance = 0.0
            var carSpeed = 0.0
            for (f in sequence) {
                val step = tracker.onFix(f) ?: continue
                carDistance += step.deltaMeters
                carSpeed = step.speedMph
            }

            assertTrue("Distance should be non-trivial (> 800 m)", phoneDistance > 800.0)
            assertEquals("Standalone car distance must match phone distance exactly", phoneDistance, carDistance, 1e-6)
            assertEquals("Standalone car derived speed must match phone speed exactly", phoneSpeed, carSpeed, 1e-6)
        } finally {
            store.clear()
            saveScope.cancel()
            db.close()
        }
    }

    @Test
    fun stalePreviousFixIsIgnoredAfterViewModelHandoffAndOnStartDrive() {
        val tracker = CarStandaloneDriveTracker()
        val t0 = 1_000_000L

        // Fix recorded earlier while standalone was idle.
        tracker.onFix(fix(30.3000, -97.7500, t0, speedMph = 30.0))

        // Phone ViewModel feeds the car -> standalone clears stale previous fix.
        tracker.clearPreviousFix()
        val afterHandoff = tracker.onFix(fix(30.3040, -97.7500, t0 + 30_000L, speedMph = 30.0))
        assertEquals("First fix after clearPreviousFix must add 0 m", 0.0, afterHandoff!!.deltaMeters, 0.001)

        // Starting a new car-only drive also clears previous fix so first step adds 0 m.
        tracker.onStartDrive(initialSpeedMph = 30.0)
        val firstOfNewDrive = tracker.onFix(fix(30.3050, -97.7500, t0 + 35_000L, speedMph = 30.0))
        assertEquals("First fix after onStartDrive must add 0 m", 0.0, firstOfNewDrive!!.deltaMeters, 0.001)
    }

    @Test
    fun tooShortDriveIsNotSaved() {
        val scope = TestScope(StandardTestDispatcher())
        var saveCalls = 0

        // Short duration (< 10 s) even with > 50 m distance -> not saved.
        val shortTimeSnap = AutoTelemetrySnapshot(recordingState = RecordingState.RECORDING, elapsedSeconds = 5L, distanceMeters = 120.0)
        val totals = StandaloneDriveTotals(30.0, 35.0, 0L, 0.0, 0L, emptyList())
        assertFalse(launchStandaloneTripSave(scope, shortTimeSnap, totals) { _, _ -> saveCalls++ })

        // Short distance (< 50 m) even with >= 10 s duration -> not saved.
        val shortDistSnap = AutoTelemetrySnapshot(recordingState = RecordingState.RECORDING, elapsedSeconds = 20L, distanceMeters = 25.0)
        assertFalse(launchStandaloneTripSave(scope, shortDistSnap, totals) { _, _ -> saveCalls++ })

        scope.advanceUntilIdle()
        assertEquals("Too-short drives must never be saved", 0, saveCalls)

        // Qualifying drive (>= 10 s and >= 50 m) -> saved.
        val okSnap = AutoTelemetrySnapshot(recordingState = RecordingState.RECORDING, elapsedSeconds = 12L, distanceMeters = 100.0)
        assertTrue(launchStandaloneTripSave(scope, okSnap, totals) { _, _ -> saveCalls++ })
        scope.advanceUntilIdle()
        assertEquals(1, saveCalls)
    }

    @Test
    fun totalsOfTwoBackToBackDrivesDoNotMix() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val tracker = CarStandaloneDriveTracker()
        val saved = mutableListOf<Pair<AutoTelemetrySnapshot, StandaloneDriveTotals>>()

        // Drive 1: 60 mph, 1 speeding violation (+10 mph), 2 seconds of speeding.
        tracker.onStartDrive(initialSpeedMph = 50.0)
        tracker.recordSample(speedMph = 60.0, violating = true, excessMph = 10.0)
        tracker.recordSample(speedMph = 70.0, violating = true, excessMph = 20.0)
        val drive1Snap = AutoTelemetrySnapshot(
            recordingState = RecordingState.RECORDING,
            currentSpeedMph = 70.0,
            activeSpeedLimitMph = 50,
            speedViolationActive = true,
            elapsedSeconds = 15L,
            distanceMeters = 300.0
        )
        tracker.onTimerTick(1L, drive1Snap)
        tracker.onTimerTick(2L, drive1Snap)
        val drive1Totals = tracker.snapshotTotals(drive1Snap.currentSpeedMph)

        // Queue Drive 1's async save (do NOT run dispatcher yet!).
        assertTrue(launchStandaloneTripSave(scope, drive1Snap, drive1Totals) { s, t -> saved += s to t })

        // Immediately start Drive 2 BEFORE Drive 1's save coroutine runs!
        tracker.onStartDrive(initialSpeedMph = 15.0)
        tracker.recordSample(speedMph = 20.0, violating = false, excessMph = 0.0)
        val drive2Snap = AutoTelemetrySnapshot(
            recordingState = RecordingState.RECORDING,
            currentSpeedMph = 20.0,
            activeSpeedLimitMph = 35,
            speedViolationActive = false,
            elapsedSeconds = 12L,
            distanceMeters = 110.0
        )
        tracker.onTimerTick(1L, drive2Snap)
        val drive2Totals = tracker.snapshotTotals(drive2Snap.currentSpeedMph)
        assertTrue(launchStandaloneTripSave(scope, drive2Snap, drive2Totals) { s, t -> saved += s to t })

        // Now run both queued save coroutines.
        scope.advanceUntilIdle()
        assertEquals(2, saved.size)

        val (_, saved1) = saved[0]
        assertEquals(65.0, saved1.avgSpeedMph, 0.01)
        assertEquals(70.0, saved1.maxSpeedMph, 0.01)
        assertEquals(1L, saved1.violations)
        assertEquals(20.0, saved1.maxExcessMph, 0.01)
        assertEquals(2L, saved1.speedingSeconds)
        assertEquals(2, saved1.samples.size)

        val (_, saved2) = saved[1]
        assertEquals(20.0, saved2.avgSpeedMph, 0.01)
        assertEquals(20.0, saved2.maxSpeedMph, 0.01)
        assertEquals(0L, saved2.violations)
        assertEquals(0.0, saved2.maxExcessMph, 0.01)
        assertEquals(0L, saved2.speedingSeconds)
        assertEquals(1, saved2.samples.size)
    }
}
