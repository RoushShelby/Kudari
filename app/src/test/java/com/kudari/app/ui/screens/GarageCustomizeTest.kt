package com.kudari.app.ui.screens

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.data.KudariDatabase
import com.kudari.app.data.garage.CardFinish
import com.kudari.app.data.garage.CardScheme
import com.kudari.app.data.garage.CardStat
import com.kudari.app.data.garage.DriveCardBackground
import com.kudari.app.data.garage.DriveCardCar
import com.kudari.app.data.garage.DriveCardLook
import com.kudari.app.data.garage.DriveStat
import com.kudari.app.data.garage.GarageBackground
import com.kudari.app.data.garage.GarageCarPart
import com.kudari.app.data.garage.GaragePreset
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.data.garage.GarageSection
import com.kudari.app.ui.components.DriveCardOptions
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Taps through the choices for the Garage, the car card and the shared drive card. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GarageCustomizeTest {
    @get:Rule val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, KudariDatabase::class.java)
        .allowMainThreadQueries().build()
    private val garage = GarageRepository(context, db.garageCarDao())

    @After fun close() = db.close()

    private fun tap(tag: String) = compose.onNodeWithTag(tag).performScrollTo().performClick()

    private fun waitFor(tag: String) = compose.waitUntil(20_000) {
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }

    private fun addCar() = runBlocking {
        garage.addPresetCar(GaragePreset(GaragePreset.Body.HATCH, GaragePreset.Paint.RED), "Hatch", GarageBackground.RALLY)
    }

    @Test fun hiddenPartsLeaveTheGarageAndStayAway() {
        addCar()
        compose.setContent { GarageScreen(useMetric = false, repo = garage, onChanged = {}) }
        waitFor("garage_level")
        compose.onNodeWithTag("garage_customize").performClick()
        tap("customize_part_level")
        tap("customize_section_map_marker")
        tap("customize_up_friends")
        compose.waitForIdle()

        compose.onNodeWithTag("garage_level").assertDoesNotExist()
        compose.onNodeWithTag("garage_marker_car").assertDoesNotExist()
        val saved = garage.store.layout
        assertFalse(saved.shows(GarageCarPart.LEVEL))
        assertFalse(GarageSection.MAP_MARKER in saved.shownSections)
        assertEquals(GarageSection.ADD_CAR, saved.order.last())

        tap("customize_reset_garage")
        compose.onNodeWithTag("garage_level").assertExists()
    }

    @Test fun theCarCardKeepsItsStyleAndLocksShinyFinishes() {
        addCar()
        compose.setContent { GarageScreen(useMetric = false, repo = garage, onChanged = {}) }
        waitFor("garage_level")
        compose.onNodeWithTag("garage_customize").performClick()
        compose.onNodeWithTag("customize_card").performClick()
        tap("card_color_purple")
        tap("card_stat_drives")
        // A new car is level 1, so tapping foil does nothing.
        compose.onNodeWithTag("card_finish_foil").performScrollTo().assertIsDisplayed()
        val style = garage.store.carCardStyle
        assertEquals(CardScheme.PURPLE, style.scheme)
        assertEquals(listOf(CardStat.DISTANCE, CardStat.NEW_ROAD), style.stats)
        assertNull(style.finish)
    }

    @Test fun theDriveCardTakesEveryChoice() {
        var look by mutableStateOf(DriveCardLook())
        compose.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                DriveCardOptions(look, dark = true, car = DriveCardCar("Hatch", CardFinish.FOIL.fromLevel, null), handle = null) { look = it }
            }
        }
        tap("drive_card_stat_alerts")
        tap("drive_card_bg_carbon")
        tap("drive_card_color_blue")
        tap("drive_card_finish_foil")
        compose.onNodeWithTag("drive_card_finish_holo").performScrollTo().assertIsNotEnabled()
        assertFalse(DriveStat.ALERTS in look.shownStats)
        assertEquals(DriveCardBackground.CARBON, look.background)
        assertEquals(CardScheme.BLUE, look.scheme)
        assertEquals(CardFinish.FOIL, look.finish)
    }

    @Test fun aDriveWithNoCarUsesTheOneBeingDriven() = runBlocking {
        assertNull(garage.carForDrive(""))
        addCar()
        val car = garage.carForDrive("")
        assertEquals("Hatch", car?.name)
        assertEquals(1, car?.level)
    }
}
