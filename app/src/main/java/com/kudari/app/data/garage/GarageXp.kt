package com.kudari.app.data.garage

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot

/** One saved drive, as far as the Garage cares about it. */
data class GarageDrive(
    val vehicleId: String,
    val finishedAtMs: Long,
    val distanceMeters: Double,
    val trace: RoadTrace
)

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
    val xpForNextLevel: Int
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

    /**
     * Progress for each car in [drives]. A road counts as new only the first time it is driven in
     * any car, and drives with no car still mark their roads as driven.
     */
    fun progressByCar(drives: List<GarageDrive>): Map<String, GarageCarProgress> {
        val driven = HashSet<Long>()
        val byCar = LinkedHashMap<String, MutableList<Pair<GarageDrive, Double>>>()
        for (drive in drives.sortedBy { it.finishedAtMs }) {
            val newMeters = drive.trace.newMeters(driven).coerceAtMost(drive.distanceMeters)
            drive.trace.markDriven(driven)
            if (drive.vehicleId.isNotEmpty()) {
                byCar.getOrPut(drive.vehicleId) { mutableListOf() } += drive to newMeters / METERS_PER_MILE
            }
        }
        return byCar.mapValues { (_, own) -> progress(own) }
    }

    val EMPTY: GarageCarProgress = progress(emptyList())

    private fun progress(own: List<Pair<GarageDrive, Double>>): GarageCarProgress {
        val miles = own.sumOf { it.first.distanceMeters } / METERS_PER_MILE
        val newMiles = own.sumOf { it.second }
        val finished = own.map { it.first }.filter { it.distanceMeters / METERS_PER_MILE >= MIN_FINISHED_DRIVE_MILES }
        val xp = (miles * XP_PER_MILE + newMiles * XP_PER_NEW_ROAD_MILE + finished.size * XP_PER_DRIVE + 1e-6).toInt()
        val (level, into) = levelAndRest(xp)
        return GarageCarProgress(
            drives = own.size,
            miles = miles,
            newRoadMiles = newMiles,
            xp = xp,
            level = level,
            rank = rankFor(level),
            xpIntoLevel = into,
            xpForNextLevel = xpToNextLevel(level)
        )
    }
}

/**
 * The roads a drive covered, as roughly 80 m squares in the order they were first entered, with
 * the meters driven on that first pass. Going over the same road again in one drive adds nothing.
 */
class RoadTrace private constructor(private val cells: LongArray, private val meters: FloatArray) {

    /** Meters in this drive on roads not near any square in [driven]. */
    fun newMeters(driven: Set<Long>): Double {
        var sum = 0.0
        for (i in cells.indices) if (!nearDriven(cells[i], driven)) sum += meters[i]
        return sum
    }

    fun markDriven(driven: MutableSet<Long>) {
        for (cell in cells) driven += cell
    }

    /** GPS drifts between drives, so the squares around count as the same road. */
    private fun nearDriven(cell: Long, driven: Set<Long>): Boolean {
        val row = (cell shr 32).toInt()
        val col = cell.toInt()
        for (dr in -1..1) for (dc in -1..1) if (key(row + dr, col + dc) in driven) return true
        return false
    }

    companion object {
        val EMPTY = RoadTrace(LongArray(0), FloatArray(0))

        private const val CELL_DEGREES = 0.0007
        private const val STEP_METERS = 25.0
        private const val METERS_PER_DEGREE = 111_320.0

        /** A longer jump between two points is a gap in the recording, not a road. */
        private const val MAX_GAP_METERS = 2_000.0

        private fun key(row: Int, col: Int): Long = (row.toLong() shl 32) or (col.toLong() and 0xFFFFFFFFL)

        private fun cellAt(lat: Double, lng: Double): Long {
            // One width per degree of latitude, so squares in neighbouring rows line up.
            val shrink = cos((floor(lat) + 0.5) * PI / 180)
            return key(floor(lat / CELL_DEGREES).toInt(), floor(lng * shrink / CELL_DEGREES).toInt())
        }

        /** Builds a trace from a route's latitudes and longitudes. */
        fun of(lats: DoubleArray, lngs: DoubleArray): RoadTrace {
            val seen = LinkedHashMap<Long, Float>()
            var current = 0L
            var firstPass = false
            for (i in 1 until minOf(lats.size, lngs.size)) {
                val dLat = lats[i] - lats[i - 1]
                val dLng = lngs[i] - lngs[i - 1]
                val length = hypot(dLat, dLng * cos(lats[i] * PI / 180)) * METERS_PER_DEGREE
                if (length <= 0.0 || length > MAX_GAP_METERS) continue
                val steps = ceil(length / STEP_METERS).toInt()
                for (s in 0 until steps) {
                    val t = (s + 0.5) / steps
                    val cell = cellAt(lats[i - 1] + dLat * t, lngs[i - 1] + dLng * t)
                    if (seen.isEmpty() || cell != current) {
                        firstPass = cell !in seen
                        current = cell
                    }
                    if (firstPass) seen[cell] = (seen[cell] ?: 0f) + (length / steps).toFloat()
                }
            }
            return RoadTrace(seen.keys.toLongArray(), seen.values.toFloatArray())
        }
    }
}
