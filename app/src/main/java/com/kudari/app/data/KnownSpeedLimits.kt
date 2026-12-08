package com.kudari.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Posted speed limits learned street by street, kept on this phone between drives. When a live
 * lookup only comes back with a guess (OpenStreetMap slow or unreachable, the road's data not
 * loaded yet, GPS a little off the road), a road that has shown a posted limit before keeps it.
 * A live posted limit always wins and updates what is stored.
 *
 * What is stored is deliberately small: the OpenStreetMap road piece id, its direction, the limit,
 * the road's name and kind, and which ~55 m map squares that road piece passes through (so the
 * limit can be found when no road data loads at all). No times, trips, speeds or exact positions.
 * It is capped in size, never leaves the phone (excluded from Google backup), and is erased with
 * "Delete all my data".
 */
class KnownSpeedLimits(private val persist: ((String) -> Unit)? = null) {

    data class Road(
        val wayId: Long,
        val forward: Boolean?,
        val mph: Int,
        val roadName: String?,
        val highwayClass: String?
    )

    private data class CellRef(val cell: String, val roadKey: String, val bearing10: Int?)

    /** Road pieces, least recently seen first. */
    private val roads = LinkedHashMap<String, Road>()
    /** Map squares each road passes through, least recently seen first. */
    private val cellRefs = LinkedHashMap<String, CellRef>()
    private val byCell = HashMap<String, MutableSet<String>>()
    private var dirty = false
    private var lastSaveMs = 0L

    /** Learn the posted limit [result] seen live at this point. */
    @Synchronized
    fun remember(result: SpeedLimitResult, lat: Double, lng: Double, bearingDeg: Float?, nowMs: Long) {
        val wayId = result.wayId ?: return
        if (!result.fromRoadTag || result.fromMemory || result.speedLimitMph !in 5..90) return
        if (!TrafficAndRoutingService.isPlausibleLimit(result.speedLimitMph, result.highwayClass)) return
        val key = roadKey(wayId, result.forward)
        val road = Road(wayId, result.forward, result.speedLimitMph, result.roadName, result.highwayClass)
        val changed = roads.remove(key) != road
        roads[key] = road
        val cell = cellKey(lat, lng)
        val refKey = "$cell|$key"
        val hadRef = cellRefs.remove(refKey) != null
        cellRefs[refKey] = CellRef(cell, key, bearingDeg?.let { bearing10(it.toDouble()) })
        byCell.getOrPut(cell) { HashSet() }.add(key)
        trim()
        if (changed || !hadRef) {
            dirty = true
            maybeSave(nowMs)
        }
    }

    /** The learned limit for road piece [wayId], heading the same way when that's known. */
    @Synchronized
    fun forWay(wayId: Long, forward: Boolean?): Road? =
        roads[roadKey(wayId, forward)]
            ?: if (forward == null) {
                roads[roadKey(wayId, true)] ?: roads[roadKey(wayId, false)]
            } else {
                roads[roadKey(wayId, null)]
            }

    /**
     * The learned limit at this point, for when the live lookup matched no road at all. Moving, the
     * road must run along the heading (either direction) in this square or one next to it. Stopped,
     * it must be the only road learned in this very square, so a cross street isn't picked.
     */
    @Synchronized
    fun nearest(lat: Double, lng: Double, bearingDeg: Float?): Road? {
        val (cy, cx) = cellOf(lat, lng)
        if (bearingDeg == null) {
            val keys = byCell["$cy:$cx"].orEmpty()
            val found = keys.mapNotNull { roads[it] }
            return found.takeIf { list -> list.isNotEmpty() && list.all { it.mph == list[0].mph } }?.first()
        }
        val heading = bearing10(bearingDeg.toDouble())
        // Own square first, then the eight around it.
        val order = listOf(0 to 0) + (-1..1).flatMap { dy -> (-1..1).map { dx -> dy to dx } }.filter { it != 0 to 0 }
        for ((dy, dx) in order) {
            val cell = "${cy + dy}:${cx + dx}"
            val match = byCell[cell].orEmpty()
                .filter { key ->
                    val b = cellRefs["$cell|$key"]?.bearing10
                    b != null && lineDiffDeg(b * 10.0, heading * 10.0) <= MAX_HEADING_DIFF_DEG
                }
                .mapNotNull { roads[it] }
            if (match.isNotEmpty()) {
                // Prefer the piece that matches the direction of travel when both are stored.
                return match.firstOrNull { it.forward != null } ?: match.first()
            }
        }
        return null
    }

    @Synchronized
    fun size(): Int = roads.size

    private fun trim() {
        while (cellRefs.size > MAX_CELL_REFS) {
            val oldest = cellRefs.entries.iterator().next()
            cellRefs.remove(oldest.key)
            removeFromCell(oldest.value.cell, oldest.value.roadKey)
        }
        while (roads.size > MAX_ROADS) {
            val oldestKey = roads.keys.iterator().next()
            roads.remove(oldestKey)
            val gone = cellRefs.values.filter { it.roadKey == oldestKey }
            gone.forEach {
                cellRefs.remove("${it.cell}|${it.roadKey}")
                removeFromCell(it.cell, it.roadKey)
            }
        }
    }

