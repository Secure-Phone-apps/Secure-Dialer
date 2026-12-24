package io.github.securephoneapps.securedialer.data

import android.annotation.SuppressLint
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.annotation.VisibleForTesting
import androidx.core.content.edit
import io.github.securephoneapps.securedialer.util.StartupTracer
import java.security.InvalidKeyException
import java.security.KeyStore
import java.security.ProviderException
import java.security.SecureRandom
import java.security.UnrecoverableKeyException
import java.util.Arrays
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class TransientKeystoreException(message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)

object DatabaseKeyManager {
    private const val KEY_ALIAS = "DialerDbMasterKey"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val PREFS_NAME = "dialer_secure_device_prefs"
    private const val ENCRYPTED_DB_KEY = "encrypted_db_key"
    private const val GCM_IV = "gcm_iv"
    private const val GCM_TAG_LENGTH = 128

    // In-memory key cache to eliminate 50ms Keystore IPC overhead on every DB query
    @Volatile
    private var cachedKey: ByteArray? = null

    fun hasStoredWrappedKey(context: Context): Boolean {
        val directBootContext = context.createDeviceProtectedStorageContext()
        val prefs = directBootContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(ENCRYPTED_DB_KEY, null) != null &&
            prefs.getString(GCM_IV, null) != null
    }

    internal fun isPermanentKeyInvalidation(error: Throwable, keyExistsInStore: Boolean): Boolean {
        return when (error) {
            is KeyPermanentlyInvalidatedException -> true
            is AEADBadTagException -> keyExistsInStore
            is IllegalArgumentException -> true
            is ProviderException -> false
            else -> false
        }
    }

