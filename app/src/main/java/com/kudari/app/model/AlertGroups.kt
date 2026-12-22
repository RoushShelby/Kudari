package com.kudari.app.model

import kotlin.math.hypot
import kotlin.math.pow

/** Alerts drawn as one marker on the map, at the spot of the most serious one ([lead]). */
data class AlertGroup(val lead: OsmRoadMarker, val count: Int) {
    val serious: Boolean get() = AlertGroups.isSerious(lead)
}

/**
 * Keeps road alerts from piling up on the map: zoomed out, ones that would overlap become a single
 * marker with a count. Zoomed in to street level every alert stands on its own.
 */
object AlertGroups {
    /** From this map zoom on, alerts are never grouped. */
    const val STREET_ZOOM = 15.5
    /** Below this map zoom, a lone minor alert is only a dot. */
    const val DOT_ZOOM = 13.0

    /** Crashes and closed roads keep their full icon at any zoom. */
    fun isSerious(marker: OsmRoadMarker): Boolean =
        marker.type == RoadReportType.ACCIDENT || marker.label.contains("Road Closed", ignoreCase = true)

    /**
     * Groups [markers] for a map [zoom] (256 dp tiles). Distances are measured on the ground at that
     * zoom, not on the tilted, turning screen, so groups hold still while the map moves.
     */
    fun of(markers: List<OsmRoadMarker>, zoom: Double): List<AlertGroup> {
        if (zoom >= STREET_ZOOM) return markers.map { AlertGroup(it, 1) }
        val reachDp = if (zoom < DOT_ZOOM) 48.0 else 28.0
        val worldDp = 256.0 * 2.0.pow(zoom)
        class Open(val lead: OsmRoadMarker, val x: Double, val y: Double, var count: Int = 1)
        val open = ArrayList<Open>()
        for (m in markers.sortedByDescending { isSerious(it) }) {
            val x = RouteSnapshotFrame.mercX(m.lng) * worldDp
            val y = RouteSnapshotFrame.mercY(m.lat) * worldDp
            val near = open.minByOrNull { hypot(it.x - x, it.y - y) }?.takeIf { hypot(it.x - x, it.y - y) < reachDp }
            if (near != null) near.count++ else open += Open(m, x, y)
        }
        return open.map { AlertGroup(it.lead, it.count) }
    }
}
