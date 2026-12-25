/*
 * Copyright (C) 2026 Secure-Phone-apps
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package io.github.securephoneapps.securedialer.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import io.github.securephoneapps.securedialer.model.extractPhoneDigits
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Tracks SIM selection (SIM 1 vs SIM 2) for placed and logged calls.
 * Ensures consistent SIM attribution across system syncs with automatic
 * minute-boundary bridging and storage pruning.
 */
object SimCallTracker {
    private const val TAG = "SimCallTracker"
    private const val PREFS_NAME = "dialer_sim_tracker_prefs"
    private const val MAX_RETENTION_MS = 48 * 60 * 60 * 1000L // 48-hour retention prevents unbounded XML disk growth
    private val HEX_CHARS = "0123456789abcdef".toCharArray()
    private val memoryCache = ConcurrentHashMap<String, Int>()
    private val threadLocalSha256 = object : ThreadLocal<MessageDigest?>() {
        override fun initialValue(): MessageDigest? = try {
            MessageDigest.getInstance("SHA-256")
        } catch (e: Exception) {
            DebugLog.w(TAG, "SHA-256 unavailable for ThreadLocal digest", e)
            null
        }
    }

    private fun hashNumber(number: String): String {
        return try {
            val digest = threadLocalSha256.get() ?: MessageDigest.getInstance("SHA-256")
            digest.reset()
            val hashBytes = digest.digest(number.toByteArray(Charsets.UTF_8))
            val hexChars = CharArray(hashBytes.size * 2)
            for (i in hashBytes.indices) {
                val v = hashBytes[i].toInt() and 0xFF
                hexChars[i * 2] = HEX_CHARS[v ushr 4]
                hexChars[i * 2 + 1] = HEX_CHARS[v and 0x0F]
            }
            String(hexChars)
        } catch (e: Exception) {
            DebugLog.w(TAG, "SHA-256 hashing failed; falling back to hashCode", e)
            number.hashCode().toString()
        }
    }

    private val simTimeCache = ConcurrentHashMap<Long, Int>()
    @Volatile
    private var isSimTimeCachePrimed = false

    fun recordOutgoingCall(context: Context, number: String, simSlot: Int, timestampMs: Long = System.currentTimeMillis()) {
        val clean = extractPhoneDigits(number)
        val minuteBucket = timestampMs / 60000L

        if (clean.isNotEmpty()) {
            if (memoryCache.size > 150) memoryCache.clear()
            memoryCache["${clean}_$minuteBucket"] = simSlot
        }
        simTimeCache[timestampMs] = simSlot

        try {
            val prefs = DirectBootPrefs.getPrefs(context, PREFS_NAME)
            prefs.edit {
                if (clean.isNotEmpty()) {
                    val hashed = hashNumber(clean)
                    putInt("sim_${hashed}_$minuteBucket", simSlot)
                }
                putInt("sim_time_$timestampMs", simSlot)
                putLong("sim_ts_$timestampMs", timestampMs)

                // AUTO-PRUNE: Periodically cleans up keys older than 48 hours to keep XML < 10KB
                val allEntries = prefs.all
                if (allEntries.size > 80) {
                    val cutoff = System.currentTimeMillis() - MAX_RETENTION_MS
                    for ((key, value) in allEntries) {
                        if (key.startsWith("sim_ts_") && (value as? Long ?: 0L) < cutoff) {
                            val ts = key.removePrefix("sim_ts_")
                            remove(key)
                            remove("sim_time_$ts")
                            ts.toLongOrNull()?.let { simTimeCache.remove(it) }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed persisting outgoing SIM slot mapping", e)
        }
    }

    private fun primeSimTimeCacheIfNecessary(prefs: android.content.SharedPreferences) {
        if (!isSimTimeCachePrimed) {
            try {
                val allEntries = prefs.all
                for ((key, value) in allEntries) {
                    if (key.startsWith("sim_time_") && value is Int && value in 1..2) {
                        val ts = key.removePrefix("sim_time_").toLongOrNull()
                        if (ts != null) {
                            simTimeCache[ts] = value
                        }
                    }
                }
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed priming SIM timestamp cache", e)
            }
            isSimTimeCachePrimed = true
        }
    }

    fun getSimSlotForCall(context: Context, number: String, timestampMs: Long): Int? {
        if (timestampMs > 0L && abs(System.currentTimeMillis() - timestampMs) > MAX_RETENTION_MS) {
            return null
        }
        val clean = extractPhoneDigits(number)
        val minuteBucket = timestampMs / 60000L

        // FIXED: Check current minute and adjacent +/- 1 minute buckets to eliminate network setup latency desyncs
        val candidateBuckets = listOf(minuteBucket, minuteBucket - 1, minuteBucket + 1)

        // 1. Check in-memory cache
        if (clean.isNotEmpty()) {
            for (bucket in candidateBuckets) {
                memoryCache["${clean}_$bucket"]?.let { return it }
            }
        }

        // 2. Fast check memory timestamp cache (within 15 seconds)
        simTimeCache[timestampMs]?.let { return it }
        for ((recordedTs, slot) in simTimeCache) {
            if (abs(recordedTs - timestampMs) <= 15000L) {
                return slot
            }
        }

        // 3. Check SharedPreferences if not found in memory
        try {
            val prefs = DirectBootPrefs.getPrefs(context, PREFS_NAME)
            primeSimTimeCacheIfNecessary(prefs)

            if (clean.isNotEmpty()) {
                val hashed = hashNumber(clean)
                for (bucket in candidateBuckets) {
                    val direct = prefs.getInt("sim_${hashed}_$bucket", 0)
                    if (direct in 1..2) {
                        memoryCache["${clean}_$minuteBucket"] = direct
                        return direct
                    }
                    val legacyDirect = prefs.getInt("sim_${clean}_$bucket", 0)
                    if (legacyDirect in 1..2) {
                        memoryCache["${clean}_$minuteBucket"] = legacyDirect
                        return legacyDirect
                    }
                }
            }

            // Check exact or near timestamp from primed cache
            simTimeCache[timestampMs]?.let { return it }
            for ((recordedTs, slot) in simTimeCache) {
                if (abs(recordedTs - timestampMs) <= 15000L) {
                    return slot
                }
            }
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed reading SIM slot mapping from prefs", e)
        }

        return null
    }

    fun isMultiSimActive(context: Context): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return false
        }
        return try {
            val subManager = context.applicationContext.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            val count = (subManager?.activeSubscriptionInfoList ?: emptyList()).size
            count > 1
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed querying active SIM subscriptions", e)
            false
        }
    }
}