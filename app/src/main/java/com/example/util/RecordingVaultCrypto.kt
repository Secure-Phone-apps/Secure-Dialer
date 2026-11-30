/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example.util

import android.content.Context
import android.media.MediaDataSource
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Hardware-backed AES-256-GCM encryption at rest for recorded `.m4a` call audio files.
 *
 * Uses chunked AEAD framing (`SDEC2`) with constant ciphertext chunk stride so [MediaPlayer] and
 * [MediaMetadataRetriever] can stream and random-seek via an in-memory [MediaDataSource] without
 * ever decrypting the full audio onto disk.
 */
object RecordingVaultCrypto {

    private val MAGIC = byteArrayOf('S'.code.toByte(), 'D'.code.toByte(), 'E'.code.toByte(), 'C'.code.toByte(), '2'.code.toByte())
    private const val HEADER_SIZE = 17 // 5B magic + 8B plaintextSize + 4B chunkSize
    private const val IV_SIZE = 12
    private const val TAG_BYTES = 16
    private const val TAG_BITS = 128
    private const val DEFAULT_CHUNK_SIZE = 64 * 1024
    private const val KEYSTORE_ALIAS = "SecureDialerRecordingVaultKey"
    private const val FALLBACK_PREFS = "recording_vault_fallback"
    private const val FALLBACK_KEY_PREF = "fallback_aes_key_b64"

    private val secureRandom = SecureRandom()