    private fun removeFromCell(cell: String, key: String) {
        byCell[cell]?.let { set ->
            set.remove(key)
            if (set.isEmpty()) byCell.remove(cell)
        }
    }

    private fun maybeSave(nowMs: Long) {
        val save = persist ?: return
        if (!dirty || nowMs - lastSaveMs < SAVE_INTERVAL_MS) return
        save(toJson())
        dirty = false
        lastSaveMs = nowMs
    }

    /** Write anything not yet saved, for example when a drive ends. */
    @Synchronized
    fun flush() {
        val save = persist ?: return
        if (!dirty) return
        save(toJson())
        dirty = false
        lastSaveMs = System.currentTimeMillis()
    }

    @Synchronized
    fun toJson(): String {
        val roadArr = JSONArray()
        roads.values.forEach { r ->
            roadArr.put(
                JSONObject()
                    .put("w", r.wayId)
                    .put("f", r.forward ?: JSONObject.NULL)
                    .put("m", r.mph)
                    .put("n", r.roadName ?: JSONObject.NULL)
                    .put("c", r.highwayClass ?: JSONObject.NULL)
            )
        }
        val cellArr = JSONArray()
        cellRefs.values.forEach { c ->
            cellArr.put(JSONObject().put("s", c.cell).put("r", c.roadKey).put("b", c.bearing10 ?: JSONObject.NULL))
        }
        return JSONObject().put("v", FORMAT_VERSION).put("roads", roadArr).put("cells", cellArr).toString()
    }

    @Synchronized
    fun loadJson(json: String?) {
        if (json.isNullOrBlank()) return
        val root = try { JSONObject(json) } catch (_: Exception) { return }
        // Limits learned by older versions could include advisory or junction-sign values
        // (like 15 mph on a main road), so they're dropped and learned again.
        if (root.optInt("v") != FORMAT_VERSION) {
            dirty = true
            return
        }
        val roadArr = root.optJSONArray("roads") ?: return
        for (i in 0 until roadArr.length()) {
            val o = roadArr.optJSONObject(i) ?: continue
            val r = Road(
                wayId = o.optLong("w"),
                forward = if (o.isNull("f")) null else o.optBoolean("f"),
                mph = o.optInt("m"),
                roadName = if (o.isNull("n")) null else o.optString("n").takeIf { it.isNotBlank() },
                highwayClass = if (o.isNull("c")) null else o.optString("c").takeIf { it.isNotBlank() }
            )
            if (r.mph !in 5..90 || !TrafficAndRoutingService.isPlausibleLimit(r.mph, r.highwayClass)) continue
            roads[roadKey(r.wayId, r.forward)] = r
        }
        val cellArr = root.optJSONArray("cells")
        if (cellArr != null) {
            for (i in 0 until cellArr.length()) {
                val o = cellArr.optJSONObject(i) ?: continue
                val cell = o.optString("s")
                val key = o.optString("r")
                if (cell.isBlank() || key !in roads) continue
                cellRefs["$cell|$key"] = CellRef(cell, key, if (o.isNull("b")) null else o.optInt("b"))
                byCell.getOrPut(cell) { HashSet() }.add(key)
            }
        }
        trim()
    }

    companion object {
        private const val PREFS = "kudari_known_speed_limits"
        private const val KEY = "learned"
        private const val CELL_DEG = 0.0005
        private const val SAVE_INTERVAL_MS = 30_000L
        private const val FORMAT_VERSION = 2
        const val MAX_ROADS = 5_000
        const val MAX_CELL_REFS = 20_000
        const val MAX_HEADING_DIFF_DEG = 35.0

        @Volatile
        private var shared: KnownSpeedLimits? = null

        /** One store per app process, shared by the phone and car screens. */
        fun get(context: Context?): KnownSpeedLimits {
            shared?.let { return it }
            val prefs = context?.applicationContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                ?: return KnownSpeedLimits()
            synchronized(this) {
                shared?.let { return it }
                val store = KnownSpeedLimits(persist = { json -> prefs.edit().putString(KEY, json).apply() })
                store.loadJson(prefs.getString(KEY, null))
                shared = store
                return store
            }
        }

        private fun roadKey(wayId: Long, forward: Boolean?): String =
            "$wayId:" + when (forward) { true -> "f"; false -> "b"; null -> "x" }

        private fun cellOf(lat: Double, lng: Double): Pair<Long, Long> =
            floor(lat / CELL_DEG).toLong() to floor(lng / CELL_DEG).toLong()

        private fun cellKey(lat: Double, lng: Double): String =
            cellOf(lat, lng).let { (y, x) -> "$y:$x" }

        /** Heading rounded to tens of degrees (0..35). */
        private fun bearing10(deg: Double): Int = (((deg % 360.0) + 360.0) % 360.0 / 10.0).roundToInt() % 36

        /** Angle between two lines of travel, ignoring which way along the line (0..90). */
        private fun lineDiffDeg(a: Double, b: Double): Double {
            val d = abs(a - b) % 180.0
            return if (d > 90.0) 180.0 - d else d
        }
    }
}
