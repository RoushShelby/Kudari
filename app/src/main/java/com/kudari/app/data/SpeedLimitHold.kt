package com.kudari.app.data

/**
 * Decides when a posted speed limit already on screen should stay there even though the newest
 * lookup only came back with an estimate. Without this, one missed lookup (Overpass busy or slow,
 * the next road corridor not fetched yet, or GPS drifting more than 42 m off the road) or one
 * untagged piece of the same road flipped the display from the real limit back to an estimate.
 */
object SpeedLimitHold {
    /** How long a posted limit is held while lookups find no road at all. */
    const val MISS_HOLD_MS = 30_000L

    /**
     * True when [result] should keep the posted limit that is showing: the result has no posted
     * limit of its own, and either no road was matched (we don't know that the road changed) or it
     * matched another piece of the same road.
     */
    fun keepPostedLimit(
        showingPosted: Boolean,
        result: SpeedLimitResult,
        activeRoadName: String?,
        activeHighwayClass: String?,
        lastPostedAtMs: Long,
        nowMs: Long
    ): Boolean {
        if (!showingPosted || result.fromRoadTag) return false
        // Nothing matched: a lookup miss, not a new road. Hold for a while rather than guess.
        if (result.wayId == null) return nowMs - lastPostedAtMs <= MISS_HOLD_MS
        return isSameRoad(result.roadName, result.highwayClass, activeRoadName, activeHighwayClass)
    }

    /**
     * Same road when the names match loosely ("Main St" / "Main Street"). An unnamed piece only
     * counts as the same road when it is the same kind of road, so turning onto an unnamed side
     * road still takes that road's limit.
     */
    fun isSameRoad(
        roadName: String?,
        highwayClass: String?,
        activeRoadName: String?,
        activeHighwayClass: String?
    ): Boolean =
        if (roadName.isNullOrBlank()) {
            highwayClass != null && highwayClass == activeHighwayClass
        } else {
            // Whole-name match only: a loose "one name contains the other" match let a side street
            // count as the main road and keep its limit.
            !activeRoadName.isNullOrBlank() &&
                TrafficAndRoutingService.normalizeStreet(roadName) == TrafficAndRoutingService.normalizeStreet(activeRoadName)
        }
}
