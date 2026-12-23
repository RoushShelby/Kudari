package com.kudari.app.data.garage

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FriendCardCodeTest {
    private val card = FriendCard(
        id = "0b0f3a52-6f0e-4a55-9a30-3f0f5b1f7f10",
        driver = "Tälle 🏁",
        carName = "Rally hatch",
        presetKey = "hatch-red",
        backgroundKey = "rally",
        xp = 18_250,
        stats = listOf(CardStatValue(CardStat.DISTANCE, 1_234_567), CardStatValue(CardStat.DRIVES, 85)),
        betaTester = true
    )

    private fun read(text: String) = (FriendCardCode.decode(text) as FriendCardCode.Scan.Card).card

    /** A card code with extra bytes after its fields. */
    private fun withExtra(text: String, vararg extra: Int): String =
        FriendCardCode.PREFIX + Base45.encode(bytesOf(text) + extra.map { it.toByte() }.toByteArray())

    private fun bytesOf(text: String) = Base45.decode(text.removePrefix(FriendCardCode.PREFIX))!!

    @Test fun aCardComesBackAsItWas() {
        assertEquals(card, read(FriendCardCode.encodeCard(card)))
        val styled = card.copy(
            betaTester = false,
            presetKey = "",
            picture = CardPicture(0xFFFFFFFFL, 9_000),
            scene = CardPicture(0xFFFFFFFEL, 3_000),
            finishKey = "foil",
            accentRgb = 0xF97316,
            social = SocialHandle(SocialPlatform.TIKTOK, "tall_e.92"),
            stats = listOf(CardStatValue(CardStat.NEW_ROAD, 0))
        )
        assertEquals(styled, read(FriendCardCode.encodeCard(styled)))
    }

    @Test fun aCardFitsAnEasyToScanCode() {
        val longest = card.copy(driver = "W".repeat(24), carName = "W".repeat(40), picture = CardPicture(0xFFFFFFFFL, 12_000), scene = CardPicture(0xFFFFFFFFL, 3_000), accentRgb = 0xFFFFFF, social = SocialHandle(SocialPlatform.TWITCH, "w".repeat(32)))
        // Version 13 at medium error correction holds 483 of these characters.
        assertTrue(FriendCardCode.encodeCard(longest).length <= 483)
        assertTrue(FriendCardCode.encodePicture(ByteArray(12_000)).all { it.length <= 483 })
    }

    @Test fun codesOnlyUseTheCompactQrCharacters() {
        val allowed = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:"
        assertTrue(FriendCardCode.encodeCard(card).all { it in allowed })
    }

    @Test fun fieldsFromALaterVersionAreSkipped() {
        assertEquals(card, read(withExtra(FriendCardCode.encodeCard(card), 200, 3, 1, 2, 3)))
    }

    @Test fun aNewerFormatAsksForAnUpdate() {
        val bytes = bytesOf(FriendCardCode.encodeCard(card)).also { it[0] = 2 }
        assertEquals(FriendCardCode.Scan.NeedsUpdate, FriendCardCode.decode(FriendCardCode.PREFIX + Base45.encode(bytes)))
    }

    @Test fun otherCodesAndDamagedOnesAreNotCards() {
        val good = FriendCardCode.encodeCard(card)
        val bad = listOf(
            "", "https://example.com", "KUDARI:", "KUDARI:abc", "KUDARI:::::::",
            good.dropLast(3), withExtra(good, 200, 9, 1),
            FriendCardCode.encodeCard(card.copy(id = "../../databases/kudari")),
            FriendCardCode.encodeCard(card.copy(id = ""))
        )
        for (text in bad) assertEquals(text, FriendCardCode.Scan.NotACard, FriendCardCode.decode(text))
    }

    @Test fun randomBytesNeverCrashTheReader() {
        val random = Random(7)
        repeat(20_000) {
            val bytes = random.nextBytes(random.nextInt(2, 60)).also { it[0] = 1; it[1] = random.nextInt(1, 4).toByte() }
            FriendCardCode.decode(FriendCardCode.PREFIX + Base45.encode(bytes))
        }
    }

    @Test fun base45MatchesTheStandardsExamples() {
        assertEquals("BB8", Base45.encode("AB".toByteArray()))
        assertEquals("%69 VD92EX0", Base45.encode("Hello!!".toByteArray()))
        assertArrayEquals("ietf!".toByteArray(), Base45.decode("QED8WEX0"))
        assertNull(Base45.decode("GGW:"))
        assertNull(Base45.decode(":::"))
    }

    @Test fun aPictureArrivesInAnyOrderWithRepeats() {
        val picture = Random(1).nextBytes(8_123)
        val sent = card.copy(presetKey = "", picture = CardPicture(FriendCardCode.checksum(picture), picture.size))
        val codes = listOf(FriendCardCode.encodeCard(sent)) + FriendCardCode.encodePicture(picture)
        val receiver = FriendCardReceiver()
        val random = Random(2)
        var state: FriendCardReceiver.State? = null
        var rounds = 0
        while (state?.done != true) {
            rounds++
            // The camera misses about a third of the codes.
            for (i in FriendCardCode.playOrder(codes.size - 1, random)) {
                if (random.nextInt(3) > 0) state = receiver.accept(FriendCardCode.decode(codes[i])) ?: state
            }
            assertTrue(rounds < 20)
        }
        assertEquals(sent, state.card)
        assertArrayEquals(picture, state.picture)
    }

    @Test fun aPictureAlreadyHereIsNotCollectedAgain() {
        val sent = card.copy(presetKey = "", picture = CardPicture(5, 900))
        val state = FriendCardReceiver(hasPicture = { it.picture?.checksum == 5L }).accept(FriendCardCode.Scan.Card(sent))
        assertTrue(state!!.done)
    }

    @Test fun aCarPictureAndABackgroundArriveTogether() {
        val picture = Random(1).nextBytes(1_000)
        val scene = Random(2).nextBytes(700)
        val sent = card.copy(
            presetKey = "",
            picture = CardPicture(FriendCardCode.checksum(picture), picture.size),
            scene = CardPicture(FriendCardCode.checksum(scene), scene.size)
        )
        val codes = (FriendCardCode.encodePicture(picture) + FriendCardCode.encodePicture(scene)).map(FriendCardCode::decode)
        val receiver = FriendCardReceiver()
        // Pieces that come before the card count too.
        assertNull(receiver.accept(codes[0]))
        var state = receiver.accept(FriendCardCode.Scan.Card(sent))!!
        assertEquals(1 to 7, state.have to state.total)
        for (code in codes.drop(1).dropLast(1)) state = receiver.accept(code)!!
        assertFalse(state.done)
        assertArrayEquals(picture, state.picture)
        assertNull(state.scene)
        state = receiver.accept(codes.last())!!
        assertTrue(state.done)
        assertArrayEquals(scene, state.scene)

        // With the car already here, only the background is collected.
        val again = FriendCardReceiver(hasPicture = { true }).accept(FriendCardCode.Scan.Card(sent))!!
        assertEquals(3, again.total)
        assertFalse(again.done)
    }

    @Test fun aBackgroundThatIsTooBigIsLeftOut() {
        val sent = card.copy(scene = CardPicture(5, FriendCardCode.MAX_LINK_SCENE_BYTES + 1))
        assertEquals(card, read(FriendCardCode.encodeCard(sent)))
    }

    @Test fun aLinkCarriesOnlyItsCode() {
        val text = FriendCardCode.encodeLink("ABCDEF")
        assertEquals(FriendCardCode.Scan.Link("ABCDEF"), FriendCardCode.decode(text))
        assertNull(FriendCardReceiver().accept(FriendCardCode.decode(text)))
        assertEquals(FriendCardCode.Scan.NotACard, FriendCardCode.decode(FriendCardCode.encodeLink("ABC")))
    }

    @Test fun sharpPicturesArriveWholeOverALink() {
        val picture = ByteArray(FriendCardCode.MAX_LINK_PICTURE_BYTES) { (it * 31 / 7).toByte() }
        val scene = ByteArray(FriendCardCode.MAX_LINK_SCENE_BYTES) { (it * 13 / 5).toByte() }
        val sent = card.copy(
            presetKey = "",
            picture = CardPicture(FriendCardCode.checksum(picture), picture.size),
            scene = CardPicture(FriendCardCode.checksum(scene), scene.size)
        )
        val codes = listOf(FriendCardCode.encodeCard(sent)) + listOf(picture, scene).flatMap(FriendCardCode::encodePicture)

        // The way it really travels: through both ends of a swap.
        val key = SwapKey.of("ABCDEF", ByteArray(8))
        val host = SwapSession(SwapSide.HOST, key, ByteArray(32), codes)
        val guest = SwapSession(SwapSide.GUEST, key, ByteArray(32), emptyList())
        val messages = host.receive(guest.start().single()).send
        assertTrue(messages.all { it.size < 32_000 })
        val arrived = messages.map(guest::receive).firstNotNullOf { it.card }
        assertEquals(codes, arrived)

        val receiver = FriendCardReceiver()
        val state = arrived.mapNotNull { receiver.accept(FriendCardCode.decode(it)) }.last()
        assertTrue(state.done)
        assertEquals(state.total, state.have)
        assertArrayEquals(picture, state.picture)
        assertArrayEquals(scene, state.scene)
    }

    @Test fun aDamagedPictureStartsOver() {
        val sent = card.copy(presetKey = "", picture = CardPicture(5, 4))
        val receiver = FriendCardReceiver()
        receiver.accept(FriendCardCode.Scan.Card(sent))
        val state = receiver.accept(FriendCardCode.Scan.Piece(5, 0, 1, ByteArray(4)))
        assertFalse(state!!.done)
        assertEquals(0, state.have)
    }

    @Test fun handlesFromAnotherPhoneAreOnlyPlainNames() {
        val bad = listOf("", "https://evil.example/x", "a b", "sam\n", "s\u202Em", "javascript:alert", "x".repeat(33))
        for (handle in bad) {
            val sent = card.copy(social = SocialHandle(SocialPlatform.X, handle))
            assertEquals(handle, card, read(FriendCardCode.encodeCard(sent)))
        }
        // A platform from a later version: the card still reads, without the handle.
        assertNull(read(withExtra(FriendCardCode.encodeCard(card), 12, 3, 99, 65, 66)).social)
    }

    @Test fun aTypedHandleCanBeALinkOrStartWithAt() {
        for (typed in listOf("sam.b", "@sam.b", " https://www.instagram.com/sam.b/?hl=en ")) {
            assertEquals("sam.b", SocialHandle.typed(SocialPlatform.INSTAGRAM, typed)?.handle)
        }
        assertNull(SocialHandle.typed(SocialPlatform.INSTAGRAM, "  "))
        assertNull(SocialHandle.typed(SocialPlatform.INSTAGRAM, "sam b"))
    }

    @Test fun everyRoundShowsEveryCode() {
        assertEquals(listOf(0), FriendCardCode.playOrder(0))
        assertEquals((0..34).toSet(), FriendCardCode.playOrder(34).toSet())
    }

    @Test fun finishesHaveToBeUnlocked() {
        fun at(level: Int, finish: String = ""): CardFinish {
            val xp = (1 until level).sumOf { GarageXp.xpToNextLevel(it) }
            return card.copy(xp = xp, finishKey = finish).also { assertEquals(level, it.level) }.finish
        }
        assertEquals(CardFinish.PLAIN, at(24))
        assertEquals(CardFinish.FOIL, at(25))
        assertEquals(CardFinish.HOLO, at(50))
        assertEquals(CardFinish.PLAIN, at(5, "holo"))
        assertEquals(CardFinish.PLAIN, at(60, "plain"))
        assertEquals(CardFinish.HOLO, at(60, "from-a-later-version"))
    }
}
