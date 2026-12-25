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

package io.github.securephoneapps.securedialer

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.CallLog
import android.telephony.SubscriptionManager
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.CallType
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.getInitials
import io.github.securephoneapps.securedialer.ui.theme.AvatarPalette
import io.github.securephoneapps.securedialer.util.DateTimeFormatHelper
import io.github.securephoneapps.securedialer.util.MultiSimManager
import io.github.securephoneapps.securedialer.util.PhoneFormatHelper
import io.github.securephoneapps.securedialer.util.SimCallTracker
import io.github.securephoneapps.securedialer.util.StartupTracer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun Cursor.stringOrEmpty(index: Int): String =
    if (index != -1) getString(index) ?: "" else ""

private fun Cursor.intOrDefault(index: Int, default: Int): Int =
    if (index != -1) getInt(index) else default

private fun Cursor.longOrDefault(index: Int, default: Long = 0L): Long =
    if (index != -1) getLong(index) else default

private fun ContentResolver.queryFirstSupported(
    uri: Uri,
    projections: List<Array<String>>,
    sortOrder: String? = null
): Cursor? {
    for (projection in projections) {
        try {
            return query(uri, projection, null, null, sortOrder)
        } catch (_: Exception) {
            // Fallback to next supported projection
        }
    }
    return null
}

internal fun querySystemCallLogBounded(
    contentResolver: ContentResolver,
    projections: List<Array<String>>,
    limit: Int,
    sortOrder: String = "${CallLog.Calls.DATE} DESC"
): Cursor? {
    val safeLimit = limit.coerceAtLeast(1)
    val limitedUri = CallLog.Calls.CONTENT_URI.buildUpon()
        .appendQueryParameter(CallLog.Calls.LIMIT_PARAM_KEY, safeLimit.toString())
        .build()

    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        contentResolver.queryFirstSupported(
            uri = limitedUri,
            projections = projections,
            sortOrder = sortOrder
        ) ?: contentResolver.queryFirstSupported(
            uri = CallLog.Calls.CONTENT_URI,
            projections = projections,
            sortOrder = sortOrder
        )
    } else {
        contentResolver.queryFirstSupported(
            uri = limitedUri,
            projections = projections,
            sortOrder = sortOrder
        ) ?: contentResolver.queryFirstSupported(
            uri = CallLog.Calls.CONTENT_URI,
            projections = projections,
            sortOrder = "$sortOrder LIMIT $safeLimit"
        ) ?: contentResolver.queryFirstSupported(
            uri = CallLog.Calls.CONTENT_URI,
            projections = projections,
            sortOrder = sortOrder
        )
    }
}

internal fun mapSystemCallType(systemType: Int): CallType {
    return when (systemType) {
        CallLog.Calls.MISSED_TYPE -> CallType.MISSED
        CallLog.Calls.OUTGOING_TYPE -> CallType.OUTGOING
        CallLog.Calls.REJECTED_TYPE -> CallType.REJECTED
        CallLog.Calls.BLOCKED_TYPE -> CallType.BLOCKED
        else -> CallType.INCOMING
    }
}

internal data class ResolvedCallLogIdentity(
    val name: String,
    val isSavedContact: Boolean,
    val isVerified: Boolean
)

/**
 * Resolves display name, saved-contact status, and CNAP/CNAM `isVerified` badge for a call log row.
 * Prevents a stale or carrier-populated Android [CallLog.Calls.CACHED_NAME] from masquerading
 * as a saved contact and suppressing the Verified badge when no contact match exists.
 */
