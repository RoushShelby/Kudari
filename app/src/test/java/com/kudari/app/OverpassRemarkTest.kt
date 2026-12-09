package com.kudari.app

import com.kudari.app.data.TrafficAndRoutingService
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverpassRemarkTest {
    @Test
    fun `timed out or failed overpass answers are not cached as road data`() {
        assertTrue(TrafficAndRoutingService.isOverpassError("runtime error: Query timed out in \"query\" at line 1 after 10 seconds."))
        assertTrue(TrafficAndRoutingService.isOverpassError("runtime error: Query run out of memory using about 2048 MB of RAM."))
        assertFalse(TrafficAndRoutingService.isOverpassError(""))
        assertFalse(TrafficAndRoutingService.isOverpassError(null))
    }
}
