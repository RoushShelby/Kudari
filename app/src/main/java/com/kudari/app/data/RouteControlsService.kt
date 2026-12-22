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
    private class Corridor(val points: List<GeoPointData>, val meters: Double, val nodes: List<RoadControlNode>)

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()
    private val known = ArrayDeque<Corridor>()
    // One lookup at a time. Kept apart from the speed limit tiles, which can queue for minutes.
    private val fetchLock = Mutex()

    /** Lights and stop signs on [route] in driving order, or null when they couldn't be looked up. */
    suspend fun along(route: List<GeoPointData>): List<RouteControl>? = withContext(Dispatchers.IO) {
        if (route.size < 2) return@withContext emptyList()
        val nodes = remembered(route) ?: fetchLock.withLock {
            remembered(route) ?: fetch(route)
        } ?: return@withContext null
        RouteControls.along(route, nodes)
    }

    private fun remembered(route: List<GeoPointData>): List<RoadControlNode>? = synchronized(known) { known.toList() }
        // The start of a long route is looked up first; the rest once the car has got through most of it.
        .firstOrNull { RouteControls.covers(it.points, route, it.meters * 0.6) }?.nodes

    private fun fetch(route: List<GeoPointData>): List<RoadControlNode>? {
        val points = RouteControls.simplify(route, MAX_LOOKUP_METERS)
        val query = query(points)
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
                    known.addFirst(Corridor(points, RouteControls.length(points), nodes))
                    while (known.size > MAX_REMEMBERED) known.removeLast()
                }
                return nodes
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.d("RouteControls", "Lights and stop signs lookup failed: ${e.message}")
            }
        }
        return null
    }

    internal companion object {
        const val MAX_LOOKUP_METERS = 60_000.0
        const val MAX_REMEMBERED = 6

        /** Control nodes along the line, then the roads the stop signs stand on (for their direction). */
        fun query(points: List<GeoPointData>): String {
            val line = points.joinToString(",") { String.format(Locale.US, "%.5f,%.5f", it.lat, it.lng) }
            return "[out:json][timeout:20];" +
                "node(around:14,$line)[\"highway\"~\"^(traffic_signals|stop)$\"]->.c;.c out body;" +
                "node.c[\"highway\"=\"stop\"];way(bn)[\"highway\"];out body geom;"
        }
    }
}
