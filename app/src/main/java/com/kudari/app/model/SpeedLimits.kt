package com.kudari.app.model

/**
 * Speed limits are turned off. Map data (OpenStreetMap and TomTom) couldn't give accurate limits
 * for many roads, so the app shows no sign, never looks a limit up and never flags speeding. Instead the
 * driver agrees now and then to obey the laws of the road. The lookup code stays in
 * place, unused, so the feature can come back if accurate data becomes available.
 */
object SpeedLimits {
    const val ENABLED = false

    const val ROAD_LAWS_NOTICE = "Please obey the laws of the road"

    /** How often the driver is asked to agree to obey the laws of the road. */
    const val AGREEMENT_INTERVAL_MS = 7L * 24 * 60 * 60 * 1000
}
