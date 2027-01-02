package com.kudari.app.speedlimit

import android.content.Context
import android.util.Log
import com.kudari.app.data.AppIdentity
import com.kudari.app.navigation.RoadControlNode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.cos
import kotlin.math.floor

/**
 * Road data for the speed limit system, in fixed tiles of about 2 km. Tiles are fetched once from
 * OpenStreetMap (Overpass, with backup mirrors) and kept compressed on the phone, so roads driven
 * before need no network at all. A tile older than [REFRESH_AFTER_MS] is still used straight away
 * and a fresh copy is fetched behind it, so changed limits reach roads driven every day. The disk
 * cache is capped at [DISK_CAP_BYTES]; the tiles fetched longest ago are dropped first.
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
    private val oldTilesLock = Any()
    private var oldTilesChecked = false
    // One Overpass request at a time: the public servers allow only a couple of parallel requests
    // per phone and answer the rest with "too many requests", which used to fail every tile.
    private val fetchLock = Mutex()
    /** Mirror -> time it may be used again after failing. */
    private val mirrorRestUntil = ConcurrentHashMap<String, Long>()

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

    /** The traffic lights in every tile now in memory. Never touches the network. */
    fun loadedLights(): List<RoadControlNode> = synchronized(memory) { memory.values.flatMap { it.lights } }

    /** Lights in the tiles now in memory that the map data most likely has wrong. */
    fun loadedDoubtfulLights(): List<RoadControlNode> = synchronized(memory) { memory.values.flatMap { it.doubtfulLights } }

    /** True when the tile under the point is loaded (so the map matcher has roads to work with). */
    fun hasTileAt(lat: Double, lng: Double): Boolean = synchronized(memory) { memory.containsKey(tileKey(lat, lng)) }

    private fun ensure(key: String) {
        if (synchronized(memory) { memory.containsKey(key) }) return
        if (System.currentTimeMillis() < (failedUntil[key] ?: 0L)) return
        if (!inFlight.add(key)) return
        scope.launch {
            try {
                val tile = readDisk(key) ?: download(key)
                if (tile != null) {
                    synchronized(memory) { memory[key] = tile }
                } else {
                    failedUntil[key] = System.currentTimeMillis() + RETRY_MS
                }
                if (tile != null && needsRefresh(tile.fetchedAtMs, System.currentTimeMillis())) {
                    // No signal or a busy server: the saved copy simply stays in use.
                    fetchLock.withLock { fetch(key) }?.let { (fresh, json) ->
                        synchronized(memory) { memory[key] = fresh }
                        writeDisk(key, json)
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "Road tile $key skipped: ${e.message}")
                failedUntil[key] = System.currentTimeMillis() + RETRY_MS
            } finally {
                inFlight.remove(key)
            }
        }
    }

    private suspend fun download(key: String): RoadTile? {
        // The car needs this one now, so whatever the Road Book is downloading can wait.
        historyCall?.cancel()
        return fetchLock.withLock {
            // Another fix may have loaded it while this one waited its turn.
            synchronized(memory) { memory[key] } ?: fetch(key)?.also { writeDisk(key, it.second) }?.first
        }
    }

    @Volatile private var historyCall: Call? = null
    private val historyLock = Mutex()
    private var nextHistoryFetchMs = 0L

    /**
     * A tile for looking up the roads of a saved drive: from memory or disk, or downloaded when
     * [mayDownload]. Downloads go one at a time with a pause between them, ask only one server,
     * and give way to the speed limits of the drive going on now.
     */
    suspend fun tileForHistory(key: String, mayDownload: Boolean): RoadTile? = withContext(Dispatchers.IO) {
        synchronized(memory) { memory[key] }?.let { return@withContext it }
        readDisk(key)?.let { return@withContext it }
        if (!mayDownload) return@withContext null
        val (south, west) = tileOrigin(key)
        val body = historyQuery(tileQuery(south, west)) ?: return@withContext null
        writeDisk(key, body)
        RoadData.parseTile(key, body, System.currentTimeMillis())
    }

    /** Asks for a whole road by name or number, with the same manners as [tileForHistory]. */
    suspend fun waysForHistory(query: String): List<RoadWay>? = withContext(Dispatchers.IO) {
        historyQuery(query)?.let(RoadData::parseOverpassWays)
    }

    private suspend fun historyQuery(ql: String): String? = historyLock.withLock {
        delay((nextHistoryFetchMs - System.currentTimeMillis()).coerceIn(0L, HISTORY_GAP_MS))
        val now = System.currentTimeMillis()
        val base = MIRRORS.firstOrNull { (mirrorRestUntil[it] ?: 0L) <= now } ?: return@withLock null
        try {
            fetchLock.withLock {
                try {
                    ask(base, ql) { historyCall = it }
                } finally {
                    historyCall = null
                }
            }
        } finally {
            nextHistoryFetchMs = System.currentTimeMillis() + HISTORY_GAP_MS
        }
    }

    private fun readDisk(key: String): RoadTile? {
        val d = dir ?: return null
        synchronized(oldTilesLock) {
            if (!oldTilesChecked) {
                oldTilesChecked = true
                markOldTiles(d)
            }
        }
        val f = File(d, "$key.json.gz")
        if (!f.exists()) return null
        return try {
            val json = GZIPInputStream(f.inputStream()).bufferedReader().use { it.readText() }
            if (!isUsableAnswer(json)) {
                // An error page saved by an older version as if it were an empty area: refetch.
                f.delete()
                return null
            }
            // The file's date is when it was fetched. It must not be touched here: doing so used to
            // keep the roads driven most often on their first copy forever.
            RoadData.parseTile(key, json, f.lastModified())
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
        val files = d.listFiles()?.filter { it.name.endsWith(".json.gz") }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= DISK_CAP_BYTES) break
            total -= f.length()
            f.delete()
        }
    }

    private fun fetch(key: String): Pair<RoadTile, String>? {
        val (south, west) = tileOrigin(key)
        val ql = tileQuery(south, west)
        val now = System.currentTimeMillis()
        // Healthy mirrors first, then any resting ones as a last try.
        val order = MIRRORS.sortedBy { if ((mirrorRestUntil[it] ?: 0L) > now) 1 else 0 }
        for (base in order) {
            val body = ask(base, ql) ?: continue
            return RoadData.parseTile(key, body, System.currentTimeMillis()) to body
        }
        return null
    }

    /** One request brings both the roads and the traffic lights of a tile. */
    internal fun tileQuery(south: Double, west: Double): String = String.format(
        Locale.US,
        "[out:json][timeout:25][bbox:%.5f,%.5f,%.5f,%.5f];" +
            "(way[\"highway\"~\"^(%s)$\"];node[\"highway\"=\"traffic_signals\"];" +
            "node[\"highway\"=\"crossing\"][\"crossing\"=\"traffic_signals\"];);out body geom qt;",
        south, west, south + TILE_DEG, west + TILE_DEG, RoadData.DRIVABLE.joinToString("|")
    )

    /** One request to one server. Null when it gave no usable answer; it then rests a while. */
    private fun ask(base: String, ql: String, onCall: (Call) -> Unit = {}): String? {
        val request = Request.Builder()
            .url(base)
            .post(FormBody.Builder().add("data", ql).build())
            .header("User-Agent", AppIdentity.USER_AGENT)
            .build()
        val call = client.newCall(request).also(onCall)
        try {
            call.execute().use { response ->
                val body = if (response.isSuccessful) response.body?.string().orEmpty() else ""
                if (isUsableAnswer(body)) {
                    mirrorRestUntil.remove(base)
                    return body
                }
                Log.d(TAG, "Overpass mirror $base gave HTTP ${response.code}, no road data")
            }
        } catch (e: Exception) {
            if (call.isCanceled()) return null
            Log.d(TAG, "Overpass mirror $base failed: ${e.message}")
        }
        mirrorRestUntil[base] = System.currentTimeMillis() + MIRROR_REST_MS
        return null
    }

    /**
     * Throws away the saved road data under [lat],[lng] (memory and disk) and fetches it again, for
     * when the driver asks for the limit to be checked again.
     */
    fun refetchAround(lat: Double, lng: Double) {
        val keys = keysAround(lat, lng)
        synchronized(memory) { keys.forEach { memory.remove(it) } }
        keys.forEach { key ->
            failedUntil.remove(key)
            dir?.let { File(it, "$key.json.gz").delete() }
        }
        mirrorRestUntil.clear()
        ensureAround(lat, lng)
    }

    /** Frees memory; disk tiles stay. */
    fun clearMemory() = synchronized(memory) { memory.clear() }

    companion object {
        private const val TAG = "RoadTiles"
        /** Tile size in degrees of latitude and longitude: about 2.2 km north to south. */
        const val TILE_DEG = 0.02
        const val MEMORY_TILES = 12
        const val DISK_CAP_BYTES = 30L * 1024 * 1024
        /** A saved tile older than this is fetched again the next time it is used. */
        const val REFRESH_AFTER_MS = 14L * 24 * 60 * 60 * 1000
        private const val LIGHTS_MARKER = "tiles-have-lights-2"

        fun needsRefresh(fetchedAtMs: Long, nowMs: Long): Boolean = nowMs - fetchedAtMs > REFRESH_AFTER_MS

        /**
         * Tiles saved before 1.6 have no traffic lights in them, and the oldest no usable fetch time.
         * Marks them all as old, once, so each is fetched again when it is next used.
         */
        internal fun markOldTiles(dir: File) {
            val marker = File(dir, LIGHTS_MARKER)
            if (marker.exists()) return
            dir.listFiles()?.filter { it.name.endsWith(".json.gz") }?.forEach { it.setLastModified(1_000L) }
            runCatching { marker.createNewFile() }
        }

        const val RETRY_MS = 30_000L
        /** A mirror that failed is tried last for this long. */
        const val MIRROR_REST_MS = 5L * 60 * 1000
        /** Pause between two downloads for the Road Book. */
        const val HISTORY_GAP_MS = 4_000L
        val MIRRORS = listOf(
            "https://overpass-api.de/api/interpreter",
            "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
            "https://overpass.private.coffee/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter"
        )

        /**
         * An Overpass answer worth keeping: JSON with an elements list and no error remark.
         * Broken mirrors answer 200 with an HTML or XML error page, or JSON whose remark says
         * "runtime error"; caching those as "no roads here" would hide limits for 30 days.
         */
        fun isUsableAnswer(body: String): Boolean {
            val head = body.trimStart()
            if (!head.startsWith("{")) return false
            if (!body.contains("\"elements\"")) return false
            val remark = Regex("\"remark\"\\s*:\\s*\"([^\"]*)\"").find(body)?.groupValues?.get(1)
            if (remark != null && remark.contains("error", ignoreCase = true)) return false
            return true
        }

        fun tileKey(lat: Double, lng: Double): String =
            "${floor(lat / TILE_DEG).toLong()}_${floor(lng / TILE_DEG).toLong()}"

        fun tileOrigin(key: String): Pair<Double, Double> {
            val (a, b) = key.split('_').map { it.toLong() }
            return a * TILE_DEG to b * TILE_DEG
        }

        /** How far a point inside tile [key] is from the tile's nearest edge. */
        fun metersToEdge(key: String, lat: Double, lng: Double): Double {
            val (south, west) = tileOrigin(key)
            val perLng = 111_320.0 * cos(Math.toRadians(lat))
            return minOf(
                minOf(lat - south, south + TILE_DEG - lat) * 111_320.0,
                minOf(lng - west, west + TILE_DEG - lng) * perLng
            )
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
class SpeedLimitEngine(
    context: Context?,
    private val tomTom: TomTomSpeedLimits? = null
) {
    /** Shared with the Road Book, so roads just driven need no second download. */
    val store = RoadTileStore(context)
    private val fixes = SpeedLimitFixStore(context)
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
        val heading = bearingDeg?.takeIf { it > 0f && speedMph >= 4.0 }?.toDouble()
        val osm = synchronized(lock) {
            tracker.onFix(
                lat = lat,
                lng = lng,
                speedMph = speedMph,
                bearingDeg = heading,
                accuracyMeters = accuracyMeters.toDouble().takeIf { it > 0.0 } ?: 10.0,
                tiles = tiles,
                nowMs = nowMs
            )
        }
        val tt = tomTom
        if (tt == null || !tt.isEnabled) return@withContext withSavedFix(osm, nowMs)
        // TomTom is asked on every road, not only where OpenStreetMap has no signed limit: some
        // OpenStreetMap limits are out of date (Westinghouse Road east of Park Central is tagged 35
        // where 45 is posted), and TomTom's answer is how they get caught.
        val roadDataLoaded = store.hasTileAt(lat, lng)
        // Matched off road in loaded data (parking lot, driveway) at low speed: nothing to ask.
        if (roadDataLoaded && osm.source == LimitSource.NONE && speedMph < 15.0) return@withContext osm
        if (osm.source == LimitSource.ESTIMATE && osm.highway == "service") return@withContext osm
        val osmPosted = osm.mph.takeIf { osm.source == LimitSource.POSTED }
        tt.refresh(lat, lng, heading, nowMs, osmPosted)
        val answer = tt.current(lat, lng, heading, nowMs)
        val live = combine(osm, answer)
        remember(osm, answer, live, nowMs)
        if (live != osm) live else withSavedFix(osm, nowMs)
    }

    /**
     * Saves TomTom's correction for this road piece, or drops a saved one when TomTom now agrees
     * with OpenStreetMap. Only answers about the same street count.
     */
    internal fun remember(
        osm: SpeedLimitReading,
        answer: TomTomSpeedLimits.Answer?,
        live: SpeedLimitReading,
        nowMs: Long
    ) {
        val wayId = osm.wayId ?: return
        val mph = answer?.mph ?: return
        if (!sameStreet(osm.roadName, answer.street)) return
        val osmPosted = osm.mph.takeIf { osm.source == LimitSource.POSTED }
        // An answer from before the car entered this signed stretch says nothing about it.
        if (osm.source == LimitSource.POSTED && answer.osmMphAtAsk != osmPosted) return
        when {
            live != osm && live.mph == mph -> fixes.put(wayId, SpeedLimitFixStore.Fix(mph, osmPosted, nowMs))
            mph == osm.mph -> fixes.remove(wayId)
        }
    }

    /** OpenStreetMap's reading, or the limit TomTom gave for this road piece on an earlier drive. */
    internal fun withSavedFix(osm: SpeedLimitReading, nowMs: Long): SpeedLimitReading {
        if (osm.source == LimitSource.NONE) return osm
        val wayId = osm.wayId ?: return osm
        val osmPosted = osm.mph.takeIf { osm.source == LimitSource.POSTED }
        val fix = fixes.get(wayId, osmPosted, nowMs) ?: return osm
        // Saved before small raises stopped counting.
        if (isDoubtfulRaise(osmPosted, fix.mph)) return osm
        return osm.copy(mph = fix.mph, source = LimitSource.POSTED)
    }

    /** Picks what to show from the OpenStreetMap reading and TomTom's latest answer. */
    internal fun combine(osm: SpeedLimitReading, answer: TomTomSpeedLimits.Answer?): SpeedLimitReading {
        val mph = answer?.mph ?: return osm
        if (osm.source == LimitSource.POSTED) {
            // OpenStreetMap has a signed limit here, but it can be out of date. TomTom's posted
            // limit replaces it only when all of these hold: TomTom names the same street; it was
            // asked inside this same signed stretch (so a limit change just passed can't be undone
            // by an answer from before it); and the two differ by no more than
            // [MAX_POSTED_CORRECTION_MPH], since a bigger gap usually means TomTom matched a
            // different road, such as the freeway beside a frontage road. A raise of only 5 mph is
            // not taken either: see [isDoubtfulRaise].
            val oldMph = osm.mph ?: return osm
            val gap = kotlin.math.abs(mph - oldMph)
            if (gap == 0 || gap > MAX_POSTED_CORRECTION_MPH || isDoubtfulRaise(oldMph, mph)) return osm
            if (answer.osmMphAtAsk != oldMph || !sameStreet(osm.roadName, answer.street)) return osm
            return osm.copy(mph = mph)
        }
        if (osm.source == LimitSource.INFERRED) {
            // A limit borrowed from a connected piece of the same road is wrong wherever the limit
            // changes partway along it and only one piece carries a tag. TomTom's posted limit for
            // this spot wins, but only when TomTom is talking about the same street: right after a
            // turn its last answer can still be for the road the car just left.
            if (mph == osm.mph || !sameStreet(osm.roadName, answer.street)) return osm
        }
        if (osm.source == LimitSource.ESTIMATE && !osm.roadName.isNullOrBlank() && !answer.street.isNullOrBlank() &&
            !sameStreet(osm.roadName, answer.street)
        ) {
            // TomTom is talking about another street: the road the car just turned off, or a
            // bigger road beside this one. Its number would be wrong here, so keep the estimate.
            return osm
        }
        return SpeedLimitReading(mph, LimitSource.POSTED, osm.roadName ?: answer.street, osm.wayId, osm.highway)
    }

    /**
     * TomTom gives a limit just one step above the one signed in OpenStreetMap. The two then simply
     * disagree and either may be right, so the lower one stays: a limit shown too high is the worse
     * mistake (45 is posted on Westinghouse Road west of FM 1460, where 50 was shown).
     */
    private fun isDoubtfulRaise(osmPostedMph: Int?, tomTomMph: Int): Boolean =
        osmPostedMph != null && tomTomMph - osmPostedMph in 1..5

    /** "Westinghouse Road" and "Westinghouse Rd" are the same street; a missing name never matches. */
    internal fun sameStreet(a: String?, b: String?): Boolean {
        val x = a?.let(RoadData::normalizeName).orEmpty()
        val y = b?.let(RoadData::normalizeName).orEmpty()
        if (x.isEmpty() || y.isEmpty()) return false
        return x == y || (minOf(x.length, y.length) >= 4 && (x.contains(y) || y.contains(x)))
    }

    fun reset() = synchronized(lock) { tracker.reset() }

    private var lastRecheckMs = 0L

    /**
     * The driver tapped the limit sign to have it checked again: forget the matched road, any
     * TomTom correction saved for it, and the road data here, then load it all fresh. The next
     * GPS fixes show the new answer. Returns false when a recheck ran in the last
     * [RECHECK_GAP_MS] (the map servers allow only so many requests).
     */
    fun recheck(lat: Double, lng: Double, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (nowMs - lastRecheckMs < RECHECK_GAP_MS) return false
        lastRecheckMs = nowMs
        synchronized(lock) {
            tracker.currentWayId?.let { fixes.remove(it) }
            tracker.reset()
        }
        tomTom?.forget()
        store.refetchAround(lat, lng)
        return true
    }

    fun trimMemory() = store.clearMemory()

    companion object {
        /** Largest change TomTom may make to a limit OpenStreetMap has signed. */
        const val MAX_POSTED_CORRECTION_MPH = 15
        /** Shortest time between two rechecks asked for by the driver. */
        const val RECHECK_GAP_MS = 20_000L
    }
}
