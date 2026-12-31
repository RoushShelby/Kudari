package com.kudari.app.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MapTileAddressTest {
    private val current = "https://tiles.openfreemap.org/planet/now/{z}/{x}/{y}.pbf"
    private var online = false
    private var asked = 0
    private var now = 1_000_000L
    private val engine = VectorMapTileEngine(
        client = OkHttpClient.Builder().addInterceptor { chain ->
            asked++
            if (!online) throw IOException("offline")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"tiles":["$current"]}""".toResponseBody("application/json".toMediaType())).build()
        }.build(),
        nowMs = { now }
    )

    @Test fun startingOfflineDoesNotKeepTheOldMapAddress() {
        assertNotEquals(current, engine.ensureTileTemplate())
        // Not asked again for every tile of the map.
        online = true
        assertNotEquals(current, engine.ensureTileTemplate())
        assertEquals(1, asked)
        now += VectorMapTileEngine.TEMPLATE_RETRY_MS
        assertEquals(current, engine.ensureTileTemplate())
        assertEquals(current, engine.ensureTileTemplate())
        assertEquals(2, asked)
    }
}
