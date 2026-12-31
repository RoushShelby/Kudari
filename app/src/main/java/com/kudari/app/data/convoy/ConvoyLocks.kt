package com.kudari.app.data.convoy

import java.nio.ByteBuffer

/** The key everyone in the convoy has. A new one, with the next [number], replaces it when a car is out. */
internal class ConvoyKey(val number: Int, val bytes: ByteArray) {
    fun next() = ConvoyKey(number + 1, ConvoyCrypto.randomBytes(ConvoyCrypto.KEY_BYTES))

    /** [order] goes up with every message, so an old one can't be played again. */
    fun lock(room: ByteArray, slot: Int, order: Long, car: ConvoyCar): ByteArray =
        header() + ConvoyCrypto.seal(bytes, context(room, slot), ByteBuffer.allocate(8).putLong(order).array() + ConvoyFormat.encode(car))

    /** The message's order and content, or null when it wasn't locked with this key by the car in [slot]. */
    fun unlock(room: ByteArray, slot: Int, message: ByteArray): Pair<Long, ConvoyCar>? {
        if (numberOf(message) != number) return null
        val content = ConvoyCrypto.open(bytes, context(room, slot), message.copyOfRange(HEADER_BYTES, message.size)) ?: return null
        if (content.size < 8) return null
        val car = ConvoyFormat.decode(content.copyOfRange(8, content.size)) ?: return null
        return ByteBuffer.wrap(content).long to car
    }

    private fun header() = byteArrayOf(ConvoyFormat.VERSION.toByte(), (number shr 8).toByte(), number.toByte())

    private fun context(room: ByteArray, slot: Int) = "kudari convoy car".toByteArray() + header() + room + slot.toByte()

    companion object {
        private const val HEADER_BYTES = 3

        fun first() = ConvoyKey(1, ConvoyCrypto.randomBytes(ConvoyCrypto.KEY_BYTES))

        /** Which key [message] was locked with, or null when this version can't read it. */
        fun numberOf(message: ByteArray): Int? =
            if (message.size < HEADER_BYTES || message[0].toInt() != ConvoyFormat.VERSION) null
            else (message[1].toInt() and 0xFF shl 8) or (message[2].toInt() and 0xFF)
    }
}

/**
 * The lock between the host and one guest, for asking for the convoy's key and handing it over.
 * Working it out takes a private key from one of the two phones and the secret in the QR code.
 */
internal class ConvoyHandshake private constructor(
    val guestPoint: ByteArray,
    private val toHost: ByteArray,
    private val toGuest: ByteArray
) {
    /** What a guest sends to be let in, and again whenever it misses the newest key. */
    fun ask(car: ConvoyCar): ByteArray =
        byteArrayOf(ConvoyFormat.VERSION.toByte(), ASK) + guestPoint +
            ConvoyCrypto.seal(toHost, byteArrayOf(ASK), ConvoyFormat.encode(ConvoyCar(car.name, car.carKey)))

    /** Who is asking, or null when they don't have the right code. */
    fun readAsk(message: ByteArray): ConvoyCar? {
        if (guestPointOf(message)?.contentEquals(guestPoint) != true) return null
        return ConvoyCrypto.open(toHost, byteArrayOf(ASK), message.copyOfRange(ASK_BYTES, message.size))?.let(ConvoyFormat::decode)
    }

    fun handOver(key: ConvoyKey): ByteArray =
        byteArrayOf(ConvoyFormat.VERSION.toByte(), KEY) +
            ConvoyCrypto.seal(toGuest, byteArrayOf(KEY), byteArrayOf((key.number shr 8).toByte(), key.number.toByte()) + key.bytes)

    fun readKey(message: ByteArray): ConvoyKey? {
        if (message.size < 2 || message[0].toInt() != ConvoyFormat.VERSION || message[1] != KEY) return null
        val content = ConvoyCrypto.open(toGuest, byteArrayOf(KEY), message.copyOfRange(2, message.size)) ?: return null
        if (content.size != 2 + ConvoyCrypto.KEY_BYTES) return null
        return ConvoyKey((content[0].toInt() and 0xFF shl 8) or (content[1].toInt() and 0xFF), content.copyOfRange(2, content.size))
    }

    companion object {
        private const val ASK: Byte = 1
        private const val KEY: Byte = 2
        private const val ASK_BYTES = 2 + ConvoyCrypto.POINT_BYTES

        fun guestPointOf(message: ByteArray): ByteArray? =
            if (message.size < ASK_BYTES || message[0].toInt() != ConvoyFormat.VERSION || message[1] != ASK) null
            else message.copyOfRange(2, ASK_BYTES)

        /** On the guest's phone. Null when the code holds no real key. */
        fun asGuest(invite: ConvoyInvite, mine: ConvoyCrypto.Pair): ConvoyHandshake? =
            mine.agree(invite.hostPoint)?.let { of(it, invite, mine.point) }

        /** On the host's phone, for the guest who sent [guestPoint]. */
        fun asHost(invite: ConvoyInvite, mine: ConvoyCrypto.Pair, guestPoint: ByteArray): ConvoyHandshake? =
            mine.agree(guestPoint)?.let { of(it, invite, guestPoint) }

        private fun of(shared: ByteArray, invite: ConvoyInvite, guestPoint: ByteArray): ConvoyHandshake {
            fun key(direction: String) = ConvoyCrypto.deriveKey(
                shared, invite.secret, "kudari convoy $direction".toByteArray() + invite.room + invite.hostPoint + guestPoint
            )
            return ConvoyHandshake(guestPoint, key("to host"), key("to guest"))
        }
    }
}
