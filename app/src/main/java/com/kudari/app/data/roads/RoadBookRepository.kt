package com.kudari.app.data.roads

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import com.kudari.app.data.garage.GarageDriveRow
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.speedlimit.RoadTile
import com.kudari.app.speedlimit.RoadWay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Where the Road Book gets its OpenStreetMap roads from. */
interface RoadSource {
    /** The roads of one map tile, or null when they aren't on the phone and can't be fetched. */
    suspend fun tile(key: String, mayDownload: Boolean): RoadTile?

    /** Roads for a whole-road question, or null when there is no answer. */
    suspend fun ways(query: String): List<RoadWay>?
}

/**
 * Keeps the [RoadBook] up to date with the saved drives. New drives are looked up right after they
 * are saved, mostly from the road data their speed limits already used. Older drives follow on
 * Wi-Fi, newest first, a little at a time. Nothing is looked up while a drive is being recorded.
 */
class RoadBookRepository(
    context: Context,
    private val source: RoadSource,
    private val recording: Flow<Boolean>,
    private val garage: GarageRepository = GarageRepository(context)
) {
    private val appContext = context.applicationContext
    private val files = RoadBookFiles(File(appContext.filesDir, GarageRepository.GARAGE_DIR + "/roads"))
    private val filesLock = Mutex()
    private val _book = MutableStateFlow<RoadBook?>(null)
    private val wholeLock = Mutex()

    /** Null until the saved drives have been read. */
    val book: StateFlow<RoadBook?> = _book.asStateFlow()

    private var started = false

    /** A download failed, so the rest of this round makes do with what is on the phone. */
    private var serverBusy = false
    private val triedOffline = HashSet<String>()

    /** The last few tiles, for roads that weave back and forth between two of them. */
    private val tiles = object : LinkedHashMap<String, RoadTile>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RoadTile>?) = size > MEMORY_TILES
    }

    /** Starts keeping the book up to date for as long as [scope] lives. Later calls do nothing. */
    fun start(scope: CoroutineScope) {
        synchronized(this) {
            if (started) return
            started = true
        }
        scope.launch { keepUpToDate() }
    }

    private suspend fun keepUpToDate() {
        combine(garage.observeDrives(), recording.distinctUntilChanged()) { rows, busy -> rows to busy }
            .flowOn(Dispatchers.Default)
            .collectLatest { (rows, busy) ->
                // A drive in progress is saved every few seconds. The book catches up once it is over.
                if (busy && _book.value != null) return@collectLatest
                withContext(Dispatchers.Default) {
                    try {
                        filesLock.withLock { files.keepOnly(rows.mapTo(HashSet()) { it.id }) }
                        rebuild(rows)
                        if (!busy) lookUpAll(rows)
                    } catch (e: java.io.IOException) {
                        Log.w(TAG, "Road Book not saved: ${e.message}")
                    } catch (e: OutOfMemoryError) {
                        // This runs at every start of the app, so it mustn't crash.
                        Log.w(TAG, "Road Book ran out of memory")
                    }
                }
            }
    }

    private suspend fun lookUpAll(rows: List<GarageDriveRow>) {
        var pause = FIRST_RETRY_MS
        while (true) {
            val before = _book.value?.waiting ?: 0
            var lastBuilt = System.currentTimeMillis()
            var changed = false
            serverBusy = false
            for (row in rows.sortedByDescending { it.createdAtMs }) {
                val found = try {
                    lookUp(row)
                } catch (e: OutOfMemoryError) {
                    // A crowded map tile on a small phone. That drive waits, the others go on.
                    tiles.clear()
                    Log.w(TAG, "Out of memory looking up a drive")
                    false
                }
                if (!found) continue
                changed = true
                if (System.currentTimeMillis() - lastBuilt < REBUILD_EVERY_MS) continue
                rebuild(rows)
                lastBuilt = System.currentTimeMillis()
                changed = false
            }
            tiles.clear()
            if (changed) rebuild(rows)
            val waiting = _book.value?.waiting ?: 0
            if (waiting == 0) return
            // No Wi-Fi, or the map server is busy: try again later, less and less often.
            if (waiting < before) pause = FIRST_RETRY_MS
            delay(pause)
            pause = (pause * 2).coerceAtMost(LAST_RETRY_MS)
        }
    }

    /** Looks up the roads of one drive. False when there was nothing to do or nothing new found. */
    private suspend fun lookUp(row: GarageDriveRow): Boolean {
        val known = filesLock.withLock { files.roadsOf(row.id, row.distanceMeters) }
        val drive = garage.driveOf(row)
        val fits = known != null && known.wayByCell.size == drive.trace.cells.size
        if (fits && known.complete) return false
        if (drive.trace.cells.isEmpty()) return false
        val fresh = System.currentTimeMillis() - row.createdAtMs < FRESH_MS
        val mayDownload = !serverBusy && isOnline(anyNetwork = fresh)
        // What is on the phone was already used last time, so only a download can add to it.
        if (!triedOffline.add(row.id) && !mayDownload) return false
        val result = RoadMatcher.match(garage.routeOf(row.id), drive.trace) { key ->
            tiles[key] ?: source.tile(key, mayDownload && !serverBusy).also { tile ->
                if (tile != null) tiles[key] = tile else if (mayDownload) serverBusy = true
            }
        }
        fun found(roads: DriveRoads) = roads.wayByCell.count { it != 0L }
        if (!result.roads.complete && (!result.ways.any() || fits && found(result.roads) <= found(known))) return false
        filesLock.withLock { files.save(row.id, row.distanceMeters, result.roads, result.ways.map(BookWay::of)) }
        return true
    }

    private suspend fun rebuild(rows: List<GarageDriveRow>) {
        val drives = rows.map { garage.driveOf(it) }
        val distances = rows.associate { it.id to it.distanceMeters }
        _book.value = filesLock.withLock {
            RoadBook.build(
                drives = drives,
                roadsOf = { id -> distances[id]?.let { files.roadsOf(id, it) } },
                wayOf = files::way,
                wholeRoads = files.wholeRoads()
            )
        }
    }

    /**
     * Looks up the full length of [road] once, so its page can show how much is left. False when
     * that didn't work this time.
     */
    suspend fun lookUpWhole(road: RoadEntry): Boolean = try {
        findWhole(road)
    } catch (e: java.io.IOException) {
        Log.w(TAG, "Whole road not saved: ${e.message}")
        false
    } catch (e: OutOfMemoryError) {
        Log.w(TAG, "Whole road ran out of memory")
        false
    }

    private suspend fun findWhole(road: RoadEntry): Boolean = withContext(Dispatchers.Default) {
        wholeLock.withLock {
            val current = _book.value?.roads?.firstOrNull { it.id == road.id } ?: return@withLock false
            if (!current.canLookUpWhole) return@withLock true
            val driven = filesLock.withLock { current.wayIds.mapNotNull(files::way) }
            if (driven.isEmpty() || !isOnline(anyNetwork = true)) return@withLock false
            val area = WholeRoadLookup.areaAround(driven)
            val found = source.ways(WholeRoadLookup.query(driven, area)) ?: return@withLock false
            val whole = WholeRoadLookup.connected(driven, found, area)
            if (whole.ways.isEmpty()) return@withLock false
            filesLock.withLock { files.saveWhole(whole) }
            rebuild(garage.currentDrives())
            true
        }
    }

    /** Online at all, or, unless [anyNetwork], on a connection that doesn't cost data. */
    private fun isOnline(anyNetwork: Boolean): Boolean {
        val manager = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        return manager.activeNetwork != null && (anyNetwork || !manager.isActiveNetworkMetered)
    }

    private companion object {
        const val TAG = "RoadBook"
        /** A drive this recent may use mobile data: a few tiles its speed limits didn't load. */
        const val FRESH_MS = 24L * 60 * 60 * 1000
        const val MEMORY_TILES = 6
        const val REBUILD_EVERY_MS = 10_000L
        const val FIRST_RETRY_MS = 5L * 60 * 1000
        const val LAST_RETRY_MS = 60L * 60 * 1000
    }
}
