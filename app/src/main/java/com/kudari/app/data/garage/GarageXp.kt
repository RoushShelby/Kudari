package com.kudari.app.data.garage

import java.util.Calendar
import java.util.TimeZone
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
    val durationSeconds: Long,
    val trace: RoadTrace
)

/** A badge a car earns. [progress] runs from 0 to [goal]; it is unlocked when it gets there. */
data class GarageMilestone(val kind: Kind, val progress: Double) {
    val unlocked: Boolean get() = progress >= kind.goal

    enum class Kind(val label: String, val goal: Double, val isDistance: Boolean) {
        SHAKEDOWN("Shakedown", 1.0, false),
        NIGHT_RUN("Night Run", 1.0, false),
        TOFU_RUN("Tofu Run", 1.0, false),
        TRANSIT_STAGE("Transit Stage", 100.0, true),
        PATHFINDER("Pathfinder", 100.0, true),
        BAYSHORE_NIGHTS("Bayshore Nights", 25.0, false),
        ROAD_REGULAR("Road Regular", 100.0, false),
        FOUR_FIGURES("Four Figures", 1_000.0, true),
        KENS_MILES("Ken's Miles", 3_009.0, true);

        /** How it is earned, in a few words. */
        val hint: String
            get() = when (this) {
                SHAKEDOWN -> "Finish a drive"
                NIGHT_RUN -> "Finish a drive after dark"
                TOFU_RUN -> "Out before sunrise"
                TRANSIT_STAGE -> "One long drive"
                PATHFINDER -> "On new roads"
                BAYSHORE_NIGHTS -> "25 night drives"
                ROAD_REGULAR -> "Finish 100 drives"
                FOUR_FIGURES -> "Total distance"
                KENS_MILES -> "A 24-hour race distance"
            }
    }
}

/** Everything the Garage shows about how far a car has come. */
data class GarageCarProgress(
    val drives: Int,
    val miles: Double,
    val newRoadMiles: Double,
    val xp: Int,
    val level: Int,
    val title: String,
    /** XP earned since reaching [level], out of [xpForNextLevel]. */
    val xpIntoLevel: Int,
    val xpForNextLevel: Int,
    val milestones: List<GarageMilestone>
)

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

    /** XP to go from level 1 to 2, and how much more each level after that takes. */
    const val FIRST_LEVEL_XP = 500
    const val LEVEL_STEP_XP = 250

    private const val METERS_PER_MILE = 1609.344

    private val TITLES = listOf(
        1 to "Shakedown Driver",
        3 to "Recce Crew",
        6 to "Stage Rookie",
        10 to "Hairpin Regular",
        15 to "Night Stage Veteran",
        20 to "Touge Local",
        30 to "Mountain Pass Ace",
        40 to "Rally Legend"
    )

    fun xpToNextLevel(level: Int): Int = FIRST_LEVEL_XP + LEVEL_STEP_XP * (level - 1)

    fun titleFor(level: Int): String = TITLES.last { level >= it.first }.second

    /**
     * Progress for each car in [drives]. A road counts as new only the first time it is driven in
     * any car, and drives with no car still mark their roads as driven.
     */
    fun progressByCar(drives: List<GarageDrive>, zone: TimeZone = TimeZone.getDefault()): Map<String, GarageCarProgress> {
        val driven = HashSet<Long>()
        val byCar = LinkedHashMap<String, MutableList<Pair<GarageDrive, Double>>>()
        for (drive in drives.sortedBy { it.finishedAtMs }) {
            val newMeters = drive.trace.newMeters(driven).coerceAtMost(drive.distanceMeters)
            drive.trace.markDriven(driven)
            if (drive.vehicleId.isNotEmpty()) {
                byCar.getOrPut(drive.vehicleId) { mutableListOf() } += drive to newMeters / METERS_PER_MILE
            }
        }
        return byCar.mapValues { (_, own) -> progress(own, zone) }
    }

    val EMPTY: GarageCarProgress = progress(emptyList(), TimeZone.getDefault())

    private fun progress(own: List<Pair<GarageDrive, Double>>, zone: TimeZone): GarageCarProgress {
        val miles = own.sumOf { it.first.distanceMeters } / METERS_PER_MILE
        val newMiles = own.sumOf { it.second }
        val finished = own.map { it.first }.filter { it.distanceMeters / METERS_PER_MILE >= MIN_FINISHED_DRIVE_MILES }
        val xp = (miles * XP_PER_MILE + newMiles * XP_PER_NEW_ROAD_MILE + finished.size * XP_PER_DRIVE + 1e-6).toInt()
        var level = 1
        var into = xp
        while (into >= xpToNextLevel(level)) {
            into -= xpToNextLevel(level)
            level++
        }
        val hours = finished.map { startHour(it, zone) }
        val nights = hours.count { it >= 21 || it < 4 }
        val milestones = GarageMilestone.Kind.entries.map { kind ->
            GarageMilestone(
                kind,
                when (kind) {
                    GarageMilestone.Kind.SHAKEDOWN, GarageMilestone.Kind.ROAD_REGULAR -> finished.size.toDouble()
                    GarageMilestone.Kind.NIGHT_RUN, GarageMilestone.Kind.BAYSHORE_NIGHTS -> nights.toDouble()
                    GarageMilestone.Kind.TOFU_RUN -> hours.count { it in 4..5 }.toDouble()
                    GarageMilestone.Kind.TRANSIT_STAGE ->
                        (finished.maxOfOrNull { it.distanceMeters } ?: 0.0) / METERS_PER_MILE
                    GarageMilestone.Kind.PATHFINDER -> newMiles
                    GarageMilestone.Kind.FOUR_FIGURES, GarageMilestone.Kind.KENS_MILES -> miles
                }.coerceAtMost(kind.goal)
            )
        }
        return GarageCarProgress(
            drives = own.size,
            miles = miles,
            newRoadMiles = newMiles,
            xp = xp,
            level = level,
            title = titleFor(level),
            xpIntoLevel = into,
            xpForNextLevel = xpToNextLevel(level),
            milestones = milestones
        )
    }

    private fun startHour(drive: GarageDrive, zone: TimeZone): Int =
        Calendar.getInstance(zone).apply { timeInMillis = drive.finishedAtMs - drive.durationSeconds * 1000 }
            .get(Calendar.HOUR_OF_DAY)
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
