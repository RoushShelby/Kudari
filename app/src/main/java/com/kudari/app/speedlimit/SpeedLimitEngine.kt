package com.kudari.app.speedlimit

import android.content.Context
import android.util.Log
import com.kudari.app.data.AppIdentity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.cos
import kotlin.math.floor

/**
 * Road data for the speed limit system, in fixed tiles of about 2 km. Tiles are fetched once from
 * OpenStreetMap (Overpass, with backup mirrors) and kept compressed on the phone for 30 days, so
 * roads driven before need no network at all. The disk cache is capped at [DISK_CAP_BYTES]; the
 * least recently used tiles are dropped first.
 */
class RoadTileStore(context: Context?) {
    private val dir: File? = context?.let { File(it.applicationContext.cacheDir, "road-tiles").apply { mkdirs() } }
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()
    private val memory = object : LinkedHashMap<String, RoadTile>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RoadTile>?): Boolean = size > MEMORY_TILES
    }
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val failedUntil = ConcurrentHashMap<String, Long>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val trimLock = Mutex()

    /** Tiles already in memory covering the area around [lat],[lng]. Never touches the network. */
    fun loadedAround(lat: Double, lng: Double): List<RoadTile> = synchronized(memory) {
        keysAround(lat, lng).mapNotNull { memory[it] }
    }

    /**
     * Makes sure the tile under [lat],[lng] and any neighbour within 300 m are loaded (from disk, or
     * fetched in the background). Returns immediately.
     */
    fun ensureAround(lat: Double, lng: Double) {
        for (key in keysAround(lat, lng)) ensure(key)
    }

    private fun ensure(key: String) {
        if (synchronized(memory) { memory.containsKey(key) }) return
        if (System.currentTimeMillis() < (failedUntil[key] ?: 0L)) return
        if (!inFlight.add(key)) return
        scope.launch {
            try {
                val tile = readDisk(key) ?: fetch(key)?.also { writeDisk(key, it.second) }?.first
                if (tile != null) {
                    synchronized(memory) { memory[key] = tile }
                } else {
                    failedUntil[key] = System.currentTimeMillis() + RETRY_MS
                }
            } catch (e: Exception) {
                Log.d(TAG, "Road tile $key skipped: ${e.message}")
                failedUntil[key] = System.currentTimeMillis() + RETRY_MS
            } finally {
                inFlight.remove(key)
            }
        }
    }

    private fun readDisk(key: String): RoadTile? {
        val f = dir?.let { File(it, "$key.json.gz") } ?: return null
        if (!f.exists()) return null
        if (System.currentTimeMillis() - f.lastModified() > DISK_TTL_MS) {
            f.delete()
            return null
        }
        return try {
            val json = GZIPInputStream(f.inputStream()).bufferedReader().use { it.readText() }
            f.setLastModified(System.currentTimeMillis())
            RoadTile(key, RoadData.parseOverpassWays(json), f.lastModified())
        } catch (e: Exception) {
            f.delete()
            null
        }
    }

    private suspend fun writeDisk(key: String, json: String) {
        val d = dir ?: return
        runCatching {
            GZIPOutputStream(File(d, "$key.json.gz").outputStream()).bufferedWriter().use { it.write(json) }
        }
        trimLock.withLock { trimDisk(d) }
    }

    private fun trimDisk(d: File) {
        val files = d.listFiles()?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= DISK_CAP_BYTES) break
            total -= f.length()
            f.delete()
        }
    }

    private fun fetch(key: String): Pair<RoadTile, String>? {
        val (south, west) = tileOrigin(key)
        val north = south + TILE_DEG
        val east = west + TILE_DEG
        val ql = String.format(
            Locale.US,
            "[out:json][timeout:20];way[\"highway\"~\"^(%s)$\"](%.5f,%.5f,%.5f,%.5f);out body geom qt;",
            RoadData.DRIVABLE.joinToString("|"), south, west, north, east
        )
        val encoded = URLEncoder.encode(ql, "UTF-8")
        for (base in MIRRORS) {
            val request = Request.Builder()
                .url("$base?data=$encoded")
                .header("User-Agent", AppIdentity.USER_AGENT)
                .build()
            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val body = response.body?.string().orEmpty()
                    // Overpass reports overload as a 200 with a "remark"; treat that as a miss.
                    if (body.contains("\"remark\"") && body.contains("runtime error")) return@use
                    val ways = RoadData.parseOverpassWays(body)
                    return RoadTile(key, ways, System.currentTimeMillis()) to body
                }
            } catch (e: Exception) {
                Log.d(TAG, "Overpass mirror $base failed: ${e.message}")
            }
        }
        return null
    }

    /** Frees memory; disk tiles stay. */
    fun clearMemory() = synchronized(memory) { memory.clear() }

    companion object {
        private const val TAG = "RoadTiles"
        /** Tile size in degrees of latitude and longitude: about 2.2 km north to south. */
        const val TILE_DEG = 0.02
        const val MEMORY_TILES = 12
        const val DISK_CAP_BYTES = 30L * 1024 * 1024
        const val DISK_TTL_MS = 30L * 24 * 60 * 60 * 1000
        const val RETRY_MS = 45_000L
        val MIRRORS = listOf(
            "https://overpass-api.de/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter",
            "https://overpass.private.coffee/api/interpreter"
        )

        fun tileKey(lat: Double, lng: Double): String =
            "${floor(lat / TILE_DEG).toLong()}_${floor(lng / TILE_DEG).toLong()}"

        fun tileOrigin(key: String): Pair<Double, Double> {
            val (a, b) = key.split('_').map { it.toLong() }
            return a * TILE_DEG to b * TILE_DEG
        }

        /** The tile under the point, plus neighbours when the point is within 300 m of their edge. */
        fun keysAround(lat: Double, lng: Double): List<String> {
            val marginLat = 300.0 / 111_320.0
            val marginLng = 300.0 / (111_320.0 * cos(Math.toRadians(lat))).coerceAtLeast(1.0)
            val keys = LinkedHashSet<String>()
            for (dLat in listOf(0.0, -marginLat, marginLat)) {
                for (dLng in listOf(0.0, -marginLng, marginLng)) {
                    keys += tileKey(lat + dLat, lng + dLng)
                }
            }
            return keys.toList()
        }
    }
}

