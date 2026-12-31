package com.kudari.app.ui.screens

import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.kudari.app.data.garage.DriveReward
import com.kudari.app.data.garage.GarageAchievement
import com.kudari.app.data.garage.GarageCarEntity
import com.kudari.app.data.garage.GarageDrive
import com.kudari.app.data.garage.GarageXp
import com.kudari.app.data.garage.RoadTrace
import com.kudari.app.data.roads.DriveFinds
import com.kudari.app.data.roads.RoadLine
import com.kudari.app.model.DriveTrip
import com.kudari.app.ui.theme.AppUiStyle
import com.kudari.app.ui.theme.LocalUiStyle
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class DriveCompleteTest {
    @get:Rule val compose = createComposeRule()

    /** [count] drives of [miles] in one car, without new roads. The reward is for the last. */
    private fun reward(count: Int, miles: Double): DriveReward {
        val drives = List(count) { GarageDrive("a", it + 1L, miles * 1609.344, RoadTrace.EMPTY, "$it") }
        return GarageXp.rewardOf(drives, "${count - 1}")!!
    }

    @Test fun onlyScreensWithSomethingToShowAreThere() {
        assertEquals(listOf(DrivePage.SUMMARY, DrivePage.XP), DrivePage.of(loading = true, reward = null, finds = null))
        assertEquals(listOf(DrivePage.SUMMARY), DrivePage.of(loading = false, reward = null, finds = null))
        assertEquals(listOf(DrivePage.SUMMARY, DrivePage.XP), DrivePage.of(false, reward(1, 20.0), null))
        assertEquals(listOf(DrivePage.SUMMARY, DrivePage.XP, DrivePage.RANK), DrivePage.of(false, reward(6, 100.0), null))
    }

    @Test fun aDriveThatEarnedAchievementsShowsThem() {
        assertEquals(listOf(DrivePage.SUMMARY, DrivePage.ACHIEVEMENTS), DrivePage.of(false, null, null, achievements = 2))
        compose.setContent {
            AchievementPage(listOf(GarageAchievement.LOOP_LINE, GarageAchievement.EIGHT_SIX), earnedInAll = 5, outOf = 30, useMetric = true)
        }
        compose.onNodeWithText("Loop Line", ignoreCase = true).assertIsDisplayed()
        compose.onNodeWithText("13,840 km in total").assertIsDisplayed()
        compose.onNodeWithText("5 of 30 earned").assertIsDisplayed()
    }

    @Test fun nextGoesThroughTheScreensAndEndsWithDone() {
        var at by mutableIntStateOf(0)
        var closed = 0
        val pages = listOf(DrivePage.SUMMARY, DrivePage.XP)
        compose.setContent {
            DriveCompleteFrame(pages, at, onNext = { if (at == pages.lastIndex) closed++ else at++ }, onClose = {}) { Text("page $at") }
        }
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("page 1").assertIsDisplayed()
        compose.onNodeWithText("Done").performClick()
        assertEquals(1, closed)
    }

    /** The screens as they open: first without the XP and the new roads, then with [reward] and [finds]. */
    private fun opensAndGoesThrough(reward: DriveReward?, finds: DriveFinds?, titles: List<String>) {
        var loaded by mutableStateOf(false)
        var closed = 0
        val trip = DriveTrip(distanceMeters = 41_102.6, durationSeconds = 1_577)
        compose.setContent {
            val now = reward.takeIf { loaded }
            val found = finds.takeIf { loaded }
            DriveCompletePages(DrivePage.of(!loaded, now, found), onDismiss = { closed++ }, window = { _, content -> content() }) { page, _ ->
                when (page) {
                    DrivePage.SUMMARY -> SummaryPage(trip, false, null, null) { Text("map", it) }
                    DrivePage.XP -> XpPage(now, now?.vehicleId?.ifEmpty { null }, false, XP_END_MS) {}
                    DrivePage.RANK -> now?.let { RankPage(it.after.rank, it.after.level) }
                    DrivePage.ACHIEVEMENTS -> AchievementPage(listOf(GarageAchievement.FIRST_PASS), 1, 30, false)
                    DrivePage.ROADS -> RoadsPage(found, now?.xp, RoadLine(DoubleArray(0), DoubleArray(0)), false) {}
                }
            }
        }
        compose.waitForIdle()
        loaded = true
        titles.forEachIndexed { i, title ->
            compose.waitForIdle()
            compose.onAllNodesWithText(title, ignoreCase = true).onFirst().assertIsDisplayed()
            compose.onNodeWithTag("drive_complete_next").assertTextEquals(if (i == titles.lastIndex) "Done" else "Next").performClick()
        }
        compose.waitForIdle()
        assertEquals(1, closed)
    }

    @Test fun aNewRankCanTurnUpWhileTheScreensAreOpen() =
        opensAndGoesThrough(reward(6, 100.0), null, listOf("Drive complete", "XP earned", "New rank"))

    @Test fun newRoadsCanTurnUpWhileTheScreensAreOpen() = opensAndGoesThrough(
        GarageXp.rewardOf(listOf(GarageDrive("a", 1, 41_102.6, street(), "0")), "0"), null,
        listOf("Drive complete", "XP earned", "New roads")
    )

    @Test fun aFirstDriveWithNothingInTheGarage() = opensAndGoesThrough(
        GarageXp.rewardOf(listOf(GarageDrive("", 1, 41_102.6, street(), "0")), "0"), null,
        listOf("Drive complete", "XP earned", "New roads")
    )

    @Test fun anOldDriveWithoutARoute() =
        opensAndGoesThrough(reward(1, 3.0), null, listOf("Drive complete", "XP earned"))

    @Test fun aDriveWhoseXpCantBeWorkedOut() = opensAndGoesThrough(null, null, listOf("Drive complete"))

    /** About 10 km straight north. */
    private fun street() = RoadTrace.of(DoubleArray(1_000) { 30.0 + it * 0.0001 }, DoubleArray(1_000) { -97.0 })

    @Test fun xpIsCountedIntoTheRing() = xpIsCounted(AppUiStyle.RALLY, "2")

    @Test fun xpIsCountedIntoTheRectangle() = xpIsCounted(AppUiStyle.MINIMAL, "Lvl 2")

    private fun xpIsCounted(style: AppUiStyle, level: String) {
        // 60 miles: 600 XP and 50 for finishing, from level 1 to 2.
        val reward = reward(1, 60.0)
        var at by mutableFloatStateOf(0f)
        compose.setContent {
            CompositionLocalProvider(LocalUiStyle provides style) {
                XpPage(reward, "Blue", useMetric = false, at = at, onFinish = { at = XP_END_MS })
            }
        }
        compose.onNodeWithTag("drive_xp_total").assertTextEquals("+0 XP")
        // A tap skips the counting.
        compose.onNodeWithTag("drive_xp_total").performClick()
        compose.onNodeWithTag("drive_xp_total").assertTextEquals("+650 XP")
        compose.onNodeWithText(level).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Level up!", ignoreCase = true).assertExists()
    }

    private fun cars(vararg names: String) = names.map { GarageCarEntity(it, it, createdAtMs = 0, updatedAtMs = 0) }

    @Test fun theSummaryAsksWhichCarWasDriven() {
        var carId by mutableStateOf("Red")
        val picked = mutableListOf<String>()
        compose.setContent {
            SummaryPage(DriveTrip(), false, null, null, cars("Blue", "Red"), carId, { picked += it; carId = it }) { Text("map", it) }
        }
        compose.onNodeWithTag("drive_car_Red").assertIsSelected().performClick()
        assertEquals(emptyList<String>(), picked)
        compose.onNodeWithTag("drive_car_Blue").assertIsNotSelected().performClick()
        compose.onNodeWithTag("drive_car_Blue").assertIsSelected()
        compose.onNodeWithTag("drive_car_Red").assertIsNotSelected()
        assertEquals(listOf("Blue"), picked)
    }

    @Test fun oneCarIsNeverAskedAbout() {
        compose.setContent { SummaryPage(DriveTrip(), false, null, null, cars("Blue"), "Blue") { Text("map", it) } }
        compose.onNodeWithTag("drive_which_car").assertDoesNotExist()
    }

    @Test @Config(qualifiers = "w891dp-h411dp-land") fun theSummaryFitsSideways() {
        var shared by mutableStateOf(false)
        compose.setContent {
            DriveCompleteFrame(listOf(DrivePage.SUMMARY), 0, {}, {}) {
                SummaryPage(DriveTrip(distanceMeters = 16_093.44, durationSeconds = 754), false, onStats = {}, onShare = { shared = true }) { Text("map", it) }
            }
        }
        compose.onNodeWithText("10.0 mi", ignoreCase = true).assertIsDisplayed()
        compose.onNodeWithText("Done").assertIsDisplayed()
        compose.onNodeWithTag("share_saved_trip_button").performScrollTo().performClick()
        assertEquals(true, shared)
    }
}
