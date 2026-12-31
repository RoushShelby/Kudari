package com.kudari.app.data.garage

import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToLong

/** How hard an achievement is: the metal around its picture. */
enum class AchievementTier(val label: String) { BRONZE("Bronze"), SILVER("Silver"), GOLD("Gold") }

/** The groups on the achievements page, in order. */
enum class AchievementGroup(val label: String) {
    SHUTOKO("Shutoko nights"),
    TOUGE("Touge and rally"),
    ENDURANCE("Endurance"),
    CULTURE("Car culture"),
    COLLECTOR("Collector"),
    EARLY("Early days")
}

/** What an achievement counts. */
enum class AchievementUnit { TIMES, MILES, HOURS, DAYS }

/**
 * What a driver can earn in the Garage. Achievements belong to the driver, not to a car, and none of
 * them is ever about speed. How far each has come is worked out by [AchievementRules].
 *
 * The title, group, tier and [goal] can be changed here at any time. What has been earned stays earned.
 *
 * @property key what it is saved as, so never change one that has shipped. Its picture is `assets/garage/achievements/<key>.webp`.
 * @property about what it takes. `%s` is the [goal], in the driver's own units.
 * @property goal how many [unit]s it takes.
 * @property stillOpen false for one nobody can earn any more; it is then only shown to those who have it.
 */