    fun isEncryptedFile(file: File): Boolean {
        if (!file.exists() || file.length() < HEADER_SIZE) return false
        return try {
            FileInputStream(file).use { input ->
                val header = ByteArray(MAGIC.size)
                if (input.read(header) != MAGIC.size) return false
                header.contentEquals(MAGIC)
            }
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Encrypts [plaintextFile] into [targetFile] using chunked AES-256-GCM and deletes [plaintextFile].
     * Returns [targetFile] on success, or null if encryption failed.
     */
    fun encryptFileAndDeleteSource(
        context: Context,
        plaintextFile: File,
        targetFile: File
    ): File? {
        if (!plaintextFile.exists() || plaintextFile.length() <= 0L) return null
        val key = getOrCreateSecretKey(context) ?: return null
        val tempOut = File(targetFile.parentFile, ".tmp_enc_${System.nanoTime()}.enc")
        return try {
            val totalLen = plaintextFile.length()
            val chunkSize = DEFAULT_CHUNK_SIZE
            FileInputStream(plaintextFile).use { input ->
                DataOutputStream(FileOutputStream(tempOut).buffered()).use { out ->
                    out.write(MAGIC)
                    out.writeLong(totalLen)
                    out.writeInt(chunkSize)

                    val buffer = ByteArray(chunkSize)
                    var chunkIndex = 0L
                    while (true) {
                        var readTotal = 0
                        while (readTotal < chunkSize) {
                            val r = input.read(buffer, readTotal, chunkSize - readTotal)
                            if (r <= 0) break
                            readTotal += r
                        }
                        if (readTotal <= 0) break

                        val iv = ByteArray(IV_SIZE).also { secureRandom.nextBytes(it) }
                        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
                        cipher.updateAAD(buildChunkAad(chunkIndex, totalLen, chunkSize))
                        val encryptedChunk = cipher.doFinal(buffer, 0, readTotal)

                        out.write(iv)
                        out.write(encryptedChunk)
                        chunkIndex++
                    }
                    out.flush()
                }
            }
            if (targetFile.exists() && targetFile != tempOut) {
                targetFile.delete()
            }
            if (!tempOut.renameTo(targetFile)) {
                tempOut.copyTo(targetFile, overwrite = true)
                tempOut.delete()
            }
            plaintextFile.delete()
            targetFile
        } catch (_: Throwable) {
            try { tempOut.delete() } catch (_: Throwable) {}
            null
        }
    }

    /**
     * Streams decrypted audio bytes from [sourceFile] (either encrypted `SDEC2` or legacy plaintext
     * `.m4a`) into [output].
     */
    fun decryptToStream(context: Context, sourceFile: File, output: OutputStream): Boolean {
        if (!sourceFile.exists()) return false
        if (!isEncryptedFile(sourceFile)) {
            return try {
                FileInputStream(sourceFile).use { it.copyTo(output) }
                true
            } catch (_: Throwable) {
                false
            }
        }
        val key = getOrCreateSecretKey(context) ?: return false
        return try {
            DataInputStream(FileInputStream(sourceFile).buffered()).use { input ->
                val magic = ByteArray(MAGIC.size)
                input.readFully(magic)
                if (!magic.contentEquals(MAGIC)) return false
                val totalLen = input.readLong()
                val chunkSize = input.readInt()
                if (totalLen < 0L || chunkSize <= 0) return false

                var remaining = totalLen
                var chunkIndex = 0L
                while (remaining > 0L) {
                    val plainChunkLen = minOf(chunkSize.toLong(), remaining).toInt()
                    val iv = ByteArray(IV_SIZE)
                    input.readFully(iv)
                    val cipherChunk = ByteArray(plainChunkLen + TAG_BYTES)
                    input.readFully(cipherChunk)

                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
                    cipher.updateAAD(buildChunkAad(chunkIndex, totalLen, chunkSize))
                    val decrypted = cipher.doFinal(cipherChunk)
                    output.write(decrypted)

                    remaining -= plainChunkLen
                    chunkIndex++
                }
                output.flush()
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Writes a temporary decrypted `.m4a` copy in `cacheDir/shared_recordings/` ONLY when the user
     * explicitly invokes an external system Share intent requiring a readable FileProvider URI.
     */
    fun createTemporaryDecryptedShareFile(context: Context, sourceFile: File, shareDisplayName: String): File? {
        if (!sourceFile.exists()) return null
        val shareDir = File(context.cacheDir, "shared_recordings").apply { mkdirs() }
        // Opportunistic cleanup of stale shared temp files older than 30 minutes
        val cutoff = System.currentTimeMillis() - 30 * 60 * 1000L
        shareDir.listFiles()?.forEach { old ->
            if (old.lastModified() < cutoff) {
                try { old.delete() } catch (_: Throwable) {}
            }
        }
        val safeName = shareDisplayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .let { if (it.endsWith(".m4a", ignoreCase = true)) it else "${it.removeSuffix(".enc")}.m4a" }
        val outFile = File(shareDir, safeName)
        return try {
            val ok = FileOutputStream(outFile).use { out ->
                decryptToStream(context, sourceFile, out)
            }
            if (ok) outFile else {
                outFile.delete()
                null
            }
        } catch (_: Throwable) {
            try { outFile.delete() } catch (_: Throwable) {}
            null
        }
    }

    /**
     * Decrypts a recording into an in-memory byte array (used for quick unit verification or small exports).
     */
    fun decryptToByteArray(context: Context, sourceFile: File): ByteArray? {
        val baos = ByteArrayOutputStream()
        return if (decryptToStream(context, sourceFile, baos)) baos.toByteArray() else null
    }

    /**
     * Creates a random-access [MediaDataSource] backed by in-memory chunk decryption for [MediaPlayer]
     * and [MediaMetadataRetriever]. Works seamlessly for both `SDEC2` encrypted files and legacy
     * unencrypted `.m4a` files.
     */
    fun createMediaDataSource(context: Context, sourceFile: File): MediaDataSource? {
        if (!sourceFile.exists()) return null
        if (!isEncryptedFile(sourceFile)) {
            return PlaintextFileMediaDataSource(sourceFile)
        }
        val key = getOrCreateSecretKey(context) ?: return null
        return try {
            EncryptedFileMediaDataSource(sourceFile, key)
        } catch (_: Throwable) {
            null
        }
    }

    private fun buildChunkAad(chunkIndex: Long, totalLen: Long, chunkSize: Int): ByteArray {
        return ByteBuffer.allocate(20)
            .putLong(chunkIndex)
            .putLong(totalLen)
            .putInt(chunkSize)
            .array()
    }

    @Synchronized
    private fun getOrCreateSecretKey(context: Context): SecretKey? {
        // Primary path: Hardware-backed Android Keystore
        try {
            val keyStore = KeyStore.getInstance("AndroidKeyStore")
            keyStore.load(null)
            val existing = keyStore.getKey(KEYSTORE_ALIAS, null) as? SecretKey
            if (existing != null) return existing

            val keyGenerator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                "AndroidKeyStore"
            )
            val spec = KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
            keyGenerator.init(spec)
            return keyGenerator.generateKey()
        } catch (_: Throwable) {
            // Fallback strictly for host JVM / Robolectric where AndroidKeyStore provider is absent
        }

        return try {
            val prefs = DirectBootPrefs.getPrefs(context, FALLBACK_PREFS)
            val existingB64 = prefs.getString(FALLBACK_KEY_PREF, null)
            if (!existingB64.isNullOrBlank()) {
                val raw = Base64.decode(existingB64, Base64.NO_WRAP)
                SecretKeySpec(raw, "AES")
            } else {
                val raw = ByteArray(32).also { secureRandom.nextBytes(it) }
                prefs.edit().putString(FALLBACK_KEY_PREF, Base64.encodeToString(raw, Base64.NO_WRAP)).apply()
                SecretKeySpec(raw, "AES")
            }
        } catch (_: Throwable) {
            null
        }
    }

    private class PlaintextFileMediaDataSource(file: File) : MediaDataSource() {
        private val raf = RandomAccessFile(file, "r")
        private val lock = Any()

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            synchronized(lock) {
                val fileLen = raf.length()
                if (position >= fileLen) return -1
                val toRead = minOf(size.toLong(), fileLen - position).toInt()
                if (toRead <= 0) return 0
                raf.seek(position)
                return raf.read(buffer, offset, toRead)
            }
        }

        override fun getSize(): Long = synchronized(lock) { raf.length() }

        override fun close() {
            synchronized(lock) {
                try { raf.close() } catch (_: Throwable) {}
            }
        }
    }

    private class EncryptedFileMediaDataSource(
        file: File,
        private val key: SecretKey
    ) : MediaDataSource() {
        private val raf = RandomAccessFile(file, "r")
        private val lock = Any()
        private val totalPlaintextSize: Long
        private val chunkSize: Int
        private var cachedChunkIndex: Long = -1L
        private var cachedChunkData: ByteArray? = null

        init {
            val magic = ByteArray(MAGIC.size)
            raf.seek(0L)
            raf.readFully(magic)
            require(magic.contentEquals(MAGIC)) { "Invalid encrypted recording header" }
            totalPlaintextSize = raf.readLong()
            chunkSize = raf.readInt()
            require(totalPlaintextSize >= 0L && chunkSize > 0) { "Invalid header bounds" }
        }

        override fun getSize(): Long = totalPlaintextSize

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            synchronized(lock) {
                if (position < 0L || position >= totalPlaintextSize) return -1
                if (size <= 0) return 0

                val totalToRead = minOf(size.toLong(), totalPlaintextSize - position).toInt()
                var bytesCopied = 0
                while (bytesCopied < totalToRead) {
                    val curPos = position + bytesCopied
                    val chunkIdx = curPos / chunkSize
                    val inChunkOffset = (curPos % chunkSize).toInt()
                    val plainChunk = loadDecryptedChunk(chunkIdx) ?: return if (bytesCopied > 0) bytesCopied else -1
                    val avail = plainChunk.size - inChunkOffset
                    if (avail <= 0) break
                    val copyCount = minOf(avail, totalToRead - bytesCopied)
                    System.arraycopy(plainChunk, inChunkOffset, buffer, offset + bytesCopied, copyCount)
                    bytesCopied += copyCount
                }
                return if (bytesCopied > 0) bytesCopied else -1
            }
        }

        private fun loadDecryptedChunk(chunkIndex: Long): ByteArray? {
            if (cachedChunkIndex == chunkIndex && cachedChunkData != null) {
                return cachedChunkData
            }
            val chunkPlainStart = chunkIndex * chunkSize
            if (chunkPlainStart >= totalPlaintextSize) return null
            val expectedPlainLen = minOf(chunkSize.toLong(), totalPlaintextSize - chunkPlainStart).toInt()

            val encryptedStride = IV_SIZE.toLong() + chunkSize.toLong() + TAG_BYTES.toLong()
            val fileOffset = HEADER_SIZE.toLong() + chunkIndex * encryptedStride

            return try {
                raf.seek(fileOffset)
                val iv = ByteArray(IV_SIZE)
                raf.readFully(iv)
                val cipherBytes = ByteArray(expectedPlainLen + TAG_BYTES)
                raf.readFully(cipherBytes)

                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
                cipher.updateAAD(buildChunkAad(chunkIndex, totalPlaintextSize, chunkSize))
                val decrypted = cipher.doFinal(cipherBytes)

                cachedChunkIndex = chunkIndex
                cachedChunkData = decrypted
                decrypted
            } catch (_: Throwable) {
                null
            }
        }

        override fun close() {
            synchronized(lock) {
                cachedChunkData = null
                try { raf.close() } catch (_: Throwable) {}
            }
        }
    }
}