/**
 * The phone's speed limit system: loads road tiles around (and ahead of) the car and runs the
 * [SpeedLimitTracker] on each GPS fix. Shared by the phone screen and Android Auto.
 */
class SpeedLimitEngine(context: Context?) {
    private val store = RoadTileStore(context)
    private val tracker = SpeedLimitTracker()
    private val lock = Any()

    /**
     * Reading for this fix. [aheadLat]/[aheadLng] is a point some way ahead (along the route or the
     * heading) whose tiles are loaded early, so a new area is ready before the car gets there.
     */
    suspend fun onFix(
        lat: Double,
        lng: Double,
        speedMph: Double,
        bearingDeg: Float?,
        accuracyMeters: Float,
        aheadLat: Double? = null,
        aheadLng: Double? = null,
        nowMs: Long = System.currentTimeMillis()
    ): SpeedLimitReading = withContext(Dispatchers.Default) {
        store.ensureAround(lat, lng)
        if (aheadLat != null && aheadLng != null) store.ensureAround(aheadLat, aheadLng)
        val tiles = store.loadedAround(lat, lng)
        synchronized(lock) {
            tracker.onFix(
                lat = lat,
                lng = lng,
                speedMph = speedMph,
                bearingDeg = bearingDeg?.takeIf { it > 0f && speedMph >= 4.0 }?.toDouble(),
                accuracyMeters = accuracyMeters.toDouble().takeIf { it > 0.0 } ?: 10.0,
                tiles = tiles,
                nowMs = nowMs
            )
        }
    }

    fun reset() = synchronized(lock) { tracker.reset() }

    fun trimMemory() = store.clearMemory()
}
