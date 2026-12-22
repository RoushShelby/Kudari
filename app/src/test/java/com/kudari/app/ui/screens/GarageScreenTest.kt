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
import com.kudari.app.data.garage.GarageAchievement
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.data.roads.RoadBookRepository
import com.kudari.app.data.roads.RoadSource
import com.kudari.app.speedlimit.RoadWay
import com.kudari.app.ui.theme.AppUiStyle
import com.kudari.app.ui.theme.LocalUiStyle
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Taps through the Garage tab the way a new driver would, in both looks. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GarageScreenTest {
    @get:Rule val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, KudariDatabase::class.java)
        .allowMainThreadQueries().build()
    private val garage = GarageRepository(context, db.garageCarDao())
    private val offline = object : RoadSource {
        override suspend fun tile(key: String, mayDownload: Boolean) = null
        override suspend fun ways(query: String): List<RoadWay>? = null
    }
    private val roads = RoadBookRepository(context, offline, flowOf(false), garage)
    private var changes = 0

    @After fun close() = db.close()

    @Test fun addACarInTheRallyLook() = addACar(AppUiStyle.RALLY)

    @Test fun addACarInTheMinimalLook() = addACar(AppUiStyle.MINIMAL)

    private fun addACar(style: AppUiStyle) {
        garage.store.earn(GarageAchievement.BETA_TESTER)
        compose.setContent {
            CompositionLocalProvider(LocalUiStyle provides style) {
                GarageScreen(useMetric = false, repo = garage, onChanged = { changes++ }, roads = roads)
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
        compose.onNodeWithText("Earned: 1").assertIsDisplayed()
    }

    private fun waitFor(tag: String) = compose.waitUntil(20_000) {
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }
}
