package com.kudari.app.data.garage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.data.KudariDatabase
import com.kudari.app.data.LocalTripEntity
import com.kudari.app.data.encodeRoutePointsJson
import com.kudari.app.data.roads.RoadBook
import com.kudari.app.model.RoutePointSample
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From saved drives to earned achievements, with a real database. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AchievementTrackerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, KudariDatabase::class.java).allowMainThreadQueries().build()
    private val garage = GarageRepository(context, db.garageCarDao())
    private val recording = MutableStateFlow(false)
    private val job = Job()
    private val backups = MutableStateFlow(0)
    private val tracker = AchievementTracker(garage, MutableStateFlow<RoadBook?>(null), recording, onEarned = { backups.value++ })

    @After fun close() {
        runBlocking { job.cancelAndJoin() }
        db.close()
    }

    /** A drive that ended at [atMs], back where it began. */
    private suspend fun save(id: String, atMs: Long, miles: Double, car: String = "") = db.localTripDao().upsertTrip(
        LocalTripEntity(
            id = id, userId = "", title = "", destinationLabel = "", distanceMeters = miles * 1609.344, durationSeconds = 3_600,
            maxSpeedMph = 0.0, avgSpeedMph = 0.0, avgAccelerationMs2 = 0.0, maxAccelerationMs2 = 0.0, speedLimitViolations = 0,
            maxExcessSpeedMph = 0.0, speedingDurationSeconds = 0, mapStyle = "", lineStyle = "", lineColorKey = "", trafficSummary = "",
            speedSamplesJson = "[]",
            routePointsJson = encodeRoutePointsJson(listOf(0.0, 0.01, 0.0).map { RoutePointSample(30.0 + it, -97.0, 30.0) }),
            createdAtMs = atMs, updatedAtMs = atMs, syncedToCloud = false, vehicleId = car
        )
    )

    /** Waits until the saved achievements are [ready]. The test runs on the main thread, which would tell of a change. */
    private suspend fun stored(ready: (Map<GarageAchievement, Long>) -> Boolean): Map<GarageAchievement, Long> = withTimeout(20_000) {
        while (!ready(garage.store.achievements)) delay(50)
        garage.store.achievements
    }

    @Test fun savedDrivesEarnAchievementsButNotWhileDriving() = runBlocking {
        save("old", 1_000_000_000L, miles = 330.0)
        tracker.start(CoroutineScope(Dispatchers.Default + job))
        val earned = stored { it.isNotEmpty() }
        assertEquals("dated by its drive", 1_000_000_000L, earned[GarageAchievement.GREEN_HELL])
        assertTrue(GarageAchievement.JUST_GETTING_GAS in earned)
        withTimeout(20_000) { tracker.unseen.first { GarageAchievement.GREEN_HELL in it } }
        withTimeout(20_000) { backups.first { it == 1 } }
        assertEquals(330.0, tracker.progress.value.getValue(GarageAchievement.KENS_MILES).amount, 0.01)
        tracker.markSeen(tracker.unseen.value)
        assertTrue(tracker.unseen.value.isEmpty())

        recording.value = true
        delay(100)
        save("now", 2_000_000_000L, miles = 2_700.0)
        delay(1_500)
        assertFalse(GarageAchievement.KENS_MILES in garage.store.achievements)
        recording.value = false
        withTimeout(20_000) { tracker.unseen.first { GarageAchievement.KENS_MILES in it } }

        // What is earned stays, even without its drives.
        db.localTripDao().deleteTripById("old")
        db.localTripDao().deleteTripById("now")
        withTimeout(20_000) { tracker.progress.first { it.getValue(GarageAchievement.KENS_MILES).amount == 0.0 } }
        assertTrue(GarageAchievement.KENS_MILES in garage.store.achievements)
    }

    @Test fun aDriveMovedToAnotherCarTakesWhatItEarnedWithIt() = runBlocking {
        val devil = GarageAchievement.DEVILS_MACHINE
        suspend fun until(atMs: Long?) = stored { it[devil] == atMs }
        save("a", 1_000_000_000L, miles = 900.0, car = "red")
        save("b", 2_000_000_000L, miles = 200.0, car = "red")
        tracker.start(CoroutineScope(Dispatchers.Default + job))
        until(2_000_000_000L)
        withTimeout(20_000) { tracker.unseen.first { devil in it } }

        // It was the other car: neither has 1,000 miles now.
        save("b", 2_000_000_000L, miles = 200.0, car = "blue")
        until(null)
        withTimeout(20_000) { tracker.unseen.first { devil !in it } }
        assertTrue("not about one car", GarageAchievement.GREEN_HELL in garage.store.achievements)

        // The right car earns it with a later drive, and keeps it when that drive is deleted.
        save("c", 3_000_000_000L, miles = 800.0, car = "blue")
        until(3_000_000_000L)
        // Saved just before the progress is, so wait for both. Otherwise the next two changes are checked as one.
        withTimeout(20_000) { tracker.progress.first { it.getValue(devil).amount >= 1_000.0 } }
        db.localTripDao().deleteTripById("c")
        withTimeout(20_000) { tracker.progress.first { it.getValue(devil).amount < 1_000.0 } }
        assertTrue(devil in garage.store.achievements)

        // Moving a drive that had nothing to do with it doesn't take it away.
        save("a", 1_000_000_000L, miles = 900.0, car = "green")
        withTimeout(20_000) { tracker.progress.first { it.getValue(devil).amount == 900.0 } }
        delay(1_500)
        assertTrue(devil in garage.store.achievements)
    }

    /** Only in the combined branch: the which-car question and the achievements together. */
    @Test fun answeringWhichCarMovesTheAchievementToo() = runBlocking<Unit> {
        val devil = GarageAchievement.DEVILS_MACHINE
        suspend fun until(atMs: Long?) = stored { it[devil] == atMs }
        save("a", 1_000_000_000L, miles = 900.0, car = "red")
        save("b", 2_000_000_000L, miles = 200.0, car = "red")
        tracker.start(CoroutineScope(Dispatchers.Default + job))
        until(2_000_000_000L)

        garage.setDriveCar("b", "blue")
        until(null)
        // Changing the answer back earns it again, dated by the drive.
        garage.setDriveCar("b", "red")
        until(2_000_000_000L)
    }
}
