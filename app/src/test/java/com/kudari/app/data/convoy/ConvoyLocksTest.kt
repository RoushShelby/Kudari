package com.kudari.app.data.convoy

import com.kudari.app.data.garage.Base45
import com.kudari.app.data.garage.FriendCardCode
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConvoyLocksTest {
    private val room = ByteArray(16) { it.toByte() }
    private val car = ConvoyCar(
        name = "Kai",
        carKey = "sedan-blue",
        place = ConvoyPlace(35.46661, -83.91923, 270),
        needsStop = true,
        destination = ConvoyStop(35.6, -83.9, "Overlook")
    )

    private fun hex(text: String) = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun `keys are derived as in RFC 5869`() {
        // Test case 1. Its output is longer than one key, so only the start is compared.
        val key = ConvoyCrypto.deriveKey(ByteArray(22) { 0x0b }, hex("000102030405060708090a0b0c"), hex("f0f1f2f3f4f5f6f7f8f9"))
        assertEquals("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf", key.hex())
    }

    @Test
    fun `a car reads back the same`() {
        assertEquals(car, ConvoyFormat.decode(ConvoyFormat.encode(car)))
        val quiet = ConvoyCar("Jo", parked = true)
        assertEquals(quiet, ConvoyFormat.decode(ConvoyFormat.encode(quiet)))
    }

    @Test
    fun `the format stays what the iPhone app was told`() {
        assertEquals(
            "0100034b61690200" + "0a736564616e2d626c7565" + "03000a00361e25ff7ff30d010e" + "050000" +
                "06001000365240ff7ffa904f7665726c6f6f6b",
            ConvoyFormat.encode(car).hex()
        )
    }

    @Test
    fun `unknown fields are skipped and nonsense is refused`() {
        val bytes = ConvoyFormat.encode(car)
        assertEquals(car, ConvoyFormat.decode(bytes + byteArrayOf(99, 0, 2, 1, 1)))
        for (length in 1 until bytes.size) ConvoyFormat.decode(bytes.copyOf(length))
        assertNull(ConvoyFormat.decode(byteArrayOf(1, 0, 9, 65)))
        // Off the globe.
        assertNull(ConvoyFormat.decode(byteArrayOf(3, 0, 10, 127, 0, 0, 0, 0, 0, 0, 0, 0, 0)))
    }

    @Test
    fun `names are cleaned like the ones on cards`() {
        val read = ConvoyFormat.decode(byteArrayOf(1, 0, 6) + "<b>\nJo".toByteArray())!!
        assertTrue(read.name.none { it == '<' || it == '\n' })
    }

    @Test
    fun `only the right key, car and convoy open a message`() {
        val key = ConvoyKey.first()
        val message = key.lock(room, 3, 7, car)
        assertEquals(7L to car, key.unlock(room, 3, message))
        assertNull("another car's slot", key.unlock(room, 4, message))
        assertNull("another convoy", key.unlock(ByteArray(16), 3, message))
        assertNull("the next key", key.next().unlock(room, 3, message))
        assertNull("another key with the same number", ConvoyKey.first().unlock(room, 3, message))
        for (i in message.indices) {
            val changed = message.copyOf().also { it[i] = (it[i] + 1).toByte() }
            assertNull("byte $i changed", key.unlock(room, 3, changed))
        }
        for (length in message.indices) assertNull(key.unlock(room, 3, message.copyOf(length)))
    }

    @Test
    fun `the same place never looks the same twice`() {
        val key = ConvoyKey.first()
        assertTrue(!key.lock(room, 1, 1, car).contentEquals(key.lock(room, 1, 1, car)))
    }

    @Test
    fun `the largest message fits through the relay`() {
        val long = "長".repeat(60)
        val message = ConvoyKey.first().lock(
            room, 9, Long.MAX_VALUE,
            car.copy(name = long, carKey = "x".repeat(60), destination = ConvoyStop(1.0, 1.0, long), regroup = ConvoyStop(1.0, 1.0, long))
        )
        assertTrue("${message.size} bytes", message.size < 1024)
    }

    @Test
    fun `a guest gets the key with the code and nobody else does`() {
        val hostKeys = ConvoyCrypto.Pair.create()
        val invite = ConvoyInvite(room, ConvoyCrypto.randomBytes(16), hostKeys.point)
        val scanned = ConvoyInvite.fromText(invite.toText())!!
        val guest = ConvoyHandshake.asGuest(scanned, ConvoyCrypto.Pair.create())!!
        val host = ConvoyHandshake.asHost(invite, hostKeys, guest.guestPoint)!!
        val ask = guest.ask(car)
        // Asking to join doesn't give the place away.
        assertEquals(ConvoyCar("Kai", "sedan-blue"), host.readAsk(ask))
        val key = ConvoyKey.first()
        val answer = host.handOver(key)
        assertArrayEquals(key.bytes, guest.readKey(answer)!!.bytes)

        // Somebody with the code who recorded all of it still can't work out the key.
        val thief = ConvoyHandshake.asGuest(scanned, ConvoyCrypto.Pair.create())!!
        assertNull(thief.readKey(answer))
        // Knowing which convoy it is, but not the code.
        val guesser = ConvoyHandshake.asGuest(ConvoyInvite(room, ByteArray(16), hostKeys.point), ConvoyCrypto.Pair.create())!!
        assertNull(ConvoyHandshake.asHost(invite, hostKeys, guesser.guestPoint)!!.readAsk(guesser.ask(car)))
        // A message can't be sent back the other way.
        assertNull(guest.readKey(ask))
    }

    @Test
    fun `a point that is not on the curve is refused`() {
        val keys = ConvoyCrypto.Pair.create()
        assertNotNull(keys.agree(ConvoyCrypto.Pair.create().point))
        assertNull(keys.agree(ConvoyCrypto.Pair.create().point.also { it[64] = (it[64] + 1).toByte() }))
        assertNull(keys.agree(byteArrayOf(4) + ByteArray(64)))
        assertNull(keys.agree(ByteArray(65) { -1 }.also { it[0] = 4 }))
        assertNull(keys.agree(ByteArray(3)))
    }

    @Test
    fun `other codes are not invites, and an invite is not a card`() {
        val text = ConvoyInvite(room, ByteArray(16), ConvoyCrypto.Pair.create().point).toText()
        assertEquals(FriendCardCode.Scan.NeedsUpdate, FriendCardCode.decode(text))
        assertNull(ConvoyInvite.fromText(FriendCardCode.encodeLink("ABCDEF")))
        assertNull(ConvoyInvite.fromText("https://example.org"))
        assertNull(ConvoyInvite.fromText(text.dropLast(3)))
        // Format 1, kind 5. Kind 4 is for friend crews, whatever is in it.
        val bytes = Base45.decode(text.removePrefix(FriendCardCode.PREFIX))!!
        assertEquals(listOf<Byte>(1, 5), bytes.take(2))
        bytes[1] = 4
        assertNull(ConvoyInvite.fromText(FriendCardCode.PREFIX + Base45.encode(bytes)))
    }
}
