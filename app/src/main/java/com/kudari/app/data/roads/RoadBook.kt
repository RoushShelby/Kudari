package com.kudari.app.data.roads

import com.kudari.app.data.garage.DriveXp
import com.kudari.app.data.garage.GarageDrive
import com.kudari.app.data.garage.GarageXp
import com.kudari.app.data.garage.RoadTrace
import com.kudari.app.model.GeoPointData
import com.kudari.app.navigation.PaceNoteGrade
import com.kudari.app.navigation.StageCorners
import com.kudari.app.speedlimit.RoadData
import kotlin.math.abs
import kotlin.math.floor

/**
 * How twisty a road is, from its shape on the map. The last one is the rare find. For scale: a
 * city avenue is under 50, a winding neighbourhood road about 200, and US 129 at the Tail of the
 * Dragon over 400.
 */
enum class RoadTier(val label: String, val fromDegreesPerKm: Double) {
    STRAIGHT("Straight", 0.0),
    SWEEPER("Sweeper", 60.0),
    TWISTY("Twisty", 150.0),
    TOUGE("Touge", 350.0)
}

/** A stretch of road to draw. */
class RoadLine(val lats: DoubleArray, val lngs: DoubleArray)

/** A corner worth a pace note on the road's own page. */
class RoadCorner(val lat: Double, val lng: Double, val grade: PaceNoteGrade)

/** One drive along a road in the Road Book. A stretch driven twice on the same drive counts once. */
class RoadPass(val driveId: String, val finishedAtMs: Long, val meters: Double, val corners: Int, val hairpins: Int)

/** One road in the Road Book. */
class RoadEntry(
    /** The piece of it that was driven first. */
    val id: Long,
    val title: String,
    val tier: RoadTier,
    /** 0 dead straight to 1, spread evenly over the tiers, for the twistiness meter. */
    val twistiness: Float,
    val corners: List<RoadCorner>,
    val drivenMeters: Double,
    /** The road's full length, or null until it is looked up or when it goes on too far. */
    val totalMeters: Double?,
    /** Worth looking up: a road one could drive all of. */
    val canLookUpWhole: Boolean,
    val firstDrivenMs: Long,
    val firstVehicleId: String,
    val lastDrivenMs: Long,
    val drives: Int,
    val driven: List<RoadLine>,
    val notDriven: List<RoadLine>,
    /** Its two ends, when most of it is one unbroken line. */
    val ends: Pair<GeoPointData, GeoPointData>?,
    val wayIds: Set<Long>,
    /** A freeway or another main highway. */
    val isMainHighway: Boolean = false,
    /** Every drive that was on it, first to last. */
    val passes: List<RoadPass> = emptyList()
) {
    /** How much of it has been driven, 0 to 1, when its length is known. */
    val fraction: Float?
        get() = totalMeters?.let { total ->
            val f = (drivenMeters / total).coerceIn(0.0, 1.0).toFloat()
            if (f >= DONE_FROM) 1f else f
        }

    val isDone: Boolean get() = fraction == 1f

    companion object {
        /** The last few meters at an end are often a turning circle nobody drives into. */
        const val DONE_FROM = 0.96f
    }
}

/** A road first driven on one drive. */
class RoadFind(
    val entry: RoadEntry,
    val newMeters: Double,
    /** The part of it this drive was on. */
    val driven: List<RoadLine>
)

/** What one drive added to the Road Book. */
class DriveFinds(
    val driveId: String,
    val vehicleId: String,
    val xp: DriveXp,
    /** False while its roads are still being looked up. */
    val lookedUp: Boolean,
    /** Roads that weren't in the book before, twistiest first. */
    val roads: List<RoadFind>
)

/**
 * The driver's Road Book: every named road they have driven. It is worked out from the saved
 * drives and nothing else, so it always agrees with them and with the Garage's new-road miles.
 * Speed is never part of it.
 */