internal fun resolveCallLogIdentity(
    rawNumber: String,
    cachedName: String,
    isUnknownNum: Boolean,
    matchingContactName: String?,
    matchingCnapName: String?,
    isContactCacheWarmed: Boolean,
    unknownLabel: String
): ResolvedCallLogIdentity {
    val contactName = matchingContactName?.takeIf { it.isNotBlank() }
    val cnapName = matchingCnapName?.takeIf {
        it.isNotBlank() && !PhoneFormatHelper.isSameCallerNumberText(it, rawNumber)
    }
    val hasUsableCachedName = cachedName.isNotBlank() &&
        !isUnknownNum &&
        !PhoneFormatHelper.isSameCallerNumberText(cachedName, rawNumber)
    val cachedMatchesCnap = hasUsableCachedName &&
        cnapName != null &&
        cachedName.trim().equals(cnapName.trim(), ignoreCase = true)

    val isSavedContact = when {
        contactName != null -> true
        isContactCacheWarmed -> false
        cachedMatchesCnap -> false
        else -> hasUsableCachedName
    }
    val isVerified = !isSavedContact && cnapName != null
    val name = when {
        contactName != null -> contactName
        cnapName != null && (isContactCacheWarmed || cachedMatchesCnap || !hasUsableCachedName) -> cnapName
        hasUsableCachedName -> cachedName
        isUnknownNum -> unknownLabel
        else -> rawNumber
    }
    return ResolvedCallLogIdentity(
        name = name,
        isSavedContact = isSavedContact,
        isVerified = isVerified
    )
}

internal fun isUnknownCallLogNumber(rawNumber: String, numberPresentation: Int): Boolean {
    val rawNumTrimmed = rawNumber.trim()
    val isNonAllowedPresentation = numberPresentation == CallLog.Calls.PRESENTATION_RESTRICTED ||
        numberPresentation == CallLog.Calls.PRESENTATION_UNKNOWN ||
        numberPresentation == CallLog.Calls.PRESENTATION_PAYPHONE
    return isNonAllowedPresentation ||
        rawNumTrimmed.isBlank() ||
        rawNumTrimmed == "-1" || rawNumTrimmed == "-2" || rawNumTrimmed == "-3" ||
        rawNumTrimmed.equals("unknown", ignoreCase = true) ||
        rawNumTrimmed.equals("private", ignoreCase = true) ||
        rawNumTrimmed.equals("restricted", ignoreCase = true) ||
        rawNumTrimmed.equals("anonymous", ignoreCase = true) ||
        rawNumTrimmed.equals("p", ignoreCase = true) ||
        rawNumTrimmed.equals("0", ignoreCase = true)
}

/**
 * Re-resolves stored [CallRecord] rows against the current in-memory contacts/CNAP snapshots,
 * returning only the rows whose display identity, label, photo, or `isVerified` flag changed.
 *
 * When [allowClearingUnmatchedNames] is `false` (e.g. `READ_CONTACTS` is not granted),
 * matching contacts (including Private Vault entries) still upgrade rows, while unmatched rows
 * keep their existing cached name instead of being cleared to a raw number.
 */
internal fun reResolveCallLogsWithContacts(
    records: List<CallRecord>,
    contactLookup: (String) -> Contact?,
    cnapLookup: (String) -> String?,
    isContactCacheWarmed: Boolean,
    unknownLabel: String,
    allowClearingUnmatchedNames: Boolean = true
): List<CallRecord> {
    if (records.isEmpty() || !isContactCacheWarmed) return emptyList()
    val changed = ArrayList<CallRecord>()
    for (record in records) {
        if (isUnknownCallLogNumber(record.number, record.numberPresentation)) continue
        val matchingContact = contactLookup(record.number)
        if (matchingContact == null && !allowClearingUnmatchedNames) continue
        val matchingCnapName = cnapLookup(record.number)
        val identity = resolveCallLogIdentity(
            rawNumber = record.number,
            cachedName = "",
            isUnknownNum = false,
            matchingContactName = matchingContact?.name,
            matchingCnapName = matchingCnapName,
            isContactCacheWarmed = true,
            unknownLabel = unknownLabel
        )
        val newName = identity.name
        val newLabel = matchingContact?.label ?: ""
        val newPhotoUri = matchingContact?.photoUri ?: ""
        val newIsVerified = identity.isVerified

        val nameChanged = newName != record.name
        val labelChanged = newLabel != record.label
        val photoChanged = newPhotoUri != record.photoUri
        val verifiedChanged = newIsVerified != record.isVerified
        if (!nameChanged && !labelChanged && !photoChanged && !verifiedChanged) continue

        val updatedRecord = if (nameChanged) {
            val pair = AvatarPalette.colorPairFor(newName)
            record.copy(
                name = newName,
                label = newLabel,
                photoUri = newPhotoUri,
                isVerified = newIsVerified,
                avatarText = getInitials(newName),
                avatarBgValue = pair.first.value.toLong(),
                avatarTextColorValue = pair.second.value.toLong()
            )
        } else {
            record.copy(
                label = newLabel,
                photoUri = newPhotoUri,
                isVerified = newIsVerified
            )
        }
        changed.add(updatedRecord)
    }
    return changed
}

