/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example.ui.components

import android.provider.CallLog
import androidx.compose.runtime.Immutable
import com.example.model.CallRecord
import com.example.model.CallType
import java.util.Locale

const val RECORD_HISTORY_PREFIX = "__record_id_:"

enum class RecentsFilter {
    ALL, MISSED, DIALED, RECEIVED, BLOCKED
}

@Immutable
data class CallGroup(
    val primary: CallRecord,
    val calls: List<CallRecord>
)

private val UNKNOWN_NUMBER_MARKERS = setOf(
    "-1", "-2", "-3", "unknown", "private", "restricted", "anonymous", "p"
)

private fun isUnknownOrPrivateRecord(record: CallRecord): Boolean {
    if (record.numberPresentation == CallLog.Calls.PRESENTATION_RESTRICTED ||
        record.numberPresentation == CallLog.Calls.PRESENTATION_UNKNOWN ||
        record.numberPresentation == CallLog.Calls.PRESENTATION_PAYPHONE
    ) {
        return true
    }
    val trimmed = record.number.trim()
    if (trimmed.isEmpty()) return true
    val lower = trimmed.lowercase(Locale.ROOT)
    if (lower in UNKNOWN_NUMBER_MARKERS) return true
    val digits = trimmed.filter { it.isDigit() }
    return digits == "0"
}

private fun normalizePhoneNumberKey(number: String): String {
    val trimmed = number.trim()
    val digits = trimmed.filter { it.isDigit() }
    return when {
        digits.length >= 7 -> digits.takeLast(10)
        digits.isNotEmpty() -> digits
        else -> trimmed
    }
}

private fun canGroupConsecutively(previous: CallRecord, current: CallRecord): Boolean {
    // Never collapse distinct Unknown / Private / Restricted / Payphone calls into one counter
    if (isUnknownOrPrivateRecord(previous) || isUnknownOrPrivateRecord(current)) {
        return false
    }
    if (previous.type != current.type) {
        return false
    }
    val prevNorm = normalizePhoneNumberKey(previous.number)
    val currNorm = normalizePhoneNumberKey(current.number)
    return prevNorm.isNotEmpty() && prevNorm == currNorm
}

/**
 * Matches stock Android Dialer grouping:
 * 1. Filters by category and search query.
 * 2. Preserves strict newest-first chronological ordering.
 * 3. Merges strictly consecutive calls that share both the same normalized phone number and the same CallType.
 * 4. Never merges hidden, private, or blank-number calls together.
 */
fun groupCallRecords(
    callRecords: List<CallRecord>,
    filter: RecentsFilter,
    query: String
): List<CallGroup> {
    if (callRecords.isEmpty()) return emptyList()

    val cleanQuery = query.trim()
    val hasQuery = cleanQuery.isNotEmpty()

    val filtered = ArrayList<CallRecord>(callRecords.size)
    for (i in callRecords.indices) {
        val record = callRecords[i]
        val matchesFilter = when (filter) {
            RecentsFilter.ALL -> true
            RecentsFilter.MISSED -> record.type == CallType.MISSED
            RecentsFilter.DIALED -> record.type == CallType.OUTGOING
            RecentsFilter.RECEIVED -> record.type == CallType.INCOMING
            RecentsFilter.BLOCKED -> record.type == CallType.REJECTED || record.type == CallType.BLOCKED
        }
        if (!matchesFilter) continue

        if (hasQuery) {
            val matchesQuery = record.name.contains(cleanQuery, ignoreCase = true) ||
                record.number.contains(cleanQuery, ignoreCase = true) ||
                record.callScreeningAppName.contains(cleanQuery, ignoreCase = true)
            if (!matchesQuery) continue
        }

        filtered.add(record)
    }

    if (filtered.isEmpty()) return emptyList()

    filtered.sortWith(compareByDescending<CallRecord> { it.timestampMs }.thenByDescending { it.id })

    val result = ArrayList<CallGroup>(filtered.size)
    var currentBucket = ArrayList<CallRecord>().apply { add(filtered[0]) }

    for (i in 1 until filtered.size) {
        val record = filtered[i]
        val prev = currentBucket.last()
        if (canGroupConsecutively(prev, record)) {
            currentBucket.add(record)
        } else {
            result.add(CallGroup(currentBucket.first(), currentBucket))
            currentBucket = ArrayList<CallRecord>().apply { add(record) }
        }
    }
    result.add(CallGroup(currentBucket.first(), currentBucket))

    return result
}
