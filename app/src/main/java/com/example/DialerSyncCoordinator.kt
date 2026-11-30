/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract
import androidx.room.withTransaction
import com.example.data.AppDatabase
import com.example.data.DialerDao
import com.example.model.CallRecord
import com.example.model.CallType
import com.example.model.Contact
import com.example.model.getInitials
import com.example.ui.theme.AvatarBlue
import com.example.ui.theme.AvatarBlueText
import com.example.ui.theme.AvatarGreen
import com.example.ui.theme.AvatarGreenText
import com.example.ui.theme.AvatarOrange
import com.example.ui.theme.AvatarOrangeText
import com.example.util.CallAudioRecorder
import com.example.util.SimCallTracker
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

internal object DialerSyncCoordinator {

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
            val prefs = context.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE)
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

            // ATOMIC TRANSACTION: Eliminates UI screen flashing blank during sync
            db.withTransaction {
                dao.clearContacts()
                if (systemContacts.isNotEmpty()) {
                    dao.insertContacts(systemContacts)
                }
            }

            prefs.edit()
                .putInt("last_synced_contacts_count", systemContactsCount)
                .putLong("last_synced_contacts_timestamp", maxTimestamp)
                .apply()
        } catch (_: Exception) {
            try {
                val systemContacts = filterRecentlyDeleted(repo.fetchSystemContacts())
                if (systemContacts.isNotEmpty()) {
                    db.withTransaction {
                        dao.clearContacts()
                        dao.insertContacts(systemContacts)
                    }
                }
            } catch (_: Exception) {}
        }
    }

    suspend fun syncCallLogs(
        repo: DialerRepository,
        context: Context,
        db: AppDatabase,
        dao: DialerDao,
        force: Boolean
    ) = callLogMutex.withLock {
        try {
            val prefs = context.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE)
            var systemCount = 0
            var systemMaxId = 0
            val sigBuilder = StringBuilder()
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls._ID, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION),
                null, null, "${CallLog.Calls.DATE} DESC"
            )?.use { cursor ->
                systemCount = cursor.count
                val idCol = cursor.getColumnIndex(CallLog.Calls._ID)
                val typeCol = cursor.getColumnIndex(CallLog.Calls.TYPE)
                val dateCol = cursor.getColumnIndex(CallLog.Calls.DATE)
                val durCol = cursor.getColumnIndex(CallLog.Calls.DURATION)
                var sampled = 0
                while (cursor.moveToNext() && sampled < 10) {
                    val rowId = if (idCol != -1) cursor.getInt(idCol) else 0
                    val rowType = if (typeCol != -1) cursor.getInt(typeCol) else 0
                    val rowDate = if (dateCol != -1) cursor.getLong(dateCol) else 0L
                    val rowDur = if (durCol != -1) cursor.getLong(durCol) else 0L
                    if (rowId > systemMaxId) systemMaxId = rowId
                    sigBuilder.append(rowId).append(':').append(rowType).append(':').append(rowDate).append(':').append(rowDur).append(';')
                    sampled++
                }
            }

            val systemSignature = sigBuilder.toString()
            val localCount = dao.getCallLogCount()
            val lastSyncedMaxId = prefs.getInt("last_synced_call_log_max_id", -1)
            val lastSyncedCount = prefs.getInt("last_synced_call_log_count", -1)
            val lastSyncedSignature = prefs.getString("last_synced_call_log_signature", "") ?: ""
            val currentLang = Locale.getDefault().language
            val lastSyncedLang = prefs.getString("last_synced_locale_lang", "")
            val localeChanged = currentLang != lastSyncedLang

            if (!force &&
                localCount > 0 &&
                localCount == systemCount &&
                systemMaxId == lastSyncedMaxId &&
                systemCount == lastSyncedCount &&
                systemSignature == lastSyncedSignature &&
                !localeChanged
            ) {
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
                val localDigits = localLog.number.filter { it.isDigit() }.takeLast(7)
                val appearedInSystem = mergedSystemLogs.any { sysLog ->
                    val sysDigits = sysLog.number.filter { it.isDigit() }.takeLast(7)
                    kotlin.math.abs(sysLog.timestampMs - localLog.timestampMs) <= 3000L &&
                        (sysLog.number == localLog.number || (localDigits.isNotEmpty() && localDigits == sysDigits))
                }
                if (appearedInSystem) {
                    dao.deleteCallLog(localLog.id)
                }
            }

            // ATOMIC TRANSACTION: Eliminates call log UI flash while preserving local-only manual logs
            db.withTransaction {
                if (mergedSystemLogs.isNotEmpty()) {
                    dao.clearSystemCallLogs()
                    dao.insertCallLogs(mergedSystemLogs)
                } else if (systemCount == 0 && lastSyncedCount > 0) {
                    dao.clearSystemCallLogs()
                }
            }

            prefs.edit()
                .putInt("last_synced_call_log_max_id", systemMaxId)
                .putInt("last_synced_call_log_count", systemCount)
                .putString("last_synced_call_log_signature", systemSignature)
                .putString("last_synced_locale_lang", currentLang)
                .apply()
        } catch (_: Exception) {
            try {
                val systemLogs = repo.fetchSystemCallLogs()
                if (systemLogs.isNotEmpty()) {
                    db.withTransaction {
                        dao.clearSystemCallLogs()
                        dao.insertCallLogs(systemLogs)
                    }
                }
            } catch (_: Exception) {}
        }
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
            val colors = listOf(AvatarBlue to AvatarBlueText, AvatarOrange to AvatarOrangeText, AvatarGreen to AvatarGreenText)
            val pair = colors[Math.abs(name.hashCode()) % colors.size]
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
                timestamp = CallAudioRecorder.formatShortDateTime(context, timestampMs),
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
        } catch (_: Exception) {}
    }
}
