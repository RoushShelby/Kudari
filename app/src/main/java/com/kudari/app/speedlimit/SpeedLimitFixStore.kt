package com.kudari.app.speedlimit

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Speed limits TomTom corrected, saved on the phone by OpenStreetMap road piece, so a road fixed
 * once shows the right limit straight away on the next drive, even with no signal. Each fix is
 * kept for [TTL_MS] (like the road data) and is replaced or dropped whenever TomTom answers again
 * for that piece. With no [context] (unit tests) fixes live in memory only.
 */
class SpeedLimitFixStore(context: Context?) {

    /**
     * [mph] is the limit to show. [osmMph] is what OpenStreetMap had signed on the piece when it was
     * saved (null when it had none): if the map data changes, the fix no longer applies.
     */
    data class Fix(val mph: Int, val osmMph: Int?, val savedAtMs: Long)

    private val file: File? = context?.let { File(it.applicationContext.filesDir, FILE_NAME) }
    private val fixes = LinkedHashMap<Long, Fix>()
    private val loaded = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The saved fix for road piece [wayId] when it still applies to what OpenStreetMap says now. */
    fun get(wayId: Long, osmMph: Int?, nowMs: Long): Fix? {
        ensureLoaded()
        val fix = synchronized(fixes) { fixes[wayId] } ?: return null
        if (nowMs - fix.savedAtMs > TTL_MS) {
            remove(wayId)
            return null
        }
        return fix.takeIf { it.osmMph == osmMph }
    }

    fun put(wayId: Long, fix: Fix) {
        ensureLoaded()
        val changed = synchronized(fixes) {
            val old = fixes.remove(wayId)
            fixes[wayId] = fix
            while (fixes.size > MAX_FIXES) fixes.remove(fixes.keys.first())
            old?.mph != fix.mph || old.osmMph != fix.osmMph ||
                fix.savedAtMs - old.savedAtMs > REWRITE_AFTER_MS
        }
        if (changed) saveSoon()
    }

    fun remove(wayId: Long) {
        ensureLoaded()
        val removed = synchronized(fixes) { fixes.remove(wayId) != null }
        if (removed) saveSoon()
    }

    val size: Int get() = synchronized(fixes) { fixes.size }

    private fun ensureLoaded() {
        val f = file ?: return
        if (!loaded.compareAndSet(false, true)) return
        try {
            if (!f.exists()) return
            val now = System.currentTimeMillis()
            val read = decode(f.readText()).filterValues { now - it.savedAtMs <= TTL_MS }
            synchronized(fixes) {
                // Anything saved this session before the file was read stays (it is newer).
                val fresh = LinkedHashMap(fixes)
                fixes.clear()
                fixes.putAll(read)
                fixes.putAll(fresh)
            }
        } catch (e: Exception) {
            Log.d(TAG, "Saved speed limit fixes skipped: ${e.message}")
        }
    }

    private fun saveSoon() {
        val f = file ?: return
        val text = synchronized(fixes) { encode(fixes) }
        scope.launch {
            runCatching {
                val tmp = File(f.parentFile, "$FILE_NAME.tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(f)) {
                    f.writeText(text)
                    tmp.delete()
                }
            }
        }
    }

    companion object {
        private const val TAG = "SpeedLimitFixes"
        private const val FILE_NAME = "speed-limit-fixes.txt"
        const val TTL_MS = 30L * 24 * 60 * 60 * 1000
        const val MAX_FIXES = 20_000
        /** The same fix seen again only refreshes its date on disk once a day. */
        private const val REWRITE_AFTER_MS = 24L * 60 * 60 * 1000

        /** One fix per line: way id, limit, OpenStreetMap's limit (or -), time saved. */
        fun encode(fixes: Map<Long, Fix>): String = buildString {
            for ((id, f) in fixes) {
                append(id).append(',').append(f.mph).append(',')
                append(f.osmMph?.toString() ?: "-").append(',').append(f.savedAtMs).append('\n')
            }
        }

        fun decode(text: String): Map<Long, Fix> {
            val out = LinkedHashMap<Long, Fix>()
            for (line in text.lineSequence()) {
                val p = line.trim().split(',')
                if (p.size != 4) continue
                val id = p[0].toLongOrNull() ?: continue
                val mph = p[1].toIntOrNull()?.takeIf { it in 5..90 } ?: continue
                val osm = if (p[2] == "-") null else p[2].toIntOrNull() ?: continue
                val at = p[3].toLongOrNull() ?: continue
                out[id] = Fix(mph, osm, at)
            }
            return out
        }
    }
}
