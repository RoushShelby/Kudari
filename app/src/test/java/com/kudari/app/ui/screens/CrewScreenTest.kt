package com.kudari.app.ui.screens

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.data.KudariDatabase
import com.kudari.app.data.garage.CodeSwap
import com.kudari.app.data.garage.Crew
import com.kudari.app.data.garage.CrewMember
import com.kudari.app.data.garage.FakeAir
import com.kudari.app.data.garage.FriendCard
import com.kudari.app.data.garage.FriendCardCode
import com.kudari.app.data.garage.GarageBackground
import com.kudari.app.data.garage.GarageCarEntity
import com.kudari.app.data.garage.GaragePreset
import com.kudari.app.data.garage.GarageRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Crews, with the camera replaced by the text it would have read and the friend's phone by a simulated one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CrewScreenTest {
    @get:Rule(order = 1) val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, KudariDatabase::class.java)
        .allowMainThreadQueries().build()

    @get:Rule(order = 0) val closeDb: ExternalResource = object : ExternalResource() {
        override fun after() = db.close()
    }

    private val garage = GarageRepository(context, db.garageCarDao())
    private lateinit var see: (String) -> Unit
    private lateinit var mine: NearbySwap

    // The crews and the binder are shared by the whole app, so they are emptied for the next test.
    @After fun close() = runBlocking {
        garage.crews.crews.value.forEach { garage.crews.leave(it.crew.id) }
        garage.binder.cards.value.forEach { garage.binder.remove(it.card.id) }
    }

    // Robolectric's clock stands still, so messages between these phones take no time.
    private val nearby = FakeAir(CoroutineScope(Dispatchers.Main), messageMs = 0)
    private var received = emptyList<String>()
    private val friend by lazy {
        CodeSwap(nearby.link(), CoroutineScope(Dispatchers.Main), keep = { codes ->
            received = codes
            codes.map(FriendCardCode::decode).filterIsInstance<FriendCardCode.Scan.Card>().firstOrNull()?.card
        })
    }
    private val sam = CrewMember("0000000000aa", "Sam", 1, Crew.carKey("sam-car"))
    private val samsCard = FriendCardCode.encodeCard(FriendCard("sam-car", "Sam", "Coupe", "coupe-blue", "minimal", 700, emptyList()))
    private val owls = Crew("11".repeat(16), "Night Owls", Crew.COLORS[3], listOf(sam))
    private val wrx = GarageCarEntity("mine", "WRX", 1, 1, presetKey = "sedan-red")
    private val receivedCrew get() = received.map(FriendCardCode::decode).filterIsInstance<FriendCardCode.Scan.Crew>().single()

    private fun crews(cars: List<GarageCarEntity> = listOf(wrx), scanned: FriendCardCode.Scan.Crew? = null) = compose.setContent {
        Crews(
            garage, cars, cars.firstOrNull(), emptyMap(), useMetric = false, onChanged = {}, onDismiss = {}, scanned = scanned,
            linking = { rememberNearbySwap(garage, cars, emptyMap(), {}, newLink = { nearby.link() }, permissions = emptyList()).also { mine = it } },
            camera = { see = it }
        )
    }

    private fun waitFor(tag: String) = compose.waitUntil(20_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForPhone(condition: () -> Boolean) = compose.waitUntil(20_000) {
        compose.waitForIdle()
        condition()
    }

    private fun tap(tag: String) {
        waitFor(tag)
        compose.onNodeWithTag(tag).performScrollTo().performClick()
    }

    @Test fun oneScanPutsBothDriversOnBothLists() {
        crews()
        compose.runOnIdle { friend.host { listOf(samsCard, FriendCardCode.encodeCrew(owls, sam.id)) } }
        waitForPhone { friend.state.value is CodeSwap.State.Showing }
        tap("crew_scan")
        waitFor("crew_scan_message")
        compose.runOnIdle { see(samsCard) }
        compose.onNodeWithText("That code is for swapping car cards. Scan it under Swap cards.").assertExists()
        val code = (friend.state.value as CodeSwap.State.Showing).code
        compose.runOnIdle { see(FriendCardCode.encodeCrew(owls, sam.id, code)) }
        waitFor("crew_join")
        assertTrue("nothing is joined before the tap", garage.crews.crews.value.isEmpty())
        compose.onNodeWithTag("crew_join").assertIsNotEnabled()
        compose.onNodeWithTag("crew_driver_name").performScrollTo().performTextInput("Alex")
        tap("crew_join")
        waitFor("crew_linked")
        waitForPhone { received.isNotEmpty() }
        assertEquals(setOf("Sam", "Alex"), receivedCrew.crew.members.map { it.name }.toSet())
        assertEquals(listOf("sam-car"), garage.binder.cards.value.map { it.card.id })
        tap("crew_open")
        waitFor("crew_invite")
        compose.onNodeWithText("Alex (you)").assertExists()
        compose.onNodeWithText("Coupe, level 2").assertExists()
    }

    @Test fun withoutALinkTheDriverIsStillInAndHearsWhatToDo() {
        garage.store.driverName = "Alex"
        crews(cars = emptyList(), scanned = FriendCardCode.Scan.Crew(owls, sam.id))
        tap("crew_join")
        waitFor("crew_one_way")
        assertEquals(2, garage.crews.crews.value.single().crew.members.size)
    }

    @Test fun aNewCrewFillsUpFromItsCode() {
        garage.store.driverName = "Alex"
        crews()
        tap("crew_start")
        waitFor("crew_name")
        compose.onNodeWithTag("crew_start_done").assertIsNotEnabled()
        compose.onNodeWithTag("crew_name").performTextInput("Night Owls")
        tap("crew_start_done")
        tap("crew_invite")
        waitFor("crew_qr")
        waitForPhone { mine.swap.state.value is CodeSwap.State.Showing }
        val code = (mine.swap.state.value as CodeSwap.State.Showing).code
        val crew = garage.crews.crews.value.single().crew
        // The friend has no car yet.
        val both = crew.copy(members = crew.members + sam)
        compose.runOnIdle { friend.join(code) { listOf(FriendCardCode.encodeCrew(both, sam.id)) } }
        waitFor("crew_newcomers")
        compose.onNodeWithText("Joined: Sam").assertExists()
        waitForPhone { received.isNotEmpty() }
        assertEquals("mine", (FriendCardCode.decode(received.first()) as FriendCardCode.Scan.Card).card.id)
        // Then it is ready for the next friend, with another code.
        waitForPhone { (mine.swap.state.value as? CodeSwap.State.Showing)?.code.let { it != null && it != code } }
        waitFor("crew_qr")
    }

    @Test fun aDriverIsRemovedAndACrewIsLeftOnlyAfterAsking() {
        garage.store.driverName = "Alex"
        runBlocking { garage.crews.join(FriendCardCode.Scan.Crew(owls, sam.id), garage.crewDriver()) }
        crews()
        tap("crew_${owls.id}")
        tap("crew_edit")
        compose.onNodeWithContentDescription("Remove Sam").performScrollTo().performClick()
        assertEquals(2, garage.crews.crews.value.single().crew.members.size)
        compose.onNodeWithTag("crew_confirm").performClick()
        waitForPhone { garage.crews.crews.value.single().crew.members.size == 1 }
        tap("crew_leave")
        compose.onNodeWithTag("crew_confirm").performClick()
        waitForPhone { garage.crews.crews.value.isEmpty() }
        waitFor("crew_scan")
    }

    @Test fun theSwapScannerHandsACrewCodeOn() {
        var crew: FriendCardCode.Scan.Crew? = null
        compose.setContent {
            Column { ScanFriend(garage.binder, emptyList(), false, onChanged = {}, onShowMine = {}, onCrew = { crew = it }, camera = { see = it }) }
        }
        compose.runOnIdle { see(FriendCardCode.encodeCrew(owls, sam.id, "ABCDEF")) }
        compose.runOnIdle { assertEquals(owls, crew?.crew) }
    }

    @Test fun crewsOpenFromTheGarageTab() {
        // The screen moves around while a first car comes in, so it is there from the start.
        runBlocking { garage.addPresetCar(GaragePreset.STAND_IN, "Daily", GarageBackground.GARAGE) }
        compose.setContent { GarageScreen(useMetric = false, repo = garage, onChanged = {}) }
        waitFor("garage_level")
        tap("friends_open_crews")
        waitFor("crew_start")
        assertTrue(compose.onAllNodesWithText("Crews", ignoreCase = true).fetchSemanticsNodes().isNotEmpty())
    }
}
