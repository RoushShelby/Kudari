package com.kudari.app.data

import android.content.Context
import android.util.Log
import org.maplibre.android.MapLibre
import org.maplibre.android.offline.OfflineManager
import java.io.File

/**
 * Keeps Kudari's caches under about 200 MB in all:
 * - map tiles (MapLibre's own cache): [MAP_CACHE_BYTES]
 * - road data for speed limits: 30 MB (see [com.kudari.app.speedlimit.RoadTileStore])
 * - everything else in the cache folder (voice clips, shared cards, old updates): trimmed here.
 */
object StorageBudget {
    const val MAP_CACHE_BYTES = 150L * 1024 * 1024
    const val TOTAL_BUDGET_BYTES = 200L * 1024 * 1024
    private const val MISC_CAP_BYTES = 15L * 1024 * 1024

    @Volatile private var applied = false

    /** Call once at startup, on the main thread. File trimming runs on a background thread. */
    fun apply(context: Context) {
        val app = context.applicationContext
        if (!applied) {
            applied = true
            runCatching {
                MapLibre.getInstance(app)
                OfflineManager.getInstance(app).setMaximumAmbientCacheSize(
                    MAP_CACHE_BYTES,
                    object : OfflineManager.FileSourceCallback {
                        override fun onSuccess() = Unit
                        override fun onError(message: String) {
                            Log.w(TAG, "Couldn't cap the map cache: $message")
                        }
                    }
                )
            }.onFailure { Log.w(TAG, "Map cache cap skipped", it) }
        }
        Thread { runCatching { trimMisc(app.cacheDir) } }.apply { isDaemon = true }.start()
    }

    /** Oldest files first, outside the map and road caches, until they fit [MISC_CAP_BYTES]. */
    private fun trimMisc(cacheDir: File) {
        val skip = setOf("road-tiles", "updates")
        val files = cacheDir.listFiles()
            ?.filter { it.name !in skip }
            ?.flatMap { f -> if (f.isDirectory) f.walkTopDown().filter { it.isFile }.toList() else listOf(f) }
            // MapLibre keeps its database in the cache folder too; it is capped above.
            ?.filterNot { it.name.startsWith("mbgl-") || it.name.endsWith(".db") || it.name.endsWith(".db-journal") }
            ?.sortedBy { it.lastModified() }
            ?: return
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= MISC_CAP_BYTES) break
            total -= f.length()
            f.delete()
        }
    }

    private const val TAG = "StorageBudget"
}
