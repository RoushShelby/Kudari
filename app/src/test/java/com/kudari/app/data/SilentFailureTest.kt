package com.kudari.app.data

import com.kudari.app.model.DriverPreferences
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SilentFailureTest {

    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `cancellation is rethrown`() {
        try {
            CancellationException("cancelled").rethrowIfCancellation()
            fail("expected cancellation to be rethrown")
        } catch (e: CancellationException) {
            assertEquals("cancelled", e.message)
        }
    }

    @Test
    fun `ordinary errors are not rethrown`() {
        IOException("offline").rethrowIfCancellation()
        IllegalStateException("bad").rethrowIfCancellation()
    }

    private fun backup(vararg trips: String) = JSONObject(
        """{"app":"Kudari","version":1,"trips":[${trips.joinToString(",")}]}"""
    )

    @Test
    fun `unreadable backup drives are split out, not dropped`() {
        val good = """{"id":"trip_good","title":"Hill run","createdAtMs":1,"updatedAtMs":2}"""
        val noId = """{"title":"From a newer version","futureField":7}"""
        val split = TripRepository.splitSnapshotTrips(backup(good, noId))
        assertEquals(listOf("trip_good"), split.readable.map { it.id })
        assertEquals(1, split.unreadable.size)
        assertEquals(7, split.unreadable[0].getInt("futureField"))
    }

    @Test
    fun `upload writes unreadable drives back unchanged`() {
        val kept = JSONObject("""{"title":"From a newer version","futureField":7}""")
        val snapshot = TripRepository.buildSnapshot(emptyList(), DriverPreferences(), 42L, preservedTrips = listOf(kept))
        val trips = snapshot.getJSONArray("trips")
        assertEquals(1, trips.length())
        assertEquals(7, trips.getJSONObject(0).getInt("futureField"))
    }

    @Test
    fun `kept drives survive a restart and clear when none are left`() {
        val store = UnreadableBackupTrips(tmp.root)
        assertTrue(store.load().isEmpty())
        store.save(listOf(JSONObject("""{"futureField":1}"""), JSONObject("""{"futureField":2}""")))
        assertEquals(listOf(1, 2), UnreadableBackupTrips(tmp.root).load().map { it.getInt("futureField") })
        store.save(emptyList())
        assertTrue(UnreadableBackupTrips(tmp.root).load().isEmpty())
    }
}
