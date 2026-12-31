package com.kudari.app.data.garage

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt

/** One saved drive, as far as the Garage cares about it. */
data class GarageDrive(
    val vehicleId: String,
    val finishedAtMs: Long,
    val distanceMeters: Double,
    val trace: RoadTrace,
    val id: String = ""
)

/**
 * The part of a drive on roads never driven before. [metersByCell] goes with the drive's
 * [RoadTrace.cells] and adds up to [meters], so anything that splits it by road, like the Road
 * Book, always agrees with the XP.
 */
class NewRoad(val drive: GarageDrive, val metersByCell: FloatArray) {
    val meters: Double = metersByCell.sumOf { it.toDouble() }
}

/** What one drive earned. */
data class DriveXp(val miles: Double, val newRoadMiles: Double) {
    val forMiles: Int get() = (miles * GarageXp.XP_PER_MILE).roundToInt()
    val forNewRoads: Int get() = (newRoadMiles * GarageXp.XP_PER_NEW_ROAD_MILE).roundToInt()
    val forFinishing: Int get() = if (GarageXp.isFinished(miles)) GarageXp.XP_PER_DRIVE else 0
    val total: Int get() = forMiles + forNewRoads + forFinishing
}

/**
 * What one drive earned, with its car's progress right [before] and [after] it. Both are empty for a
 * drive without a car.
 */
class DriveReward(val vehicleId: String, val xp: DriveXp, val before: GarageCarProgress, val after: GarageCarProgress) {
    val newRank: GarageRank? get() = after.rank.takeIf { it != before.rank }
}

/** The ranks a car goes through, in order, each from level [fromLevel] on. Add more here. */
enum class GarageRank(val fromLevel: Int, val label: String) {
    /** Wears Japan's new driver mark. */
    WAKABA(1, "Wakaba"),
    SUNDAY_DRIVER(10, "Sunday Driver"),
    GRAVEL_ROOKIE(20, "Gravel Rookie"),
    TOUGE_REGULAR(30, "Touge Regular"),
    APEX_HUNTER(40, "Apex Hunter"),
    STAGE_WINNER(50, "Stage Winner"),
    DOWNHILL_ACE(60, "Downhill Ace"),
    POLE_SITTER(70, "Pole Sitter"),
    NIGHT_RUNNER(80, "Night Runner"),
    RALLY_CHAMPION(90, "Rally Champion"),
    KUDARI_LEGEND(100, "Kudari Legend");

    /** The rank after this one, or null at the top. */
    val next: GarageRank? get() = entries.getOrNull(ordinal + 1)
}

/** Everything the Garage shows about how far a car has come. */
data class GarageCarProgress(
    val drives: Int,
    val miles: Double,
    val newRoadMiles: Double,
    val xp: Int,
    val level: Int,
    val rank: GarageRank,
    /** XP earned since reaching [level], out of [xpForNextLevel]. */
    val xpIntoLevel: Int,
    val xpForNextLevel: Int,
    /** When the first drive was finished, or null before it. */
    val firstDriveAtMs: Long? = null
) {
    val atMaxLevel: Boolean get() = level >= GarageXp.MAX_LEVEL
}

/**
 * Garage XP. It comes from miles, finished drives and roads never driven before. Speed is never
 * part of it, so driving faster never pays. Nothing is stored: it is worked out from the saved
 * drives, so changing an amount here changes every car the same way.
 */
object GarageXp {
    const val XP_PER_MILE = 10.0
    const val XP_PER_DRIVE = 50
    const val XP_PER_NEW_ROAD_MILE = 15.0

    /** Shorter drives still earn their miles, but not the finished-drive bonus. */
    const val MIN_FINISHED_DRIVE_MILES = 0.5

    /**
     * XP from level 1 to 2, how much more each level after that takes, and the most any level
     * takes.
     */
    const val FIRST_LEVEL_XP = 500
    const val LEVEL_STEP_XP = 25
    const val MAX_LEVEL_XP = 2_500

    /** The last level. XP keeps counting past it, so raising this moves cars up straight away. */
    const val MAX_LEVEL = 100

    private const val METERS_PER_MILE = 1609.344

    fun xpToNextLevel(level: Int): Int =
        (FIRST_LEVEL_XP + LEVEL_STEP_XP * (level - 1)).coerceAtMost(MAX_LEVEL_XP)

    /** The level a car with [xp] in total is on. */
    fun levelFor(xp: Int): Int = levelAndRest(xp).first

