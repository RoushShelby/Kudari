package com.kudari.app

import com.kudari.app.data.KnownSpeedLimits
import com.kudari.app.data.SpeedLimitResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KnownSpeedLimitsTest {
    private val lat = 30.50000
    private val lng = -97.70000

    private fun posted(mph: Int, wayId: Long, forward: Boolean? = true, name: String? = "Elm Street") =
        SpeedLimitResult(mph, name, true, wayId = wayId, highwayClass = "residential", forward = forward)

    @Test
    fun `a road that showed a posted limit keeps it when only a guess comes back`() {
        val store = KnownSpeedLimits()
        store.remember(posted(30, 11L), lat, lng, 90f, 0L)
        assertEquals(30, store.forWay(11L, true)?.mph)
        assertEquals(30, store.nearest(lat, lng + 0.0001, 92f)?.mph)
        // Driving the other way along the same street still finds it.
        assertEquals(30, store.nearest(lat, lng, 270f)?.mph)
    }

    @Test
    fun `a cross street or a far away point does not get the learned limit`() {
        val store = KnownSpeedLimits()
        store.remember(posted(30, 11L), lat, lng, 90f, 0L)
        assertNull(store.nearest(lat, lng, 0f))
        assertNull(store.nearest(lat + 0.01, lng, 90f))
        assertNull(store.forWay(99L, true))
    }

    @Test
    fun `stopped with two different limits in the same square stays a guess`() {
        val store = KnownSpeedLimits()
        store.remember(posted(30, 11L), lat, lng, 90f, 0L)
        assertEquals(30, store.nearest(lat, lng, null)?.mph)
        store.remember(posted(45, 12L, name = "Main Street"), lat, lng, 0f, 0L)
        assertNull(store.nearest(lat, lng, null))
    }

    @Test
    fun `a new posted limit replaces the learned one`() {
        val store = KnownSpeedLimits()
        store.remember(posted(30, 11L), lat, lng, 90f, 0L)
        store.remember(posted(25, 11L), lat, lng, 90f, 1L)
        assertEquals(25, store.forWay(11L, true)?.mph)
        assertEquals(1, store.size())
    }

    @Test
    fun `guesses and remembered answers are never learned`() {
        val store = KnownSpeedLimits()
        store.remember(SpeedLimitResult(45, "Elm Street", false, wayId = 11L), lat, lng, 90f, 0L)
        store.remember(posted(45, 12L).copy(fromMemory = true), lat, lng, 90f, 0L)
        assertEquals(0, store.size())
    }
}
