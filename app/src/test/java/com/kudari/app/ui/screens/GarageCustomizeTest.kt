package com.kudari.app.ui.screens

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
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
import com.kudari.app.data.garage.SceneCrop
import com.kudari.app.data.garage.ShareCardStyle
import com.kudari.app.data.garage.SocialHandle
import com.kudari.app.data.garage.SocialPlatform
import com.kudari.app.data.garage.ToyLook
import com.kudari.app.data.garage.ToyPaint
import com.kudari.app.data.garage.ToyShape
import com.kudari.app.data.garage.ToyWheels
import com.kudari.app.ui.components.CardSteps
import com.kudari.app.ui.components.CardTab
import com.kudari.app.ui.components.DriveCardOptions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Taps through the choices for the Garage, the car card and the shared drive card. */
@RunWith(RobolectricTestRunner::class)
// Tall enough to see the options under the card: performScrollTo only scrolls the nearest row or column.
@Config(sdk = [36], qualifiers = "w412dp-h1600dp")
class GarageCustomizeTest {
    @get:Rule(order = 1) val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, KudariDatabase::class.java)
        .allowMainThreadQueries().build()

    // Closed after the screen is gone: a screen still up could be reading its cars.
    @get:Rule(order = 0) val closeDb: ExternalResource = object : ExternalResource() {
        override fun after() = db.close()
    }

    private val garage = GarageRepository(context, db.garageCarDao())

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
        compose.onNodeWithTag("garage_marker_toy").assertExists()
        compose.onNodeWithTag("garage_customize").performClick()
        tap("customize_part_level")
        tap("customize_section_map_marker")
        tap("customize_up_friends")
        compose.waitForIdle()

        compose.onNodeWithTag("garage_level").assertDoesNotExist()
        compose.onNodeWithTag("garage_marker_toy").assertDoesNotExist()
        val saved = garage.store.layout
        assertFalse(saved.shows(GarageCarPart.LEVEL))
        assertFalse(GarageSection.MAP_MARKER in saved.shownSections)
        assertEquals(GarageSection.ADD_CAR, saved.order.last())

        tap("customize_reset_garage")
        compose.onNodeWithTag("garage_level").assertExists()
    }

    @Test fun theToyCarCanBeChanged() {
        addCar()
        compose.setContent { GarageScreen(useMetric = false, repo = garage, onChanged = {}) }
        waitFor("garage_edit_toy")
        tap("garage_edit_toy")
        tap("toy_shape_sport")
        tap("toy_paint_black")
        tap("toy_wheels_silver")
        tap("toy_scoop")
        compose.waitForIdle()
        val car = runBlocking { garage.observeCars().first().single() }
        assertEquals(ToyLook(ToyShape.SPORT, ToyPaint.BLACK, ToyWheels.SILVER, scoop = false, wing = true), garage.store.toyLook(car))
        tap("toy_reset")
        compose.waitForIdle()
        assertEquals(ToyShape.HATCH, garage.store.toyLook(car).shape)
    }

    @Test fun theCarCardKeepsItsStyleAndLocksShinyFinishes() {
        addCar()
        compose.setContent { GarageScreen(useMetric = false, repo = garage, onChanged = {}) }
        waitFor("garage_level")
        compose.onNodeWithTag("garage_customize").performClick()
        compose.onNodeWithTag("customize_card").performClick()
        tap("card_tab_color")
        tap("card_color_purple")
        tap("card_tab_show")
        tap("card_stat_drives")
        tap("card_tab_finish")
        // A new car is level 1, so tapping foil does nothing.
        compose.onNodeWithTag("card_finish_foil").performScrollTo().assertIsDisplayed()
        val style = garage.store.carCardStyle
        assertEquals(CardScheme.PURPLE, style.scheme)
        assertEquals(listOf(CardStat.DISTANCE, CardStat.NEW_ROAD), style.stats)
        assertNull(style.finish)
    }

    @Test fun theDriveCardTakesEveryChoice() {
        var look by mutableStateOf(DriveCardLook())
        var tab by mutableStateOf(CardTab.LAYOUT)
        compose.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                DriveCardOptions(tab, { tab = it }, look, dark = true, car = DriveCardCar("Hatch", CardFinish.FOIL.fromLevel, null), handle = null) { look = it }
            }
        }
        tap("drive_card_layout_minimal")
        tap("card_tab_show")
        tap("drive_card_stat_time")
        tap("card_tab_background")
        tap("drive_card_bg_carbon")
        tap("card_tab_color")
        tap("drive_card_color_blue")
        tap("card_tab_finish")
        tap("drive_card_finish_foil")
        compose.onNodeWithTag("drive_card_finish_holo").performScrollTo().assertIsNotEnabled()
        assertEquals(ShareCardStyle.MINIMAL, look.style)
        assertFalse(DriveStat.TIME in look.shownStats)
        assertEquals(DriveCardBackground.CARBON, look.background)
        assertEquals(CardScheme.BLUE, look.scheme)
        assertEquals(CardFinish.FOIL, look.finish)
    }

    @Test fun anOwnPictureCanBePositionedBehindTheCar() {
        val picture = Bitmap.createBitmap(900, 1600, Bitmap.Config.ARGB_8888)
        var saved: SceneCrop? = null
        compose.setContent { PositionPicture(picture, art = null, note = "") { saved = it } }
        compose.onNodeWithTag("own_bg_frame").performTouchInput { swipeDown() }
        compose.onNodeWithTag("own_bg_save").performScrollTo().performClick()
        compose.waitUntil(5_000) { saved != null }
        assertTrue("shows a higher part of the picture", saved!!.y < 0.5f)
    }

    @Test fun aRealPhotoCanBeWideOrTall() {
        val picture = Bitmap.createBitmap(900, 1600, Bitmap.Config.ARGB_8888)
        var saved: SceneCrop? = null
        compose.setContent { PositionPicture(picture, art = null, note = "", canBeTall = true) { saved = it } }
        compose.onNodeWithTag("own_bg_save").performScrollTo().performClick()
        compose.waitUntil(5_000) { saved != null }
        assertTrue("a tall picture starts tall", saved!!.tall)
        saved = null
        compose.onNodeWithTag("photo_wide").performScrollTo().performClick()
        compose.onNodeWithTag("own_bg_save").performScrollTo().performClick()
        compose.waitUntil(5_000) { saved != null }
        assertFalse(saved!!.tall)
    }

    /** Beside the buttons that a side can have. */
    private fun turnOver() {
        compose.onNodeWithTag("garage_flip").performTouchInput { click(percentOffset(0.1f, 0.5f)) }
        compose.waitForIdle()
    }

    /** The whole card is one button, so the back is only a node of its own in the unmerged tree. */
    private fun waitForBack() = compose.waitUntil(20_000) {
        compose.onAllNodesWithTag("garage_card_back", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun aTapTurnsTheCarOverToTheBackOfTheCard() {
        addCar()
        garage.store.driverName = "Sam"
        garage.store.social = SocialHandle.typed(SocialPlatform.INSTAGRAM, "sam")
        compose.setContent { GarageScreen(useMetric = false, repo = garage, onChanged = {}) }
        waitFor("garage_level")
        turnOver()
        waitForBack()
        val since = SimpleDateFormat("MMM yyyy", Locale.getDefault()).format(Date())
        compose.onNodeWithContentDescription("Back of the card. Sam. @sam. 0 miles \u00B7 driving since $since").assertExists()
        turnOver()
        compose.onNodeWithTag("garage_card_back", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("garage_photo_change").assertDoesNotExist()
    }

    @Test fun thePickedPictureStaysTheFrontAndTheCardKeepsItsSize() {
        val photos = listOf(1600 to 900, 900 to 1600).map { (w, h) -> Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }
        addCar()
        val id = garage.store.activeCarId!!
        fun size() = compose.onNodeWithTag("garage_flip").fetchSemanticsNode().size
        compose.setContent { GarageScreen(useMetric = false, repo = garage, onChanged = {}) }
        waitFor("garage_level")
        photos.forEach { photo ->
            runBlocking {
                assertTrue(garage.savePhoto(id, photo, SceneCrop(tall = photo.height > photo.width)))
                garage.setPhotoFirst(id, true)
            }
            waitFor("garage_photo_change")
            compose.waitUntil(20_000) { size().let { it.height > it.width } == photo.height > photo.width }
            val front = size()
            turnOver()
            waitForBack()
            assertEquals(front, size())
            turnOver()
            waitFor("garage_photo_change")
        }
    }

    @Test fun theUnusedPhotoCanBeDeleted() {
        addCar()
        val id = garage.store.activeCarId!!
        runBlocking { assertTrue(garage.savePhoto(id, Bitmap.createBitmap(1600, 900, Bitmap.Config.ARGB_8888), SceneCrop())) }
        compose.setContent { GarageScreen(useMetric = false, repo = garage, onChanged = {}) }
        waitFor("garage_photo_remove")
        tap("garage_photo_remove")
        compose.waitUntil(20_000) { garage.photoFile(id) == null }
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("garage_photo_remove").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun emptyLinesAreLeftOffTheBackOfTheCard() {
        val since = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse("2026-12-05")!!.time
        val month = SimpleDateFormat("MMM yyyy", Locale.getDefault()).format(Date(since))
        assertEquals(listOf("512 miles \u00B7 driving since $month"), cardBackLines("", null, 512.9, since, useMetric = false))
        assertEquals(listOf("Sam", "1 mile \u00B7 driving since $month"), cardBackLines("Sam", null, 1.2, since, useMetric = false))
        assertEquals(listOf("@sam", "160 km \u00B7 driving since $month"), cardBackLines(" ", "@sam", 100.0, since, useMetric = true))
    }

    @Test fun theFrontSwitchesBetweenChibiAndPhoto() {
        addCar()
        val id = garage.store.activeCarId!!
        runBlocking { assertTrue(garage.savePhoto(id, Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888), SceneCrop())) }
        compose.setContent { GarageScreen(useMetric = false, repo = garage, onChanged = {}) }
        waitFor("garage_level")
        tap("garage_show_photo")
        waitFor("garage_photo_change")
        compose.onNodeWithTag("garage_photo_remove").assertDoesNotExist()
        compose.onNodeWithTag("garage_bg_rally").assertDoesNotExist()

        compose.onNodeWithTag("garage_customize").performScrollTo().performClick()
        compose.onNodeWithTag("customize_card").performClick()
        compose.onNodeWithTag("share_photo").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(id in garage.store.sharedPhotoCars)
    }

    @Test fun aPhotoCarCanGetAChibiCarToo() {
        val photo = Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888)
        runBlocking { garage.addPhotoCar(photo, SceneCrop(), "Mine") }
        val id = garage.store.activeCarId!!
        compose.setContent { GarageScreen(useMetric = false, repo = garage, onChanged = {}) }
        waitFor("garage_photo_change")
        tap("garage_show_chibi")
        compose.onNodeWithTag("garage_add_photo").assertDoesNotExist()
        compose.onNodeWithTag("garage_add_save").performScrollTo().performClick()
        waitFor("garage_bg_rally")
        assertTrue(garage.hasChibi(id))
        assertNotNull("the photo stays on the back", garage.photoFile(id))
    }

    @Test fun aPlaceholderChibiCanBeChanged() {
        addCar()
        val id = garage.store.activeCarId!!
        compose.setContent { GarageScreen(useMetric = false, repo = garage, onChanged = {}) }
        waitFor("garage_chibi_change")
        compose.onNodeWithTag("garage_chibi_change").performClick()
        waitFor("garage_add_save")
        compose.onNodeWithTag("garage_paint_blue").performScrollTo().performClick()
        compose.onNodeWithTag("garage_add_save").performScrollTo().performClick()
        val blue = GaragePreset(GaragePreset.Body.HATCH, GaragePreset.Paint.BLUE).key
        compose.waitUntil(20_000) { runBlocking { db.garageCarDao().getCars() }.single().presetKey == blue }
        val car = runBlocking { db.garageCarDao().getCars() }.single()
        assertEquals("the same car, so its miles and XP stay", id, car.id)
        assertEquals("Hatch", car.name)
    }

    @Test fun nextWalksThroughEverySetOnceThenIsDone() {
        var tab by mutableStateOf(CardTab.LAYOUT)
        var done = 0
        compose.setContent { CardSteps(CardTab.entries, tab, { tab = it }, onDone = { done++ }) }
        val seen = CardTab.entries.map { _ ->
            tab.also {
                compose.onNodeWithTag("card_step_next").performClick()
                compose.waitForIdle()
            }
        }
        assertEquals(CardTab.entries.toList(), seen)
        assertEquals(1, done)
        compose.onNodeWithTag("card_step_back").performClick()
        compose.waitForIdle()
        assertEquals(CardTab.COLOR, tab)
    }

    @Test fun aDriveWithNoCarUsesTheOneBeingDriven() = runBlocking {
        assertNull(garage.carForDrive(""))
        addCar()
        val car = garage.carForDrive("")
        assertEquals("Hatch", car?.name)
        assertEquals(1, car?.level)
    }
}
