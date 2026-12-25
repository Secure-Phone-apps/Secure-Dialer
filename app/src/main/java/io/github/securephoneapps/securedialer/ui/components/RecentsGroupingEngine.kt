/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.components

import android.provider.CallLog
import androidx.compose.runtime.Immutable
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.CallType
import io.github.securephoneapps.securedialer.model.extractPhoneDigits
import java.util.Calendar
import java.util.Locale

const val RECORD_HISTORY_PREFIX = "__record_id_:"

enum class RecentsFilter {
    ALL, MISSED, DIALED, RECEIVED, BLOCKED, REJECTED
}

enum class CallDateBucket {
    TODAY, YESTERDAY, EARLIER
}

@Immutable
data class CallGroup(
    val primary: CallRecord,
    val calls: List<CallRecord>
)

@Immutable
data class CallDateSection(
    val bucket: CallDateBucket,
    val groups: List<CallGroup>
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
    val digits = extractPhoneDigits(trimmed)
    return digits == "0"
}

private fun normalizePhoneNumberKey(number: String): String {
    val trimmed = number.trim()
    val digits = extractPhoneDigits(trimmed)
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

private fun filterAndSortCallRecords(
    callRecords: List<CallRecord>,
    filter: RecentsFilter,
    query: String
): List<CallRecord> {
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
            RecentsFilter.BLOCKED -> record.type == CallType.BLOCKED
            RecentsFilter.REJECTED -> record.type == CallType.REJECTED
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
    var needsSort = false
    for (i in 1 until filtered.size) {
        val prev = filtered[i - 1]
        val curr = filtered[i]
        if (prev.timestampMs < curr.timestampMs || (prev.timestampMs == curr.timestampMs && prev.id < curr.id)) {
            needsSort = true
            break
        }
    }
    if (needsSort) {
        filtered.sortWith(compareByDescending<CallRecord> { it.timestampMs }.thenByDescending { it.id })
    }
    return filtered
}

private fun mergeConsecutiveRecords(sortedRecords: List<CallRecord>): List<CallGroup> {
    if (sortedRecords.isEmpty()) return emptyList()
    val result = ArrayList<CallGroup>(sortedRecords.size)
    var currentBucket = ArrayList<CallRecord>().apply { add(sortedRecords[0]) }

    for (i in 1 until sortedRecords.size) {
        val record = sortedRecords[i]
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
    val sorted = filterAndSortCallRecords(callRecords, filter, query)
    return mergeConsecutiveRecords(sorted)
}

/**
 * Groups filtered & sorted calls into Today / Yesterday / Earlier date sections BEFORE merging
 * consecutive calls, preventing calls across midnight from collapsing into the wrong date bucket.
 */
fun groupCallRecordsByDate(
    callRecords: List<CallRecord>,
    filter: RecentsFilter,
    query: String,
    nowMs: Long = System.currentTimeMillis()
): List<CallDateSection> {
    val sorted = filterAndSortCallRecords(callRecords, filter, query)
    if (sorted.isEmpty()) return emptyList()

    val cal = Calendar.getInstance().apply {
        timeInMillis = nowMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val todayStartMs = cal.timeInMillis
    cal.add(Calendar.DAY_OF_YEAR, -1)
    val yesterdayStartMs = cal.timeInMillis

    val todayRecords = ArrayList<CallRecord>()
    val yesterdayRecords = ArrayList<CallRecord>()
    val earlierRecords = ArrayList<CallRecord>()

    for (i in sorted.indices) {
        val record = sorted[i]
        val ts = record.timestampMs
        when {
            ts >= todayStartMs -> todayRecords.add(record)
            ts >= yesterdayStartMs -> yesterdayRecords.add(record)
            else -> earlierRecords.add(record)
        }
    }

    val sections = ArrayList<CallDateSection>(3)
    if (todayRecords.isNotEmpty()) {
        sections.add(CallDateSection(CallDateBucket.TODAY, mergeConsecutiveRecords(todayRecords)))
    }
    if (yesterdayRecords.isNotEmpty()) {
        sections.add(CallDateSection(CallDateBucket.YESTERDAY, mergeConsecutiveRecords(yesterdayRecords)))
    }
    if (earlierRecords.isNotEmpty()) {
        sections.add(CallDateSection(CallDateBucket.EARLIER, mergeConsecutiveRecords(earlierRecords)))
    }
    return sections
}

fun getTodayAndYesterdayStartMs(nowMs: Long = System.currentTimeMillis()): Pair<Long, Long> {
    val cal = Calendar.getInstance().apply {
        timeInMillis = nowMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val todayStartMs = cal.timeInMillis
    cal.add(Calendar.DAY_OF_YEAR, -1)
    val yesterdayStartMs = cal.timeInMillis
    return todayStartMs to yesterdayStartMs
}

fun getCallDateBucket(timestampMs: Long, todayStartMs: Long, yesterdayStartMs: Long): CallDateBucket {
    return when {
        timestampMs >= todayStartMs -> CallDateBucket.TODAY
        timestampMs >= yesterdayStartMs -> CallDateBucket.YESTERDAY
        else -> CallDateBucket.EARLIER
    }
}

