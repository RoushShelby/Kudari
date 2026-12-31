package com.kudari.app.data.convoy

import java.math.BigInteger
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECFieldFp
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The locks a convoy uses. Only standard parts that Android 7 and iPhones both have built in:
 * AES-256-GCM, HKDF with SHA-256 (RFC 5869), and key agreement on the P-256 curve.
 */
internal object ConvoyCrypto {
    const val KEY_BYTES = 32
    const val POINT_BYTES = 65
    private const val NONCE_BYTES = 12
    private const val TAG_BYTES = 16

    private val random = SecureRandom()

    fun randomBytes(count: Int): ByteArray = ByteArray(count).also(random::nextBytes)

    /** The nonce, then the locked content. [context] isn't sent, but must be the same to open it. */
    fun seal(key: ByteArray, context: ByteArray, content: ByteArray): ByteArray {
        val nonce = randomBytes(NONCE_BYTES)
        return nonce + cipher(Cipher.ENCRYPT_MODE, key, nonce, context).doFinal(content)
    }

    /** Null when it was locked with another key or context, or changed on the way. */
    fun open(key: ByteArray, context: ByteArray, box: ByteArray): ByteArray? {
        if (box.size < NONCE_BYTES + TAG_BYTES) return null
        return try {
            cipher(Cipher.DECRYPT_MODE, key, box.copyOf(NONCE_BYTES), context).doFinal(box, NONCE_BYTES, box.size - NONCE_BYTES)
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    private fun cipher(mode: Int, key: ByteArray, nonce: ByteArray, context: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            updateAAD(context)
        }

    /** One 32-byte key out of [secret]. A different [info] gives an unrelated key. */
    fun deriveKey(secret: ByteArray, salt: ByteArray, info: ByteArray): ByteArray =
        hmac(hmac(salt, secret), info + 1)

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, "HmacSHA256"))
        doFinal(data)
    }

    /** A pair of keys for one join. The public half goes over as 65 bytes: 4, x, y. */
    class Pair private constructor(private val keys: KeyPair) {
        /** Taken from the key, because asking Android for the curve by name needs Android 8. */
        private val curve: ECParameterSpec = (keys.public as ECPublicKey).params

        val point: ByteArray = (keys.public as ECPublicKey).w.let { byteArrayOf(4) + it.affineX.fixed() + it.affineY.fixed() }

        /** The secret only the two sides can work out, or null when [other] is not a real public key. */
        fun agree(other: ByteArray): ByteArray? {
            val point = readPoint(other, curve) ?: return null
            return try {
                val public = KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(point, curve))
                KeyAgreement.getInstance("ECDH").run {
                    init(keys.private)
                    doPhase(public, true)
                    generateSecret()
                }
            } catch (_: GeneralSecurityException) {
                null
            }
        }

        companion object {
            fun create(): Pair = Pair(
                KeyPairGenerator.getInstance("EC").run {
                    initialize(ECGenParameterSpec("secp256r1"))
                    generateKeyPair()
                }
            )
        }
    }

    /** Checks that the point is on the curve, because one that isn't can give a private key away. */
    private fun readPoint(bytes: ByteArray, curve: ECParameterSpec): ECPoint? {
        if (bytes.size != POINT_BYTES || bytes[0].toInt() != 4) return null
        val x = BigInteger(1, bytes.copyOfRange(1, 33))
        val y = BigInteger(1, bytes.copyOfRange(33, 65))
        val p = (curve.curve.field as ECFieldFp).p
        if (x >= p || y >= p) return null
        val right = (x * x * x + curve.curve.a * x + curve.curve.b).mod(p)
        return if ((y * y).mod(p) == right) ECPoint(x, y) else null
    }

    private fun BigInteger.fixed(): ByteArray {
        val bytes = toByteArray()
        return ByteArray(32).also { out ->
            val size = minOf(bytes.size, 32)
            bytes.copyInto(out, 32 - size, bytes.size - size)
        }
    }
}
