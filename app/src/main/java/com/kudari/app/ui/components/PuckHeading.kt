package com.kudari.app.ui.components

/** Above this speed the GPS course is trusted for the puck's heading cone; below it, the compass. */
internal const val PUCK_GPS_HEADING_MPH = 5.0

/**
 * Direction the location puck's heading cone points, in degrees clockwise from true north.
 * Moving: the GPS course, which is where the car is actually going. Standing still or walking
 * slowly the GPS course is stale or noise, so the phone's compass is used, which turns with the
 * phone. Falls back to the GPS bearing when the phone has no compass.
 */
internal fun puckHeadingDeg(speedMph: Double, gpsBearingDeg: Float, compassDeg: Float?): Float =
    if (speedMph >= PUCK_GPS_HEADING_MPH || compassDeg == null) gpsBearingDeg else compassDeg
