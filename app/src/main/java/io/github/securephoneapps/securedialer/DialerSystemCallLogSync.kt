/*
 * Copyright (C) 2026 MovStore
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
import io.github.securephoneapps.securedialer.model.getInitials
import io.github.securephoneapps.securedialer.ui.theme.AvatarPalette
import io.github.securephoneapps.securedialer.util.DateTimeFormatHelper
import io.github.securephoneapps.securedialer.util.MultiSimManager
import io.github.securephoneapps.securedialer.util.SimCallTracker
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

internal fun mapSystemCallType(systemType: Int): CallType {
    return when (systemType) {
        CallLog.Calls.MISSED_TYPE -> CallType.MISSED
        CallLog.Calls.OUTGOING_TYPE -> CallType.OUTGOING
        CallLog.Calls.REJECTED_TYPE -> CallType.REJECTED
        CallLog.Calls.BLOCKED_TYPE -> CallType.BLOCKED
        else -> CallType.INCOMING
    }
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
    val logs = mutableListOf<CallRecord>()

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

    val safeLimit = maxLogs.coerceAtLeast(1)
    val limitedUri = CallLog.Calls.CONTENT_URI.buildUpon()
        .appendQueryParameter(CallLog.Calls.LIMIT_PARAM_KEY, safeLimit.toString())
        .build()

    val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        context.contentResolver.queryFirstSupported(
            uri = limitedUri,
            projections = projections,
            sortOrder = "${CallLog.Calls.DATE} DESC"
        ) ?: context.contentResolver.queryFirstSupported(
            uri = CallLog.Calls.CONTENT_URI,
            projections = projections,
            sortOrder = "${CallLog.Calls.DATE} DESC"
        )
    } else {
        context.contentResolver.queryFirstSupported(
            uri = limitedUri,
            projections = projections,
            sortOrder = "${CallLog.Calls.DATE} DESC"
        ) ?: context.contentResolver.queryFirstSupported(
            uri = CallLog.Calls.CONTENT_URI,
            projections = projections,
            sortOrder = "${CallLog.Calls.DATE} DESC LIMIT $safeLimit"
        ) ?: context.contentResolver.queryFirstSupported(
            uri = CallLog.Calls.CONTENT_URI,
            projections = projections,
            sortOrder = "${CallLog.Calls.DATE} DESC"
        )
    }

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

                val rawNumTrimmed = num.trim()
                val isNonAllowedPresentation = presentationVal == CallLog.Calls.PRESENTATION_RESTRICTED ||
                        presentationVal == CallLog.Calls.PRESENTATION_UNKNOWN ||
                        presentationVal == CallLog.Calls.PRESENTATION_PAYPHONE
                val isUnknownNum = isNonAllowedPresentation ||
                        rawNumTrimmed.isBlank() ||
                        rawNumTrimmed == "-1" || rawNumTrimmed == "-2" || rawNumTrimmed == "-3" ||
                        rawNumTrimmed.equals("unknown", ignoreCase = true) ||
                        rawNumTrimmed.equals("private", ignoreCase = true) ||
                        rawNumTrimmed.equals("restricted", ignoreCase = true) ||
                        rawNumTrimmed.equals("anonymous", ignoreCase = true) ||
                        rawNumTrimmed.equals("p", ignoreCase = true) ||
                        rawNumTrimmed.equals("0", ignoreCase = true)

                // Uses instant in-memory ContactCache instead of querying SQLite on every loop
                val matchingContact = if (!isUnknownNum && num.isNotBlank()) ContactCache.getContact(num) else null
                val matchingCnapName = if (!isUnknownNum && num.isNotBlank()) ContactCache.getCnapName(num) else null

                val isSavedContact = (matchingContact != null) || (cachedName.isNotBlank() && !cachedName.equals(num, ignoreCase = true) && !isUnknownNum)
                val isVerified = !isSavedContact && !matchingCnapName.isNullOrBlank()

                val name = when {
                    matchingContact != null -> matchingContact.name
                    cachedName.isNotBlank() && !cachedName.equals(num, ignoreCase = true) && !isUnknownNum -> cachedName
                    !matchingCnapName.isNullOrBlank() -> matchingCnapName
                    isUnknownNum -> context.getString(R.string.unknown)
                    else -> num
                }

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
                        timestamp = DateTimeFormatHelper.formatShortDateTime(context, dateVal),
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
}
