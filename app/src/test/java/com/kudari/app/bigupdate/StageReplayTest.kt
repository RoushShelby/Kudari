package com.kudari.app.bigupdate

import com.kudari.app.data.TracePoint
import com.kudari.app.ui.screens.gapAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StageReplayTest {
    private fun run(secondsPer10m: Long, n: Int = 50) =
        (0 until n).map { TracePoint(30.5 + it * 0.00009, -97.8, it * secondsPer10m * 1000L) }

    @Test fun positionInterpolatesByTime() {
        val t = run(1)
        val mid = TracePoint.at(t, 1_500L)!!
        assertEquals((t[1].lat + t[2].lat) / 2, mid.lat, 1e-9)
        assertEquals(t.first(), TracePoint.at(t, -5L))
        assertEquals(t.last(), TracePoint.at(t, 999_999L))
        assertNull(TracePoint.at(emptyList(), 0L))
    }

    @Test fun thinKeepsEndsAndLimit() {
        val t = run(1, 1_000)
        val thin = TracePoint.thin(t, 100)
        assertEquals(100, thin.size)
        assertEquals(t.first(), thin.first())
        assertEquals(t.last(), thin.last())
        assertEquals(10, TracePoint.thin(run(1, 10), 100).size)
    }

    @Test fun gapShowsLatestBehindTheBest() {
        val best = run(1)
        val slower = run(2)
        val gap = gapAt(best, slower, 20_000L)!!
        // After 20 s the slower run is 10 points in; the best got there at 10 s.
        assertEquals(10_000L, gap)
        assertTrue(gapAt(best, best, 20_000L)!! == 0L)
        assertNull(gapAt(emptyList(), best, 1_000L))
    }
}