    /** The level for [xp], and the XP earned since reaching it. */
    private fun levelAndRest(xp: Int): Pair<Int, Int> {
        var level = 1
        var into = xp
        while (level < MAX_LEVEL && into >= xpToNextLevel(level)) {
            into -= xpToNextLevel(level)
            level++
        }
        return level to into
    }

    fun rankFor(level: Int): GarageRank = GarageRank.entries.last { level >= it.fromLevel }

    fun isFinished(miles: Double): Boolean = miles >= MIN_FINISHED_DRIVE_MILES

    /**
     * The new road in each of [drives], first drive to last. A road counts as new only the first
     * time it is driven in any car, and drives with no car still mark their roads as driven.
     */
    fun newRoads(drives: List<GarageDrive>): List<NewRoad> {
        val driven = HashSet<Long>()
        return drives.sortedBy { it.finishedAtMs }.map { drive ->
            val meters = drive.trace.newMetersByCell(driven)
            drive.trace.markDriven(driven)
            // GPS wander can make the trace a little longer than the drive.
            val sum = meters.sumOf { it.toDouble() }
            if (sum > drive.distanceMeters) {
                val shrink = (drive.distanceMeters / sum).toFloat()
                for (i in meters.indices) meters[i] *= shrink
            }
            NewRoad(drive, meters)
        }
    }

    /** Progress for each car in [drives]. */
    fun progressByCar(drives: List<GarageDrive>): Map<String, GarageCarProgress> =
        newRoads(drives)
            .filter { it.drive.vehicleId.isNotEmpty() }
            .groupBy({ it.drive.vehicleId }, { it.drive to it.meters / METERS_PER_MILE })
            .mapValues { (_, own) -> progress(own) }

    /** What the drive [id] earned, or null when it isn't one of [drives]. */
    fun rewardOf(drives: List<GarageDrive>, id: String): DriveReward? {
        val counted = newRoads(drives)
        val at = counted.indexOfFirst { it.drive.id == id }
        if (at < 0) return null
        val car = counted[at].drive.vehicleId
        val own = counted.take(at + 1)
            .filter { car.isNotEmpty() && it.drive.vehicleId == car }
            .map { it.drive to it.meters / METERS_PER_MILE }
        return DriveReward(car, counted[at].let { xpOf(it.drive, it.meters / METERS_PER_MILE) }, progress(own.dropLast(1)), progress(own))
    }

    private fun xpOf(drive: GarageDrive, newMiles: Double) = DriveXp(drive.distanceMeters / METERS_PER_MILE, newMiles)

    /** [progress] as it was, or will be, at [xp]. For showing XP being added. */
    fun atXp(progress: GarageCarProgress, xp: Int): GarageCarProgress {
        val (level, into) = levelAndRest(xp)
        return progress.copy(
            xp = xp,
            level = level,
            rank = rankFor(level),
            xpIntoLevel = into,
            xpForNextLevel = xpToNextLevel(level)
        )
    }

    val EMPTY: GarageCarProgress = progress(emptyList())

    private fun progress(own: List<Pair<GarageDrive, Double>>): GarageCarProgress {
        val miles = own.sumOf { it.first.distanceMeters } / METERS_PER_MILE
        val newMiles = own.sumOf { it.second }
        // Added up drive by drive, so it is exactly what each drive said it earned.
        val xp = own.sumOf { (drive, new) -> xpOf(drive, new).total }
        val (level, into) = levelAndRest(xp)
        return GarageCarProgress(
            drives = own.size,
            miles = miles,
            newRoadMiles = newMiles,
            xp = xp,
            level = level,
            rank = rankFor(level),
            xpIntoLevel = into,
            xpForNextLevel = xpToNextLevel(level),
            firstDriveAtMs = own.minOfOrNull { it.first.finishedAtMs }
        )
    }
}

/** The first and last point of a route. */
class RouteEnds(val startLat: Double, val startLng: Double, val endLat: Double, val endLng: Double) {
    val apartMeters: Double get() = RoadTrace.metersBetween(startLat, startLng, endLat, endLng)
}

/**
 * The roads a drive covered, as roughly 80 m squares in the order they were first entered, with
 * the meters driven on that first pass. Going over the same road again in one drive adds nothing.
 */
