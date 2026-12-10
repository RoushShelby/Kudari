package com.kudari.app.model

/**
 * Speed limits are turned off. Map data (OpenStreetMap and TomTom) couldn't give accurate limits
 * for many roads, so instead of a sign that is often wrong the app shows a reminder to obey the
 * laws of the road, never looks a limit up, and never flags speeding. The lookup code stays in
 * place, unused, so the feature can come back if accurate data becomes available.
 */
object SpeedLimits {
    const val ENABLED = false

    const val ROAD_LAWS_NOTICE = "Please obey the laws of the road"
}
