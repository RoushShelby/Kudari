package com.kudari.app.data.garage

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Random
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * The short code one driver reads out so a friend nearby can add them. It is random every time,
 * works once and only for [LIFETIME_MS]. It carries nothing itself: it lets two phones find each
 * other and prove that they were given the same code, and then the cards are swapped directly.
 */
object SwapCode {
    /** No 0, 1, I, L or O, which look or sound alike. */
    const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
    const val LENGTH = 6
    const val LIFETIME_MS = 10 * 60_000L

    /** Wrong tries before a code stops working. */
    const val MAX_WRONG = 5

    fun create(random: Random = SecureRandom()): String =
        String(CharArray(LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] })

    /** `ABC-DEF`, easier to read out. */
    fun show(code: String): String = code.chunked(LENGTH / 2).joinToString("-")

    /** The code in what was typed, or null while it isn't a whole one. */
    fun typed(raw: String): String? =
        raw.uppercase(java.util.Locale.US).filter { it.isLetterOrDigit() }
            .takeIf { it.length == LENGTH && it.all { c -> c in ALPHABET } }
}

/** What both phones work out from the code. It never leaves the phone. */
class SwapKey private constructor(private val bytes: ByteArray) {
    private fun sign(label: String, data: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(bytes, "HmacSHA256"))
        update(label.toByteArray(Charsets.US_ASCII))
        doFinal(data)
    }

    /** Lets a friend's phone skip nearly all other phones, without giving the code away. */
    internal val hint: Byte get() = sign("hint", ByteArray(0))[0]

    /**
     * Shows that this side knows the code. It covers the connection's own [token], so it is
     * worthless on any other connection.
     */
    internal fun proof(side: SwapSide, token: ByteArray): ByteArray = sign(side.name, token)

    companion object {
        // Slow on purpose, so codes can't be tried quickly from a recording.
        private const val ROUNDS = 20_000

        fun of(code: String, salt: ByteArray): SwapKey {
            val spec = PBEKeySpec(code.toCharArray(), salt, ROUNDS, 256)
            // The SHA-256 kind needs Android 8.
            return SwapKey(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded)
        }
    }
}

/** The name a phone goes by while its code works: a random salt and a hint, nothing about the driver. */
class SwapBeacon(val salt: ByteArray, val hint: Byte) {
    fun matches(key: SwapKey): Boolean = key.hint == hint

    fun toName(): String = PREFIX + (salt + hint).joinToString("") { "%02x".format(java.util.Locale.US, it.toInt() and 0xFF) }

    companion object {
        private const val PREFIX = "K1"
        private const val SALT_BYTES = 8

        fun newSalt(random: Random = SecureRandom()): ByteArray = ByteArray(SALT_BYTES).also(random::nextBytes)

        fun fromName(name: String): SwapBeacon? {
            if (!Regex("$PREFIX[0-9a-f]{${(SALT_BYTES + 1) * 2}}").matches(name)) return null
            val bytes = name.removePrefix(PREFIX).chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            return SwapBeacon(bytes.copyOf(SALT_BYTES), bytes.last())
        }
    }
}

/** [HOST] made the code, [GUEST] typed it in. */
enum class SwapSide { HOST, GUEST }

/**
 * One swap over one connection. The guest proves it knows the code, then the host does and sends
 * its card, then the guest sends its own. Nothing about either driver is sent before the proof.
 * Cards travel as the same text that QR codes carry, so they are read with the same care.
 */
class SwapSession(
    private val side: SwapSide,
    private val key: SwapKey,
    private val token: ByteArray,
    private val myCard: List<String>
) {
    /** What to do after a message. [card] is the friend's, whole; it is empty when they have no car. */
    class Step(
        val send: List<ByteArray> = emptyList(),
        val card: List<String>? = null,
        val finished: Boolean = false,
        val problem: Problem? = null
    )

    enum class Problem { WRONG_CODE, BAD_MESSAGE }

    private enum class Wait { PROOF, CARD, DONE, NOTHING }

    private var waiting = Wait.PROOF
    private val lines = mutableListOf<String>()
    private var received = 0

    /** The first messages, right after connecting. */
    fun start(): List<ByteArray> =
        if (side == SwapSide.GUEST) listOf(message(PROOF, key.proof(side, token))) else emptyList()

    fun receive(bytes: ByteArray): Step {
        val kind = bytes.firstOrNull()?.toInt()
        val content = bytes.drop(1).toByteArray()
        return when {
            waiting == Wait.PROOF && kind == PROOF -> {
                val other = if (side == SwapSide.HOST) SwapSide.GUEST else SwapSide.HOST
                if (!MessageDigest.isEqual(content, key.proof(other, token))) return fail(Problem.WRONG_CODE)
                waiting = Wait.CARD
                if (side == SwapSide.HOST) Step(listOf(message(PROOF, key.proof(side, token))) + cardMessages()) else Step()
            }
            waiting == Wait.CARD && (kind == CARD_PART || kind == CARD_END) -> {
                if (content.isNotEmpty()) lines += String(content, Charsets.US_ASCII).split('\n')
                received += content.size
                if (lines.size > MAX_LINES || received > MAX_BYTES) return fail(Problem.BAD_MESSAGE)
                if (kind == CARD_PART) return Step()
                val card = lines.toList()
                if (side == SwapSide.HOST) {
                    waiting = Wait.NOTHING
                    Step(listOf(message(DONE)), card, finished = true)
                } else {
                    waiting = Wait.DONE
                    Step(cardMessages(), card)
                }
            }
            waiting == Wait.DONE && kind == DONE -> {
                waiting = Wait.NOTHING
                Step(finished = true)
            }
            waiting == Wait.NOTHING -> Step()
            else -> fail(Problem.BAD_MESSAGE)
        }
    }

    private fun fail(problem: Problem): Step {
        waiting = Wait.NOTHING
        return Step(problem = problem)
    }

    /** Split up, because one message between phones holds at most 32 KB. */
    private fun cardMessages(): List<ByteArray> {
        val parts = mutableListOf(mutableListOf<String>())
        var size = 0
        for (line in myCard) {
            if (size > 0 && size + line.length > MESSAGE_BYTES) {
                parts += mutableListOf<String>()
                size = 0
            }
            parts.last() += line
            size += line.length + 1
        }
        return parts.mapIndexed { i, part ->
            message(if (i == parts.lastIndex) CARD_END else CARD_PART, part.joinToString("\n").toByteArray(Charsets.US_ASCII))
        }
    }

    private fun message(kind: Int, content: ByteArray = ByteArray(0)): ByteArray =
        ByteArrayOutputStream().apply {
            write(kind)
            write(content)
        }.toByteArray()

    private companion object {
        const val PROOF = 1
        const val CARD_PART = 2
        const val CARD_END = 3
        const val DONE = 4
        const val MESSAGE_BYTES = 24_000
        const val MAX_LINES = 150

        /** Room for the largest card: both pictures, as text that is half as long again. */
        const val MAX_BYTES = 300_000
    }
}
