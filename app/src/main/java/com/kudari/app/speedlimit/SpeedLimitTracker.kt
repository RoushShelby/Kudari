package com.kudari.app.speedlimit

/** Where the shown limit came from. */
enum class LimitSource {
    /** Signed limit on this very road piece in the map data. */
    POSTED,
    /** No limit on this piece, but the same road carries one on the piece it continues from. */
    INFERRED,
    /** Typical limit for this kind of road. Shown with "EST", never counts as speeding. */
    ESTIMATE,
    /** Not on a road (parking lot, driveway, off road): no limit. */
    NONE
}

/** What the speed limit sign should show right now. */
data class SpeedLimitReading(
    val mph: Int?,
    val source: LimitSource,
    val roadName: String?,
    val wayId: Long?,
    val highway: String?
) {
    val isPostedOrInferred: Boolean get() = source == LimitSource.POSTED || source == LimitSource.INFERRED

    companion object {
        val NONE = SpeedLimitReading(null, LimitSource.NONE, null, null, null)
    }
}

/**
 * Follows the car along the road network and works out the limit for the road it is on.
 *
 * Map matching: every GPS fix is compared with the road pieces nearby. Each candidate gets a cost
 * from its distance to the fix (allowing for GPS accuracy), how well its direction agrees with the
 * car's heading (and one-way rules), and whether it connects to the road the car was on. The car
 * stays on its current road unless another one is clearly better, and switching to a road that
 * isn't connected to the current one needs two fixes in a row, so GPS drift near a parallel road
 * or an overpass doesn't flip the sign.
 *
 * Limits: the posted limit for the direction of travel; otherwise the limit carried by the same
 * road where it continues ([LimitSource.INFERRED]); otherwise an estimate by road class. Pure logic
 * over [RoadTile]s, so it is unit tested without a network.
 */
class SpeedLimitTracker {

    private var current: RoadWay? = null
    private var currentForward: Boolean = true
    private var pending: RoadWay? = null
    private var pendingHits = 0
    private var lastMatchMs = 0L
    private var shown: SpeedLimitReading = SpeedLimitReading.NONE
    private var shownChangeCandidate: Int? = null
    private var shownChangeHits = 0

    /** The road piece the car is matched to right now, if any. */
    val currentWayId: Long? get() = current?.id

    fun reset() {
        current = null
        pending = null
        pendingHits = 0
        shown = SpeedLimitReading.NONE
        shownChangeCandidate = null
        shownChangeHits = 0
    }

    data class Candidate(val way: RoadWay, val tile: RoadTile, val forward: Boolean, val cost: Double, val distance: Double)

    /**
     * Feeds one GPS fix. [tiles] are the loaded tiles around the fix. [bearingDeg] is null when the
     * car is too slow for a reliable heading. Returns the reading to show.
     */
    fun onFix(
        lat: Double,
        lng: Double,
        speedMph: Double,
        bearingDeg: Double?,
        accuracyMeters: Double,
        tiles: List<RoadTile>,
        nowMs: Long
    ): SpeedLimitReading {
        if (tiles.isEmpty()) {
            // No road data loaded here yet: keep what is showing for a little while.
            return if (nowMs - lastMatchMs <= HOLD_MS) shown else SpeedLimitReading.NONE.also { shown = it }
        }
        val moving = bearingDeg != null && speedMph >= 4.0
        val radius = (accuracyMeters * 2.0 + 15.0).coerceIn(25.0, 60.0)
        val sigma = (accuracyMeters * 0.6).coerceIn(5.0, 25.0)
        val prev = current

        val candidates = ArrayList<Candidate>()
        for (tile in tiles) {
            for (way in tile.ways) {
                val p = RoadData.project(way, lat, lng)
                if (p.distanceMeters > radius) continue
                var cost = 0.5 * (p.distanceMeters / sigma) * (p.distanceMeters / sigma)
                var forward = true
                if (moving) {
                    val dFwd = RoadData.angleDiff(bearingDeg!!, p.segBearingDeg)
                    val dBwd = 180.0 - dFwd
                    forward = dFwd <= dBwd
                    val diff = if (forward) dFwd else dBwd
                    cost += 0.5 * (diff / 25.0) * (diff / 25.0)
                    // Driving the wrong way down a one-way road is almost never what happened.
                    val wrongWay = (way.oneway == 1 && !forward) || (way.oneway == -1 && forward)
                    if (wrongWay) cost += 6.0
                } else if (prev != null && prev.id == way.id) {
                    forward = currentForward
                }
                // Parking aisles and driveways only when crawling: at speed it's the road beside them.
                if (way.highway == "service" && speedMph > 15.0) cost += 3.0
                if (prev != null) {
                    cost += when {
                        prev.id == way.id -> 0.0
                        tile.connected(prev, way) -> 0.8
                        else -> 3.0
                    }
                }
                // Motorways and their ramps only connect to each other at speed; a big jump in class
                // between unconnected roads is usually an overpass.
                candidates += Candidate(way, tile, forward, cost, p.distanceMeters)
            }
        }

        if (candidates.isEmpty()) {
            current = null
            pending = null
            pendingHits = 0
            if (nowMs - lastMatchMs <= HOLD_MS && speedMph > OFF_ROAD_MAX_MPH) return shown
            shown = SpeedLimitReading.NONE
            return shown
        }

        val best = candidates.minByOrNull { it.cost }!!
        val onPrev = prev?.let { p -> candidates.firstOrNull { it.way.id == p.id } }
        val chosen: Candidate = when {
            onPrev == null -> best
            best.way.id == onPrev.way.id -> onPrev
            // Stay on the current road unless the other is clearly better.
            best.cost + SWITCH_MARGIN >= onPrev.cost -> onPrev
            else -> {
                val connected = best.tile.connected(prev, best.way)
                if (connected) {
                    best
                } else {
                    if (pending?.id == best.way.id) pendingHits++ else {
                        pending = best.way
                        pendingHits = 1
                    }
                    if (pendingHits >= 2) best else onPrev
                }
            }
        }
        if (chosen.way.id != pending?.id) {
            pending = null
            pendingHits = 0
        }
        current = chosen.way
        currentForward = chosen.forward
        lastMatchMs = nowMs

        val raw = limitFor(chosen.way, chosen.forward, chosen.tile)
        shown = stabilize(raw, roadChanged = prev?.id != chosen.way.id)
        return shown
    }

