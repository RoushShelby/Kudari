package com.kudari.app.ui.viewmodel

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
import com.kudari.app.data.LocalBackupPreferencesStore
import com.kudari.app.data.StageStore
import com.kudari.app.data.TrafficAndRoutingService
import com.kudari.app.data.TripRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ImportStageTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, KudariDatabase::class.java)
        .allowMainThreadQueries().build()
    private val prefs = LocalBackupPreferencesStore(context)
    private val stages = StageStore(context)
    private val store = ViewModelStore()
    private val vm = ViewModelProvider(
        store,
        viewModelFactory {
            initializer {
                KudariViewModel(
                    tripRepository = TripRepository(context, db.localTripDao(), prefs),
                    localPrefsStore = prefs,
                    trafficService = TrafficAndRoutingService(null),
                    gpsManager = GpsTelemetryManager(context),
                    currentUserId = null,
                    stageStore = stages
                )
            }
        }
    )[KudariViewModel::class.java]

    @After fun close() {
        store.clear()
        db.close()
    }

    private fun messageAfter(read: () -> String?): String {
        vm.importStageGpx("Hill", read)
        repeat(500) {
            shadowOf(Looper.getMainLooper()).idle()
            vm.session.value.statusMessage?.let { return it }
            Thread.sleep(10)
        }
        throw AssertionError("No message")
    }

    @Test fun aTrackIsReadOffTheMainThreadAndSaved() {
        var thread: Thread? = null
        val message = messageAfter {
            thread = Thread.currentThread()
            """<gpx><trk><name>Back road</name><trkseg><trkpt lat="30.0" lon="-97.0"/><trkpt lat="30.01" lon="-97.0"/><trkpt lat="30.02" lon="-97.0"/></trkseg></trk></gpx>"""
        }
        assertNotSame(Looper.getMainLooper().thread, thread)
        assertEquals(1, stages.stages.value.size)
        assertEquals("Imported stage \"${stages.stages.value.single().name}\"", message)
    }

    @Test fun aFileThatCannotBeReadSaysSo() {
        assertEquals("Couldn't read that file.", messageAfter { throw IOException("gone") })
        assertTrue(stages.stages.value.isEmpty())
    }

    @Test fun aFileWithoutATrackSaysSo() {
        assertEquals("That file has no GPX track or route to import.", messageAfter { "<gpx></gpx>" })
        assertTrue(stages.stages.value.isEmpty())
    }
}
