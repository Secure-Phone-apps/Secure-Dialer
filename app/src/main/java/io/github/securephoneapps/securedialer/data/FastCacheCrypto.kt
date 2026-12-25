/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.data

import android.content.Context
import io.github.securephoneapps.securedialer.util.DebugLog
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Lightweight AES-256-GCM envelope helper for direct-boot fast-load disk caches
 * (`CallLogCache` and `ContactCache`).
 *
 * Envelope format: [4-byte magic "SD01"][1-byte IV length (12)][12-byte IV][ciphertext + 16-byte tag].
 * - On real devices: derives the 256-bit key from [DatabaseKeyManager] (Android Keystore backed)
 *   and never falls back to plaintext on failure.
 * - Under Robolectric JVM tests (where AndroidKeyStore is unavailable): uses a process-local
 *   ephemeral 256-bit AES key so tests still exercise real AES-GCM round-trips without writing plaintext.
 */
object FastCacheCrypto {
    private const val TAG = "FastCacheCrypto"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val KEY_ALGORITHM = "AES"
    private const val KEY_SIZE_BYTES = 32
    private const val GCM_IV_LENGTH = 12
    private const val GCM_TAG_LENGTH_BITS = 128
    private const val GCM_TAG_LENGTH_BYTES = 16

    private val MAGIC = byteArrayOf('S'.code.toByte(), 'D'.code.toByte(), '0'.code.toByte(), '1'.code.toByte())
    private const val HEADER_SIZE = 4 + 1 + GCM_IV_LENGTH
    private const val MIN_ENVELOPE_SIZE = HEADER_SIZE + GCM_TAG_LENGTH_BYTES

    private val secureRandom = SecureRandom()

    @Volatile
    private var robolectricKey: ByteArray? = null

    fun isEncryptedEnvelope(payload: ByteArray): Boolean {
        return payload.size >= MIN_ENVELOPE_SIZE &&
            payload[0] == MAGIC[0] &&
            payload[1] == MAGIC[1] &&
            payload[2] == MAGIC[2] &&
            payload[3] == MAGIC[3] &&
            (payload[4].toInt() and 0xFF) == GCM_IV_LENGTH
    }

    fun encrypt(context: Context, plaintext: ByteArray): ByteArray? {
        val keyBytes = acquireKeyCopy(context) ?: return null
        return try {
            val iv = ByteArray(GCM_IV_LENGTH)
            secureRandom.nextBytes(iv)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(keyBytes, KEY_ALGORITHM),
                GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
            )
            cipher.updateAAD(MAGIC)
            val ciphertext = cipher.doFinal(plaintext)

            val envelope = ByteArray(HEADER_SIZE + ciphertext.size)
            System.arraycopy(MAGIC, 0, envelope, 0, MAGIC.size)
            envelope[MAGIC.size] = GCM_IV_LENGTH.toByte()
            System.arraycopy(iv, 0, envelope, MAGIC.size + 1, GCM_IV_LENGTH)
            System.arraycopy(ciphertext, 0, envelope, HEADER_SIZE, ciphertext.size)
            envelope
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed encrypting fast cache payload", e)
            null
        } finally {
            keyBytes.fill(0)
        }
    }

    fun decrypt(context: Context, payload: ByteArray): ByteArray? {
        if (!isEncryptedEnvelope(payload)) return null
        val keyBytes = acquireKeyCopy(context) ?: return null
        return try {
            val iv = payload.copyOfRange(MAGIC.size + 1, HEADER_SIZE)
            val ciphertextLen = payload.size - HEADER_SIZE

            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(keyBytes, KEY_ALGORITHM),
                GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
            )
            cipher.updateAAD(MAGIC)
            cipher.doFinal(payload, HEADER_SIZE, ciphertextLen)
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed decrypting fast cache payload", e)
            null
        } finally {
            keyBytes.fill(0)
        }
    }

    private fun acquireKeyCopy(context: Context): ByteArray? {
        if (AppDatabase.isRobolectricEnvironment()) {
            return getOrCreateRobolectricKey().copyOf()
        }
        return try {
            DatabaseKeyManager.getDatabaseKey(context)
        } catch (e: TransientKeystoreException) {
            DebugLog.w(TAG, "Keystore unavailable for fast cache crypto", e)
            null
        } catch (e: Exception) {
            DebugLog.w(TAG, "Unexpected error acquiring fast cache key", e)
            null
        }
    }

    @Synchronized
    private fun getOrCreateRobolectricKey(): ByteArray {
        val existing = robolectricKey
        if (existing != null) return existing
        val generated = ByteArray(KEY_SIZE_BYTES)
        secureRandom.nextBytes(generated)
        robolectricKey = generated
        return generated
    }
}