class RoadBook(
    /** Newest find first. */
    val roads: List<RoadEntry>,
    val newRoadMeters: Double,
    val finds: Map<String, DriveFinds>,
    /** Drives whose roads haven't been looked up yet. */
    val waiting: Int
) {
    fun count(tier: RoadTier): Int = roads.count { it.tier == tier }

    companion object {
        val EMPTY = RoadBook(emptyList(), 0.0, emptyMap(), 0)

        /** Driving across a road or a few houses along it doesn't collect it. */
        const val MIN_METERS = 150.0

        /** Shorter roads can't reach these tiers: one bend in a side street isn't a mountain pass. */
        private const val MIN_SWEEPER_METERS = 500.0
        private const val MIN_TWISTY_METERS = 800.0
        private const val MIN_TOUGE_METERS = 1_600.0

        /** Two roads of one name this far apart (in squares of about 7 km) are different roads. */
        private const val AREA_DEGREES = 0.06

        private const val METERS_PER_MILE = 1609.344

        /** [roadsOf] gives the matched roads of a drive, or null when it is still waiting. */
        fun build(
            drives: List<GarageDrive>,
            roadsOf: (String) -> DriveRoads?,
            wayOf: (Long) -> BookWay?,
            wholeRoads: List<WholeRoad> = emptyList()
        ): RoadBook {
            val counted = GarageXp.newRoads(drives)
            val waiting = HashSet<Int>()

            // Every square driven on a titled road, drive by drive.
            class Piece(val way: BookWay, val cell: Long, val meters: Float, val newMeters: Float, val drive: Int)
            val byTitle = LinkedHashMap<String, MutableList<Piece>>()
            counted.forEachIndexed { d, new ->
                val cells = new.drive.trace.cells
                val roads = roadsOf(new.drive.id)?.takeIf { it.wayByCell.size == cells.size }
                if (cells.isNotEmpty() && roads?.complete != true) waiting += d
                if (roads == null) return@forEachIndexed
                val meters = new.drive.trace.meters
                val ways = Array(cells.size) { c -> roads.wayByCell[c].takeIf { it != 0L }?.let(wayOf) }
                val lastOn = HashMap<String, Int>()
                for (c in cells.indices) {
                    val way = ways[c] ?: continue
                    val key = way.titleKey ?: continue
                    val road = byTitle.getOrPut(key) { ArrayList() }
                    // A junction or a stretch of bad GPS can hide a square or two of the road.
                    val last = lastOn.put(key, c)
                    if (last != null && isShortGap(cells, meters, last, c)) {
                        for (g in last + 1 until c) road += Piece(way, cells[g], meters[g], new.metersByCell[g], d)
                    }
                    road += Piece(way, cells[c], meters[c], new.metersByCell[c], d)
                }
            }

            val wholeByWay = HashMap<Long, WholeRoad>()
            for (whole in wholeRoads) for (way in whole.ways) wholeByWay[way.id] = whole

            val entries = ArrayList<RoadEntry>()
            val finds = HashMap<Int, MutableList<RoadFind>>()
            for (pieces in byTitle.values) {
                for (road in splitByArea(pieces, { it.way }, { it.cell }, wholeByWay)) {
                    val metersByDrive = LinkedHashMap<Int, Double>()
                    val newByDrive = HashMap<Int, Double>()
                    for (p in road) {
                        metersByDrive[p.drive] = (metersByDrive[p.drive] ?: 0.0) + p.meters
                        newByDrive[p.drive] = (newByDrive[p.drive] ?: 0.0) + p.newMeters
                    }
                    val on = metersByDrive.filterValues { it >= MIN_METERS }.keys
                    if (on.isEmpty()) continue
                    val first = on.first()
                    val entry = entryOf(
                        ways = road.map { it.way }.distinctBy { it.id },
                        whole = road.firstNotNullOfOrNull { wholeByWay[it.way.id] },
                        cells = road.mapTo(HashSet()) { it.cell },
                        first = counted[first].drive,
                        last = counted[on.last()].drive,
                        passes = { corners ->
                            on.map { d ->
                                val cells = road.filter { it.drive == d }.mapTo(HashSet()) { it.cell }
                                val taken = corners.filter { RoadTrace.isWithin(it.lat, it.lng, cells, GPS_DRIFT_METERS) }
                                RoadPass(
                                    driveId = counted[d].drive.id,
                                    finishedAtMs = counted[d].drive.finishedAtMs,
                                    meters = metersByDrive.getValue(d),
                                    corners = taken.size,
                                    hairpins = taken.count { it.grade == PaceNoteGrade.HAIRPIN }
                                )
                            }
                        }
                    )
                    entries += entry
                    finds.getOrPut(first) { ArrayList() } += RoadFind(
                        entry = entry,
                        newMeters = newByDrive[first] ?: 0.0,
                        driven = linesOn(road.filter { it.drive == first }.map { it.way to it.cell })
                    )
                }
            }

            return RoadBook(
                roads = entries.sortedByDescending { it.firstDrivenMs },
                newRoadMeters = counted.sumOf { it.meters },
                finds = counted.withIndex().associate { (d, new) ->
                    new.drive.id to DriveFinds(
                        driveId = new.drive.id,
                        vehicleId = new.drive.vehicleId,
                        xp = DriveXp(new.drive.distanceMeters / METERS_PER_MILE, new.meters / METERS_PER_MILE),
                        lookedUp = d !in waiting,
                        roads = finds[d].orEmpty()
                            .sortedWith(compareByDescending<RoadFind> { it.entry.tier }.thenByDescending { it.newMeters })
                    )
                },
                waiting = waiting.size
            )
        }

        /** Whether a drive left a road at square [from] and was back on it at [to] right after. */
        private fun isShortGap(cells: LongArray, meters: FloatArray, from: Int, to: Int): Boolean {
            if (to - from < 2) return false
            var gap = 0.0
            for (c in from + 1 until to) {
                gap += meters[c]
                if (gap > MAX_GAP_METERS) return false
            }
            // Squares are listed by first visit, so the next one in the list can be far away.
            val (lat1, lng1) = RoadTrace.centerOf(cells[from])
            val (lat2, lng2) = RoadTrace.centerOf(cells[to])
            return RoadTrace.metersBetween(lat1, lng1, lat2, lng2) <= 2 * MAX_GAP_METERS
        }

        /**
         * Straight pieces for the short bits of a road that are missing between two driven ones. A
         * piece shorter than a square can lose its only square to its neighbors, and then it was
         * never saved. Only gaps that lie in driven [cells] are filled.
         */
        internal fun bridges(ways: List<BookWay>, cells: Set<Long>): List<BookWay> {
            class End(val way: BookWay, val atLast: Boolean) {
                val node = if (atLast) way.lastNode else way.firstNode
                val lat = if (atLast) way.lats.last() else way.lats.first()
                val lng = if (atLast) way.lngs.last() else way.lngs.first()
                /** The way the road points where it ends. */
                val outward = if (atLast) bearing(way, way.lats.size - 2) else (bearing(way, 0) + 180.0) % 360.0
                var used = false
            }
            val timesUsed = HashMap<Long, Int>()
            for (w in ways) for (node in listOf(w.firstNode, w.lastNode)) timesUsed[node] = (timesUsed[node] ?: 0) + 1
            val ends = ways.filter { it.lats.size >= 2 }
                .flatMap { listOf(End(it, false), End(it, true)) }
                .filter { timesUsed[it.node] == 1 }

            class Gap(val from: End, val to: End, val meters: Double)
            val gaps = ArrayList<Gap>()
            for (from in ends) for (to in ends) {
                if (from.way.id == to.way.id || from.node == to.node) continue
                // Traffic on a one-way piece leaves at its last point and enters at its first.
                if (from.way.oneway && !from.atLast || to.way.oneway && to.atLast) continue
                if (abs(from.lat - to.lat) * RoadTrace.METERS_PER_DEGREE > MAX_GAP_METERS) continue
                val meters = RoadTrace.metersBetween(from.lat, from.lng, to.lat, to.lng)
                if (meters <= 0.0 || meters > MAX_GAP_METERS) continue
                val lats = doubleArrayOf(from.lat, to.lat)
                val lngs = doubleArrayOf(from.lng, to.lng)
                val across = RoadData.project(lats, lngs, from.lat, from.lng).segBearingDeg
                // Straight on, not over to the other side of a divided road.
                if (RoadData.angleDiff(across, from.outward) > MAX_BRIDGE_ANGLE) continue
                if (RoadData.angleDiff((across + 180.0) % 360.0, to.outward) > MAX_BRIDGE_ANGLE) continue
                var driven = true
                RoadTrace.forEachStep(lats, lngs) { _, lat, lng, _ ->
                    driven = driven && RoadTrace.isWithin(lat, lng, cells, GPS_DRIFT_METERS)
                }
                if (driven) gaps += Gap(from, to, meters)
            }
            val out = ArrayList<BookWay>()
            for (gap in gaps.sortedBy { it.meters }) {
                if (gap.from.used || gap.to.used) continue
                gap.from.used = true
                gap.to.used = true
                val way = gap.from.way
                out += BookWay(
                    id = -1L - out.size,
                    highway = way.highway,
                    oneway = way.oneway && gap.to.way.oneway,
                    name = way.name,
                    ref = way.ref,
                    firstNode = gap.from.node,
                    lastNode = gap.to.node,
                    lats = doubleArrayOf(gap.from.lat, gap.to.lat),
                    lngs = doubleArrayOf(gap.from.lng, gap.to.lng)
                )
            }
            return out
        }

        /**
         * Splits the pieces of one road name into roads: the Main Streets of two towns are two.
         * Pieces in the same or a touching area belong together, as do pieces of one looked-up
         * road, and a main highway is one road however far apart it was driven.
         */
        private fun <T> splitByArea(
            pieces: List<T>,
            way: (T) -> BookWay,
            cell: (T) -> Long,
            wholeByWay: Map<Long, WholeRoad>
        ): Collection<List<T>> {
            if (pieces.any { way(it).isMainHighway }) return listOf(pieces)
            val parent = HashMap<Any, Any>()
            fun root(a: Any): Any {
                var r = a
                while (true) r = parent.getOrPut(r) { r }.takeIf { it != r } ?: return r
            }
            fun join(a: Any, b: Any) {
                parent[root(a)] = root(b)
            }
            val areas = pieces.map { p ->
                val (lat, lng) = RoadTrace.centerOf(cell(p))
                floor(lat / AREA_DEGREES).toInt() to floor(lng / AREA_DEGREES).toInt()
            }
            val seen = areas.toHashSet()
            for ((row, col) in seen) for (dr in 0..1) for (dc in -1..1) {
                val next = (row + dr) to (col + dc)
                if (next in seen) join(row to col, next)
            }
            pieces.forEachIndexed { i, p -> wholeByWay[way(p).id]?.let { join(areas[i], it) } }
            return pieces.indices.groupBy({ root(areas[it]) }, { pieces[it] }).values
        }

        private fun entryOf(
            ways: List<BookWay>,
            whole: WholeRoad?,
            cells: Set<Long>,
            first: GarageDrive,
            last: GarageDrive,
            passes: (List<RoadCorner>) -> List<RoadPass>
        ): RoadEntry {
            // The looked-up road, plus any driven piece it doesn't have.
            val pieces = (whole?.ways.orEmpty() + ways).distinctBy { it.id }
            val known = pieces + bridges(pieces, cells)
            var driven = 0.0
            var total = 0.0
            val drivenLines = ArrayList<RoadLine>()
            val otherLines = ArrayList<RoadLine>()
            for (way in known) {
                // Driving one side of a divided road counts for both.
                val divided = isHalfOfDivided(way, known)
                val share = if (divided) 0.5 else 1.0
                for (part in split(way, cells, reach = if (divided) DIVIDED_METERS else GPS_DRIFT_METERS)) {
                    total += part.meters * share
                    if (part.driven) driven += part.meters * share
                    (if (part.driven) drivenLines else otherLines) += part.line
                }
            }
            val chains = chains(ways + bridges(ways, cells))
            val twist = degreesPerKm(chains)
            val knownChains = chains(known)
            val longest = knownChains.maxBy { lengthOf(it) }
            val tier = tierOf(twist, chains.sumOf { lengthOf(it) })
            val corners = cornersOf(knownChains)
            val driveList = passes(corners)
            return RoadEntry(
                id = ways.first().id,
                title = ways.first().title.orEmpty(),
                tier = tier,
                twistiness = meter(twist, tier),
                corners = corners,
                drivenMeters = driven,
                totalMeters = total.takeIf { whole != null && !whole.goesOn },
                canLookUpWhole = whole == null && ways.none { it.isMainHighway },
                firstDrivenMs = first.finishedAtMs,
                firstVehicleId = first.vehicleId,
                lastDrivenMs = last.finishedAtMs,
                drives = driveList.size,
                driven = drivenLines,
                notDriven = if (whole != null) otherLines else emptyList(),
                ends = (longest.first() to longest.last())
                    .takeIf { lengthOf(longest) >= ONE_LINE_SHARE * knownChains.sumOf { lengthOf(it) } },
                wayIds = pieces.mapTo(HashSet()) { it.id },
                isMainHighway = ways.any { it.isMainHighway },
                passes = driveList
            )
        }

        fun tierOf(degreesPerKm: Double, meters: Double): RoadTier {
            val byShape = RoadTier.entries.last { degreesPerKm >= it.fromDegreesPerKm }
            val most = when {
                meters < MIN_SWEEPER_METERS -> RoadTier.STRAIGHT
                meters < MIN_TWISTY_METERS -> RoadTier.SWEEPER
                meters < MIN_TOUGE_METERS -> RoadTier.TWISTY
                else -> RoadTier.TOUGE
            }
            return minOf(byShape, most)
        }

        /** Where a road sits on the twistiness meter: each tier gets an equal part of it. */
        private fun meter(degreesPerKm: Double, tier: RoadTier): Float {
            val top = RoadTier.entries.getOrNull(tier.ordinal + 1)?.fromDegreesPerKm ?: (tier.fromDegreesPerKm * 2)
            val within = ((degreesPerKm - tier.fromDegreesPerKm) / (top - tier.fromDegreesPerKm)).coerceIn(0.0, 1.0)
            return ((tier.ordinal + within) / RoadTier.entries.size).toFloat()
        }

        /** Degrees of real corners per kilometer. Gentle bends and GPS-like wiggles don't count. */
        internal fun degreesPerKm(chains: List<List<GeoPointData>>): Double {
            val meters = chains.sumOf { lengthOf(it) }
            if (meters < 1.0) return 0.0
            return chains.sumOf { line -> StageCorners.find(line).sumOf { it.totalAngleDeg } } / (meters / 1000)
        }

        /** Every corner once: on a divided road both sides have it. */
        private fun cornersOf(chains: List<List<GeoPointData>>): List<RoadCorner> {
            val out = ArrayList<RoadCorner>()
            for (line in chains) {
                out += cornersOf(line).filter { c ->
                    out.none { RoadTrace.metersBetween(it.lat, it.lng, c.lat, c.lng) < DIVIDED_METERS }
                }
            }
            return out
        }

        @JvmName("cornersOfLine")
        private fun cornersOf(line: List<GeoPointData>): List<RoadCorner> {
            val corners = StageCorners.find(line)
            if (corners.isEmpty()) return emptyList()
            val out = ArrayList<RoadCorner>(corners.size)
            var next = 0
            var along = 0.0
            for (i in 1 until line.size) {
                val length = lengthOf(line.subList(i - 1, i + 1))
                while (next < corners.size && corners[next].atMeters <= along + length) {
                    val t = if (length > 0) ((corners[next].atMeters - along) / length).coerceIn(0.0, 1.0) else 0.0
                    val a = line[i - 1]
                    val b = line[i]
                    out += RoadCorner(a.lat + (b.lat - a.lat) * t, a.lng + (b.lng - a.lng) * t, corners[next].note.grade)
                    next++
                }
                along += length
            }
            return out
        }

        private fun lengthOf(line: List<GeoPointData>): Double {
            var sum = 0.0
            val lats = DoubleArray(line.size) { line[it].lat }
            val lngs = DoubleArray(line.size) { line[it].lng }
            RoadTrace.forEachStep(lats, lngs, Double.MAX_VALUE) { _, _, _, meters -> sum += meters }
            return sum
        }

        /**
         * Joins pieces end to end, so a corner that a bridge or a speed limit change cuts in two
         * is still one corner. It stops where more than one piece could come next.
         */
        internal fun chains(ways: List<BookWay>): List<List<GeoPointData>> {
            val atNode = HashMap<Long, MutableList<BookWay>>()
            for (w in ways) {
                atNode.getOrPut(w.firstNode) { ArrayList(2) } += w
                if (w.lastNode != w.firstNode) atNode.getOrPut(w.lastNode) { ArrayList(2) } += w
            }
            val used = HashSet<Long>()
            fun points(w: BookWay, forward: Boolean): List<GeoPointData> {
                val p = w.lats.indices.map { GeoPointData(lat = w.lats[it], lng = w.lngs[it]) }
                return if (forward) p else p.reversed()
            }
            fun extend(line: MutableList<GeoPointData>, from: Long) {
                var node = from
                while (true) {
                    val next = atNode[node]?.takeIf { it.size == 2 }?.firstOrNull { it.id !in used } ?: return
                    used += next.id
                    val forward = next.firstNode == node
                    line += points(next, forward).drop(1)
                    node = if (forward) next.lastNode else next.firstNode
                }
            }
            val out = ArrayList<List<GeoPointData>>()
            for (w in ways) {
                if (!used.add(w.id)) continue
                val line = points(w, forward = true).toMutableList()
                extend(line, w.lastNode)
                line.reverse()
                extend(line, w.firstNode)
                line.reverse()
                out += line
            }
            return out
        }

        private fun linesOn(pieces: List<Pair<BookWay, Long>>): List<RoadLine> {
            val cells = pieces.mapTo(HashSet()) { it.second }
            val ways = pieces.map { it.first }.distinctBy { it.id }
            return (ways + bridges(ways, cells))
                .flatMap { split(it, cells, GPS_DRIFT_METERS) }
                .filter { it.driven }
                .map { it.line }
        }

        private class Part(val driven: Boolean, val meters: Double, val line: RoadLine)

        /** Cuts a way where the driven part starts and stops. */
        private fun split(way: BookWay, cells: Set<Long>, reach: Double): List<Part> {
            val out = ArrayList<Part>()
            val lats = ArrayList<Double>()
            val lngs = ArrayList<Double>()
            var meters = 0.0
            var driven: Boolean? = null
            fun close() {
                driven?.let { out += Part(it, meters, RoadLine(lats.toDoubleArray(), lngs.toDoubleArray())) }
                meters = 0.0
            }
            var segment = 0
            RoadTrace.forEachStep(way.lats, way.lngs, Double.MAX_VALUE) { i, lat, lng, length ->
                val here = RoadTrace.isWithin(lat, lng, cells, reach)
                // The way's own corners, so the line keeps its shape between the steps.
                if (i != segment) {
                    segment = i
                    lats += way.lats[i - 1]
                    lngs += way.lngs[i - 1]
                }
                if (here != driven) {
                    val lastLat = lats.last()
                    val lastLng = lngs.last()
                    if (driven != null) {
                        lats += lat
                        lngs += lng
                        close()
                        lats.clear()
                        lngs.clear()
                        lats += lat
                        lngs += lng
                    } else {
                        lats.clear()
                        lngs.clear()
                        lats += lastLat
                        lngs += lastLng
                    }
                    driven = here
                }
                meters += length
            }
            if (driven != null) {
                lats += way.lats.last()
                lngs += way.lngs.last()
                close()
            }
            return out
        }

        /** One side of a road drawn as two one-way lines, so its length doesn't count twice. */
        private fun isHalfOfDivided(way: BookWay, road: List<BookWay>): Boolean {
            if (!way.oneway || way.lats.size < 2) return false
            val m = way.lats.size / 2
            val lat = (way.lats[m] + way.lats[m - 1]) / 2
            val lng = (way.lngs[m] + way.lngs[m - 1]) / 2
            val own = bearing(way, m - 1)
            return road.any { other ->
                if (!other.oneway || other.id == way.id) return@any false
                val p = RoadData.project(other.lats, other.lngs, lat, lng)
                p.distanceMeters < DIVIDED_METERS && RoadData.angleDiff(own, p.segBearingDeg) > 120.0
            }
        }

        private fun bearing(way: BookWay, i: Int): Double =
            RoadData.project(
                doubleArrayOf(way.lats[i], way.lats[i + 1]),
                doubleArrayOf(way.lngs[i], way.lngs[i + 1]),
                way.lats[i],
                way.lngs[i]
            ).segBearingDeg

        private const val DIVIDED_METERS = 60.0
        private const val ONE_LINE_SHARE = 0.7
        private const val GPS_DRIFT_METERS = 20.0
        private const val MAX_GAP_METERS = 160.0
        private const val MAX_BRIDGE_ANGLE = 40.0
    }
}
