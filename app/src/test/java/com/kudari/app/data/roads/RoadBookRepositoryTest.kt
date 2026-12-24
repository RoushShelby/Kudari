package com.kudari.app.data.roads

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.data.KudariDatabase
import com.kudari.app.data.LocalBackupPreferencesStore
import com.kudari.app.data.TripRepository
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.model.MapStyle
import com.kudari.app.model.RouteLineColor
import com.kudari.app.model.RouteLineStyle
import com.kudari.app.model.RoutePointSample
import com.kudari.app.speedlimit.RoadTile
import com.kudari.app.speedlimit.RoadWay
import com.kudari.app.ui.screens.RoadBookRow
import com.kudari.app.ui.theme.AppUiStyle
import com.kudari.app.ui.theme.LocalUiStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** From a saved drive to its roads on screen, with a real database and a made-up road map. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoadBookRepositoryTest {
    @get:Rule val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, KudariDatabase::class.java)
        .allowMainThreadQueries().build()
    private val trips = TripRepository(context, db.localTripDao(), LocalBackupPreferencesStore(context))
    private val recording = MutableStateFlow(false)
    private val map = MadeUpMap()
    private val roads = RoadBookRepository(context, map, recording, GarageRepository(context, db.garageCarDao()))
    private val job = Job()

    @After fun close() {
        runBlocking { job.cancelAndJoin() }
        db.close()
    }

    /** Old Mill Road runs north for 4 km in two pieces; Fern Lane leaves it halfway, to the east. */
    private class MadeUpMap : RoadSource {
        @Volatile var works = true
        @Volatile var tooBig = false
        @Volatile var asked = 0

        private fun road(id: Long, name: String, nodes: LongArray, lats: DoubleArray, lngs: DoubleArray) =
            RoadWay(id, "tertiary", name, null, 0, null, null, nodes, lats, lngs)

        private val all = listOf(
            road(1, "Old Mill Road", longArrayOf(1, 2), doubleArrayOf(30.001, 30.019), doubleArrayOf(-97.51, -97.51)),
            road(2, "Old Mill Road", longArrayOf(2, 3), doubleArrayOf(30.019, 30.037), doubleArrayOf(-97.51, -97.51)),
            road(3, "Fern Lane", longArrayOf(2, 4), doubleArrayOf(30.019, 30.019), doubleArrayOf(-97.51, -97.49))
        )

        override suspend fun tile(key: String, mayDownload: Boolean): RoadTile? {
            asked++
            if (tooBig) throw OutOfMemoryError("made up")
            return if (works && mayDownload) RoadTile(key, all, 0L) else null
        }

        override suspend fun ways(query: String) = if (works) all else null
    }

    private suspend fun driveNorth(id: String, from: Double = 30.002, to: Double = 30.018) {
        val steps = 120
        trips.saveTrip(
            userId = null, cloudBackupEnabled = false, title = "Drive", destinationLabel = "",
            distanceMeters = (to - from) * 111_195, durationSeconds = steps.toLong(), maxSpeedMph = 40.0, avgSpeedMph = 35.0,
            avgAccelerationMs2 = 0.0, maxAccelerationMs2 = 0.0, speedLimitViolations = 0,
            maxExcessSpeedMph = 0.0, speedingDurationSeconds = 0, mapStyle = MapStyle.MODERN,
            lineStyle = RouteLineStyle.NEON_SOLID, lineColor = RouteLineColor.AMBER,
            trafficSummary = "", speedSamples = emptyList(),
            routePoints = List(steps + 1) { RoutePointSample(from + (to - from) * it / steps, -97.51, 35.0) },
            tripId = id
        ).getOrThrow()
    }

    private fun start() = roads.start(CoroutineScope(Dispatchers.Default + job))

    private suspend fun book(ready: (RoadBook) -> Boolean): RoadBook =
        withTimeout(20_000) { roads.book.filterNotNull().first(ready) }

    @Test fun aSavedDriveFillsTheBook() = runBlocking {
        driveNorth("one")
        start()
        val book = book { it.roads.isNotEmpty() }
        val road = book.roads.single()
        assertEquals("Old Mill Road", road.title)
        assertEquals(1_780.0, road.drivenMeters, 120.0)
        assertEquals(RoadTier.STRAIGHT, road.tier)
        assertNull("not looked up yet", road.totalMeters)
        assertEquals(0, book.waiting)
        assertEquals(listOf("Old Mill Road"), book.finds.getValue("one").roads.map { it.entry.title })

        assertTrue(roads.lookUpWhole(road))
        assertEquals(4_003.0, roads.book.value!!.roads.single().totalMeters!!, 40.0)
    }

    @Test fun aSecondDriveOnTheSameRoadFindsNothingNew() = runBlocking {
        driveNorth("one")
        Thread.sleep(5)
        driveNorth("two")
        start()
        val book = book { it.waiting == 0 && it.roads.isNotEmpty() }
        assertEquals(2, book.roads.single().drives)
        assertTrue(book.finds.getValue("two").roads.none { it.newMeters > 100 })
    }

    @Test fun nothingIsLookedUpDuringADrive() = runBlocking {
        recording.value = true
        driveNorth("one")
        start()
        assertEquals(1, book { it.waiting > 0 }.waiting)
        Thread.sleep(300)
        assertTrue(roads.book.value!!.roads.isEmpty())
        recording.value = false
        assertEquals(1, book { it.waiting == 0 }.roads.size)
    }

    @Test fun theBookRestsWhileADriveIsBeingSaved() = runBlocking {
        driveNorth("one")
        start()
        val before = book { it.waiting == 0 && it.roads.isNotEmpty() }
        recording.value = true
        // The drive in progress is saved over and over, a little longer each time.
        for (north in listOf(30.008, 30.012, 30.016)) {
            driveNorth("two", to = north)
            Thread.sleep(300)
            assertSame(before, roads.book.value)
        }
        recording.value = false
        val after = book { it.waiting == 0 && it.roads.single().drives == 2 }
        assertTrue("two" in after.finds)
    }

    @Test fun runningOutOfMemoryIsNotACrash() = runBlocking {
        map.tooBig = true
        driveNorth("one")
        start()
        book { it.waiting == 1 }
        withTimeout(20_000) { while (map.asked == 0) delay(20) }
        map.tooBig = false
        // The next saved drive starts a new round, so the updates must still be running.
        driveNorth("two")
        assertEquals(2, book { it.waiting == 0 && it.roads.isNotEmpty() }.roads.single().drives)
    }

    @Test fun aDriveWaitsWhileTheMapServerIsDown() = runBlocking {
        map.works = false
        driveNorth("one")
        start()
        val book = book { it.waiting == 1 }
        assertTrue(book.roads.isEmpty())
    }

    @Test fun aDeletedDriveTakesItsRoadsAlong() = runBlocking {
        driveNorth("one")
        start()
        book { it.roads.isNotEmpty() }
        db.localTripDao().deleteTripById("one")
        book { it.roads.isEmpty() && it.waiting == 0 }
        val saved = File(context.filesDir, "garage/roads").walk().filter { it.isFile }.joinToString { it.readText() }
        assertFalse(saved, "Old Mill" in saved)
    }

    @Test fun theBookOpensInTheRallyLook() = openTheBook(AppUiStyle.RALLY)

    @Test fun theBookOpensInTheMinimalLook() = openTheBook(AppUiStyle.MINIMAL)

    private fun openTheBook(style: AppUiStyle) {
        runBlocking {
            driveNorth("one")
            start()
            book { it.roads.isNotEmpty() }
        }
        compose.setContent {
            CompositionLocalProvider(LocalUiStyle provides style) {
                RoadBookRow(roads, cars = emptyList(), useMetric = false)
            }
        }
        compose.onNodeWithText("1 road, newest: Old Mill Road").assertIsDisplayed()
        compose.onNodeWithTag("garage_road_book").performClick()
        compose.onNodeWithTag("road_book_most_driven").performClick()
        compose.onNodeWithTag("road_1").performClick()
        compose.onNodeWithTag("road_page").assertIsDisplayed()
        // Opening the page looks up the rest of the road.
        compose.waitUntil(20_000) { roads.book.value!!.roads.single().totalMeters != null }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithTag("road_page").fetchSemanticsNodes().isNotEmpty())
    }
}
