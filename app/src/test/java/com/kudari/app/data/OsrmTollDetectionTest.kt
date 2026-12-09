package com.kudari.app.data

import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OsrmTollDetectionTest {

    private val provider = OsrmRoutingProvider(OkHttpClient())

    private fun route(vararg classes: List<String>): JSONObject {
        val intersections = JSONArray()
        classes.forEach { c ->
            val i = JSONObject()
            if (c.isNotEmpty()) i.put("classes", JSONArray(c))
            intersections.put(i)
        }
        val step = JSONObject().put("intersections", intersections)
        val leg = JSONObject().put("steps", JSONArray().put(step))
        return JSONObject().put("legs", JSONArray().put(leg))
    }

    @Test
    fun `a route on a toll road is flagged`() {
        assertTrue(provider.routeUsesTolls(route(emptyList(), listOf("motorway", "toll"))))
    }

    @Test
    fun `a route with no toll class is not flagged`() {
        assertFalse(provider.routeUsesTolls(route(emptyList(), listOf("motorway"))))
    }

    @Test
    fun `toll routes are dropped and toll free ones kept`() {
        val routes = JSONArray()
            .put(route(listOf("toll")))
            .put(route(listOf("motorway")))
        val kept = provider.withoutTolls(routes)
        assertEquals(1, kept.length())
        assertFalse(provider.routeUsesTolls(kept.getJSONObject(0)))
    }

    @Test
    fun `valhalla request avoids tolls and asks for OSRM format`() {
        val body = provider.buildValhallaRequest(
            listOf(-97.80 to 30.50, -97.83 to 30.60),
            wantAlternatives = true,
            avoidTolls = true
        )
        assertEquals("auto", body.getString("costing"))
        assertEquals("osrm", body.getString("format"))
        assertEquals("geojson", body.getString("shape_format"))
        assertEquals(0.0, body.getJSONObject("costing_options").getJSONObject("auto").getDouble("use_tolls"), 0.0)
        val first = body.getJSONArray("locations").getJSONObject(0)
        assertEquals(30.50, first.getDouble("lat"), 1e-9)
        assertEquals(-97.80, first.getDouble("lon"), 1e-9)
        assertEquals(2, body.getInt("alternates"))
    }

    @Test
    fun `valhalla request skips alternates with stops`() {
        val body = provider.buildValhallaRequest(
            listOf(-97.80 to 30.50, -97.81 to 30.55, -97.83 to 30.60),
            wantAlternatives = false,
            avoidTolls = false
        )
        assertFalse(body.has("alternates"))
        assertFalse(body.has("costing_options"))
        assertEquals(3, body.getJSONArray("locations").length())
    }

    @Test
    fun `polyline6 decodes to points`() {
        // Google's reference polyline at precision 6.
        val pts = provider.decodePolyline6("_izlhA~rlgdF_{geC~ywl@_kwzCn`{nI")
        assertEquals(3, pts.size)
        assertEquals(38.5, pts[0].lat, 1e-6)
        assertEquals(-120.2, pts[0].lng, 1e-6)
        assertEquals(43.252, pts[2].lat, 1e-6)
        assertEquals(-126.453, pts[2].lng, 1e-6)
    }
}
