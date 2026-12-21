package com.kudari.app.data

import android.content.Context
import com.kudari.app.model.GeoPointData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * A rally stage the driver saved: a start line, a finish line and, for stages imported from GPX,
 * a few points along the way so the route follows the same roads. Keeps the best run as time
 * splits by distance, for the live ghost delta.
 */
data class SavedStage(
    val id: String,
    val name: String,
    val start: GeoPointData,
    val finish: GeoPointData,
    val via: List<GeoPointData> = emptyList(),
    val bestTimeMs: Long? = null,
    /** Best run: elapsed milliseconds at each [GhostRun.SPLIT_METERS] of distance from the start. */
    val bestSplitsMs: List<Long> = emptyList(),
    val runs: Int = 0,
    val lastTimeMs: Long? = null,
    /** Where the car was during the best run and the latest run, for the side-by-side replay. */
    val bestTrace: List<TracePoint> = emptyList(),
    val lastTrace: List<TracePoint> = emptyList()
) {
    /** True when [start] and [finish] are this stage's lines (within [toleranceM]). */
    fun matches(s: GeoPointData, f: GeoPointData, toleranceM: Double = 40.0): Boolean =
        GpsTelemetryManager.haversineMeters(s.lat, s.lng, start.lat, start.lng) <= toleranceM &&
            GpsTelemetryManager.haversineMeters(f.lat, f.lng, finish.lat, finish.lng) <= toleranceM

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("start", pointJson(start))
        put("finish", pointJson(finish))
        put("via", JSONArray().apply { via.forEach { put(pointJson(it)) } })
        bestTimeMs?.let { put("best", it) }
        put("splits", JSONArray().apply { bestSplitsMs.forEach { put(it) } })
        put("runs", runs)
        lastTimeMs?.let { put("last", it) }
        put("bestTrace", TracePoint.encode(bestTrace))
        put("lastTrace", TracePoint.encode(lastTrace))
    }

    companion object {
        private fun pointJson(p: GeoPointData) = JSONObject().put("lat", p.lat).put("lng", p.lng)
        private fun point(o: JSONObject?): GeoPointData? =
            o?.let { GeoPointData(lat = it.optDouble("lat"), lng = it.optDouble("lng")) }
                ?.takeIf { !it.lat.isNaN() && !it.lng.isNaN() }

        fun fromJson(o: JSONObject): SavedStage? {
            val start = point(o.optJSONObject("start")) ?: return null
            val finish = point(o.optJSONObject("finish")) ?: return null
            val via = o.optJSONArray("via")?.let { arr -> (0 until arr.length()).mapNotNull { point(arr.optJSONObject(it)) } }.orEmpty()
            val splits = o.optJSONArray("splits")?.let { arr -> (0 until arr.length()).map { arr.optLong(it) } }.orEmpty()
            return SavedStage(
                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                name = o.optString("name").ifBlank { "Stage" },
                start = start,
                finish = finish,
                via = via,
                bestTimeMs = if (o.has("best")) o.optLong("best") else null,
                bestSplitsMs = splits,
                runs = o.optInt("runs"),
                lastTimeMs = if (o.has("last")) o.optLong("last") else null,
                bestTrace = TracePoint.decode(o.optJSONArray("bestTrace")),
                lastTrace = TracePoint.decode(o.optJSONArray("lastTrace"))
            )
        }

        fun encode(list: List<SavedStage>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

        fun decode(raw: String?): List<SavedStage> = try {
            val arr = JSONArray(raw ?: "[]")
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::fromJson) }
        } catch (e: Exception) {
            emptyList()
        }
    }
}

