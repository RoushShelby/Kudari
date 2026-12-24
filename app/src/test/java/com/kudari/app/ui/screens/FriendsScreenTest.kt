package com.kudari.app.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.data.KudariDatabase
import com.kudari.app.data.garage.CardPicture
import com.kudari.app.data.garage.CodeSwap
import com.kudari.app.data.garage.FakeAir
import com.kudari.app.data.garage.FriendCard
import com.kudari.app.data.garage.FriendCardCode
import com.kudari.app.data.garage.GarageBackground
import com.kudari.app.data.garage.GarageCarEntity
import com.kudari.app.data.garage.GaragePreset
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.data.garage.NearbySwapLink
import com.kudari.app.data.garage.SocialHandle
import com.kudari.app.data.garage.SocialPlatform
import com.kudari.app.data.garage.SwapCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

/** Swapping cards, with the camera replaced by the text it would have read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FriendsScreenTest {
    @get:Rule(order = 1) val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, KudariDatabase::class.java)
        .allowMainThreadQueries().build()

    // Closed after the screen is gone: a screen still up could be reading its cars.
    @get:Rule(order = 0) val closeDb: ExternalResource = object : ExternalResource() {
        override fun after() = db.close()
    }

    private val garage = GarageRepository(context, db.garageCarDao())
    private lateinit var see: (String) -> Unit

    @After fun close() {
        // The binder is shared by the whole app, so it is emptied for the next test.
        runBlocking { garage.binder.cards.value.forEach { garage.binder.remove(it.card.id) } }
    }

    private fun card(id: String, picture: ByteArray? = null) = FriendCard(
        id = id,
        driver = "Sam",
        carName = "Coupe",
        presetKey = if (picture == null) "coupe-blue" else "",
        backgroundKey = "minimal",
        xp = 700,
        stats = emptyList(),
        picture = picture?.let { CardPicture(FriendCardCode.checksum(it), it.size) },
        social = SocialHandle(SocialPlatform.INSTAGRAM, "sam.b")
    )

    private fun scan(cars: List<GarageCarEntity> = emptyList()) = compose.setContent {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            ScanFriend(garage.binder, cars, useMetric = false, onChanged = {}, onShowMine = {}, camera = { see = it })
        }
    }

    private fun show(text: String) = compose.runOnIdle { see(text) }

    @Test fun aPresetCardLandsInTheBinderFromOneCode() {
        scan()
        show("https://example.com")
        compose.onNodeWithText("That isn't a Kudari card.").assertExists()
        show(FriendCardCode.encodeCard(card("friend-1")))
        waitFor("swap_show_mine")
        assertEquals(listOf(card("friend-1")), garage.binder.cards.value.map { it.card })
    }

    @Test fun anOwnPictureArrivesPieceByPiece() {
        val picture = ByteArrayOutputStream().also {
            val image = Bitmap.createBitmap(60, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val sent = card("friend-2", picture)
        scan()
        show(FriendCardCode.encodeCard(sent))
        waitFor("swap_picture_progress")
        compose.waitUntil(20_000) { garage.binder.cards.value.any { it.card == sent } }
        FriendCardCode.encodePicture(picture).forEach(::show)
        waitFor("swap_show_mine")
        compose.waitUntil(20_000) { garage.binder.hasPicture(sent) }
    }

    @Test fun yourOwnCardIsNotAdded() {
        scan(listOf(GarageCarEntity("mine", "WRX", 1, 1)))
        show(FriendCardCode.encodeCard(card("mine")))
        compose.onNodeWithText("That's your own card.").assertExists()
        assertTrue(garage.binder.cards.value.isEmpty())
    }

    @Test fun shareAndOpenCardsFromTheGarageTab() {
        runBlocking {
            garage.addPresetCar(GaragePreset(GaragePreset.Body.SEDAN, GaragePreset.Paint.RED), "Daily", GarageBackground.GARAGE)
            garage.binder.add(FriendCardCode.encodeCard(card("friend-3")))
        }
        compose.setContent { GarageScreen(useMetric = false, repo = garage, onChanged = {}) }

        waitFor("friends_open_binder")
        compose.onNodeWithTag("friends_open_binder").performScrollTo().performClick()
        compose.onNodeWithTag("friends_binder").assertIsDisplayed()
        compose.onAllNodesWithTag("friend_card_friend-3")[1].performClick()
        waitFor("friends_copy_handle")
        compose.onAllNodesWithText("Instagram @sam.b")[0].assertExists()
    }

    @Test fun aHandleIsOnlySharedWhenItIsTypedIn() {
        runBlocking {
            garage.addPresetCar(GaragePreset(GaragePreset.Body.SEDAN, GaragePreset.Paint.RED), "Daily", GarageBackground.GARAGE)
        }
        compose.setContent { GarageScreen(useMetric = false, repo = garage, onChanged = {}) }
        waitFor("garage_level")
        compose.onNodeWithTag("friends_swap").performScrollTo().performClick()
        compose.onNodeWithTag("swap_qr").assertExists()
        assertEquals(null, garage.store.social)
        compose.onNodeWithText("Anyone who scans your card can see this.").assertExists()
        compose.onNodeWithTag("swap_social_handle").performScrollTo().performTextInput("@daily.dee")
        compose.waitForIdle()
        assertEquals(SocialHandle(SocialPlatform.INSTAGRAM, "daily.dee"), garage.store.social)
    }

    // Robolectric's clock stands still, so messages between these phones take no time.
    private val nearby = FakeAir(CoroutineScope(Dispatchers.Main), messageMs = 0)
    private var received: FriendCard? = null
    private val friend by lazy {
        CodeSwap(nearby.link(), CoroutineScope(Dispatchers.Main), keep = { codes ->
            (FriendCardCode.decode(codes.first()) as? FriendCardCode.Scan.Card)?.card.also { received = it }
        })
    }

    /** The other phone runs on the main thread, which only moves on here when Compose is waited for. */
    private fun waitForPhone(condition: () -> Boolean) = compose.waitUntil(20_000) {
        compose.waitForIdle()
        condition()
    }

    private fun friendCode(cars: List<GarageCarEntity>) = compose.setContent {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            FriendCode(
                garage, cars, cars.firstOrNull(), emptyMap(), useMetric = false, onChanged = {},
                newLink = { nearby.link() }, permissions = emptyList()
            )
        }
    }

    @Test fun aFriendNearbyIsAddedWithTheCodeOnScreen() {
        friendCode(listOf(GarageCarEntity("mine", "WRX", 1, 1, presetKey = "sedan-red")))
        compose.onNodeWithTag("friend_code_get").performScrollTo().performClick()
        waitFor("friend_code_shown")
        val shown = compose.onNodeWithTag("friend_code_shown").fetchSemanticsNode()
            .config[SemanticsProperties.Text].joinToString("")
        compose.runOnIdle { friend.join(SwapCode.typed(shown)!!) { listOf(FriendCardCode.encodeCard(card("friend-4"))) } }
        waitFor("friend_code_new_card")
        assertEquals(listOf("friend-4"), garage.binder.cards.value.map { it.card.id })
        waitForPhone { received?.id == "mine" }
    }

    @Test fun aFriendNearbyIsAddedByTypingTheirCode() {
        friendCode(emptyList())
        compose.onNodeWithTag("friend_code_get").assertIsNotEnabled()
        compose.onNodeWithTag("friend_code_add").assertIsNotEnabled()
        compose.runOnIdle { friend.host { listOf(FriendCardCode.encodeCard(card("friend-5"))) } }
        waitForPhone { friend.state.value is CodeSwap.State.Showing }
        val code = SwapCode.show((friend.state.value as CodeSwap.State.Showing).code)
        compose.onNodeWithTag("friend_code_field").performScrollTo().performTextInput(code.lowercase())
        compose.onNodeWithTag("friend_code_add").performScrollTo().performClick()
        waitFor("friend_code_new_card")
        assertEquals(listOf("friend-5"), garage.binder.cards.value.map { it.card.id })
        waitForPhone { friend.state.value == CodeSwap.State.Done(null) }
    }

    @Composable private fun nearbySwap(cars: List<GarageCarEntity>) =
        rememberNearbySwap(garage, cars, emptyMap(), {}, newLink = { nearby.link() }, permissions = emptyList())

    @Test fun oneScanSwapsBothCards() {
        val cars = listOf(GarageCarEntity("mine", "WRX", 1, 1, presetKey = "sedan-red"))
        compose.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ScanToSwap(
                    garage, cars, cars.first(), emptyMap(), useMetric = false, onChanged = {}, onShowMine = {},
                    nearby = nearbySwap(cars), camera = { see = it }
                )
            }
        }
        compose.runOnIdle { friend.host { listOf(FriendCardCode.encodeCard(card("friend-7"))) } }
        waitForPhone { friend.state.value is CodeSwap.State.Showing }
        val link = FriendCardCode.encodeLink((friend.state.value as CodeSwap.State.Showing).code)
        show(link)
        waitFor("friend_code_new_card")
        assertEquals(listOf("friend-7"), garage.binder.cards.value.map { it.card.id })
        waitForPhone { received?.id == "mine" }
        compose.onNodeWithTag("swap_again").assertExists()
    }

    private fun myCode() {
        val cars = listOf(GarageCarEntity("mine", "WRX", 1, 1, presetKey = "sedan-red"))
        compose.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                MyCode(garage, cars, cars.first(), emptyMap(), useMetric = false, onChanged = {}, nearby = nearbySwap(cars).also { mine = it })
            }
        }
    }
    private lateinit var mine: NearbySwap

    @Test fun myCodeGivesMyCardAndGetsTheirs() {
        myCode()
        waitForPhone { mine.swap.state.value is CodeSwap.State.Showing }
        val code = (mine.swap.state.value as CodeSwap.State.Showing).code
        compose.runOnIdle { friend.join(code) { listOf(FriendCardCode.encodeCard(card("friend-8"))) } }
        waitFor("friend_code_new_card")
        waitForPhone { received?.id == "mine" }
        // The friend's card is on screen, but what is shared next is still the driver's own car.
        compose.onNodeWithText("You got Sam's card").assertExists()
        compose.onNodeWithText("It's in your binder. They got your WRX.").assertExists()
        compose.onNodeWithText("Share my WRX again").assertExists()
        received = null
        compose.onNodeWithTag("swap_again").performScrollTo().performClick()
        waitForPhone { (mine.swap.state.value as? CodeSwap.State.Showing)?.code.let { it != null && it != code } }
        val next = (mine.swap.state.value as CodeSwap.State.Showing).code
        compose.runOnIdle { friend.join(next) { listOf(FriendCardCode.encodeCard(card("friend-9"))) } }
        waitForPhone { received != null }
        assertEquals("mine", received?.id)
    }

    @Test fun phonesThatCannotLinkStillShowTheCard() {
        nearby.available = false
        myCode()
        waitForPhone { mine.swap.state.value == CodeSwap.State.Stopped(CodeSwap.Why.UNAVAILABLE) }
        compose.onNodeWithTag("swap_qr").assertExists()
        compose.onNodeWithText("Link both phones").assertExists()
        nearby.available = true
        compose.onNodeWithTag("swap_one_way").performScrollTo().performClick()
        waitForPhone { mine.swap.state.value is CodeSwap.State.Showing }
        compose.onNodeWithTag("swap_one_way").performScrollTo().performClick()
        waitForPhone { mine.swap.state.value == CodeSwap.State.Idle }
        compose.onNodeWithText("Link both phones").assertExists()
    }

    @Test fun aPhoneThatCannotLookNearbySaysWhy() {
        nearby.available = false
        friendCode(listOf(GarageCarEntity("mine", "WRX", 1, 1, presetKey = "sedan-red")))
        compose.onNodeWithTag("friend_code_get").performScrollTo().performClick()
        waitFor("friend_code_problem")
        compose.onNodeWithTag("friend_code_get").assertExists()
    }

    @Test fun onlyWhatEachAndroidNeedsIsAskedFor() {
        assertEquals(2, NearbySwapLink.permissions(sdk = 28).size)
        assertEquals(5, NearbySwapLink.permissions(sdk = 32).size)
        assertTrue(NearbySwapLink.permissions(sdk = 36).none { "LOCATION" in it })
    }

    @Test fun aWholeCardIsKeptOnlyWithAllItsPictureAndNeverYourOwn() = runBlocking {
        val picture = ByteArrayOutputStream().also {
            val image = Bitmap.createBitmap(60, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val sent = card("friend-6", picture)
        val codes = listOf(FriendCardCode.encodeCard(sent)) + FriendCardCode.encodePicture(picture)
        assertEquals(null, garage.binder.addWhole(codes.dropLast(1)))
        assertEquals(null, garage.binder.addWhole(codes, mine = setOf("friend-6")))
        assertTrue(garage.binder.cards.value.isEmpty())
        assertEquals(sent, garage.binder.addWhole(codes))
        assertTrue(garage.binder.hasPicture(sent))
    }

    // Robolectric's simple pictures save WebP as PNG, so this one uses Android's own drawing code.
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun aSharedPictureFitsItsCodes() = runBlocking {
        val car = GarageCarEntity("own", "Own", 1, 1)
        val noise = java.util.Random(3)
        val art = Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888)
        for (y in 0 until 600 step 6) for (x in 0 until 900 step 6) {
            val color = Color.rgb(noise.nextInt(256), noise.nextInt(256), noise.nextInt(256))
            for (dy in 0 until 6) for (dx in 0 until 6) art.setPixel(x + dx, y + dy, color)
        }
        garage.artFile("own").apply { parentFile!!.mkdirs() }.outputStream().use { art.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val shared = garage.sharePicture(car)
        assertNotNull("no size was small enough", shared)
        assertEquals("RIFF", String(shared!!, 0, 4, Charsets.US_ASCII))
        assertTrue("${shared.size} bytes", shared.size <= FriendCardCode.MAX_PICTURE_BYTES)
        val back = BitmapFactory.decodeByteArray(shared, 0, shared.size)
        assertEquals(1.5f, back.width.toFloat() / back.height, 0.05f)
        // Linked phones have room for a picture as sharp as the card is shown.
        val sharp = garage.sharePicture(car, sharp = true)!!
        assertTrue("${sharp.size} bytes", sharp.size <= FriendCardCode.MAX_LINK_PICTURE_BYTES)
        assertTrue(BitmapFactory.decodeByteArray(sharp, 0, sharp.size).width > back.width)
        assertTrue(File(garage.artFile("own").path).delete())
    }

    private fun waitFor(tag: String) = compose.waitUntil(20_000) {
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }
}
