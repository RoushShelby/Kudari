package com.kudari.app.navigation

import com.kudari.app.model.GeoPointData
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Finds every corner along a rally stage from the shape of the road itself, the way a co-driver
 * writes pace notes on a recce, instead of only the junction turns a router reports.
 *
 * The route is resampled every [STEP_M] meters. A corner is a stretch where the heading keeps
 * turning the same way faster than a gentle bend; its grade comes from its radius (6 fastest,
 * 1 slowest) with squares and hairpins for tight 90 and 180 degree turns. The call is placed at
 * the corner's entry. Pure logic, unit tested.
 */
object StageCorners {
    const val STEP_M = 10.0
    /** Turning slower than this (degrees per meter, about a 230 m radius) is a straight. */
    private const val MIN_RATE_DEG_PER_M = 0.25
    /** Corners that turn less than this in total aren't called. */
    private const val MIN_TOTAL_DEG = 20.0

    data class Corner(val atMeters: Double, val note: PaceNote, val radiusMeters: Double, val totalAngleDeg: Double)

    fun find(points: List<GeoPointData>): List<Corner> {
        if (points.size < 3) return emptyList()
        val samples = resample(points)
        if (samples.size < 4) return emptyList()
        val headings = DoubleArray(samples.size - 1) { i ->
            val (ax, ay) = samples[i]
            val (bx, by) = samples[i + 1]
            Math.toDegrees(atan2(bx - ax, by - ay))
        }
        // Signed turn per step, lightly smoothed over three steps to calm GPS-ish wiggles in the line.
        val raw = DoubleArray(headings.size - 1) { i -> signedDelta(headings[i], headings[i + 1]) }
        val turn = DoubleArray(raw.size) { i ->
            val a = raw.getOrElse(i - 1) { raw[i] }
            val c = raw.getOrElse(i + 1) { raw[i] }
            (a + 2 * raw[i] + c) / 4.0
        }

        val corners = ArrayList<Corner>()
        var i = 0
        while (i < turn.size) {
            val rate = turn[i] / STEP_M
            if (abs(rate) < MIN_RATE_DEG_PER_M) {
                i++
                continue
            }
            val sign = if (rate > 0) 1 else -1
            val start = i
            var end = i
            var total = 0.0
            var gap = 0
            var j = i
            while (j < turn.size) {
                val r = turn[j] / STEP_M
                if (r * sign >= MIN_RATE_DEG_PER_M) {
                    end = j
                    gap = 0
                } else if (gap < 1 && r * sign > 0) {
                    gap++
                } else {
                    break
                }
                j++
            }
            for (k in start..end) total += raw[k]
            val absTotal = abs(total)
            if (absTotal >= MIN_TOTAL_DEG) {
                val length = (end - start + 1) * STEP_M
                val radius = length / Math.toRadians(absTotal)
                val dir = if (total < 0) PaceDirection.LEFT else PaceDirection.RIGHT
                corners += Corner(
                    atMeters = start * STEP_M + STEP_M,
                    note = PaceNote(grade(radius, absTotal), dir, total.toInt()),
                    radiusMeters = radius,
                    totalAngleDeg = absTotal
                )
            }
            i = end + 1
        }
        return corners
    }

    /** Pace-note grade for a corner of [radiusMeters] turning [totalDeg] in all. */
    fun grade(radiusMeters: Double, totalDeg: Double): PaceNoteGrade = when {
        totalDeg >= 150.0 && radiusMeters < 30.0 -> PaceNoteGrade.HAIRPIN
        totalDeg in 70.0..120.0 && radiusMeters < 18.0 -> PaceNoteGrade.SQUARE
        radiusMeters < 20.0 -> PaceNoteGrade.ONE
        radiusMeters < 35.0 -> PaceNoteGrade.TWO
        radiusMeters < 60.0 -> PaceNoteGrade.THREE
        radiusMeters < 100.0 -> PaceNoteGrade.FOUR
        radiusMeters < 170.0 -> PaceNoteGrade.FIVE
        else -> PaceNoteGrade.SIX
    }

    /**
     * Corners as notes placed along the route, ready to mix with the router's turns. A corner within
     * [mergeMeters] of a router turn is left out, since the turn already calls it.
     */
    fun asManeuverNotes(
        points: List<GeoPointData>,
        routerTurnsAtMeters: List<Double>,
        mergeMeters: Double = 40.0
    ): List<Pair<RouteManeuver, PaceNote>> =
        find(points)
            .filter { c -> routerTurnsAtMeters.none { abs(it - c.atMeters) <= mergeMeters } }
            .map { c ->
                val pt = pointAt(points, c.atMeters)
                RouteManeuver(
                    lat = pt.lat,
                    lng = pt.lng,
                    type = "stage corner",
                    modifier = null,
                    bearingBefore = 0,
                    bearingAfter = c.totalAngleDeg.toInt(),
                    roadName = null,
                    distanceFromStartMeters = c.atMeters
                ) to c.note
            }

    private fun signedDelta(a: Double, b: Double): Double {
        var d = (b - a) % 360.0
        if (d > 180.0) d -= 360.0
        if (d < -180.0) d += 360.0
        return d
    }

    /** Points every [STEP_M] meters along the line, in local meters (x east, y north). */
    private fun resample(points: List<GeoPointData>): List<Pair<Double, Double>> {
        val lat0 = points.first().lat
        val mPerLat = 111_320.0
        val mPerLng = (111_320.0 * cos(Math.toRadians(lat0))).coerceAtLeast(1.0)
        val xy = points.map { (it.lng - points.first().lng) * mPerLng to (it.lat - lat0) * mPerLat }
        val out = ArrayList<Pair<Double, Double>>()
        out += xy.first()
        var carry = 0.0
        for (k in 0 until xy.size - 1) {
            val (ax, ay) = xy[k]
            val (bx, by) = xy[k + 1]
            val len = hypot(bx - ax, by - ay)
            if (len < 1e-6) continue
            var pos = STEP_M - carry
            while (pos <= len) {
                val t = pos / len
                out += (ax + (bx - ax) * t) to (ay + (by - ay) * t)
                pos += STEP_M
            }
            carry = len - (pos - STEP_M)
        }
        return out
    }

    private fun pointAt(points: List<GeoPointData>, meters: Double): GeoPointData {
        var acc = 0.0
        for (k in 0 until points.size - 1) {
            val a = points[k]
            val b = points[k + 1]
            val len = com.kudari.app.data.GpsTelemetryManager.haversineMeters(a.lat, a.lng, b.lat, b.lng)
            if (acc + len >= meters && len > 0.0) {
                val t = ((meters - acc) / len).coerceIn(0.0, 1.0)
                return GeoPointData(lat = a.lat + (b.lat - a.lat) * t, lng = a.lng + (b.lng - a.lng) * t)
            }
            acc += len
        }
        return points.last()
    }
}
