package com.kudari.app.model

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** One road alert on the Traffic tab: a driver report or a mapped OpenStreetMap marker. */
data class NearbyAlert(
    val key: String,
    val type: RoadReportType,
    val title: String,
    val lat: Double,
    val lng: Double,
    /** Straight-line distance from the driver, or null when there is no GPS fix yet. */
    val distanceMeters: Double?,
    /** Set for driver reports, which can be confirmed or cleared. Null for mapped markers. */
    val report: RoadReport? = null
)

object NearbyAlerts {

    /**
     * Merges driver reports and mapped markers into one list, nearest first. Without a GPS fix the
     * order is driver reports first (most confirmed first), then mapped markers.
     */
    fun build(
        reports: List<RoadReport>,
        markers: List<OsmRoadMarker>,
        originLat: Double?,
        originLng: Double?
    ): List<NearbyAlert> {
        fun dist(lat: Double, lng: Double): Double? =
            if (originLat != null && originLng != null) distanceMeters(originLat, originLng, lat, lng) else null

        val fromReports = reports
            .filter { it.active }
            .sortedByDescending { it.confirmations }
            .map { r ->
                val type = RoadReportType.fromKey(r.reportType)
                NearbyAlert(
                    key = "rep_${r.id}",
                    type = type,
                    title = r.note.ifBlank { type.displayName },
                    lat = r.lat,
                    lng = r.lng,
                    distanceMeters = dist(r.lat, r.lng),
                    report = r
                )
            }
        val fromMarkers = markers.map { m ->
            NearbyAlert(
                key = "osm_${m.id}",
                type = m.type,
                title = m.label.ifBlank { m.type.displayName },
                lat = m.lat,
                lng = m.lng,
                distanceMeters = dist(m.lat, m.lng)
            )
        }
        val all = fromReports + fromMarkers
        if (originLat == null || originLng == null) return all
        // sortedBy is stable, so driver reports stay ahead of markers at the same distance.
        return all.sortedBy { it.distanceMeters ?: Double.MAX_VALUE }
    }

    /** How many alerts of each type there are, in the order the types are declared. */
    fun countsByType(alerts: List<NearbyAlert>): Map<RoadReportType, Int> {
        val counts = alerts.groupingBy { it.type }.eachCount()
        return EnforcementAlerts.visibleTypes().associateWith { counts[it] ?: 0 }
    }

    fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
        return 2 * r * asin(sqrt(min(1.0, a)))
    }
}
