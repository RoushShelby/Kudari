package com.kudari.app.data.garage

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Whether the sun is up somewhere, from the time and place alone. Good to a minute or two. */
object SunClock {
    /** The sun's edge touches the horizon a little before its middle gets there. */
    private const val HORIZON_DEG = -0.833

    fun isDark(atMs: Long, lat: Double, lng: Double): Boolean = altitudeDeg(atMs, lat, lng) < HORIZON_DEG

    /** How high the sun stands, in degrees above the horizon. */
    internal fun altitudeDeg(atMs: Long, lat: Double, lng: Double): Double {
        val days = atMs / 86_400_000.0 - 10_957.5 // Since noon UTC on January 1, 2000.
        val anomaly = Math.toRadians(357.529 + 0.98560028 * days)
        val along = Math.toRadians(280.459 + 0.98564736 * days + 1.915 * sin(anomaly) + 0.020 * sin(2 * anomaly))
        val tilt = Math.toRadians(23.439)
        val ascension = atan2(cos(tilt) * sin(along), cos(along))
        val declination = asin(sin(tilt) * sin(along))
        val turn = Math.toRadians((18.697374558 + 24.06570982441908 * days) * 15 + lng) - ascension
        val phi = Math.toRadians(lat)
        return Math.toDegrees(asin(sin(phi) * sin(declination) + cos(phi) * cos(declination) * cos(turn)))
    }
}
