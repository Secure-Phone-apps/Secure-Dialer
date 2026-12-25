/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract
import androidx.core.content.edit
import androidx.room.withTransaction
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.data.DialerDao
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.CallType
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.extractPhoneDigits
import io.github.securephoneapps.securedialer.model.getInitials
import io.github.securephoneapps.securedialer.ui.theme.AvatarPalette
import io.github.securephoneapps.securedialer.util.DateTimeFormatHelper
import io.github.securephoneapps.securedialer.util.DirectBootPrefs
import io.github.securephoneapps.securedialer.util.SimCallTracker
import io.github.securephoneapps.securedialer.util.StartupTracer
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

internal object DialerSyncCoordinator {

    private const val METADATA_SAMPLE_LIMIT = 10
    private val contactsMutex = Mutex()
    private val callLogMutex = Mutex()

    suspend fun syncContacts(
        repo: DialerRepository,
        context: Context,
        db: AppDatabase,
        dao: DialerDao,
        force: Boolean,
        filterRecentlyDeleted: (List<Contact>) -> List<Contact>
    ) = contactsMutex.withLock {
        try {
            val prefs = DirectBootPrefs.getPrefs(context)
            var systemContactsCount = 0
            var maxTimestamp = 0L
            var hasValidCursor = false
            context.contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.CONTACT_LAST_UPDATED_TIMESTAMP),
                null, null, "${ContactsContract.Contacts.CONTACT_LAST_UPDATED_TIMESTAMP} DESC"
            )?.use { cursor ->
                hasValidCursor = true
                systemContactsCount = cursor.count
                val tsCol = cursor.getColumnIndex(ContactsContract.Contacts.CONTACT_LAST_UPDATED_TIMESTAMP)
                if (tsCol != -1 && cursor.moveToFirst()) {
                    maxTimestamp = cursor.getLong(tsCol)
                }
            }
            if (!hasValidCursor) {
                return
            }

            val localCount = dao.getContactsCount()
            val lastSyncedCount = prefs.getInt("last_synced_contacts_count", -1)
            val lastSyncedTimestamp = prefs.getLong("last_synced_contacts_timestamp", -1L)

            if (!force && localCount > 0 && systemContactsCount == lastSyncedCount && maxTimestamp == lastSyncedTimestamp) {
                return
            }

            val systemContacts = filterRecentlyDeleted(repo.fetchSystemContacts())

            val existingContacts = dao.getAllContactsList()
            val existingSystemContacts = existingContacts.filter { it.id > 0 }
            val existingSystemById = existingSystemContacts.associateBy { it.id }

            val newSystemIds = systemContacts.mapTo(HashSet(systemContacts.size)) { it.id }
            val staleSystemIds = existingSystemContacts.filter { it.id !in newSystemIds }.map { it.id }

            val changedOrNewContacts = systemContacts.filter { sys ->
                val prev = existingSystemById[sys.id]
                prev == null || prev != sys
            }

            // INCREMENTAL NON-WIPING TRANSACTION: Never wipes the contacts table to 0 rows
            db.withTransaction {
                if (staleSystemIds.isNotEmpty()) {
                    dao.deleteContactsByIds(staleSystemIds)
                }
                if (changedOrNewContacts.isNotEmpty()) {
                    dao.insertContacts(changedOrNewContacts)
                } else if (systemContactsCount == 0 && lastSyncedCount > 0) {
                    dao.clearContacts()
                }
            }

            val privateVaultContacts = existingContacts.filter { it.isPrivateVault }
            val mergedCacheContacts = if (privateVaultContacts.isEmpty()) {
                systemContacts
            } else {
                systemContacts + privateVaultContacts
            }
            ContactCache.updateContacts(mergedCacheContacts, context)