    /** The limit for [way] travelled in [forward] direction. */
    fun limitFor(way: RoadWay, forward: Boolean, tile: RoadTile): SpeedLimitReading {
        val name = way.name ?: way.ref
        if (way.highway == "service" && !way.hasAnyPosted) {
            // Parking aisle, drive-through or driveway: no posted limit, a walking-pace estimate.
            return SpeedLimitReading(RoadData.estimateMph("service"), LimitSource.ESTIMATE, name, way.id, way.highway)
        }
        way.postedMph(forward)?.let { return SpeedLimitReading(it, LimitSource.POSTED, name, way.id, way.highway) }
        inheritedMph(way, forward, tile)?.let { return SpeedLimitReading(it, LimitSource.INFERRED, name, way.id, way.highway) }
        return SpeedLimitReading(RoadData.estimateMph(way.highway), LimitSource.ESTIMATE, name, way.id, way.highway)
    }

    /**
     * Posted limit of the same road (same name or route number, same class) found by walking
     * connected pieces a few steps out. Two different limits found means it's ambiguous: none.
     */
    private fun inheritedMph(way: RoadWay, forward: Boolean, tile: RoadTile): Int? {
        if (way.name == null && way.ref == null) return null
        val seen = HashSet<Long>()
        seen += way.id
        var frontier = listOf(way)
        val found = HashSet<Int>()
        repeat(3) {
            val next = ArrayList<RoadWay>()
            for (w in frontier) {
                for (n in tile.neighbours(w)) {
                    if (!seen.add(n.id)) continue
                    if (!RoadData.sameRoad(way, n) || baseClass(n.highway) != baseClass(way.highway)) continue
                    val mph = n.postedMph(forward) ?: n.postedMph(!forward)
                    if (mph != null) found += mph else next += n
                }
            }
            if (found.isNotEmpty()) return found.singleOrNull()
            frontier = next
        }
        return null
    }

    private fun baseClass(highway: String): String = highway.removeSuffix("_link")

    /**
     * A new number on the same road has to be seen twice before it replaces the shown one, so one
     * stray match can't flash a wrong limit. Entering a new road switches straight away.
     */
    private fun stabilize(raw: SpeedLimitReading, roadChanged: Boolean): SpeedLimitReading {
        val old = shown
        if (roadChanged || old.mph == null || raw.mph == old.mph) {
            shownChangeCandidate = null
            shownChangeHits = 0
            return raw
        }
        if (shownChangeCandidate == raw.mph) shownChangeHits++ else {
            shownChangeCandidate = raw.mph
            shownChangeHits = 1
        }
        return if (shownChangeHits >= 2) {
            shownChangeCandidate = null
            shownChangeHits = 0
            raw
        } else {
            old.copy(roadName = raw.roadName, wayId = raw.wayId)
        }
    }

    companion object {
        /** How long the last limit stays up through a gap in matches (tunnel, missing data). */
        const val HOLD_MS = 20_000L
        /** Another road must be cheaper by this much before the car leaves the one it is on. */
        const val SWITCH_MARGIN = 1.5
        /** Faster than this, "no road nearby" is GPS drift rather than a parking lot. */
        const val OFF_ROAD_MAX_MPH = 30.0
    }
}
