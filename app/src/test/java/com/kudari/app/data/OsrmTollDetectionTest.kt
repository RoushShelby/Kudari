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
}