const val MAX_SYNCED_CALL_LOGS = 1500

suspend fun DialerRepository.fastFetchRecentCallLogs(limit: Int = 50): List<CallRecord> = withContext(Dispatchers.IO) {
    val logs = fetchSystemCallLogs(maxLogs = limit)
    if (logs.isNotEmpty()) {
        CallLogCache.update(logs, context)
        try {
            awaitDao().insertCallLogs(logs)
        } catch (_: Throwable) {}
    }
    logs
}

suspend fun DialerRepository.fetchSystemCallLogs(maxLogs: Int = MAX_SYNCED_CALL_LOGS): List<CallRecord> = withContext(Dispatchers.IO) {
    val traceStartMs = StartupTracer.beginFetchSystemCallLogs()
    val logs = mutableListOf<CallRecord>()
    try {

    val subIdToSlotMap = mutableMapOf<String, Int>()
    try {
        val subManager = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
        val subList = try {
            subManager?.activeSubscriptionInfoList ?: emptyList()
        } catch (_: SecurityException) {
            emptyList()
        }
        if (subList.isNotEmpty()) {
            subList.forEachIndexed { index, subInfo ->
                val slot = (subInfo.simSlotIndex.takeIf { it >= 0 } ?: index) + 1
                val subIdStr = subInfo.subscriptionId.toString()
                subIdToSlotMap[subIdStr] = slot
                try {
                    subInfo.iccId?.takeIf { it.length >= 6 }?.let { subIdToSlotMap[it] = slot }
                } catch (_: Exception) {}
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && subInfo.cardId > 0) {
                        subIdToSlotMap[subInfo.cardId.toString()] = slot
                    }
                } catch (_: Exception) {}
                subIdToSlotMap["sub_${subInfo.subscriptionId}"] = slot
                subIdToSlotMap["slot_${subInfo.simSlotIndex}"] = slot
                subIdToSlotMap["sim_${subInfo.simSlotIndex}"] = slot
                subIdToSlotMap["sim_$slot"] = slot
            }
        }
    } catch (_: Exception) {}

    val baseProjection = arrayOf(
        CallLog.Calls._ID,
        CallLog.Calls.CACHED_NAME,
        CallLog.Calls.NUMBER,
        CallLog.Calls.TYPE,
        CallLog.Calls.DATE,
        CallLog.Calls.DURATION,
        CallLog.Calls.PHONE_ACCOUNT_ID,
        CallLog.Calls.NUMBER_PRESENTATION
    )
    val api29Projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.NUMBER,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION,
            CallLog.Calls.PHONE_ACCOUNT_ID,
            CallLog.Calls.NUMBER_PRESENTATION,
            CallLog.Calls.BLOCK_REASON,
            CallLog.Calls.CALL_SCREENING_APP_NAME
        )
    } else {
        baseProjection
    }
    val minimalFallbackProjection = arrayOf(
        CallLog.Calls._ID,
        CallLog.Calls.CACHED_NAME,
        CallLog.Calls.NUMBER,
        CallLog.Calls.TYPE,
        CallLog.Calls.DATE,
        CallLog.Calls.DURATION,
        CallLog.Calls.PHONE_ACCOUNT_ID
    )

    val projections = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            add(api29Projection)
        }
        add(baseProjection)
        add(minimalFallbackProjection)
    }

    val cursor = querySystemCallLogBounded(
        contentResolver = context.contentResolver,
        projections = projections,
        limit = maxLogs,
        sortOrder = "${CallLog.Calls.DATE} DESC"
    )

    try {
        cursor?.use { c ->
            val idIdx = c.getColumnIndex(CallLog.Calls._ID)
            val nameIdx = c.getColumnIndex(CallLog.Calls.CACHED_NAME)
            val numIdx = c.getColumnIndex(CallLog.Calls.NUMBER)
            val typeIdx = c.getColumnIndex(CallLog.Calls.TYPE)
            val dateIdx = c.getColumnIndex(CallLog.Calls.DATE)
            val durIdx = c.getColumnIndex(CallLog.Calls.DURATION)
            val accountIdIdx = c.getColumnIndex(CallLog.Calls.PHONE_ACCOUNT_ID)
            val presentationIdx = c.getColumnIndex(CallLog.Calls.NUMBER_PRESENTATION)
            val blockReasonIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                c.getColumnIndex(CallLog.Calls.BLOCK_REASON)
            } else {
                -1
            }
            val screeningAppIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                c.getColumnIndex(CallLog.Calls.CALL_SCREENING_APP_NAME)
            } else {
                -1
            }

            while (c.moveToNext() && logs.size < maxLogs) {
                val num = c.stringOrEmpty(numIdx)
                val cachedName = c.stringOrEmpty(nameIdx)
                val presentationVal = c.intOrDefault(presentationIdx, CallLog.Calls.PRESENTATION_ALLOWED)
                val blockReasonVal = c.intOrDefault(blockReasonIdx, 0)
                val screeningAppVal = c.stringOrEmpty(screeningAppIdx).trim()

                val isUnknownNum = isUnknownCallLogNumber(num, presentationVal)

                // Uses instant in-memory ContactCache instead of querying SQLite on every loop
                val matchingContact = if (!isUnknownNum && num.isNotBlank()) ContactCache.getContact(num) else null
                val matchingCnapName = if (!isUnknownNum && num.isNotBlank()) ContactCache.getCnapName(num) else null

                val identity = resolveCallLogIdentity(
                    rawNumber = num,
                    cachedName = cachedName,
                    isUnknownNum = isUnknownNum,
                    matchingContactName = matchingContact?.name,
                    matchingCnapName = matchingCnapName,
                    isContactCacheWarmed = ContactCache.isWarmedUp(),
                    unknownLabel = context.getString(R.string.unknown)
                )
                val isVerified = identity.isVerified
                val name = identity.name

                val finalNum = if (isUnknownNum) "" else num
                val dateVal = c.longOrDefault(dateIdx)
                val phoneAccountId = c.stringOrEmpty(accountIdIdx)
                val trackedSimSlot = SimCallTracker.getSimSlotForCall(context, num, dateVal)

                val simSlot = MultiSimManager.resolveCallLogSimSlot(
                    trackedSimSlot = trackedSimSlot,
                    phoneAccountId = phoneAccountId,
                    subIdToSlotMap = subIdToSlotMap
                )

                val typeVal = c.intOrDefault(typeIdx, CallLog.Calls.INCOMING_TYPE)
                val type = mapSystemCallType(typeVal)
                val idVal = c.intOrDefault(idIdx, 0)
                val durVal = c.longOrDefault(durIdx)

                val contactLabel = matchingContact?.label ?: ""
                val pair = AvatarPalette.colorPairFor(name)
                val photoUriVal = matchingContact?.photoUri ?: ""
                logs.add(
                    CallRecord(
                        id = idVal,
                        name = name,
                        number = finalNum,
                        label = contactLabel,
                        timestamp = DateTimeFormatHelper.formatCallLogDateTime(context, dateVal),
                        type = type,
                        avatarText = getInitials(name),
                        avatarBgValue = pair.first.value.toLong(),
                        avatarTextColorValue = pair.second.value.toLong(),
                        duration = durVal,
                        hasVoicemail = false,
                        photoUri = photoUriVal,
                        timestampMs = dateVal,
                        isVerified = isVerified,
                        simSlot = simSlot,
                        numberPresentation = presentationVal,
                        blockReason = blockReasonVal,
                        callScreeningAppName = screeningAppVal
                    )
                )
            }
        }
    } catch (_: Exception) {}
    logs
    } finally {
        StartupTracer.endFetchSystemCallLogs(traceStartMs, maxLogs, logs.size)
    }
}
