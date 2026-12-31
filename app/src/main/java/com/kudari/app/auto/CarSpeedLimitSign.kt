package com.kudari.app.auto

import com.kudari.app.model.UnitFormatter

/** What the car's speed limit sign says, worded like the sign on the phone. */
data class CarSpeedLimitSign(
    val topLine: String,
    val bottomLine: String,
    val value: String,
    /** Drawn lighter: there is no limit here, or it is only an estimate. */
    val faded: Boolean
) {
    companion object {
        fun of(snap: AutoTelemetrySnapshot): CarSpeedLimitSign {
            val noLimit = snap.speedLimitOffRoad
            val estimated = !noLimit && !snap.speedLimitFromRoadTag
            val speeding = snap.speedViolationActive
            return CarSpeedLimitSign(
                topLine = if (speeding) "OVER" else if (estimated) "EST." else "SPEED",
                bottomLine = "LIMIT",
                value = if (noLimit) {
                    "--"
                } else {
                    UnitFormatter.formatSpeedInt(snap.activeSpeedLimitMph.toDouble(), snap.useMetricUnits)
                },
                faded = !speeding && (noLimit || estimated)
            )
        }
    }
}
