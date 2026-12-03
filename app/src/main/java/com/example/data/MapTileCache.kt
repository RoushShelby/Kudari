package com.example.data

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.model.MapStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class MapTileCache {
    val vectorTileEngine = VectorMapTileEngine()

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    // In-memory LRU cache holding up to 160 decoded OpenStreetMap tiles
    private val memoryCache = object : LruCache<String, ImageBitmap>(160) {}
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    fun getCachedTile(style: MapStyle, z: Int, x: Int, y: Int): ImageBitmap? {
        return memoryCache.get(tileKey(style, z, x, y))
    }

    fun isTilePending(style: MapStyle, z: Int, x: Int, y: Int): Boolean {
        return inFlight.contains(tileKey(style, z, x, y))
    }

    suspend fun fetchTile(style: MapStyle, z: Int, x: Int, y: Int): ImageBitmap? {
        val key = tileKey(style, z, x, y)
        memoryCache.get(key)?.let { return it }
        if (!inFlight.add(key)) return null

        return withContext(Dispatchers.IO) {
            try {
                val primaryUrl = style.tileUrlTemplate
                    .replace("{z}", z.toString())
                    .replace("{x}", x.toString())
                    .replace("{y}", y.toString())

                val imageBitmap = downloadTile(primaryUrl)
                    ?: downloadTile("https://a.tile.openstreetmap.fr/hot/$z/$x/$y.png")

                if (imageBitmap != null) {
                    memoryCache.put(key, imageBitmap)
                }
                imageBitmap
            } catch (_: Exception) {
                null
            } finally {
                inFlight.remove(key)
            }
        }
    }

    private fun downloadTile(url: String): ImageBitmap? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "DrivePulseAndroid/1.0 (+https://drivepulse.app)")
            .header("Referer", "https://drivepulse.app/")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val bytes = response.body?.bytes() ?: return null
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            return bmp.asImageBitmap()
        }
    }

    private fun tileKey(style: MapStyle, z: Int, x: Int, y: Int): String =
        "${style.name}_${z}_${x}_${y}"
}
