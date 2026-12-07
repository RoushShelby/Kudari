package com.kudari.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.data.LocalBackupPreferencesStore
import com.kudari.app.data.LocalTripEntity
import com.kudari.app.data.TripRepository
import com.kudari.app.data.parseRoutePointsJson
import com.kudari.app.data.parseSpeedSamplesJson
import com.kudari.app.data.TripRepository.Companion.toLocalTripEntity
import com.kudari.app.model.DriverPreferences
import com.kudari.app.model.Timestamp
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DriveBackupSnapshotTest {

    private fun sampleTrip(id: String) = LocalTripEntity(
        id = id,
        userId = "driver",
        title = "Touge run",
        destinationLabel = "Hakone",
        distanceMeters = 12_345.0,
        durationSeconds = 900L,
        maxSpeedMph = 61.0,
        avgSpeedMph = 33.0,
        avgAccelerationMs2 = 1.2,
        maxAccelerationMs2 = 4.5,
        speedLimitViolations = 2L,
        maxExcessSpeedMph = 6.0,
        speedingDurationSeconds = 14L,
        mapStyle = "RALLY",
        lineStyle = "NEON_SOLID",
        lineColorKey = "AMBER",
        trafficSummary = "Clear",
        speedSamplesJson = """[{"t":1,"speed":30.0,"limit":45.0,"accel":0.5,"latG":0.1,"lonG":0.0}]""",
        routePointsJson = """[{"lat":35.2,"lng":139.0,"speed":30.0}]""",
        createdAtMs = 1_700_000_000_000L,
        updatedAtMs = 1_700_000_100_000L,
        syncedToCloud = false
    )

    @Test
    fun `snapshot round trips trips through json`() {
        val original = sampleTrip("trip_abc")
        val json = TripRepository.buildSnapshot(listOf(original), DriverPreferences(), 42L).toString()

        val parsed = JSONObject(json)
        assertEquals("Kudari", parsed.getString("app"))
        val restored = parsed.getJSONArray("trips").getJSONObject(0).toLocalTripEntity()

        // org.json may re-format numbers (30.0 -> 30), so compare the decoded samples.
        assertEquals(
            original.copy(syncedToCloud = true, speedSamplesJson = "", routePointsJson = ""),
            restored.copy(speedSamplesJson = "", routePointsJson = "")
        )
        assertEquals(parseSpeedSamplesJson(original.speedSamplesJson), parseSpeedSamplesJson(restored.speedSamplesJson))
        assertEquals(parseRoutePointsJson(original.routePointsJson), parseRoutePointsJson(restored.routePointsJson))
        assertEquals(1, parseSpeedSamplesJson(restored.speedSamplesJson).size)
    }

    @Test
    fun `timestamp keeps millisecond precision and ordering`() {
        val a = Timestamp(Date(1_700_000_000_123L))
        val b = Timestamp.fromEpochMillis(1_700_000_000_456L)
        assertEquals(1_700_000_000_123L, a.toDate().time)
        assertTrue(a < b)
    }

    @Test
    fun `no drive folder is picked by default`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = LocalBackupPreferencesStore(context)
        assertNull(store.backupSettings.value.driveFolderId)
        store.setDriveFolder("folder123", "My Drive / Kudari")
        assertEquals("folder123", LocalBackupPreferencesStore(context).backupSettings.value.driveFolderId)
    }
}