    @SuppressLint("ApplySharedPref")
    @Synchronized
    fun getDatabaseKey(context: Context): ByteArray {
        val traceStartMs = StartupTracer.beginDatabaseKeyGet()
        var cacheHit = false
        var retried = false
        var outcome = "error"
        try {
            // 1. Fast-path: return cached key if already unlocked in memory
            cachedKey?.let {
                cacheHit = true
                outcome = "cached"
                return it.copyOf()
            }

            // 2. Direct Boot safe context: ensures accessibility across reboots/incoming calls
            val directBootContext = context.createDeviceProtectedStorageContext()

            val prefs = directBootContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val encryptedKeyBase64 = prefs.getString(ENCRYPTED_DB_KEY, null)
            val ivBase64 = prefs.getString(GCM_IV, null)

            val keyStore = try {
                KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            } catch (e: Exception) {
                outcome = "keystore_init_error"
                throw TransientKeystoreException(
                    "Android Keystore temporarily unavailable (${e.javaClass.simpleName})",
                    e
                )
            }

            // 3. Decrypt existing key (with bounded retries on transient Keystore IPC hiccups)
            if (encryptedKeyBase64 != null && ivBase64 != null) {
                var lastError: Exception? = null
                var keyPresent = false

                for (attempt in 0 until 3) {
                    if (attempt > 0) retried = true
                    try {
                        val encryptedKey = Base64.decode(encryptedKeyBase64, Base64.NO_WRAP)
                        val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
                        if (attempt > 0) {
                            keyStore.load(null)
                        }
                        keyPresent = keyStore.containsAlias(KEY_ALIAS)
                        val secretKey = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
                        if (secretKey != null) {
                            keyPresent = true
                            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                            val spec = GCMParameterSpec(GCM_TAG_LENGTH, iv)
                            cipher.init(Cipher.DECRYPT_MODE, secretKey, spec)
                            val decrypted = cipher.doFinal(encryptedKey)

                            cachedKey = decrypted.copyOf()
                            outcome = "decrypted"
                            return decrypted.copyOf()
                    } else {
                        lastError = IllegalStateException(
                            "Keystore entry missing for $KEY_ALIAS (containsAlias=$keyPresent)"
                        )
                        if (attempt < 2) {
                            try {
                                Thread.sleep(50L * (attempt + 1))
                            } catch (_: InterruptedException) {
                                Thread.currentThread().interrupt()
                            }
                        }
                    }
                } catch (e: Exception) {
                    lastError = e
                    if (isPermanentKeyInvalidation(e, keyPresent)) {
                        break
                    }
                    if (attempt < 2) {
                        try {
                            Thread.sleep(50L * (attempt + 1))
                        } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                        }
                    }
                }
            }

            val err = lastError
            if (err == null || !isPermanentKeyInvalidation(err, keyPresent)) {
                // Transient failure (TEE busy, lock transition, Direct Boot not yet ready, transient alias miss):
                // DO NOT delete wrapped key or reset master key! Preserve stored key for recovery.
                outcome = "transient_decrypt_error"
                throw TransientKeystoreException(
                    "Android Keystore temporarily unavailable (${err?.javaClass?.simpleName ?: "Unknown"})",
                    err
                )
            }

            // Only clear wrapped key and invalidated Keystore entry when permanently invalidated
            prefs.edit(commit = true) { remove(ENCRYPTED_DB_KEY).remove(GCM_IV) }
            try {
                if (keyStore.containsAlias(KEY_ALIAS)) {
                    keyStore.deleteEntry(KEY_ALIAS)
                }
            } catch (_: Exception) {}
        } else if (encryptedKeyBase64 != null || ivBase64 != null) {
            // Partial prefs entry missing half the pair; clean broken pair before regeneration
            prefs.edit(commit = true) { remove(ENCRYPTED_DB_KEY).remove(GCM_IV) }
            try {
                if (keyStore.containsAlias(KEY_ALIAS)) {
                    keyStore.deleteEntry(KEY_ALIAS)
                }
            } catch (_: Exception) {}
        }

        // 4. Generate new 256-bit database passphrase
        val secureRandom = SecureRandom()
        val rawDbKey = ByteArray(32)
        secureRandom.nextBytes(rawDbKey)

        var lastGenError: Exception? = null
        for (attempt in 0 until 2) {
            if (attempt > 0) retried = true
            try {
                val secretKey = getOrCreateMasterKey(keyStore)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, secretKey)
                val iv = cipher.iv
                val encryptedKey = cipher.doFinal(rawDbKey)

                prefs.edit(commit = true) {
                    putString(ENCRYPTED_DB_KEY, Base64.encodeToString(encryptedKey, Base64.NO_WRAP))
                    putString(GCM_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
                }

                cachedKey = rawDbKey.copyOf()
                outcome = "generated"
                return rawDbKey.copyOf()
            } catch (e: Exception) {
                lastGenError = e
                val isInvalidOrOrphan = e is KeyPermanentlyInvalidatedException ||
                    e is InvalidKeyException ||
                    e is UnrecoverableKeyException
                if (attempt == 0 && isInvalidOrOrphan) {
                    try {
                        if (keyStore.containsAlias(KEY_ALIAS)) {
                            keyStore.deleteEntry(KEY_ALIAS)
                        }
                    } catch (_: Exception) {}
                    continue
                }
                break
            }
        }
        Arrays.fill(rawDbKey, 0.toByte())
        outcome = "keygen_error"
        throw TransientKeystoreException("Hardware-backed master key generation failed.", lastGenError)
        } finally {
            StartupTracer.endDatabaseKeyGet(traceStartMs, cacheHit, retried, outcome)
        }
    }

    private fun getOrCreateMasterKey(keyStore: KeyStore): SecretKey {
        if (keyStore.containsAlias(KEY_ALIAS)) {
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing
        }

        // Try StrongBox HSM first, fallback to standard TEE if unavailable
        return try {
            generateKey(isStrongBox = true)
        } catch (_: Exception) {
            generateKey(isStrongBox = false)
        }
    }

    private fun generateKey(isStrongBox: Boolean): SecretKey {
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)

        if (isStrongBox) {
            builder.setIsStrongBoxBacked(true)
        }

        keyGenerator.init(builder.build())
        return keyGenerator.generateKey()
    }

    @VisibleForTesting
    internal fun hasCachedKeyForTesting(): Boolean = cachedKey != null

    /**
     * Call this when the app process is being destroyed or the user locks the vault
     */
    @Synchronized
    fun wipeInMemoryKey() {
        cachedKey?.let {
            Arrays.fill(it, 0.toByte())
            cachedKey = null
        }
    }
}