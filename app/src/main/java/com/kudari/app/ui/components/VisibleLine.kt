package com.kudari.app.ui.components

import com.kudari.app.model.GeoPointData

/** A patch of the ground, wider than what the screen shows. */
internal class GroundBox(val south: Double, val west: Double, val north: Double, val east: Double) {
    /** Which sides of the box a point is beyond, one bit each. 0 is inside. */
    fun beyond(lat: Double, lng: Double): Int =
        (if (lat < south) 1 else 0) or (if (lat > north) 2 else 0) or
            (if (lng < west) 4 else 0) or (if (lng > east) 8 else 0)

    companion object {
        /**
         * The ground around the four [corners] of the screen, with a quarter more on every side.
         * Null when it can't be told: a corner over the horizon, or a view across the date line.
         */
        fun around(corners: List<Pair<Double, Double>?>): GroundBox? {
            val seen = corners.filterNotNull()
            if (seen.size < 4 || seen.any { !it.first.isFinite() || !it.second.isFinite() }) return null
            val south = seen.minOf { it.first }
            val north = seen.maxOf { it.first }
            val west = seen.minOf { it.second }
            val east = seen.maxOf { it.second }
            if (east - west > 90.0) return null
            val dLat = (north - south) * 0.25
            val dLng = (east - west) * 0.25
            return GroundBox(south - dLat, west - dLng, north + dLat, east + dLng)
        }
    }
}

/**
 * Leaves out the points of a long line that make no difference on screen. The map draws its lines
 * again on every frame, and on a long trip nearly all of a route is far off screen.
 */
internal object VisibleLine {
    /**
     * [points] with every stretch that stays beyond one side of [box] cut down to its two ends. The
     * straight line between those ends is beyond the same side, so what is on screen stays the same.
     */
    fun of(points: List<GeoPointData>, box: GroundBox?): List<GeoPointData> {
        if (box == null || points.size < 3) return points
        val out = ArrayList<GeoPointData>(64)
        out.add(points[0])
        var last = points[1]
        var lastBeyond = box.beyond(last.lat, last.lng)
        // The sides that every point since the last kept one is beyond.
        var shared = box.beyond(points[0].lat, points[0].lng) and lastBeyond
        for (i in 2 until points.size) {
            val point = points[i]
            val beyond = box.beyond(point.lat, point.lng)
            shared = shared and beyond
            if (shared == 0) {
                out.add(last)
                shared = lastBeyond and beyond
            }
            last = point
            lastBeyond = beyond
        }
        out.add(last)
        return out
    }

    /**
     * [points] without the end that is off screen. For dashed lines: a dash's place depends on all of
     * the line before it, so only what comes after can go.
     */
    fun withoutEnd(points: List<GeoPointData>, box: GroundBox?): List<GeoPointData> {
        if (box == null || points.size < 2) return points
        var beyond = box.beyond(points.last().lat, points.last().lng)
        for (i in points.size - 1 downTo 1) {
            val before = box.beyond(points[i - 1].lat, points[i - 1].lng)
            if (beyond and before == 0) return points.subList(0, i + 1)
            beyond = before
        }
        return emptyList()
    }
}
