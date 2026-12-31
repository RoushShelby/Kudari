package com.kudari.app.data.garage

import com.kudari.app.data.roads.RoadEntry
import com.kudari.app.data.roads.RoadTier
import java.util.Calendar
import java.util.TimeZone

/** How far an achievement has come, out of its goal, and when the goal was reached (null: not yet). */
data class AchievementProgress(val amount: Double, val reachedAtMs: Long? = null)

/** One saved drive, as far as achievements care about it. Its top speed is left out on purpose. */
class AchievementDrive(
    val id: String,
    val vehicleId: String,
    val finishedAtMs: Long,
    val seconds: Long,
    val meters: Double,
    /** Where it began and ended, or null without a route. */
    val ends: RouteEnds?,
    /** Meters of road it covered, with a road driven twice counted once. */
    val roadMeters: Double
) {
    val miles: Double get() = meters / 1609.344
    /** Only the time spent driving is saved, so a long pause makes this a little late. */
    val startedAtMs: Long get() = finishedAtMs - seconds * 1000
}

/** A friend whose card is in the binder. [who] is the same for all cars of one friend. */
class MetFriend(val who: String, val metAtMs: Long)

/** Everything achievements are worked out from. */
class AchievementFacts(
    val drives: List<AchievementDrive>,
    /** When each car was added. */
    val carsAddedAtMs: List<Long> = emptyList(),
    /** One for every card in the binder. */
    val friends: List<MetFriend> = emptyList(),
    /** The roads in the Road Book, or null while it is still being read. */
    val roads: List<RoadEntry>? = null,
    val hasOwnArt: Boolean = false,
    val hasOwnScene: Boolean = false,
    val cardFlips: Int = 0,
    val garageChanges: Int = 0
)

/**
 * Works out every achievement from what is already saved, so old drives count too. Speed is never
 * part of it.
 */
object AchievementRules {
    /** A drive that ends this close to where it began is back where it started. */
    const val SAME_PLACE_METERS = 250.0

    /** "About 9 miles", in miles. */
    private val LOOP_MILES = 8.0..10.5

    /** How much of a loop has to be on roads not already driven on it. There and back is about half. */
    private const val LOOP_SHARE = 0.8

    private const val AFTER_MIDNIGHT_UNTIL_HOUR = 4
    private const val IDLE_DAYS = 30L
    private const val DAY_MS = 86_400_000L
    private const val METERS_PER_MILE = 1609.344

    /** Something that adds [amount] at a moment. */
    private class Step(val atMs: Long, val amount: Double)

