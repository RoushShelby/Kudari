package com.kudari.app.data.garage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CardLooksTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun reread(json: JSONObject) = JSONObject(json.toString())

    @Test fun looksComeBackTheWayTheyWereSaved() {
        val layout = GarageLayout()
            .with(GarageCarPart.NEW_ROADS, false)
            .with(GarageSection.MAP_MARKER, false)
            .moved(GarageSection.FRIENDS, -1)
        assertEquals(layout, GarageLayout.fromJson(reread(layout.toJson())))

        val card = CarCardStyle(listOf(CardStat.DRIVES), CardScheme.BLUE, CardFinish.FOIL)
        assertEquals(card, CarCardStyle.fromJson(reread(card.toJson())))
        assertEquals(CarCardStyle(), CarCardStyle.fromJson(reread(CarCardStyle().toJson())))
        val noStats = CarCardStyle(stats = emptyList())
        assertEquals(noStats, CarCardStyle.fromJson(reread(noStats.toJson())))

        val drive = DriveCardLook(
            style = ShareCardStyle.RALLY, dark = false, background = DriveCardBackground.CARBON,
            scheme = CardScheme.GREEN, finish = CardFinish.HOLO, showRoute = false, showDate = false,
            showCar = true, showHandle = true
        ).toggled(DriveStat.TIME)
        assertEquals(drive, DriveCardLook.fromJson(reread(drive.toJson())))
        assertNull(DriveCardLook.fromJson(reread(DriveCardLook().toJson())).dark)
    }

    @Test fun namesFromANewerKudariAreSkipped() {
        val json = JSONObject("""{"order":["FRIENDS","TROPHIES"],"hiddenParts":["PAINT"],"hiddenSections":["ADD_CAR"]}""")
        val layout = GarageLayout.fromJson(json)
        assertEquals(GarageSection.FRIENDS, layout.order.first())
        assertEquals(GarageSection.entries.toSet(), layout.order.toSet())
        assertEquals(GarageSection.entries.size, layout.order.size)
        assertTrue(layout.hiddenParts.isEmpty())
        assertTrue(GarageSection.ADD_CAR in layout.shownSections)
        assertEquals(DriveCardLook(), DriveCardLook.fromJson(JSONObject("""{"style":"X","finish":"gold leaf","scheme":"plaid"}""")))
    }

    @Test fun theMapMarkerIsRightUnderTheCar() {
        assertEquals(GarageSection.MAP_MARKER, GarageLayout().shownSections.first())
        // Saved by 1.5.0 when a part was hidden and nothing was moved.
        val old = """"order":["OTHER_CARS","ACHIEVEMENTS","ROAD_BOOK","MAP_MARKER","ADD_CAR","FRIENDS"]"""
        val kept = GarageLayout.fromJson(JSONObject("""{$old,"hiddenSections":["ROAD_BOOK"]}"""))
        assertEquals(GarageSection.MAP_MARKER, kept.order.first())
        assertFalse(GarageSection.ROAD_BOOK in kept.shownSections)
        // An order the driver picked stays, also when it is the old one.
        var back = GarageLayout()
        repeat(3) { back = back.moved(GarageSection.MAP_MARKER, 1) }
        assertEquals(3, GarageLayout.fromJson(reread(back.toJson())).order.indexOf(GarageSection.MAP_MARKER))
        val own = """{"order":["FRIENDS","OTHER_CARS","ACHIEVEMENTS","ROAD_BOOK","MAP_MARKER","ADD_CAR"]}"""
        assertEquals(4, GarageLayout.fromJson(JSONObject(own)).order.indexOf(GarageSection.MAP_MARKER))
    }

    @Test fun addACarCannotBeHidden() {
        assertTrue(GarageSection.ADD_CAR in GarageLayout().with(GarageSection.ADD_CAR, false).shownSections)
        assertFalse(GarageSection.FRIENDS in GarageLayout().with(GarageSection.FRIENDS, false).shownSections)
    }

    @Test fun sectionsStopAtTheEnds() {
        val layout = GarageLayout()
        assertEquals(layout, layout.moved(layout.order.first(), -1))
        assertEquals(layout, layout.moved(layout.order.last(), 1))
        assertEquals(layout.order[1], layout.moved(layout.order[0], 1).order[0])
    }

    @Test fun eachLayoutKeepsItsOwnStats() {
        val look = DriveCardLook(style = ShareCardStyle.ROUTE).toggled(DriveStat.TIME).toggled(DriveStat.PEAK_G)
        assertEquals(listOf(DriveStat.DISTANCE, DriveStat.TOP_SPEED, DriveStat.PEAK_G), look.shownStats)
        assertEquals(ShareCardStyle.STATS.defaultStats, look.copy(style = ShareCardStyle.STATS).shownStats)
    }

    @Test fun shinyFinishesHaveToBeUnlocked() {
        val look = DriveCardLook(finish = CardFinish.HOLO)
        assertEquals(CardFinish.PLAIN, look.finishAt(CardFinish.FOIL.fromLevel - 1))
        assertEquals(CardFinish.FOIL, look.finishAt(CardFinish.HOLO.fromLevel - 1))
        assertEquals(CardFinish.HOLO, look.finishAt(CardFinish.HOLO.fromLevel))
        assertEquals(CardFinish.PLAIN, DriveCardLook().finishAt(GarageXp.MAX_LEVEL))
    }

    @Test fun aFriendGetsTheCardTheWayItsOwnerStyledIt() {
        val style = CarCardStyle(listOf(CardStat.NEW_ROAD, CardStat.DRIVES), CardScheme.PURPLE, CardFinish.PLAIN)
        val car = GarageCarEntity("car-1", "Coupe", 1, 1, "coupe-blue", "rally")
        val mine = FriendCard.of(car, GarageXp.EMPTY.copy(drives = 7), "Sam", false, null, style)
        val theirs = (FriendCardCode.decode(FriendCardCode.encodeCard(mine)) as FriendCardCode.Scan.Card).card
        assertEquals(mine, theirs)
        assertEquals(listOf(CardStat.NEW_ROAD, CardStat.DRIVES), theirs.stats.map { it.stat })
        assertEquals(0xC084FC, theirs.accentRgb)
        assertEquals(CardFinish.PLAIN, theirs.finish)
    }

    @Test fun anOwnBackgroundIsOnlyOnASharedCardWhenItIsSent() {
        val car = GarageCarEntity("car-1", "Coupe", 1, 1, "coupe-blue", GarageBackground.OWN.key)
        fun shared(style: CarCardStyle) = FriendCard.of(car, GarageXp.EMPTY, "Sam", false, null, style).backgroundKey
        assertEquals(GarageBackground.DEFAULT.key, shared(CarCardStyle()))
        assertEquals("rally", shared(CarCardStyle.fromJson(reread(CarCardStyle(scene = GarageBackground.RALLY).toJson()))))
        assertEquals(GarageBackground.DEFAULT, GarageBackground.shared("own"))

        val small = CardPicture(7, 900)
        fun sent(car: GarageCarEntity, style: CarCardStyle) =
            FriendCard.of(car, GarageXp.EMPTY, "Sam", false, null, style, scene = small).scene
        assertEquals(small, sent(car, CarCardStyle()))
        assertNull(sent(car, CarCardStyle(scene = GarageBackground.RALLY)))
        assertNull(sent(car.copy(backgroundKey = "rally"), CarCardStyle()))
    }

    @Test fun aCropStaysInsideThePicture() {
        val wide = SceneCrop().window(3200, 900)
        assertEquals(1600f, wide.width, 0.5f)
        assertEquals(800f, wide.left, 0.5f)
        val tall = SceneCrop().window(900, 1600)
        assertEquals(900f, tall.width, 0.5f)
        assertEquals(506.25f, tall.height, 0.5f)

        // Dragged far down: the top of the picture, and one drag back up moves it straight away.
        val top = SceneCrop().moved(0f, 9f, 1f, 900, 1600)
        assertEquals(0f, top.window(900, 1600).top, 0.01f)
        assertEquals(506.25f / 2, top.moved(0f, -0.5f, 1f, 900, 1600).window(900, 1600).top, 0.5f)
        val zoomed = SceneCrop().moved(0f, 0f, 99f, 900, 1600)
        assertEquals(SceneCrop.MAX_ZOOM, zoomed.zoom, 0f)
        assertEquals(900 / SceneCrop.MAX_ZOOM, zoomed.window(900, 1600).width, 0.5f)
    }

    @Test fun aBackupDoesNotReplaceLooksChangedOnThisPhone() {
        context.getSharedPreferences(GarageStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        val store = GarageStore(context)
        assertEquals(0, store.looksJson().length())
        store.carCardStyle = CarCardStyle(scheme = CardScheme.RED)
        store.driveCardLook = DriveCardLook(scheme = CardScheme.GOLD)
        val backup = reread(store.looksJson())

        context.getSharedPreferences(GarageStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        store.driveCardLook = DriveCardLook(scheme = CardScheme.BLUE)
        store.restoreLooks(backup)
        assertEquals(CardScheme.RED, store.carCardStyle.scheme)
        assertEquals(CardScheme.BLUE, store.driveCardLook.scheme)
        store.restoreLooks(null)
        assertEquals(GarageLayout(), store.layout)
    }
}
