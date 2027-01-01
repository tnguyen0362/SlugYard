package com.sluggyard.tv.core.sync.auth

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.experimental.xor
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Locks service keys (TorBox and the like) before they leave the device.
 *
 * The lock is made from the account password, so signing in on any TV opens it, while the stored
 * copy is useless to anyone who only has the database. Each device keeps the derived key in its own
 * Android Keystore; the password itself is never kept.
 */
@OptIn(ExperimentalEncodingApi::class)
object CredentialVault {
    private const val VERSION = "v2"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val ITERATIONS = 210_000

    /** PBKDF2-HMAC-SHA256, one block. Written out because Android 7 does not ship it. */
    fun deriveKey(password: String, userId: String, iterations: Int = ITERATIONS): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(password.encodeToByteArray(), "HmacSHA256"))
        mac.update("slugyard-credential-vault:$userId".encodeToByteArray())
        var round = mac.doFinal(byteArrayOf(0, 0, 0, 1))
        val key = round.copyOf()
        repeat(iterations - 1) {
            round = mac.doFinal(round)
            for (index in key.indices) key[index] = key[index] xor round[index]
        }
        return key
    }

    /** Tells two keys apart without revealing either. */
    fun fingerprint(key: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(key).take(6).joinToString("") { "%02x".format(it) }

    fun encrypt(key: ByteArray, providerId: String, plaintext: String): String {
        val iv = ByteArray(IV_BYTES).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(providerId.encodeToByteArray())
        return "$VERSION:${Base64.encode(iv)}:${Base64.encode(cipher.doFinal(plaintext.encodeToByteArray()))}"
    }

    /** Null when it was locked with another password, or by a version that could not be shared. */
    fun decrypt(key: ByteArray, providerId: String, encoded: String): String? = runCatching {
        val (version, iv, payload) = encoded.split(':').also { require(it.size == 3) }
        require(version == VERSION)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, Base64.decode(iv)))
        cipher.updateAAD(providerId.encodeToByteArray())
        cipher.doFinal(Base64.decode(payload)).decodeToString()
    }.getOrNull()
}
