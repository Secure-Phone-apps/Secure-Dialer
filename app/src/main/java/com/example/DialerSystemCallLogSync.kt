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

package com.example

import android.content.Context
import android.database.Cursor
import android.os.Build
import android.provider.CallLog
import android.telephony.SubscriptionManager
import com.example.model.CallRecord
import com.example.model.CallType
import com.example.model.getInitials
import com.example.ui.theme.*
import com.example.util.DateTimeFormatHelper
import com.example.util.MultiSimManager
import com.example.util.SimCallTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun mapSystemCallType(systemType: Int): CallType {
    return when (systemType) {
        CallLog.Calls.MISSED_TYPE -> CallType.MISSED
        CallLog.Calls.OUTGOING_TYPE -> CallType.OUTGOING
        CallLog.Calls.REJECTED_TYPE -> CallType.REJECTED
        CallLog.Calls.BLOCKED_TYPE -> CallType.BLOCKED
        else -> CallType.INCOMING
    }
}

suspend fun DialerRepository.fetchSystemCallLogs(): List<CallRecord> = withContext(Dispatchers.IO) {
    val logs = mutableListOf<CallRecord>()
    val colors = listOf(AvatarBlue to AvatarBlueText, AvatarOrange to AvatarOrangeText, AvatarGreen to AvatarGreenText)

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

    var cursor: Cursor? = null
    try {
        cursor = context.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            api29Projection,
            null,
            null,
            "${CallLog.Calls.DATE} DESC"
        )
    } catch (_: Exception) {
        try {
            cursor = context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                baseProjection,
                null,
                null,
                "${CallLog.Calls.DATE} DESC"
            )
        } catch (_: Exception) {
            try {
                cursor = context.contentResolver.query(
                    CallLog.Calls.CONTENT_URI,
                    minimalFallbackProjection,
                    null,
                    null,
                    "${CallLog.Calls.DATE} DESC"
                )
            } catch (_: Exception) {}
        }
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

            while (c.moveToNext()) {
                val num = if (numIdx != -1) c.getString(numIdx) ?: "" else ""
                val cachedName = if (nameIdx != -1) c.getString(nameIdx) else null
                val presentationVal = if (presentationIdx != -1) c.getInt(presentationIdx) else CallLog.Calls.PRESENTATION_ALLOWED
                val blockReasonVal = if (blockReasonIdx != -1) c.getInt(blockReasonIdx) else 0
                val screeningAppVal = if (screeningAppIdx != -1) c.getString(screeningAppIdx)?.trim() ?: "" else ""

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

                val isSavedContact = (matchingContact != null) || (!cachedName.isNullOrBlank() && !cachedName.equals(num, ignoreCase = true) && !isUnknownNum)
                val isVerified = !isSavedContact && !matchingCnapName.isNullOrBlank()

                val name = when {
                    matchingContact != null -> matchingContact.name
                    !cachedName.isNullOrBlank() && !cachedName.equals(num, ignoreCase = true) && !isUnknownNum -> cachedName
                    !matchingCnapName.isNullOrBlank() -> matchingCnapName
                    isUnknownNum -> context.getString(R.string.unknown)
                    else -> num
                }

                val finalNum = if (isUnknownNum) "" else num
                val dateVal = if (dateIdx != -1) c.getLong(dateIdx) else 0L
                val phoneAccountId = if (accountIdIdx != -1) c.getString(accountIdIdx) ?: "" else ""
                val trackedSimSlot = SimCallTracker.getSimSlotForCall(context, num, dateVal)

                val simSlot = MultiSimManager.resolveCallLogSimSlot(
                    trackedSimSlot = trackedSimSlot,
                    phoneAccountId = phoneAccountId,
                    subIdToSlotMap = subIdToSlotMap
                )

                val typeVal = if (typeIdx != -1) c.getInt(typeIdx) else CallLog.Calls.INCOMING_TYPE
                val type = mapSystemCallType(typeVal)
                val idVal = if (idIdx != -1) c.getInt(idIdx) else 0
                val durVal = if (durIdx != -1) c.getLong(durIdx) else 0L

                val contactLabel = matchingContact?.label ?: ""
                val pair = colors[Math.abs(name.hashCode()) % colors.size]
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
