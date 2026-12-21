/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.content.Context
import androidx.annotation.VisibleForTesting
import io.github.securephoneapps.securedialer.data.FastCacheCrypto
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.CallType
import io.github.securephoneapps.securedialer.util.DebugLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Ultra-fast zero-latency in-memory and direct-boot persistent cache for CallRecord recents.
 *
 * Solves the 1-3 second blank/empty recents flash on cold start by:
 * 1. Priming the top recent calls synchronously from a lightweight direct-boot file (< 2ms)
 * 2. Providing immediate non-empty StateFlow initialValues before Room/SQLCipher finishes PBKDF2/schema warmup
 * 3. Prepending incoming/outgoing/missed calls immediately upon disconnect
 */
object CallLogCache {
    private const val CACHE_FILE_NAME = "call_log_fast_cache.json"
    private const val MAX_PERSISTED_RECORDS = 100

    private val diskLock = Any()
    private val diskExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "CallLogCache-IO").apply { isDaemon = true }
    }
    private val pendingSaveFuture = AtomicReference<Future<*>?>(null)
    private val initialized = AtomicBoolean(false)
    private val _snapshotFlow = MutableStateFlow<List<CallRecord>>(emptyList())
    val snapshotFlow: StateFlow<List<CallRecord>> = _snapshotFlow.asStateFlow()

    private val _diskLoadFinishedFlow = MutableStateFlow(false)
    val diskLoadFinishedFlow: StateFlow<Boolean> = _diskLoadFinishedFlow.asStateFlow()

    @Volatile
    private var diskLoadDeferred = kotlinx.coroutines.CompletableDeferred<Unit>()

    @Volatile
    private var isDiskLoaded = false

    fun init(context: Context) {
        if (initialized.compareAndSet(false, true)) {
            try {
                awaitPendingDiskWrites()
                val loaded = loadFromDisk(context.applicationContext ?: context)
                if (loaded.isNotEmpty() && _snapshotFlow.value.isEmpty()) {
                    _snapshotFlow.value = loaded
                }
            } finally {
                isDiskLoaded = true
                _diskLoadFinishedFlow.value = true
                diskLoadDeferred.complete(Unit)
            }
        }
    }

    suspend fun awaitDiskLoad(context: Context) {
        if (!initialized.get()) {
            init(context)
        }
        try {
            diskLoadDeferred.await()
        } catch (_: Throwable) {}
    }

    fun isWarmedUp(): Boolean = isDiskLoaded || _snapshotFlow.value.isNotEmpty()

    fun getSnapshot(): List<CallRecord> = _snapshotFlow.value

    fun clear(context: Context? = null) {
        _snapshotFlow.value = emptyList()
        isDiskLoaded = true
        _diskLoadFinishedFlow.value = true
        diskLoadDeferred.complete(Unit)
        if (context != null) {
            scheduleDeleteFromDisk(context)
        }
    }

    fun update(records: List<CallRecord>, context: Context? = null) {
        if (records.isEmpty()) {
            clear(context)
            return
        }
        _snapshotFlow.value = records
        isDiskLoaded = true
        _diskLoadFinishedFlow.value = true
        diskLoadDeferred.complete(Unit)
        if (context != null) {
            val toSave = if (records.size > MAX_PERSISTED_RECORDS) records.take(MAX_PERSISTED_RECORDS) else records
            scheduleSaveToDisk(context, toSave)
        }
    }

    fun prependRecord(record: CallRecord, context: Context? = null) {
        val current = _snapshotFlow.value
        val filtered = current.filterNot { it.id == record.id && record.id != 0 }
        val updated = ArrayList<CallRecord>(filtered.size + 1).apply {
            add(record)
            addAll(filtered)
        }
        _snapshotFlow.value = updated
        isDiskLoaded = true
        _diskLoadFinishedFlow.value = true
        diskLoadDeferred.complete(Unit)
        if (context != null) {
            val toSave = if (updated.size > MAX_PERSISTED_RECORDS) updated.take(MAX_PERSISTED_RECORDS) else updated
            scheduleSaveToDisk(context, toSave)
        }
    }

    fun removeRecord(recordId: Int, context: Context? = null) {
        val current = _snapshotFlow.value
        val updated = current.filterNot { it.id == recordId }
        _snapshotFlow.value = updated
        if (context != null) {
            val toSave = if (updated.size > MAX_PERSISTED_RECORDS) updated.take(MAX_PERSISTED_RECORDS) else updated
            scheduleSaveToDisk(context, toSave)
        }
    }

    private fun scheduleSaveToDisk(context: Context, records: List<CallRecord>) {
        val appContext = context.applicationContext ?: context
        synchronized(diskLock) {
            val future = diskExecutor.submit {
                saveToDisk(appContext, records)
            }
            pendingSaveFuture.set(future)
        }
    }

    private fun scheduleDeleteFromDisk(context: Context) {
        val appContext = context.applicationContext ?: context
        synchronized(diskLock) {
            val future = diskExecutor.submit {
                deleteFromDisk(appContext)
            }
            pendingSaveFuture.set(future)
        }
    }

    private fun awaitPendingDiskWrites() {
        val future = synchronized(diskLock) { pendingSaveFuture.getAndSet(null) }
        try {
            future?.get()
        } catch (_: Throwable) {
        }
    }

    private fun getCacheFile(context: Context): File {
        val dir = try {
            context.createDeviceProtectedStorageContext().filesDir
        } catch (_: Throwable) {
            context.filesDir
        }
        return File(dir, CACHE_FILE_NAME)
    }

    private fun loadFromDisk(context: Context): List<CallRecord> {
        val file = getCacheFile(context)
        if (!file.exists() || file.length() == 0L) return emptyList()

        var plainBytes: ByteArray? = null
        return try {
            val rawBytes = file.readBytes()
            if (!FastCacheCrypto.isEncryptedEnvelope(rawBytes)) {
                // Purge legacy plaintext cache file immediately; Room will repopulate encrypted
                runCatching { file.delete() }
                return emptyList()
            }
            val decrypted = FastCacheCrypto.decrypt(context, rawBytes) ?: return emptyList()
            plainBytes = decrypted
            val jsonStr = String(decrypted, Charsets.UTF_8)
            val jsonArray = JSONArray(jsonStr)
            val list = ArrayList<CallRecord>(jsonArray.length())
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.optJSONObject(i) ?: continue
                list.add(jsonToCallRecord(obj))
            }
            list
        } catch (e: Throwable) {
            DebugLog.w("CallLogCache", "Failed reading fast disk cache", e)
            emptyList()
        } finally {
            plainBytes?.fill(0)
        }
    }

    private fun saveToDisk(context: Context, records: List<CallRecord>) {
        var tempFile: File? = null
        try {
            val targetFile = getCacheFile(context)
            val parent = targetFile.parentFile
            if (parent != null && !parent.exists()) {
                parent.mkdirs()
            }
            val jsonArray = JSONArray()
            for (record in records) {
                jsonArray.put(callRecordToJson(record))
            }
            val plainBytes = jsonArray.toString().toByteArray(Charsets.UTF_8)
            val encrypted = try {
                FastCacheCrypto.encrypt(context, plainBytes)
            } finally {
                plainBytes.fill(0)
            }
            if (encrypted == null) return

            val staging = File(parent, "$CACHE_FILE_NAME.tmp")
            tempFile = staging
            staging.writeBytes(encrypted)
            if (!staging.renameTo(targetFile)) {
                targetFile.delete()
                if (!staging.renameTo(targetFile)) {
                    runCatching { staging.delete() }
                }
            }
        } catch (e: Throwable) {
            tempFile?.let { runCatching { it.delete() } }
            DebugLog.w("CallLogCache", "Failed writing fast disk cache", e)
        }
    }

    private fun deleteFromDisk(context: Context) {
        try {
            val targetFile = getCacheFile(context)
            val tempFile = File(targetFile.parentFile, "$CACHE_FILE_NAME.tmp")
            if (tempFile.exists()) {
                tempFile.delete()
            }
            if (targetFile.exists()) {
                targetFile.delete()
            }
        } catch (e: Throwable) {
            DebugLog.w("CallLogCache", "Failed deleting fast disk cache", e)
        }
    }

    private fun callRecordToJson(r: CallRecord): JSONObject = JSONObject().apply {
        put("id", r.id)
        put("name", r.name)
        put("number", r.number)
        put("label", r.label)
        put("timestamp", r.timestamp)
        put("type", r.type.name)
        put("avatarText", r.avatarText)
        put("avatarBgValue", r.avatarBgValue)
        put("avatarTextColorValue", r.avatarTextColorValue)
        put("duration", r.duration)
        put("hasVoicemail", r.hasVoicemail)
        put("photoUri", r.photoUri)
        put("timestampMs", r.timestampMs)
        put("isVerified", r.isVerified)
        put("simSlot", r.simSlot)
        put("numberPresentation", r.numberPresentation)
        put("blockReason", r.blockReason)
        put("callScreeningAppName", r.callScreeningAppName)
    }

    private fun jsonToCallRecord(json: JSONObject): CallRecord {
        val typeName = json.optString("type", "INCOMING")
        val callType = try {
            CallType.valueOf(typeName)
        } catch (_: Exception) {
            CallType.INCOMING
        }
        return CallRecord(
            id = json.optInt("id", 0),
            name = json.optString("name", ""),
            number = json.optString("number", ""),
            label = json.optString("label", ""),
            timestamp = json.optString("timestamp", ""),
            type = callType,
            avatarText = json.optString("avatarText", ""),
            avatarBgValue = json.optLong("avatarBgValue", 0L),
            avatarTextColorValue = json.optLong("avatarTextColorValue", 0L),
            duration = json.optLong("duration", 0L),
            hasVoicemail = json.optBoolean("hasVoicemail", false),
            photoUri = json.optString("photoUri", ""),
            timestampMs = json.optLong("timestampMs", 0L),
            isVerified = json.optBoolean("isVerified", false),
            simSlot = json.optInt("simSlot", 1),
            numberPresentation = json.optInt("numberPresentation", 1),
            blockReason = json.optInt("blockReason", 0),
            callScreeningAppName = json.optString("callScreeningAppName", "")
        )
    }

    @VisibleForTesting
    fun awaitDiskPersistenceForTesting() {
        awaitPendingDiskWrites()
    }

    @VisibleForTesting
    fun resetForTesting() {
        awaitPendingDiskWrites()
        _snapshotFlow.value = emptyList()
        isDiskLoaded = false
        _diskLoadFinishedFlow.value = false
        diskLoadDeferred = kotlinx.coroutines.CompletableDeferred()
        initialized.set(false)
    }
}
