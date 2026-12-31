package com.kudari.app.ui.screens

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.data.KudariDatabase
import com.kudari.app.data.garage.AchievementProgress
import com.kudari.app.data.garage.GarageAchievement
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.data.roads.RoadBookRepository
import com.kudari.app.data.roads.RoadSource
import com.kudari.app.speedlimit.RoadWay
import com.kudari.app.ui.theme.AppUiStyle
import com.kudari.app.ui.theme.LocalUiStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Taps through the Garage tab the way a new driver would, in both looks. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GarageScreenTest {
    @get:Rule(order = 1) val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, KudariDatabase::class.java)
        .allowMainThreadQueries().build()

    // Closed after the screen is gone: a screen still up could be reading its cars.
    @get:Rule(order = 0) val closeDb: ExternalResource = object : ExternalResource() {
        override fun after() = db.close()
    }

    private val garage = GarageRepository(context, db.garageCarDao())
    private val offline = object : RoadSource {
        override suspend fun tile(key: String, mayDownload: Boolean) = null
        override suspend fun ways(query: String): List<RoadWay>? = null
    }
    private val roads = RoadBookRepository(context, offline, flowOf(false), garage)
    private var changes = 0
    private val goals = mapOf(GarageAchievement.OFF_THE_MAP to AchievementProgress(38.0))

    @Test fun addACarInTheRallyLook() = addACar(AppUiStyle.RALLY)

    @Test fun addACarInTheMinimalLook() = addACar(AppUiStyle.MINIMAL)

    private fun addACar(style: AppUiStyle) {
        garage.store.earn(GarageAchievement.BETA_TESTER)
        compose.setContent {
            CompositionLocalProvider(LocalUiStyle provides style) {
                GarageScreen(useMetric = false, repo = garage, onChanged = { changes++ }, roads = roads, achievements = MutableStateFlow(goals))
            }
        }
        waitFor("garage_add_first_car")
        compose.onNodeWithTag("garage_add_first_car").performScrollTo().performClick()

        compose.onNodeWithTag("garage_add_mine").performClick()
        compose.onNodeWithTag("garage_own_photo").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("garage_add_photo").performScrollTo().performClick()
        compose.onNodeWithTag("garage_real_photo").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("garage_add_ready").performScrollTo().performClick()
        compose.onNodeWithTag("garage_add_save").performScrollTo().performClick()

        waitFor("garage_level")
        // The level shows as soon as the car is saved; the backup hears about it once its pictures are too.
        compose.waitUntil(20_000) { changes > 0 }
        compose.onNodeWithTag("garage_achievement_beta_tester").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("garage_all_achievements").performScrollTo().performClick()
        compose.onNodeWithTag("garage_achievements").assertIsDisplayed()
        compose.onNodeWithText("1 of 31").assertIsDisplayed()
        compose.onNodeWithTag("garage_achievement_off_the_map").performScrollTo().performClick()
        compose.onNodeWithTag("achievement_details").assertIsDisplayed()
        compose.onNodeWithText("Find 100 new roads").assertIsDisplayed()
    }

    private fun waitFor(tag: String) = compose.waitUntil(20_000) {
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }
}
