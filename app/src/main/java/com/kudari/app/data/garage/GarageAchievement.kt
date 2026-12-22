package com.kudari.app.data.garage

/**
 * What a driver can earn in the Garage. Achievements belong to the driver, not to a car.
 *
 * @property key what it is saved as, so never change one that has shipped.
 * @property stillOpen false for one nobody can earn any more; it is then only shown to those who have it.
 */
enum class GarageAchievement(
    val key: String,
    val title: String,
    val description: String,
    val stillOpen: Boolean = true
) {
    /** Earned by using a build from before the Play Store release, see `BETA_TESTING`. */
    BETA_TESTER("beta_tester", "Beta Tester", "Drove with Kudari before its Play Store release", stillOpen = false);

    companion object {
        /** How many the Garage shows before "All achievements". */
        const val RECENT = 3

        fun fromKey(key: String): GarageAchievement? = entries.firstOrNull { it.key == key }

        /** The ones in [earned] (achievement to when, in ms), newest first. */
        fun newestFirst(earned: Map<GarageAchievement, Long>): List<GarageAchievement> =
            earned.keys.sortedWith(compareByDescending<GarageAchievement> { earned.getValue(it) }.thenBy { it.ordinal })

        /** The ones left to earn. */
        fun leftToEarn(earned: Map<GarageAchievement, Long>): List<GarageAchievement> =
            entries.filter { it !in earned && it.stillOpen }
    }
}