    /** [zone] is the driver's, for days and hours. [nowMs] is for things that don't have a time of their own. */
    fun check(facts: AchievementFacts, nowMs: Long, zone: TimeZone): Map<GarageAchievement, AchievementProgress> {
        val out = LinkedHashMap<GarageAchievement, AchievementProgress>()
        val clock = Clock(zone)
        val all = facts.drives.sortedBy { it.finishedAtMs }
        // Moving the car across a parking lot isn't a drive to count.
        val drives = all.filter { GarageXp.isFinished(it.miles) }

        fun put(a: GarageAchievement, steps: List<Step>) {
            out[a] = addUp(steps, a.goal)
        }
        fun putBest(a: GarageAchievement, groups: Collection<List<Step>>) {
            out[a] = best(groups.map { addUp(it, a.goal) })
        }
        fun first(a: GarageAchievement, drive: AchievementDrive?) {
            out[a] = AchievementProgress(if (drive != null) 1.0 else 0.0, drive?.finishedAtMs)
        }

        // --- Distance and time ---
        val miles = all.map { Step(it.finishedAtMs, it.miles) }
        for (a in listOf(GarageAchievement.KENS_MILES, GarageAchievement.GREEN_HELL, GarageAchievement.RED_BALL, GarageAchievement.EIGHT_SIX)) {
            put(a, miles)
        }
        val byCar = all.filter { it.vehicleId.isNotEmpty() }.groupBy { it.vehicleId }.values
        for (a in listOf(GarageAchievement.DEVILS_MACHINE, GarageAchievement.HIGH_MILEAGE_HERO)) {
            putBest(a, byCar.map { own -> own.map { Step(it.finishedAtMs, it.miles) } })
        }
        put(GarageAchievement.TWICE_AROUND_THE_CLOCK, all.map { Step(it.finishedAtMs, it.seconds / 3600.0) })
        putBest(GarageAchievement.THE_1000K, all.groupBy { clock.month(it.finishedAtMs) }.values.map { m -> m.map { Step(it.finishedAtMs, it.miles) } })

        // --- Days ---
        val days = drives.distinctBy { clock.day(it.finishedAtMs) }.map { clock.day(it.finishedAtMs) to it.finishedAtMs }
        putBest(GarageAchievement.IRON_STREAK, runs(days, every = 1))
        putBest(GarageAchievement.SUNDAY_BEST, runs(days.filter { clock.isSunday(it.first) }, every = 7))
        putBest(
            GarageAchievement.DAILY_DRIVEN,
            drives.filter { it.vehicleId.isNotEmpty() }
                .distinctBy { it.vehicleId to clock.day(it.finishedAtMs) }
                .groupBy { it.vehicleId to clock.month(it.finishedAtMs) }.values
                .map { m -> m.map { Step(it.finishedAtMs, 1.0) } }
        )

        // --- Time of day ---
        put(
            GarageAchievement.MIDNIGHT_MEMBER,
            drives.filter {
                clock.hour(it.startedAtMs) < AFTER_MIDNIGHT_UNTIL_HOUR || clock.hour(it.finishedAtMs) < AFTER_MIDNIGHT_UNTIL_HOUR
            }.map { Step(it.finishedAtMs, 1.0) }
        )
        first(GarageAchievement.TOFU_DELIVERY, drives.firstOrNull {
            it.ends != null && clock.hour(it.finishedAtMs) < 12 && SunClock.isDark(it.finishedAtMs, it.ends.endLat, it.ends.endLng)
        })
        first(GarageAchievement.CARS_AND_COFFEE, drives.firstOrNull {
            clock.isWeekend(clock.day(it.startedAtMs)) && clock.hour(it.startedAtMs) in 5..8
        })

        // --- Back where it started ---
        val home = drives.filter { it.ends != null && it.ends.apartMeters <= SAME_PLACE_METERS }
        first(GarageAchievement.LOOP_LINE, home.firstOrNull { it.miles in LOOP_MILES && it.roadMeters >= LOOP_SHARE * it.meters })
        out[GarageAchievement.JUST_GETTING_GAS] = GarageAchievement.JUST_GETTING_GAS.goal.let { goal ->
            AchievementProgress(home.maxOfOrNull { it.miles } ?: 0.0, home.firstOrNull { it.miles >= goal }?.finishedAtMs)
        }

        first(GarageAchievement.GARAGE_QUEEN, drives.filter { it.vehicleId.isNotEmpty() }.groupBy { it.vehicleId }.values
            .mapNotNull { own -> own.zipWithNext().firstOrNull { (a, b) -> b.startedAtMs - a.finishedAtMs >= IDLE_DAYS * DAY_MS }?.second }
            .minByOrNull { it.finishedAtMs })

        // --- Roads. Curves are read off the map, so GPS wander and turning at a junction don't count. ---
        facts.roads?.let { roads ->
            val twisty = roads.filter { it.tier >= RoadTier.TWISTY }
            fun found(a: GarageAchievement, which: List<RoadEntry>) = put(a, which.map { Step(it.firstDrivenMs, 1.0) })
            found(GarageAchievement.FIRST_PASS, twisty)
            found(GarageAchievement.GUTTER_LINE, twisty)
            found(GarageAchievement.OFF_THE_MAP, roads)
            putBest(GarageAchievement.HOME_COURSE, twisty.map { road -> road.passes.map { Step(it.finishedAtMs, 1.0) } })

            val passes = roads.flatMap { it.passes }
            put(GarageAchievement.HAIRPIN_HUNTER, passes.filter { it.hairpins > 0 }.map { Step(it.finishedAtMs, it.hairpins.toDouble()) })
            putBest(GarageAchievement.CORNERS_156, passes.groupBy { it.driveId }.values.map { p -> p.map { Step(it.finishedAtMs, it.corners.toDouble()) } })

            val highway = roads.filter { it.isMainHighway }.flatMap { it.passes }.groupBy { it.driveId }
            putBest(GarageAchievement.BAYSHORE_RUN, drives.filter { d ->
                d.ends != null && SunClock.isDark(d.startedAtMs, d.ends.startLat, d.ends.startLng) &&
                    SunClock.isDark(d.finishedAtMs, d.ends.endLat, d.ends.endLng)
            }.map { d -> listOf(Step(d.finishedAtMs, highway[d.id].orEmpty().sumOf { it.meters } / METERS_PER_MILE)) })
        }

        // --- The Garage and friends ---
        put(GarageAchievement.TWO_CAR_PROBLEM, facts.carsAddedAtMs.map { Step(it, 1.0) })
        put(GarageAchievement.BUILT_NOT_BOUGHT, listOf(facts.hasOwnArt, facts.hasOwnScene).filter { it }.map { Step(nowMs, 1.0) })
        put(GarageAchievement.THE_LOOK_BACK, listOf(Step(nowMs, facts.cardFlips.toDouble())))
        put(GarageAchievement.JUST_ONE_MORE_MOD, listOf(Step(nowMs, facts.garageChanges.toDouble())))
        put(GarageAchievement.FULL_BINDER, facts.friends.map { Step(it.metAtMs, 1.0) })
        putBest(
            GarageAchievement.PARKING_AREA_MEET,
            facts.friends.sortedBy { it.metAtMs }.distinctBy { it.who }
                .groupBy { clock.day(it.metAtMs) }.values.map { d -> d.map { Step(it.metAtMs, 1.0) } }
        )
        return out
    }