enum class GarageAchievement(
    val key: String,
    val title: String,
    private val about: String,
    val group: AchievementGroup,
    val tier: AchievementTier?,
    val goal: Double = 1.0,
    val unit: AchievementUnit = AchievementUnit.TIMES,
    val stillOpen: Boolean = true
) {
    /** Earned by using a build from before the Play Store release, see `BETA_TESTING`. */
    BETA_TESTER(
        "beta_tester", "Beta Tester", "Drove with Kudari before its Play Store release",
        AchievementGroup.EARLY, tier = null, stillOpen = false
    ),

    MIDNIGHT_MEMBER("midnight_member", "Midnight Member", "%s drives after midnight", AchievementGroup.SHUTOKO, AchievementTier.SILVER, 10.0),
    BAYSHORE_RUN(
        "bayshore_run", "Bayshore Run", "%s of different highway in one night drive",
        AchievementGroup.SHUTOKO, AchievementTier.SILVER, 50.0, AchievementUnit.MILES
    ),
    LOOP_LINE("loop_line", "Loop Line", "A loop of about 9 miles, back where you started", AchievementGroup.SHUTOKO, AchievementTier.BRONZE),
    PARKING_AREA_MEET(
        "parking_area_meet", "Parking Area Meet", "Swap cards with %s new friends in one day",
        AchievementGroup.SHUTOKO, AchievementTier.SILVER, 3.0
    ),
    DEVILS_MACHINE(
        "the_devils_machine", "The Devil's Machine", "%s on one car",
        AchievementGroup.SHUTOKO, AchievementTier.SILVER, 1_000.0, AchievementUnit.MILES
    ),

    FIRST_PASS("first_pass", "First Pass", "Your first drive on a twisty road", AchievementGroup.TOUGE, AchievementTier.BRONZE),
    TOFU_DELIVERY("tofu_delivery", "Tofu Delivery", "Finish a drive after midnight and before sunrise", AchievementGroup.TOUGE, AchievementTier.BRONZE),
    HAIRPIN_HUNTER("hairpin_hunter", "Hairpin Hunter", "Take %s hairpins in total", AchievementGroup.TOUGE, AchievementTier.SILVER, 100.0),
    CORNERS_156("156_corners", "156 Corners", "%s different curves in one drive", AchievementGroup.TOUGE, AchievementTier.GOLD, 156.0),
    HOME_COURSE("home_course", "Home Course", "The same twisty road on %s drives", AchievementGroup.TOUGE, AchievementTier.SILVER, 25.0),
    GUTTER_LINE("gutter_line", "Gutter Line", "Find %s twisty roads", AchievementGroup.TOUGE, AchievementTier.SILVER, 10.0),
    OFF_THE_MAP("off_the_map", "Off the Map", "Find %s new roads", AchievementGroup.TOUGE, AchievementTier.GOLD, 100.0),

    KENS_MILES("kens_miles", "Ken's Miles", "%s in total", AchievementGroup.ENDURANCE, AchievementTier.GOLD, 3_000.0, AchievementUnit.MILES),
    TWICE_AROUND_THE_CLOCK(
        "twice_around_the_clock", "Twice Around the Clock", "%s behind the wheel, all drives together",
        AchievementGroup.ENDURANCE, AchievementTier.SILVER, 24.0, AchievementUnit.HOURS
    ),
    /** 1,000 km. */
    THE_1000K("the_1000k", "The 1000K", "%s in one month", AchievementGroup.ENDURANCE, AchievementTier.SILVER, 621.37, AchievementUnit.MILES),
    GREEN_HELL("green_hell", "Green Hell", "%s in total, 25 laps' worth", AchievementGroup.ENDURANCE, AchievementTier.SILVER, 325.0, AchievementUnit.MILES),
    RED_BALL("red_ball_to_portofino", "Red Ball to Portofino", "%s in total", AchievementGroup.ENDURANCE, AchievementTier.GOLD, 2_800.0, AchievementUnit.MILES),
    IRON_STREAK("iron_streak", "Iron Streak", "Drive %s in a row", AchievementGroup.ENDURANCE, AchievementTier.GOLD, 30.0, AchievementUnit.DAYS),
    HIGH_MILEAGE_HERO(
        "high_mileage_hero", "High Mileage Hero", "%s in one car",
        AchievementGroup.ENDURANCE, AchievementTier.GOLD, 10_000.0, AchievementUnit.MILES
    ),

    JUST_GETTING_GAS(
        "just_getting_gas", "Just Getting Gas", "%s or more, ending where you started",
        AchievementGroup.CULTURE, AchievementTier.BRONZE, 30.0, AchievementUnit.MILES
    ),
    THE_LOOK_BACK("the_look_back", "The Look Back", "Flip your car card %s times", AchievementGroup.CULTURE, AchievementTier.BRONZE, 10.0),
    CARS_AND_COFFEE("cars_and_coffee", "Cars and Coffee", "A weekend morning drive before 9 AM", AchievementGroup.CULTURE, AchievementTier.BRONZE),
    GARAGE_QUEEN("garage_queen", "Garage Queen", "Take out a car that sat for 30 days", AchievementGroup.CULTURE, AchievementTier.SILVER),
    JUST_ONE_MORE_MOD("just_one_more_mod", "Just One More Mod", "Change up your Garage %s times", AchievementGroup.CULTURE, AchievementTier.BRONZE, 10.0),
    BUILT_NOT_BOUGHT("built_not_bought", "Built Not Bought", "Make your own car art and background", AchievementGroup.CULTURE, AchievementTier.BRONZE, 2.0),
    TWO_CAR_PROBLEM("two_car_problem", "Two-Car Problem", "Add a second car", AchievementGroup.CULTURE, AchievementTier.BRONZE, 2.0),
    DAILY_DRIVEN("daily_driven", "Daily Driven", "The same car %s in one month", AchievementGroup.CULTURE, AchievementTier.SILVER, 20.0, AchievementUnit.DAYS),
    EIGHT_SIX("eight_six", "Eight-Six", "%s in total", AchievementGroup.CULTURE, AchievementTier.GOLD, 8_600.0, AchievementUnit.MILES),
    SUNDAY_BEST("sunday_best", "Sunday Best", "Drive %s Sundays in a row", AchievementGroup.CULTURE, AchievementTier.SILVER, 4.0),

    FULL_BINDER("full_binder", "Full Binder", "Collect %s friends' cards", AchievementGroup.COLLECTOR, AchievementTier.GOLD, 10.0);

    /** Its picture, or null for the plain badge. */
    val assetPath: String? get() = if (this == BETA_TESTER) null else "garage/achievements/$key.webp"

    /** What it takes, in one line. */
    fun description(useMetric: Boolean): String = when {
        this == LOOP_LINE && useMetric -> "A loop of about 15 km, back where you started"
        else -> about.replace("%s", goalText(useMetric))
    }

    private fun goalText(useMetric: Boolean): String = when (unit) {
        AchievementUnit.TIMES -> number(goal.roundToLong())
        AchievementUnit.MILES -> number(goalNumber(useMetric)) + if (useMetric) " km" else " miles"
        AchievementUnit.HOURS -> number(goal.roundToLong()) + " hours"
        AchievementUnit.DAYS -> number(goal.roundToLong()) + " days"
    }

    private fun goalNumber(useMetric: Boolean): Long =
        (if (unit == AchievementUnit.MILES && useMetric) goal * KM_PER_MILE else goal).roundToLong()

    /** How far along it is, such as "341 / 1,000 mi", or null when there is nothing to count. */
    fun progressText(amount: Double, useMetric: Boolean): String? {
        if (goal <= 1.0) return null
        val metric = unit == AchievementUnit.MILES && useMetric
        val all = goalNumber(useMetric)
        // Rounded down, so it never looks reached before it is.
        val now = if (amount >= goal) all else floor(if (metric) amount * KM_PER_MILE else amount).toLong().coerceIn(0, all - 1)
        val suffix = when (unit) {
            AchievementUnit.TIMES -> ""
            AchievementUnit.MILES -> if (useMetric) " km" else " mi"
            AchievementUnit.HOURS -> " h"
            AchievementUnit.DAYS -> " days"
        }
        return "${number(now)} / ${number(all)}$suffix"
    }

    companion object {
        /** How many the Garage shows before "All achievements". */
        const val RECENT = 3

        /** Those that depend on which car each drive was in. */
        val PER_CAR: Set<GarageAchievement> by lazy { setOf(DEVILS_MACHINE, HIGH_MILEAGE_HERO, DAILY_DRIVEN, GARAGE_QUEEN) }

        private const val KM_PER_MILE = 1.609344

        private fun number(n: Long): String = String.format(Locale.US, "%,d", n)

        fun fromKey(key: String): GarageAchievement? = entries.firstOrNull { it.key == key }

        /** The ones in [earned] (achievement to when, in ms), newest first. */
        fun newestFirst(earned: Map<GarageAchievement, Long>): List<GarageAchievement> =
            earned.keys.sortedWith(compareByDescending<GarageAchievement> { earned.getValue(it) }.thenBy { it.ordinal })

        /** Every one this driver gets to see: those still open, and the closed ones they have. */
        fun shownTo(earned: Map<GarageAchievement, Long>): List<GarageAchievement> =
            entries.filter { it.stillOpen || it in earned }
    }
}
