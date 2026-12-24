package com.kudari.app.data.garage

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SwapCodeTest {
    private val salt = ByteArray(8) { it.toByte() }
    private val token = ByteArray(32) { (it * 7).toByte() }
    private val key = SwapKey.of("ABCDEF", salt)

    @Test fun everyCodeIsNewAndEasyToRead() {
        val codes = List(500) { SwapCode.create() }
        assertEquals(500, codes.toSet().size)
        codes.forEach { code ->
            assertEquals(SwapCode.LENGTH, code.length)
            assertTrue(code, code.none { it in "01ILO" })
            assertEquals(code, SwapCode.typed(SwapCode.show(code)))
        }
    }

    @Test fun codesAreReadHoweverTheyAreTyped() {
        assertEquals("ABC-DEF", SwapCode.show("ABCDEF"))
        assertEquals("ABCDEF", SwapCode.typed(" abc def "))
        assertNull(SwapCode.typed("ABC-DE"))
        assertNull(SwapCode.typed("ABC-DEFG"))
        assertNull(SwapCode.typed("ABC-DE0"))
        assertNull(SwapCode.typed(""))
    }

    @Test fun aPhoneIsKnownByItsBeaconOnlyWithTheCode() {
        val name = SwapBeacon(salt, key.hint).toName()
        val beacon = SwapBeacon.fromName(name)!!
        assertArrayEquals(salt, beacon.salt)
        assertTrue(beacon.matches(SwapKey.of("ABCDEF", beacon.salt)))
        assertFalse(name.contains("ABCDEF"))
        // One byte of hint lets about 1 in 256 wrong codes through.
        val wrong = (0 until 200).count { beacon.matches(SwapKey.of("ABCD" + SwapCode.ALPHABET[it / 31] + SwapCode.ALPHABET[it % 31], salt)) }
        assertTrue("$wrong", wrong < 10)
        assertNull(SwapBeacon.fromName("Pixel 9"))
        assertNull(SwapBeacon.fromName(name + "00"))
        assertNull(SwapBeacon.fromName(""))
    }

    /** Runs both sides until nothing is left to send. */
    private fun swap(host: SwapSession, guest: SwapSession): Pair<List<SwapSession.Step>, List<SwapSession.Step>> {
        val hostSteps = mutableListOf<SwapSession.Step>()
        val guestSteps = mutableListOf<SwapSession.Step>()
        var toGuest = host.start()
        var toHost = guest.start()
        while (toGuest.isNotEmpty() || toHost.isNotEmpty()) {
            val atHost = toHost.map(host::receive)
            val atGuest = toGuest.map(guest::receive)
            hostSteps += atHost
            guestSteps += atGuest
            toGuest = atHost.flatMap { it.send }
            toHost = atGuest.flatMap { it.send }
        }
        return hostSteps to guestSteps
    }

    @Test fun bothCardsArriveWholeInSmallMessages() {
        val big = List(70) { "PIECE $it " + "X".repeat(500) }
        val (host, guest) = swap(
            SwapSession(SwapSide.HOST, key, token, big),
            SwapSession(SwapSide.GUEST, key, token, listOf("GUEST CARD"))
        )
        assertEquals(big, guest.firstNotNullOf { it.card })
        assertEquals(listOf("GUEST CARD"), host.firstNotNullOf { it.card })
        assertTrue(host.last().finished && guest.last().finished)
        assertTrue(host.flatMap { it.send }.all { it.size < 32_000 })
        assertTrue((host + guest).all { it.problem == null })
    }

    @Test fun aDriverWithoutACarSendsAnEmptyCard() {
        val (host, guest) = swap(
            SwapSession(SwapSide.HOST, key, token, listOf("CARD")),
            SwapSession(SwapSide.GUEST, key, token, emptyList())
        )
        assertEquals(emptyList<String>(), host.firstNotNullOf { it.card })
        assertEquals(listOf("CARD"), guest.firstNotNullOf { it.card })
    }

    @Test fun nothingIsSentToAPhoneWithTheWrongCode() {
        val host = SwapSession(SwapSide.HOST, key, token, listOf("CARD"))
        val guest = SwapSession(SwapSide.GUEST, SwapKey.of("ABCDEG", salt), token, listOf("GUEST"))
        val step = host.receive(guest.start().single())
        assertEquals(SwapSession.Problem.WRONG_CODE, step.problem)
        assertTrue(step.send.isEmpty())
        // It stays shut, even for the right proof.
        val late = host.receive(SwapSession(SwapSide.GUEST, key, token, emptyList()).start().single())
        assertTrue(late.send.isEmpty() && late.card == null)
    }

    @Test fun aProofIsWorthlessOnAnotherConnectionOrFromTheOtherSide() {
        val elsewhere = SwapSession(SwapSide.GUEST, key, ByteArray(32), emptyList()).start().single()
        assertEquals(SwapSession.Problem.WRONG_CODE, SwapSession(SwapSide.HOST, key, token, listOf("CARD")).receive(elsewhere).problem)
        val guest = SwapSession(SwapSide.GUEST, key, token, listOf("GUEST"))
        assertEquals(SwapSession.Problem.WRONG_CODE, guest.receive(guest.start().single()).problem)
    }

    @Test fun messagesOutOfTurnAreRefused() {
        val host = SwapSession(SwapSide.HOST, key, token, listOf("CARD"))
        assertEquals(SwapSession.Problem.BAD_MESSAGE, host.receive(byteArrayOf(3, 65)).problem)
        assertEquals(SwapSession.Problem.BAD_MESSAGE, SwapSession(SwapSide.HOST, key, token, emptyList()).receive(ByteArray(0)).problem)
        val flooded = SwapSession(SwapSide.HOST, key, token, emptyList())
        flooded.receive(SwapSession(SwapSide.GUEST, key, token, emptyList()).start().single())
        val flood = byteArrayOf(2) + "A\n".repeat(200).toByteArray()
        assertEquals(SwapSession.Problem.BAD_MESSAGE, flooded.receive(flood).problem)
    }
}
