package com.kudari.app.navigation

import com.kudari.app.data.GpsTelemetryManager
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** A road the driver could turn into by mistake, [beforeMeters] short of the turn that is meant. */
data class OtherTurn(val direction: PaceDirection, val beforeMeters: Double)

/** Finds the side roads and entrances passed on the way to a turn, from the router's own answer. */
object OtherTurns {
    /** Openings closer to the turn than this are part of the same junction. */
    private const val SAME_JUNCTION_METERS = 15.0
    /** Further back than any turn call is made. */
    private const val MAX_BEFORE_METERS = 600.0
    private val TURN_DEGREES = 40..140

    /** The openings along [step] (an OSRM route step), measured back from the step's end, where the next turn is. */
    fun beforeEndOf(step: JSONObject): List<OtherTurn> {
        val intersections = step.optJSONArray("intersections") ?: return emptyList()
        val shape = step.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return emptyList()
        val points = (0 until shape.length()).mapNotNull { point(shape.optJSONArray(it)) }
        if (points.size < 2) return emptyList()
        val toEnd = DoubleArray(points.size)
        for (i in points.size - 2 downTo 0) toEnd[i] = toEnd[i + 1] + meters(points[i], points[i + 1])

        val out = ArrayList<OtherTurn>()
        // The first one is the junction the step starts at.
        for (n in 1 until intersections.length()) {
            val crossing = intersections.optJSONObject(n) ?: continue
            val at = point(crossing.optJSONArray("location")) ?: continue
            val before = toEnd[points.indices.minBy { meters(points[it], at) }]
            if (before < SAME_JUNCTION_METERS || before > MAX_BEFORE_METERS) continue
            val bearings = crossing.optJSONArray("bearings") ?: continue
            val entry = crossing.optJSONArray("entry")
            val from = crossing.optInt("in", -1)
            val onward = crossing.optInt("out", -1)
            if (from !in 0 until bearings.length()) continue
            // "in" points back the way the car came.
            val heading = (bearings.optInt(from) + 180) % 360
            for (k in 0 until bearings.length()) {
                if (k == from || k == onward || entry?.optBoolean(k, true) == false) continue
                val angle = PaceNoteGrader.signedTurnAngle(heading, bearings.optInt(k))
                if (abs(angle) !in TURN_DEGREES) continue
                out += OtherTurn(if (angle < 0) PaceDirection.LEFT else PaceDirection.RIGHT, before)
            }
        }
        return out
    }

    /** A [longitude, latitude] pair as latitude and longitude. */
    private fun point(pair: JSONArray?): Pair<Double, Double>? =
        if (pair == null || pair.length() < 2) null else pair.optDouble(1) to pair.optDouble(0)

    private fun meters(a: Pair<Double, Double>, b: Pair<Double, Double>): Double =
        GpsTelemetryManager.haversineMeters(a.first, a.second, b.first, b.second)
}
