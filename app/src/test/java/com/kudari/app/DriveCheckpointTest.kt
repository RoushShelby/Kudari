package com.kudari.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.data.KudariDatabase
import com.kudari.app.data.LocalBackupPreferencesStore
import com.kudari.app.data.TripRepository
import com.kudari.app.model.MapStyle
import com.kudari.app.model.RouteLineColor
import com.kudari.app.model.RouteLineStyle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Checkpoints and the final save of one drive share a trip id, so they leave exactly one trip. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DriveCheckpointTest {
  private val context = ApplicationProvider.getApplicationContext<Context>()
  private val db = Room.inMemoryDatabaseBuilder(context, KudariDatabase::class.java)
    .allowMainThreadQueries().build()
  private val repo = TripRepository(context, db.localTripDao(), LocalBackupPreferencesStore(context))

  @After fun close() = db.close()

  private suspend fun save(id: String, title: String, meters: Double) = repo.saveTrip(
    userId = null, cloudBackupEnabled = false, title = title, destinationLabel = "",
    distanceMeters = meters, durationSeconds = 60, maxSpeedMph = 30.0, avgSpeedMph = 20.0,
    avgAccelerationMs2 = 0.0, maxAccelerationMs2 = 0.0, speedLimitViolations = 0,
    maxExcessSpeedMph = 0.0, speedingDurationSeconds = 0, mapStyle = MapStyle.MODERN,
    lineStyle = RouteLineStyle.NEON_SOLID, lineColor = RouteLineColor.AMBER,
    trafficSummary = "", speedSamples = emptyList(), routePoints = emptyList(), tripId = id
  ).getOrThrow()

  @Test fun finalSaveReplacesCheckpoint() = runTest {
    val id = TripRepository.newTripId()
    save(id, "Drive (unfinished)", 100.0)
    save(id, "Drive (unfinished)", 400.0)
    save(id, "Drive", 900.0)
    val trips = db.localTripDao().getAllTrips()
    assertEquals(1, trips.size)
    assertEquals(id, trips.single().id)
    assertEquals("Drive", trips.single().title)
  }
}