            prefs.edit {
                putInt("last_synced_contacts_count", systemContactsCount)
                putLong("last_synced_contacts_timestamp", maxTimestamp)
            }
        } catch (_: Exception) {
            try {
                val systemContacts = filterRecentlyDeleted(repo.fetchSystemContacts())
                if (systemContacts.isNotEmpty()) {
                    val existingAll = dao.getAllContactsList()
                    val existing = existingAll.filter { it.id > 0 }
                    val existingById = existing.associateBy { it.id }
                    val newIds = systemContacts.mapTo(HashSet(systemContacts.size)) { it.id }
                    val stale = existing.filter { it.id !in newIds }.map { it.id }
                    val changed = systemContacts.filter { sys ->
                        val prev = existingById[sys.id]
                        prev == null || prev != sys
                    }
                    db.withTransaction {
                        if (stale.isNotEmpty()) {
                            dao.deleteContactsByIds(stale)
                        }
                        if (changed.isNotEmpty()) {
                            dao.insertContacts(changed)
                        }
                    }
                    val privateVaultContacts = existingAll.filter { it.isPrivateVault }
                    val mergedCacheContacts = if (privateVaultContacts.isEmpty()) {
                        systemContacts
                    } else {
                        systemContacts + privateVaultContacts
                    }
                    ContactCache.updateContacts(mergedCacheContacts, context)
                }
            } catch (_: Exception) {}
        }
    }

    suspend fun reResolveStoredCallLogs(
        context: Context,
        db: AppDatabase,
        dao: DialerDao,
        allowClearingUnmatchedNames: Boolean
    ): Int = callLogMutex.withLock {
        if (!ContactCache.isWarmedUp()) return 0
        val existingLogs = dao.getAllCallLogsList()
        if (existingLogs.isEmpty()) return 0
        val changedLogs = reResolveCallLogsWithContacts(
            records = existingLogs,
            contactLookup = { number -> ContactCache.getContact(number) },
            cnapLookup = { number -> ContactCache.getCnapName(number) },
            isContactCacheWarmed = ContactCache.isWarmedUp(),
            unknownLabel = context.getString(R.string.unknown),
            allowClearingUnmatchedNames = allowClearingUnmatchedNames
        )
        if (changedLogs.isEmpty()) return 0

        db.withTransaction {
            dao.insertCallLogs(changedLogs)
        }
        val currentSnapshot = CallLogCache.getSnapshot()
        if (currentSnapshot.isNotEmpty()) {
            val changedById = changedLogs.associateBy { it.id }
            CallLogCache.update(
                currentSnapshot.map { changedById[it.id] ?: it },
                context
            )
        }
        return changedLogs.size
    }

    suspend fun syncCallLogs(
        repo: DialerRepository,
        context: Context,
        db: AppDatabase,
        dao: DialerDao,
        force: Boolean
    ) = callLogMutex.withLock {
        try {
            val metaCheckStartMs = StartupTracer.beginSyncCallLogsMetadataCheck()
            val prefs = DirectBootPrefs.getPrefs(context)
            var hasValidCursor = false
            var sampledCount = 0
            var systemMaxId = 0
            val sigBuilder = StringBuilder()
            val metadataProjection = listOf(
                arrayOf(CallLog.Calls._ID, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION)
            )
            querySystemCallLogBounded(
                contentResolver = context.contentResolver,
                projections = metadataProjection,
                limit = METADATA_SAMPLE_LIMIT,
                sortOrder = "${CallLog.Calls.DATE} DESC"
            )?.use { cursor ->
                hasValidCursor = true
                val idCol = cursor.getColumnIndex(CallLog.Calls._ID)
                val typeCol = cursor.getColumnIndex(CallLog.Calls.TYPE)
                val dateCol = cursor.getColumnIndex(CallLog.Calls.DATE)
                val durCol = cursor.getColumnIndex(CallLog.Calls.DURATION)
                while (cursor.moveToNext() && sampledCount < METADATA_SAMPLE_LIMIT) {
                    val rowId = if (idCol != -1) cursor.getInt(idCol) else 0
                    val rowType = if (typeCol != -1) cursor.getInt(typeCol) else 0
                    val rowDate = if (dateCol != -1) cursor.getLong(dateCol) else 0L
                    val rowDur = if (durCol != -1) cursor.getLong(durCol) else 0L
                    if (rowId > systemMaxId) systemMaxId = rowId
                    sigBuilder.append(rowId).append(':').append(rowType).append(':').append(rowDate).append(':').append(rowDur).append(';')
                    sampledCount++
                }
            }

            if (!hasValidCursor) {
                val localCount = dao.getCallLogCount()
                StartupTracer.endSyncCallLogsMetadataCheck(
                    startMs = metaCheckStartMs,
                    skipped = true,
                    systemCount = -1,
                    localCount = localCount
                )
                return
            }

            val exactCountKnown = sampledCount < METADATA_SAMPLE_LIMIT
            val systemSignature = sigBuilder.toString()
            val localCount = dao.getCallLogCount()
            val localSystemCount = if (exactCountKnown) dao.getSystemCallLogCount() else localCount
            val lastSyncedMaxId = prefs.getInt("last_synced_call_log_max_id", -1)
            val lastSyncedCount = prefs.getInt("last_synced_call_log_count", -1)
            val lastSyncedSignature = prefs.getString("last_synced_call_log_signature", "") ?: ""
            val currentLang = Locale.getDefault().language
            val lastSyncedLang = prefs.getString("last_synced_locale_lang", "")
            val localeChanged = currentLang != lastSyncedLang

            val shouldSkip = !force &&
                !localeChanged &&
                systemMaxId == lastSyncedMaxId &&
                systemSignature == lastSyncedSignature &&
                if (exactCountKnown) {
                    localSystemCount == sampledCount && sampledCount == lastSyncedCount
                } else {
                    localCount > 0 && lastSyncedCount >= METADATA_SAMPLE_LIMIT
                }
            val reportedSystemCount = if (exactCountKnown) sampledCount else lastSyncedCount.coerceAtLeast(sampledCount)
            StartupTracer.endSyncCallLogsMetadataCheck(
                startMs = metaCheckStartMs,
                skipped = shouldSkip,
                systemCount = reportedSystemCount,
                localCount = localCount
            )
            if (shouldSkip) {
                return
            }

            val systemLogs = repo.fetchSystemCallLogs()

            val existingLogs = dao.getAllCallLogsList()
            val existingById = existingLogs.associateBy { it.id }
            val localManualLogs = existingLogs.filter { it.id < 0 }
            val mergedSystemLogs = systemLogs.map { sysLog ->
                val prev = existingById[sysLog.id]
                if (sysLog.blockReason == 0 && prev != null && prev.blockReason != 0) {
                    sysLog.copy(
                        blockReason = prev.blockReason,
                        callScreeningAppName = sysLog.callScreeningAppName.ifBlank { prev.callScreeningAppName }
                    )
                } else {
                    sysLog
                }
            }

            // Reconcile any local-only manual/fake records that later appeared in system logs
            for (localLog in localManualLogs) {
                val localDigits = extractPhoneDigits(localLog.number).takeLast(7)
                val appearedInSystem = mergedSystemLogs.any { sysLog ->
                    val sysDigits = extractPhoneDigits(sysLog.number).takeLast(7)
                    kotlin.math.abs(sysLog.timestampMs - localLog.timestampMs) <= 3000L &&
                        (sysLog.number == localLog.number || (localDigits.isNotEmpty() && localDigits == sysDigits))
                }
                if (appearedInSystem) {
                    dao.deleteCallLog(localLog.id)
                }
            }

            val newSystemIds = mergedSystemLogs.mapTo(HashSet(mergedSystemLogs.size)) { it.id }
            val staleSystemIds = existingLogs.filter { it.id > 0 && it.id !in newSystemIds }.map { it.id }
            val changedOrNewLogs = mergedSystemLogs.filter { sys ->
                val prev = existingById[sys.id]
                prev == null || prev != sys
            }

            // NON-WIPING DIFFERENTIAL TRANSACTION: Only encrypt/write new or modified rows
            db.withTransaction {
                if (staleSystemIds.isNotEmpty()) {
                    dao.deleteCallLogsByIds(staleSystemIds)
                }
                if (changedOrNewLogs.isNotEmpty()) {
                    dao.insertCallLogs(changedOrNewLogs)
                } else if (mergedSystemLogs.isEmpty() && sampledCount == 0 && lastSyncedCount > 0) {
                    dao.clearSystemCallLogs()
                }
            }

            // Immediately prime CallLogCache with the latest synchronized call records
            val updatedFullLogs = if (localManualLogs.isEmpty() && isSortedDesc(mergedSystemLogs)) {
                mergedSystemLogs
            } else {
                ArrayList<CallRecord>(localManualLogs.size + mergedSystemLogs.size).apply {
                    addAll(localManualLogs)
                    addAll(mergedSystemLogs)
                    sortWith(compareByDescending<CallRecord> { it.timestampMs }.thenByDescending { it.id })
                }
            }
            CallLogCache.update(updatedFullLogs, context)

            val persistedCount = if (exactCountKnown) sampledCount else mergedSystemLogs.size
            prefs.edit {
                putInt("last_synced_call_log_max_id", systemMaxId)
                putInt("last_synced_call_log_count", persistedCount)
                putString("last_synced_call_log_signature", systemSignature)
                putString("last_synced_locale_lang", currentLang)
            }
        } catch (_: Exception) {
            try {
                val systemLogs = repo.fetchSystemCallLogs()
                if (systemLogs.isNotEmpty()) {
                    val newIds = systemLogs.mapTo(HashSet(systemLogs.size)) { it.id }
                    val existing = dao.getAllCallLogsList()
                    val stale = existing.filter { it.id > 0 && it.id !in newIds }.map { it.id }
                    db.withTransaction {
                        if (stale.isNotEmpty()) {
                            dao.deleteCallLogsByIds(stale)
                        }
                        dao.insertCallLogs(systemLogs)
                    }
                    CallLogCache.update(systemLogs, context)
                }
            } catch (_: Exception) {}
        }
    }

    private fun isSortedDesc(list: List<CallRecord>): Boolean {
        for (i in 1 until list.size) {
            val prev = list[i - 1]
            val curr = list[i]
            if (prev.timestampMs < curr.timestampMs) return false
            if (prev.timestampMs == curr.timestampMs && prev.id < curr.id) return false
        }
        return true
    }

    suspend fun insertManualCallRecord(
        context: Context,
        dao: DialerDao,
        name: String,
        number: String,
        type: CallType,
        durationSeconds: Long,
        simSlot: Int
    ) {
        val timestampMs = System.currentTimeMillis()
        SimCallTracker.recordOutgoingCall(context, number, simSlot)
        var insertedSystemUri: Uri? = null
        try {
            val systemType = when (type) {
                CallType.MISSED -> CallLog.Calls.MISSED_TYPE
                CallType.OUTGOING -> CallLog.Calls.OUTGOING_TYPE
                CallType.INCOMING -> CallLog.Calls.INCOMING_TYPE
                CallType.REJECTED -> CallLog.Calls.REJECTED_TYPE
                CallType.BLOCKED -> CallLog.Calls.BLOCKED_TYPE
            }
            val values = ContentValues().apply {
                put(CallLog.Calls.NUMBER, number)
                put(CallLog.Calls.CACHED_NAME, name)
                put(CallLog.Calls.TYPE, systemType)
                put(CallLog.Calls.DATE, timestampMs)
                put(CallLog.Calls.DURATION, durationSeconds)
                put(CallLog.Calls.IS_READ, 1)
            }
            insertedSystemUri = context.contentResolver.insert(CallLog.Calls.CONTENT_URI, values)
        } catch (_: Exception) {}

        try {
            val pair = AvatarPalette.colorPairFor(name)
            val localId = if (insertedSystemUri == null) {
                (dao.getMinCallLogId() ?: 0).coerceAtMost(0) - 1
            } else {
                0
            }
            val record = CallRecord(
                id = localId,
                name = name,
                number = number,
                label = "Mobile",
                timestamp = DateTimeFormatHelper.formatCallLogDateTime(context, timestampMs),
                type = type,
                avatarText = getInitials(name),
                avatarBgValue = pair.first.value.toLong(),
                avatarTextColorValue = pair.second.value.toLong(),
                duration = durationSeconds,
                hasVoicemail = false,
                timestampMs = timestampMs,
                simSlot = simSlot
            )
            dao.insertCallLogs(listOf(record))
            CallLogCache.prependRecord(record, context)
        } catch (_: Exception) {}
    }
}
