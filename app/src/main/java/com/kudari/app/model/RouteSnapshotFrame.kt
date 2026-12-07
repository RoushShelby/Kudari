package com.kudari.app.model

import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan

/**
 * A flat (north-up, untilted) Web Mercator view that fits a route into a box, using MapLibre's
 * 512-unit tiles. The map picture is rendered with this exact camera, and the route is drawn on
 * top with [project], so the line lands on the right streets.
 */
data class RouteSnapshotFrame(
    val centerLat: Double,
    val centerLng: Double,
    /** MapLibre zoom. */
    val zoom: Double,
    val widthDp: Double,
    val heightDp: Double
) {
    private val worldDp = 512.0 * 2.0.pow(zoom)
    private val cx = mercX(centerLng)
    private val cy = mercY(centerLat)

    /** Position of (lat, lng) in dp from the box's top-left corner. */
    fun project(lat: Double, lng: Double): Pair<Double, Double> =
        (widthDp / 2 + (mercX(lng) - cx) * worldDp) to (heightDp / 2 + (mercY(lat) - cy) * worldDp)

    companion object {
        fun mercX(lng: Double) = (lng + 180.0) / 360.0
        fun mercY(lat: Double): Double {
            val l = lat.coerceIn(-85.0, 85.0) * PI / 180.0
            return (1.0 - ln(tan(l) + 1.0 / kotlin.math.cos(l)) / PI) / 2.0
        }
        private fun latFromMercY(y: Double): Double {
            val n = PI * (1 - 2 * y)
            return kotlin.math.atan(kotlin.math.sinh(n)) * 180.0 / PI
        }

        /**
         * Fits [points] (lat, lng) into a [widthDp] x [heightDp] box, leaving [padFraction] of
         * each side free (more at the bottom for overlaid text when [bottomPadFraction] is set).
         */
        fun fit(
            points: List<Pair<Double, Double>>,
            widthDp: Double,
            heightDp: Double,
            padFraction: Double = 0.14,
            bottomPadFraction: Double = padFraction,
            maxZoom: Double = 16.5
        ): RouteSnapshotFrame? {
            if (points.isEmpty() || widthDp <= 0 || heightDp <= 0) return null
            var minX = Double.MAX_VALUE; var maxX = -Double.MAX_VALUE
            var minY = Double.MAX_VALUE; var maxY = -Double.MAX_VALUE
            for ((lat, lng) in points) {
                val x = mercX(lng); val y = mercY(lat)
                minX = min(minX, x); maxX = max(maxX, x); minY = min(minY, y); maxY = max(maxY, y)
            }
            val usableW = widthDp * (1 - 2 * padFraction)
            val usableH = heightDp * (1 - padFraction - bottomPadFraction)
            val spanX = max(maxX - minX, 1e-9)
            val spanY = max(maxY - minY, 1e-9)
            val zoom = min(log2(usableW / (spanX * 512.0)), log2(usableH / (spanY * 512.0))).coerceIn(2.0, maxZoom)
            val worldDp = 512.0 * 2.0.pow(zoom)
            // Shift the center so the route sits in the padded area (extra room at the bottom).
            val midX = (minX + maxX) / 2
            val midY = (minY + maxY) / 2 + (bottomPadFraction - padFraction) * heightDp / 2 / worldDp
            return RouteSnapshotFrame(latFromMercY(midY), midX * 360.0 - 180.0, zoom, widthDp, heightDp)
        }
    }
}
