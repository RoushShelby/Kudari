package com.kudari.app

import com.kudari.app.model.RoadReportType
import com.kudari.app.model.RouteTrafficAlert
import com.kudari.app.model.RouteTrafficWarning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteTrafficWarningTest {

    private val crash = RouteTrafficAlert("tomtom_a1", RoadReportType.ACCIDENT, "Crash • I-35 • Accident (TomTom)")

    @Test
    fun `crash on the route is named with its road and delay`() {
        val msg = RouteTrafficWarning.message(listOf(crash), delayMin = 13, firstLook = false)!!
        assertEquals("Crash on your route (I-35 • Accident). Traffic is adding about 13 min.", msg.text)
        assertTrue(msg.spoken.contains("Crash reported on your route"))
        assertTrue(msg.spoken.contains("13 minutes"))
    }

    @Test
    fun `heavy traffic alone is only mentioned when the route is first planned`() {
        assertEquals(
            "Heavy traffic on your route. Traffic is adding about 8 min.",
            RouteTrafficWarning.message(emptyList(), delayMin = 8, firstLook = true)!!.text
        )
        assertNull(RouteTrafficWarning.message(emptyList(), delayMin = 8, firstLook = false))
        assertNull(RouteTrafficWarning.message(emptyList(), delayMin = 1, firstLook = true))
    }

    @Test
    fun `extra alerts are counted`() {
        val jam = RouteTrafficAlert("j", RoadReportType.TRAFFIC_JAM, "Heavy Traffic (TomTom)")
        val msg = RouteTrafficWarning.message(listOf(crash, jam), delayMin = 0, firstLook = false)!!
        assertEquals("Crash on your route (I-35 • Accident) and 1 more alert.", msg.text)
    }
}
