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
import com.kudari.app.model.DriveTrip
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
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

  /** The list on screen follows every kind of change, though only changed drives are read again. */
  @Test fun listOfDrivesFollowsEveryChange() = runTest {
    suspend fun shown() = repo.observeTrips(null, false).first().map { it.title to it.distanceMeters }
    val seen = Channel<List<DriveTrip>>(Channel.UNLIMITED)
    val watching = launch { repo.observeTrips(null, false).collect { seen.send(it) } }
    suspend fun next(ready: (List<DriveTrip>) -> Boolean): List<DriveTrip> {
      while (true) seen.receive().let { if (ready(it)) return it }
    }
    next { it.isEmpty() }
    save("old", "Old", 100.0)
    val old = next { it.size == 1 }.single()
    save("new", "New (unfinished)", 50.0)
    next { it.size == 2 }
    save("new", "New", 900.0)
    val both = next { list -> list.any { it.title == "New" } }
    assertEquals(900.0, both.single { it.id == "new" }.distanceMeters, 0.0)
    assertSame("An unchanged drive was read again", old, both.single { it.id == "old" })
    repo.renameTrip(null, false, "old", "Renamed")
    next { list -> list.any { it.title == "Renamed" } }
    repo.deleteTrip(null, false, "new")
    assertEquals(listOf("old"), next { it.size == 1 }.map { it.id })
    assertEquals(listOf("Renamed" to 100.0), shown())
    watching.cancel()
  }
}
