package com.kudari.app.model

/**
 * Speed limits on or off. They were switched off in December 2026 because the old lookup was too
 * often wrong; the rebuilt system ([com.kudari.app.speedlimit.SpeedLimitEngine]) brings them back,
 * and the driver can still turn them off in Settings > Driving. With them off the app shows no
 * sign, never looks a limit up and never flags speeding, and the driver agrees now and then to obey
 * the laws of the road instead.
 */
object SpeedLimits {
    /** Follows the "Show speed limits" setting; the view model keeps it in step. */
    @Volatile var enabled: Boolean = true

    val ENABLED: Boolean get() = enabled

    const val ROAD_LAWS_NOTICE = "Please obey the laws of the road"

    /** How often the driver is asked to agree to obey the laws of the road. */
    const val AGREEMENT_INTERVAL_MS = 7L * 24 * 60 * 60 * 1000
}
