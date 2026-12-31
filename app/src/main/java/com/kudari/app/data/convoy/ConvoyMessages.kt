package com.kudari.app.data.convoy

import com.kudari.app.data.garage.Base45
import com.kudari.app.data.garage.FriendCard
import com.kudari.app.data.garage.FriendCardCode
import java.io.ByteArrayOutputStream
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** Where a car is. [heading] is in degrees, or null when it isn't known, such as while parked. */
data class ConvoyPlace(val latitude: Double, val longitude: Double, val heading: Int? = null)

/** A place everyone goes to: the destination, or where to wait for each other. */
data class ConvoyStop(val latitude: Double, val longitude: Double, val name: String)

/**
 * All a car tells the others. It always says everything, so the newest message alone is enough and
 * nothing is lost in a dead zone. There is no speed in it on purpose.
 */
data class ConvoyCar(
    val name: String,
    /** The preset picture of their Garage car, or empty. */
    val carKey: String = "",
    /** Null until the driver agrees to share it. */
    val place: ConvoyPlace? = null,
    val parked: Boolean = false,
    val needsStop: Boolean = false,
    /** Only taken from the driver who started the convoy. */
    val destination: ConvoyStop? = null,
    val regroup: ConvoyStop? = null
)

/**
 * The QR code that friends scan to join. It is no use once joining has closed: it has no key to the
 * convoy in it, only what a phone needs to ask the host's phone for one.
 */
class ConvoyInvite(
    /** Which convoy, as the relay knows it. Random. */
    val room: ByteArray,
    /** Shows the host that whoever asks has seen the code. */
    val secret: ByteArray,
    /** The host's public key, so nobody in between can pass for the host. */
    val hostPoint: ByteArray
) {
    fun toText(): String =
        FriendCardCode.PREFIX + Base45.encode(byteArrayOf(FriendCardCode.FORMAT.toByte(), KIND.toByte()) + room + secret + hostPoint)

    companion object {
        /** 4 is for friend crews. Not final: the iPhone app has to use the same number. Kudari 1.5.0 asks to be updated when it sees it. */
        const val KIND = 5
        const val ROOM_BYTES = 16
        const val SECRET_BYTES = 16

        /** The invite in a scanned code, or null when it is something else. */
        fun fromText(text: String): ConvoyInvite? {
            if (!text.startsWith(FriendCardCode.PREFIX)) return null
            val bytes = Base45.decode(text.substring(FriendCardCode.PREFIX.length)) ?: return null
            if (bytes.size != 2 + ROOM_BYTES + SECRET_BYTES + ConvoyCrypto.POINT_BYTES) return null
            if (bytes[0].toInt() != FriendCardCode.FORMAT || bytes[1].toInt() != KIND) return null
            val secretAt = 2 + ROOM_BYTES
            val pointAt = secretAt + SECRET_BYTES
            return ConvoyInvite(
                bytes.copyOfRange(2, secretAt),
                bytes.copyOfRange(secretAt, pointAt),
                bytes.copyOfRange(pointAt, bytes.size)
            )
        }
    }
}

/**
 * The bytes inside the locked messages: fields, each a tag, a two-byte length and a value. Unknown
 * tags are skipped, so later versions can say more.
 */
internal object ConvoyFormat {
    const val VERSION = 1

    private const val TAG_NAME = 1
    private const val TAG_CAR = 2
    private const val TAG_PLACE = 3
    private const val TAG_PARKED = 4
    private const val TAG_NEEDS_STOP = 5
    private const val TAG_DESTINATION = 6
    private const val TAG_REGROUP = 7

    private const val MAX_CAR = 32
    private const val MAX_STOP = 40

    /** About a meter. */
    private const val UNITS_PER_DEGREE = 100_000.0
    private const val NO_HEADING = 0xFFFF

    fun encode(car: ConvoyCar): ByteArray = ByteArrayOutputStream().apply {
        text(TAG_NAME, FriendCard.cleanDriver(car.name))
        text(TAG_CAR, car.carKey.take(MAX_CAR))
        car.place?.let { place ->
            field(TAG_PLACE, ByteBuffer.allocate(10).point(place.latitude, place.longitude)
                .putShort((place.heading?.mod(360) ?: NO_HEADING).toShort()).array())
        }
        if (car.parked) field(TAG_PARKED, ByteArray(0))
        if (car.needsStop) field(TAG_NEEDS_STOP, ByteArray(0))
        car.destination?.let { stop(TAG_DESTINATION, it) }
        car.regroup?.let { stop(TAG_REGROUP, it) }
    }.toByteArray()

    /** Null when it makes no sense. What a friend's phone sent is never trusted. */
    fun decode(bytes: ByteArray): ConvoyCar? {
        var car = ConvoyCar("")
        val all = ByteBuffer.wrap(bytes)
        try {
            while (all.hasRemaining()) {
                val tag = all.get().toInt() and 0xFF
                val length = all.short.toInt() and 0xFFFF
                if (length > all.remaining()) return null
                val value = ByteBuffer.wrap(ByteArray(length).also { all.get(it) })
                car = when (tag) {
                    TAG_NAME -> car.copy(name = FriendCard.cleanDriver(value.text()))
                    TAG_CAR -> car.copy(carKey = value.text().take(MAX_CAR))
                    TAG_PLACE -> {
                        val (latitude, longitude) = value.point() ?: return null
                        val heading = value.short.toInt() and 0xFFFF
                        car.copy(place = ConvoyPlace(latitude, longitude, heading.takeIf { it < 360 }))
                    }
                    TAG_PARKED -> car.copy(parked = true)
                    TAG_NEEDS_STOP -> car.copy(needsStop = true)
                    TAG_DESTINATION -> car.copy(destination = value.stop() ?: return null)
                    TAG_REGROUP -> car.copy(regroup = value.stop() ?: return null)
                    else -> car
                }
            }
        } catch (_: BufferUnderflowException) {
            return null
        }
        return car
    }

    private fun ByteArrayOutputStream.field(tag: Int, value: ByteArray) {
        write(tag)
        write(value.size shr 8)
        write(value.size)
        write(value, 0, value.size)
    }

    private fun ByteArrayOutputStream.text(tag: Int, value: String) {
        if (value.isNotEmpty()) field(tag, value.toByteArray(Charsets.UTF_8))
    }

    private fun ByteArrayOutputStream.stop(tag: Int, stop: ConvoyStop) {
        val name = cleanStop(stop.name).toByteArray(Charsets.UTF_8)
        field(tag, ByteBuffer.allocate(8 + name.size).point(stop.latitude, stop.longitude).put(name).array())
    }

    private fun ByteBuffer.stop(): ConvoyStop? {
        val (latitude, longitude) = point() ?: return null
        return ConvoyStop(latitude, longitude, cleanStop(text()))
    }

    private fun cleanStop(raw: String): String = raw.replace(Regex("[<>\\p{Cntrl}]"), " ").trim().take(MAX_STOP)

    private fun ByteBuffer.point(latitude: Double, longitude: Double): ByteBuffer =
        putInt((latitude * UNITS_PER_DEGREE).roundToInt()).putInt((longitude * UNITS_PER_DEGREE).roundToInt())

    private fun ByteBuffer.point(): Pair<Double, Double>? {
        val latitude = int / UNITS_PER_DEGREE
        val longitude = int / UNITS_PER_DEGREE
        return if (latitude in -90.0..90.0 && longitude in -180.0..180.0) latitude to longitude else null
    }

    private fun ByteBuffer.text(): String = String(ByteArray(remaining()).also { get(it) }, Charsets.UTF_8)
}