/** Saved rally stages, kept on this phone. */
class StageStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("kudari_stages", Context.MODE_PRIVATE)
    private val _stages = MutableStateFlow(SavedStage.decode(prefs.getString(KEY, null)))
    val stages: StateFlow<List<SavedStage>> = _stages.asStateFlow()

    private fun persist(list: List<SavedStage>) {
        _stages.value = list
        prefs.edit().putString(KEY, SavedStage.encode(list)).apply()
    }

    fun save(stage: SavedStage) {
        val list = _stages.value.filterNot { it.id == stage.id } + stage
        persist(list)
    }

    fun delete(id: String) = persist(_stages.value.filterNot { it.id == id })

    fun rename(id: String, name: String) =
        persist(_stages.value.map { if (it.id == id) it.copy(name = name.take(60).ifBlank { it.name }) else it })

    fun find(start: GeoPointData, finish: GeoPointData): SavedStage? = _stages.value.firstOrNull { it.matches(start, finish) }

    /** Records a finished run; returns the stage as updated (new best when faster). */
    fun recordRun(id: String, timeMs: Long, splitsMs: List<Long>, trace: List<TracePoint> = emptyList()): SavedStage? {
        val kept = TracePoint.thin(trace)
        var updated: SavedStage? = null
        persist(_stages.value.map { s ->
            if (s.id != id) return@map s
            val best = s.bestTimeMs == null || timeMs < s.bestTimeMs
            s.copy(
                runs = s.runs + 1,
                lastTimeMs = timeMs,
                bestTimeMs = if (best) timeMs else s.bestTimeMs,
                bestSplitsMs = if (best) splitsMs else s.bestSplitsMs,
                bestTrace = if (best) kept else s.bestTrace,
                lastTrace = kept
            ).also { updated = it }
        })
        return updated
    }

    private companion object {
        const val KEY = "stages_v1"
    }
}

/**
 * Records a stage run as time splits by distance and compares it with the best run (the "ghost"):
 * a negative delta means ahead of the best.
 */
class GhostRun(private val bestSplitsMs: List<Long>) {
    private val splits = ArrayList<Long>()
    private var meters = 0.0

    val recordedSplits: List<Long> get() = splits.toList()

    /** Adds distance driven and the elapsed stage time; returns the live delta to the best, if any. */
    fun onProgress(deltaMeters: Double, elapsedMs: Long): Long? {
        meters += deltaMeters.coerceAtLeast(0.0)
        while (meters >= (splits.size + 1) * SPLIT_METERS) splits += elapsedMs
        return deltaAt(meters, elapsedMs)
    }

    /** Live difference to the best run at [atMeters], from the best's splits; null without a best. */
    fun deltaAt(atMeters: Double, elapsedMs: Long): Long? {
        if (bestSplitsMs.isEmpty()) return null
        val idx = atMeters / SPLIT_METERS
        val i = idx.toInt()
        if (i >= bestSplitsMs.size) return null
        val before = if (i == 0) 0L else bestSplitsMs[i - 1]
        val after = bestSplitsMs[i]
        val bestAt = before + ((after - before) * (idx - i)).toLong()
        return elapsedMs - bestAt
    }

    companion object {
        const val SPLIT_METERS = 50.0
    }
}

/** One point of a stage run: position and milliseconds since the start line. */
data class TracePoint(val lat: Double, val lng: Double, val tMs: Long) {
    companion object {
        const val MAX_POINTS = 400

        /** Keeps at most [max] points, evenly spread, always with the first and last. */
        fun thin(points: List<TracePoint>, max: Int = MAX_POINTS): List<TracePoint> {
            if (points.size <= max) return points
            val step = (points.size - 1).toDouble() / (max - 1)
            return (0 until max).map { points[(it * step).toInt().coerceAtMost(points.lastIndex)] }
        }

        /** Position at [tMs] along [points], between the two points around it. */
        fun at(points: List<TracePoint>, tMs: Long): TracePoint? {
            if (points.isEmpty()) return null
            if (tMs <= points.first().tMs) return points.first()
            if (tMs >= points.last().tMs) return points.last()
            var lo = 0
            var hi = points.lastIndex
            while (hi - lo > 1) {
                val mid = (lo + hi) / 2
                if (points[mid].tMs <= tMs) lo = mid else hi = mid
            }
            val a = points[lo]
            val b = points[hi]
            val f = if (b.tMs == a.tMs) 0.0 else (tMs - a.tMs).toDouble() / (b.tMs - a.tMs)
            return TracePoint(a.lat + (b.lat - a.lat) * f, a.lng + (b.lng - a.lng) * f, tMs)
        }

        fun encode(points: List<TracePoint>): JSONArray = JSONArray().apply {
            points.forEach { p -> put(JSONArray().put(p.lat).put(p.lng).put(p.tMs)) }
        }

        fun decode(arr: JSONArray?): List<TracePoint> {
            if (arr == null) return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val a = arr.optJSONArray(i) ?: return@mapNotNull null
                val lat = a.optDouble(0)
                val lng = a.optDouble(1)
                if (lat.isNaN() || lng.isNaN()) null else TracePoint(lat, lng, a.optLong(2))
            }
        }
    }
}
