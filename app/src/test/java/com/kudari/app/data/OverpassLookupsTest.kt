package com.kudari.app.data

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Camera, hazard and place lookups against a made-up map server. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OverpassLookupsTest {
    private var answer = """{"elements":[{"type":"node","id":1,"lat":30.0,"lon":-97.0,"tags":{"highway":"speed_camera"}}]}"""
    private var asked = 0
    private val service = TrafficAndRoutingService(
        client = OkHttpClient.Builder().addInterceptor { chain ->
            asked++
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(answer.toResponseBody("application/json".toMediaType())).build()
        }.build()
    )

    @Test fun drivingTenKilometersAsksForCamerasAFewTimesOnly() = runBlocking {
        // A fix every 25 m, straight north.
        for (i in 0..400) assertEquals(1, service.fetchNearbyOsmMarkers(30.0001 + i * 0.000225, -97.005).getOrThrow().size)
        assertTrue("asked $asked times", asked in 4..6)
    }

    @Test fun aFailedAnswerIsNotTakenForAnEmptyMap() = runBlocking {
        answer = """{"elements":[],"remark":"runtime error: Query timed out in \"query\" at line 1 after 8 seconds."}"""
        assertTrue(service.fetchNearbyOsmMarkers(30.0, -97.0).isFailure)
        assertTrue(service.fetchNearbyMapPois(30.0, -97.0).isFailure)
        assertEquals(null, service.cachedPois(30.0, -97.0))
    }
}
