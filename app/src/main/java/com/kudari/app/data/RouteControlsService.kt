package com.kudari.app.data

import android.util.Log
import com.kudari.app.model.GeoPointData
import com.kudari.app.navigation.RoadControlNode
import com.kudari.app.navigation.RouteControl
import com.kudari.app.navigation.RouteControls
import com.kudari.app.speedlimit.RoadTileStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Traffic lights and stop signs along a route, from OpenStreetMap. A route is looked up once and
 * remembered, so the refresh every minute of a drive needs no new request while the car stays on it.
 */
class RouteControlsService {
    /** Lines that were looked up together, and every light and stop sign along them. */
    private class Corridor(val lines: List<List<GeoPointData>>, val nodes: List<RoadControlNode>)

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()
    private val known = ArrayDeque<Corridor>()
    // One lookup at a time. Kept apart from the speed limit tiles, which can queue for minutes.
    private val fetchLock = Mutex()

    /** The lights and stop signs found on a route. [complete] is false while part of it is still unknown. */
    class Answer(val controls: List<RouteControl>, val complete: Boolean)

    /** What earlier lookups already tell about [route], without asking a server. */
    suspend fun knownAlong(route: List<GeoPointData>): Answer = withContext(Dispatchers.Default) {
        val corridors = synchronized(known) { known.toList() }
        answer(route, corridors, missingFrom(route, corridors).isEmpty())
    }

    /** Lights and stop signs on [route] in driving order, looking up only the parts not known yet. */
    suspend fun along(route: List<GeoPointData>): Answer = withContext(Dispatchers.IO) {
        fetchLock.withLock {
            val missing = missingFrom(route, synchronized(known) { known.toList() })
            val answered = missing.isEmpty() || fetch(missing)
            val corridors = synchronized(known) { known.toList() }
            answer(route, corridors, answered && missingFrom(route, corridors).isEmpty())
        }
    }

    private fun missingFrom(route: List<GeoPointData>, corridors: List<Corridor>): List<List<GeoPointData>> =
        RouteControls.notCovered(corridors.flatMap { it.lines }, route, MAX_LOOKUP_METERS)

    private fun answer(route: List<GeoPointData>, corridors: List<Corridor>, complete: Boolean) =
        Answer(RouteControls.along(route, corridors.flatMap { it.nodes }.distinctBy { it.id }), complete)

    /** Looks up the signs along [stretches] and remembers them. False when no server answered. */
    private fun fetch(stretches: List<List<GeoPointData>>): Boolean {
        val lines = stretches.map { RouteControls.simplify(it, MAX_LOOKUP_METERS) }
        val query = query(lines)
        for (base in RoadTileStore.MIRRORS) {
            val request = Request.Builder()
                .url(base)
                .post(FormBody.Builder().add("data", query).build())
                .header("User-Agent", AppIdentity.USER_AGENT)
                .build()
            try {
                val body = client.newCall(request).execute().use { if (it.isSuccessful) it.body?.string().orEmpty() else "" }
                if (!RoadTileStore.isUsableAnswer(body)) {
                    Log.d("RouteControls", "No lights and stop signs from $base")
                    continue
                }
                val nodes = RouteControls.parse(body)
                synchronized(known) {
                    known.addFirst(Corridor(lines, nodes))
                    while (known.size > MAX_REMEMBERED) known.removeLast()
                }
                return true
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.d("RouteControls", "Lights and stop signs lookup failed: ${e.message}")
            }
        }
        return false
    }

    internal companion object {
        const val MAX_LOOKUP_METERS = 60_000.0
        const val MAX_REMEMBERED = 10

        /** Control nodes along the lines, then the roads the stop signs stand on (for their direction). */
        fun query(lines: List<List<GeoPointData>>): String {
            val nodes = lines.joinToString("") { points ->
                val line = points.joinToString(",") { String.format(Locale.US, "%.5f,%.5f", it.lat, it.lng) }
                "node(around:14,$line)[\"highway\"~\"^(traffic_signals|stop)$\"];"
            }
            return "[out:json][timeout:20];" +
                "($nodes)->.c;.c out body;" +
                "node.c[\"highway\"=\"stop\"];way(bn)[\"highway\"];out body geom;"
        }
    }
}