    private fun addUp(steps: List<Step>, goal: Double): AchievementProgress {
        var sum = 0.0
        var reached: Long? = null
        for (step in steps.sortedBy { it.atMs }) {
            sum += step.amount
            if (reached == null && sum >= goal) reached = step.atMs
        }
        return AchievementProgress(sum, reached)
    }

    /** The furthest any of [tries] came, and the first time one of them got there. */
    private fun best(tries: List<AchievementProgress>) =
        AchievementProgress(tries.maxOfOrNull { it.amount } ?: 0.0, tries.mapNotNull { it.reachedAtMs }.minOrNull())

    /** Splits [days] (each once, in order, with when) into runs where each is [every] days after the last. */
    private fun runs(days: List<Pair<Long, Long>>, every: Long): List<List<Step>> {
        val out = ArrayList<MutableList<Step>>()
        var last: Long? = null
        for ((day, atMs) in days) {
            if (last == null || day != last + every) out += ArrayList<Step>()
            out.last() += Step(atMs, 1.0)
            last = day
        }
        return out
    }

    private class Clock(private val zone: TimeZone) {
        private val calendar = Calendar.getInstance(zone)

        private fun local(ms: Long): Long = ms + zone.getOffset(ms)

        /** Days since January 1, 1970, a Thursday. */
        fun day(ms: Long): Long = Math.floorDiv(local(ms), DAY_MS)
        fun hour(ms: Long): Int = (Math.floorMod(local(ms), DAY_MS) / 3_600_000L).toInt()
        fun isSunday(day: Long): Boolean = Math.floorMod(day + 4, 7L) == 0L
        fun isWeekend(day: Long): Boolean = isSunday(day) || isSunday(day + 1)
        fun month(ms: Long): Int {
            calendar.timeInMillis = ms
            return calendar.get(Calendar.YEAR) * 12 + calendar.get(Calendar.MONTH)
        }
    }
}
