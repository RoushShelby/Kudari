package com.kudari.app.ui.screens

import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.kudari.app.data.garage.DriveReward
import com.kudari.app.data.garage.GarageDrive
import com.kudari.app.data.garage.GarageXp
import com.kudari.app.data.garage.RoadTrace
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