class RoadTrace private constructor(
    val cells: LongArray,
    val meters: FloatArray,
    /** Where the route begins and ends, or null without one. */
    val ends: RouteEnds? = null
) {

    /** For each square, its meters when it is not near any square in [driven], otherwise 0. */
    fun newMetersByCell(driven: Set<Long>): FloatArray =
        FloatArray(cells.size) { if (isNear(cells[it], driven)) 0f else meters[it] }

    /** Meters in this drive on roads not near any square in [driven]. */
    fun newMeters(driven: Set<Long>): Double = newMetersByCell(driven).sumOf { it.toDouble() }

    fun markDriven(driven: MutableSet<Long>) {
        for (cell in cells) driven += cell
    }

    companion object {
        val EMPTY = RoadTrace(LongArray(0), FloatArray(0))

        private const val CELL_DEGREES = 0.0007
        const val STEP_METERS = 25.0
        const val METERS_PER_DEGREE = 111_320.0

        /** A longer jump between two points is a gap in the recording, not a road. */
        const val MAX_GAP_METERS = 2_000.0

        private fun key(row: Int, col: Int): Long = (row.toLong() shl 32) or (col.toLong() and 0xFFFFFFFFL)

        /** GPS drifts between drives, so the squares around count as the same road. */
        fun isNear(cell: Long, driven: Set<Long>): Boolean {
            val row = (cell shr 32).toInt()
            val col = cell.toInt()
            for (dr in -1..1) for (dc in -1..1) if (key(row + dr, col + dc) in driven) return true
            return false
        }

        /** Whether a point is in one of [cells] or at most about [reach] meters outside it. */
        fun isWithin(lat: Double, lng: Double, cells: Set<Long>, reach: Double): Boolean {
            if (cellAt(lat, lng) in cells) return true
            val dLat = reach / METERS_PER_DEGREE
            val dLng = dLat / cos(lat * PI / 180)
            for (a in -1..1) for (b in -1..1) if (cellAt(lat + a * dLat, lng + b * dLng) in cells) return true
            return false
        }

        /** The middle of a square. */
        fun centerOf(cell: Long): Pair<Double, Double> {
            val lat = ((cell shr 32).toInt() + 0.5) * CELL_DEGREES
            return lat to (cell.toInt() + 0.5) * CELL_DEGREES / shrinkAt(lat)
        }

        /** One width per degree of latitude, so squares in neighbouring rows line up. */
        private fun shrinkAt(lat: Double): Double = cos((floor(lat) + 0.5) * PI / 180)

        fun cellAt(lat: Double, lng: Double): Long {
            return key(floor(lat / CELL_DEGREES).toInt(), floor(lng * shrinkAt(lat) / CELL_DEGREES).toInt())
        }

        fun metersBetween(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double =
            hypot(lat2 - lat1, (lng2 - lng1) * cos(lat2 * PI / 180)) * METERS_PER_DEGREE

        /**
         * Walks a line in steps of up to [STEP_METERS], giving each step's middle and length.
         * A map's own road has no gaps, only long straights, so it is walked without a [maxGap].
         */
        inline fun forEachStep(
            lats: DoubleArray,
            lngs: DoubleArray,
            maxGap: Double = MAX_GAP_METERS,
            step: (segment: Int, lat: Double, lng: Double, meters: Double) -> Unit
        ) {
            for (i in 1 until minOf(lats.size, lngs.size)) {
                val dLat = lats[i] - lats[i - 1]
                val dLng = lngs[i] - lngs[i - 1]
                val length = metersBetween(lats[i - 1], lngs[i - 1], lats[i], lngs[i])
                if (length <= 0.0 || length > maxGap) continue
                val steps = ceil(length / STEP_METERS).toInt()
                for (s in 0 until steps) {
                    val t = (s + 0.5) / steps
                    step(i, lats[i - 1] + dLat * t, lngs[i - 1] + dLng * t, length / steps)
                }
            }
        }

        /** Builds a trace from a route's latitudes and longitudes. */
        fun of(lats: DoubleArray, lngs: DoubleArray): RoadTrace {
            val seen = LinkedHashMap<Long, Float>()
            var current = 0L
            var firstPass = false
            forEachStep(lats, lngs) { _, lat, lng, length ->
                val cell = cellAt(lat, lng)
                if (seen.isEmpty() || cell != current) {
                    firstPass = cell !in seen
                    current = cell
                }
                if (firstPass) seen[cell] = (seen[cell] ?: 0f) + length.toFloat()
            }
            val last = minOf(lats.size, lngs.size) - 1
            val ends = if (last < 1) null else RouteEnds(lats[0], lngs[0], lats[last], lngs[last])
            return RoadTrace(seen.keys.toLongArray(), seen.values.toFloatArray(), ends)
        }
    }
}
