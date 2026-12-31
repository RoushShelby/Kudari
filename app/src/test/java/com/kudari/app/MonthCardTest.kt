package com.kudari.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.data.KudariDatabase
import com.kudari.app.data.garage.CardFinish
import com.kudari.app.data.garage.CardScheme
import com.kudari.app.data.garage.DriveCardBackground
import com.kudari.app.data.garage.DriveCardCar
import com.kudari.app.data.garage.DriveCardLook
import com.kudari.app.data.garage.GarageBackground
import com.kudari.app.data.garage.GaragePreset
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.model.DriveMonth
import com.kudari.app.ui.components.MonthCardDialog
import com.kudari.app.ui.components.MonthCardRenderer
import com.kudari.app.ui.components.TripCardRenderer
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h1600dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MonthCardTest {
    @get:Rule(order = 1) val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, KudariDatabase::class.java)
        .allowMainThreadQueries().build()

    @get:Rule(order = 0) val closeDb: ExternalResource = object : ExternalResource() {
        override fun after() = db.close()
    }

    private val garage = GarageRepository(context, db.garageCarDao())
    private val art = Bitmap.createBitmap(300, 180, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }

    private fun month(year: Int = 2026, month: Int = 11, days: Map<Int, Double> = mapOf(1 to 5_000.0, 20 to 60_000.0)) =
        DriveMonth(year, month, days.keys.map { "$year-$month-$it" }.toSet(), 9_000, days.values.max(), days, "")

    private fun day(year: Int, month: Int, day: Int) = Calendar.getInstance().apply { clear(); set(year, month, day) }

    private fun draw(month: DriveMonth, look: DriveCardLook = DriveCardLook(), dark: Boolean = true, level: Int = 1, today: Calendar = day(2027, 5, 1)) =
        MonthCardRenderer.render(month, 1_000.0, look, dark, false, DriveCardCar("Coupe", level, art), art, "Instagram @someone", today)

    @Test fun everyMonthAndLookDraws() {
        // Five years of months: four, five and six weeks long, starting on every day of the week.
        for (at in 0 until 60) assertEquals(TripCardRenderer.WIDTH, draw(month(2024 + at / 12, at % 12)).width)
        val plain = draw(month())
        for (background in DriveCardBackground.entries.drop(1)) for (dark in listOf(true, false)) {
            assertFalse(background.key, plain.sameAs(draw(month(), DriveCardLook(background = background), dark)))
        }
        for (scheme in CardScheme.entries.drop(1)) assertFalse(scheme.key, plain.sameAs(draw(month(), DriveCardLook(scheme = scheme))))
        assertFalse(plain.sameAs(draw(month(), DriveCardLook(showCar = true))))
        assertFalse(plain.sameAs(draw(month(), DriveCardLook(showHandle = true))))
        assertFalse(plain.sameAs(draw(month(), today = day(2026, 11, 21))))
    }

    @Test fun aFinishShowsOnlyOnceItIsUnlocked() {
        val foil = DriveCardLook(finish = CardFinish.FOIL)
        assertTrue(draw(month()).sameAs(draw(month(), foil, level = 1)))
        assertFalse(draw(month()).sameAs(draw(month(), foil, level = CardFinish.FOIL.fromLevel)))
    }

    @Test fun theFirstFallsOnTheRightWeekday() {
        // December 1, 2026 is a Tuesday.
        fun blanks(locale: Locale) = MonthCardRenderer.blanksBefore(Calendar.getInstance(locale).apply { clear(); set(2026, 11, 1) })
        assertEquals(2, blanks(Locale.US))
        assertEquals(1, blanks(Locale.GERMANY))
    }

    @Test fun numbersReadWell() {
        assertEquals("1,243 mi", MonthCardRenderer.distance(2_000_000.0, false))
        assertEquals("100 km", MonthCardRenderer.distance(99_960.0, true))
        assertEquals("6.2 mi", MonthCardRenderer.distance(10_000.0, false))
        assertEquals("1 drive", MonthCardRenderer.count(1, "drive"))
        assertEquals("23 drives", MonthCardRenderer.count(23, "drive"))
    }

    private fun waitForCard(name: String) = compose.waitUntil(20_000) {
        compose.onAllNodesWithContentDescription("Preview: Your $name").fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun earlierMonthsCanBeOpened() {
        compose.setContent {
            MonthCardDialog(listOf(month(), month(month = 9)), false, true, onDismiss = {}, onMessage = {}, repo = garage)
        }
        waitForCard("December")
        compose.onNodeWithTag("month_card_later").assertIsNotEnabled()
        compose.onNodeWithTag("month_card_earlier").performClick()
        waitForCard("October")
        compose.onNodeWithTag("month_card_title").assertTextEquals("October 2026")
        compose.onNodeWithTag("month_card_earlier").assertIsNotEnabled()
        compose.onNodeWithTag("month_card_later").assertIsEnabled()
    }

    @Test fun itsLookIsKeptApartFromTheTripCards() {
        runBlocking { garage.addPresetCar(GaragePreset(GaragePreset.Body.HATCH, GaragePreset.Paint.RED), "Hatch", GarageBackground.RALLY) }
        garage.store.driveCardLook = DriveCardLook(scheme = CardScheme.GOLD)
        assertEquals("starts like the trip cards", CardScheme.GOLD, garage.store.monthCardLook.scheme)
        val car = garage.store.activeCarId!!
        compose.setContent { MonthCardDialog(listOf(month().copy(vehicleId = car)), false, true, onDismiss = {}, onMessage = {}, repo = garage) }
        waitForCard("December")
        compose.onNodeWithTag("drive_card_customize").performClick()
        compose.onNodeWithTag("card_tab_layout").assertDoesNotExist()
        compose.onNodeWithTag("drive_card_route").assertDoesNotExist()
        compose.onNodeWithText("Top speed").assertDoesNotExist()
        compose.onNodeWithTag("drive_card_car").performScrollTo().performClick()
        compose.onNodeWithTag("card_tab_color").performScrollTo().performClick()
        compose.onNodeWithTag("drive_card_color_blue").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(CardScheme.BLUE, garage.store.monthCardLook.scheme)
        assertTrue(garage.store.monthCardLook.showCar)
        assertEquals(DriveCardLook(scheme = CardScheme.GOLD), garage.store.driveCardLook)
        assertTrue("in the Drive backup", garage.store.looksJson().has("month_card"))
    }

    @Test fun aMonthWithNoCarLoggedShowsNone() {
        runBlocking { garage.addPresetCar(GaragePreset(GaragePreset.Body.HATCH, GaragePreset.Paint.RED), "Hatch", GarageBackground.RALLY) }
        compose.setContent { MonthCardDialog(listOf(month()), false, true, onDismiss = {}, onMessage = {}, repo = garage) }
        waitForCard("December")
        compose.onNodeWithTag("drive_card_customize").performClick()
        compose.onNodeWithTag("card_tab_background").assertExists()
        compose.onNodeWithTag("card_tab_show").assertDoesNotExist()
    }
}
