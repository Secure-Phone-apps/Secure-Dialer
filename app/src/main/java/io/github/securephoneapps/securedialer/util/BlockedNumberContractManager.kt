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

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.BlockedNumberContract
import io.github.securephoneapps.securedialer.data.DialerDao
import io.github.securephoneapps.securedialer.model.BlockedNumber
import io.github.securephoneapps.securedialer.model.extractPhoneDigits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Collections
import java.util.LinkedHashMap

/**
 * Native integration for system-wide and local call blocking + offline spam screening.
 * Combines Android's BlockedNumberContract with Room DB blocklist and spam_numbers
 * using normalized digits, suffix matching, and safe wildcard matching for maximum
 * compatibility across Android 9-17 and all OEM ROMs.
 */
object BlockedNumberContractManager {

    private class CompiledRule(rawRule: String) {
        val rule: String = rawRule.trim()
        val isValid: Boolean = isValidBlockRule(rule)
        val hasWildcard: Boolean = rule.contains('*')
        val ruleDialable: String = if (hasWildcard) extractDialableOrWildcard(rule) else extractDialable(rule)
        val ruleDigits: String = if (hasWildcard) extractDigitsOrWildcard(rule) else extractPhoneDigits(rule)
        val rawWildcardRegex: Regex? = if (hasWildcard && isValid) compileWildcardRegex(rule) else null
        val dialableWildcardRegex: Regex? = if (hasWildcard && isValid && ruleDialable.isNotEmpty()) {
            if (ruleDialable == rule) rawWildcardRegex else compileWildcardRegex(ruleDialable)
        } else null
        val digitsWildcardRegex: Regex? = if (hasWildcard && isValid && ruleDigits.isNotEmpty()) {
            when (ruleDigits) {
                rule -> rawWildcardRegex
                ruleDialable -> dialableWildcardRegex
                else -> compileWildcardRegex(ruleDigits)
            }
        } else null
    }

    private const val MAX_WILDCARD_PATTERN_LENGTH = 64
    private const val MAX_WILDCARD_SEGMENTS = 6

    private val regexCache: MutableMap<String, Regex> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Regex>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Regex>?): Boolean = size > 512
        }
    )
    private val compiledRuleCache: MutableMap<String, CompiledRule> = Collections.synchronizedMap(
        object : LinkedHashMap<String, CompiledRule>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CompiledRule>?): Boolean = size > 1024
        }
    )

    fun invalidateCaches() {
        compiledRuleCache.clear()
        regexCache.clear()
    }

    private fun extractDialable(raw: String): String {
        if (raw.isEmpty()) return ""
        val sb = StringBuilder(raw.length)
        for (i in 0 until raw.length) {
            val c = raw[i]
            if (c.isDigit() || c == '+') sb.append(c)
        }
        return sb.toString()
    }

    private fun extractDialableOrWildcard(raw: String): String {
        if (raw.isEmpty()) return ""
        val sb = StringBuilder(raw.length)
        for (i in 0 until raw.length) {
            val c = raw[i]
            if (c.isDigit() || c == '+' || c == '*') sb.append(c)
        }
        return sb.toString()
    }

    private fun extractDigitsOrWildcard(raw: String): String {
        if (raw.isEmpty()) return ""
        val sb = StringBuilder(raw.length)
        for (i in 0 until raw.length) {
            val c = raw[i]
            if (c.isDigit() || c == '*') sb.append(c)
        }
        return sb.toString()
    }

    private fun compileWildcardRegex(wildcardPattern: String): Regex? {
        if (wildcardPattern.isEmpty() || wildcardPattern.length > MAX_WILDCARD_PATTERN_LENGTH * 4) {
            return null
        }
        val collapsed = buildString(minOf(wildcardPattern.length, MAX_WILDCARD_PATTERN_LENGTH)) {
            var prevStar = false
            for (i in 0 until wildcardPattern.length) {
                val c = wildcardPattern[i]
                if (c == '*') {
                    if (!prevStar) {
                        append(c)
                        prevStar = true
                    }
                } else {
                    append(c)
                    prevStar = false
                }
                if (length > MAX_WILDCARD_PATTERN_LENGTH) return null
            }
        }
        if (collapsed.isEmpty()) return null
        regexCache[collapsed]?.let { return it }
        val segments = collapsed.split('*')
        if (segments.size > MAX_WILDCARD_SEGMENTS) return null
        val regexString = segments.joinToString(".*") { Regex.escape(it) }
        return try {
            val compiled = Regex("^$regexString$", RegexOption.IGNORE_CASE)
            regexCache[collapsed] = compiled
            compiled
        } catch (_: Exception) {
            null
        }
    }

    private fun getCompiledRule(rulePattern: String): CompiledRule {
        compiledRuleCache[rulePattern]?.let { return it }
        return CompiledRule(rulePattern).also { compiled ->
            compiledRuleCache[rulePattern] = compiled
        }
    }

    /**
     * Rejects empty, punctuation-only, or bare wildcard rules (e.g. "*", "***", "+*")
     * that would silently match and block every incoming/outgoing call.
     */
    fun isValidBlockRule(rulePattern: String): Boolean {
        val rule = rulePattern.trim()
        if (rule.isEmpty()) return false
        for (i in 0 until rule.length) {
            if (rule[i].isLetterOrDigit()) return true
        }
        return false
    }

    private fun matchesCompiledRule(
        candidate: String,
        candidateDialable: String,
        candidateDigits: String,
        compiled: CompiledRule
    ): Boolean {
        if (candidate.isEmpty() || !compiled.isValid) return false
        if (candidate.equals(compiled.rule, ignoreCase = true)) return true

        if (compiled.hasWildcard) {
            if (compiled.rawWildcardRegex?.matches(candidate) == true) return true
            if (candidateDialable.isNotEmpty() && compiled.dialableWildcardRegex?.matches(candidateDialable) == true) {
                return true
            }
            if (candidateDigits.isNotEmpty() && compiled.digitsWildcardRegex?.matches(candidateDigits) == true) {
                return true
            }
            return false
        }

        if (candidateDialable.isNotEmpty() && candidateDialable == compiled.ruleDialable) return true
        if (candidateDigits.isNotEmpty() && candidateDigits == compiled.ruleDigits) return true

        if (candidateDigits.length >= 7 && compiled.ruleDigits.length >= 7) {
            val minLen = minOf(candidateDigits.length, compiled.ruleDigits.length, 10)
            if (minLen >= 7 && candidateDigits.regionMatches(
                    candidateDigits.length - minLen,
                    compiled.ruleDigits,
                    compiled.ruleDigits.length - minLen,
                    minLen
                )
            ) {
                return true
            }
        }
        return false
    }

    /**
     * Pure deterministic matcher supporting:
     * - Exact trimmed matches
     * - Formatted vs digit-normalized matches (e.g. "+1 (555) 123-4567" vs "5551234567")
     * - Trailing country-code agnostic suffix comparison when both have >= 7 digits
     * - Safe wildcard rules using '*' (e.g. "+1800*", "*555*", "800*")
     */
    fun matchesRule(candidateNumber: String, rulePattern: String): Boolean {
        val candidate = candidateNumber.trim()
        if (candidate.isEmpty()) return false
        val compiled = getCompiledRule(rulePattern)
        if (!compiled.isValid) return false
        return matchesCompiledRule(
            candidate = candidate,
            candidateDialable = extractDialable(candidate),
            candidateDigits = extractPhoneDigits(candidate),
            compiled = compiled
        )
    }

    fun matchesAnyRule(
        number: String,
        rules: Collection<String>,
        context: Context? = null
    ): Boolean {
        val trimmed = number.trim()
        if (trimmed.isEmpty() || rules.isEmpty()) return false
        try {
            if (context != null && io.github.securephoneapps.securedialer.CallManager.isEmergencyNumber(trimmed, context)) {
                return false
            }
        } catch (_: Exception) {}

        val candidateDialable = extractDialable(trimmed)
        val candidateDigits = extractPhoneDigits(trimmed)
        for (rule in rules) {
            if (matchesCompiledRule(trimmed, candidateDialable, candidateDigits, getCompiledRule(rule))) {
                return true
            }
        }
        return false
    }

    const val PREF_BLOCK_UNKNOWN_PRIVATE = "is_block_unknown_private_enabled"

    private val UNKNOWN_NUMBER_TOKENS = setOf(
        "-1", "-2", "-3", "unknown", "private", "restricted", "anonymous", "p"
    )

    fun isPrivateOrUnknownNumber(
        number: String,
        presentation: Int = android.telecom.TelecomManager.PRESENTATION_ALLOWED
    ): Boolean {
        if (presentation == android.telecom.TelecomManager.PRESENTATION_RESTRICTED ||
            presentation == android.telecom.TelecomManager.PRESENTATION_UNKNOWN ||
            presentation == android.telecom.TelecomManager.PRESENTATION_PAYPHONE
        ) {
            return true
        }
        val trimmed = number.trim()
        if (trimmed.isEmpty()) return true
        val lower = trimmed.lowercase(java.util.Locale.ROOT)
        if (lower in UNKNOWN_NUMBER_TOKENS) return true
        val digits = trimmed.filter { it.isDigit() }
        return digits == "0"
    }

    suspend fun shouldBlockIncomingCall(
        context: Context,
        number: String,
        dao: DialerDao? = null,
        presentation: Int = android.telecom.TelecomManager.PRESENTATION_ALLOWED
    ): Boolean {
        val trimmed = number.trim()
        try {
            if (trimmed.isNotEmpty() && io.github.securephoneapps.securedialer.CallManager.isEmergencyNumber(trimmed, context)) {
                return false
            }
        } catch (_: Exception) {}

        if (isPrivateOrUnknownNumber(trimmed, presentation)) {
            val blockUnknownEnabled = try {
                dao?.getSetting(PREF_BLOCK_UNKNOWN_PRIVATE)?.toBooleanStrictOrNull()
                    ?: DirectBootPrefs.getPrefs(context, "dialer_prefs")
                        .getBoolean(PREF_BLOCK_UNKNOWN_PRIVATE, false)
            } catch (_: Exception) {
                DirectBootPrefs.getPrefs(context, "dialer_prefs")
                    .getBoolean(PREF_BLOCK_UNKNOWN_PRIVATE, false)
            }
            if (blockUnknownEnabled) return true
        }

        return isBlocked(context = context, number = trimmed, dao = dao, includeSpam = true)
    }

    suspend fun isBlocked(
        context: Context,
        number: String,
        dao: DialerDao? = null,
        includeSpam: Boolean = false
    ): Boolean =
        withContext(Dispatchers.IO) {
            val trimmed = number.trim()
            if (trimmed.isEmpty()) return@withContext false

            // CRITICAL SAFETY FIX: Emergency services must NEVER be blocked under any condition
            try {
                if (io.github.securephoneapps.securedialer.CallManager.isEmergencyNumber(trimmed, context)) return@withContext false
            } catch (_: Exception) {}

            val cleanNum = extractDialable(trimmed)
            val candidateDigits = extractPhoneDigits(trimmed)

            // 1. Check System BlockedNumberContract (requires default dialer or screening role)
            try {
                if (BlockedNumberContract.canCurrentUserBlockNumbers(context)) {
                    val isSystemBlocked = BlockedNumberContract.isBlocked(context, cleanNum) ||
                        BlockedNumberContract.isBlocked(context, trimmed)
                    if (isSystemBlocked) return@withContext true
                }
            } catch (_: Exception) {}

            // 2. Check Local Room Blocklist (PK fast path + bounded SQL candidate matching)
            if (dao != null) {
                val suffix7 = if (candidateDigits.length >= 7) candidateDigits.takeLast(7) else ""
                try {
                    val isLocalExact = (cleanNum.isNotEmpty() && dao.isBlocked(cleanNum)) ||
                        (trimmed != cleanNum && dao.isBlocked(trimmed))
                    if (isLocalExact) return@withContext true

                    val candidateBlocked = dao.findCandidateBlockedNumbers(
                        raw = trimmed,
                        clean = cleanNum,
                        digits = candidateDigits,
                        suffix7 = suffix7
                    )
                    for (rule in candidateBlocked) {
                        if (matchesCompiledRule(trimmed, cleanNum, candidateDigits, getCompiledRule(rule))) {
                            return@withContext true
                        }
                    }
                } catch (_: Exception) {}

                // 3. Check Offline Spam Database when screening incoming calls
                if (includeSpam) {
                    try {
                        val isSpamExact = (cleanNum.isNotEmpty() && dao.isSpamNumber(cleanNum)) ||
                            (trimmed != cleanNum && dao.isSpamNumber(trimmed))
                        if (isSpamExact) return@withContext true

                        val candidateSpam = dao.findCandidateSpamNumbers(
                            raw = trimmed,
                            clean = cleanNum,
                            digits = candidateDigits,
                            suffix7 = suffix7
                        )
                        for (rule in candidateSpam) {
                            if (matchesCompiledRule(trimmed, cleanNum, candidateDigits, getCompiledRule(rule))) {
                                return@withContext true
                            }
                        }
                    } catch (_: Exception) {}
                }
            }

            false
        }

    suspend fun blockNumber(context: Context, number: String, dao: DialerDao? = null): Boolean =
        withContext(Dispatchers.IO) {
            val trimmed = number.trim()
            if (!isValidBlockRule(trimmed)) return@withContext false

            // Never block emergency numbers
            try {
                if (io.github.securephoneapps.securedialer.CallManager.isEmergencyNumber(trimmed, context)) return@withContext false
            } catch (_: Exception) {}

            val cleanNum = if (trimmed.contains("*")) trimmed else trimmed.filter { it.isDigit() || it == '+' }
            var systemSuccess = false

            // Try System BlockedNumberContract first
            try {
                if (BlockedNumberContract.canCurrentUserBlockNumbers(context)) {
                    val values = ContentValues().apply {
                        put(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, trimmed)
                    }
                    val uri: Uri? = context.contentResolver.insert(
                        BlockedNumberContract.BlockedNumbers.CONTENT_URI,
                        values
                    )
                    systemSuccess = (uri != null)
                }
            } catch (_: Exception) {
                systemSuccess = false
            }

            // Always insert both normalized and raw formats into Room to ensure calls match across OEMs
            try {
                if (cleanNum.isNotEmpty()) {
                    dao?.insertBlockedNumber(BlockedNumber(number = cleanNum))
                }
                if (cleanNum != trimmed) {
                    dao?.insertBlockedNumber(BlockedNumber(number = trimmed))
                }
                invalidateCaches()
            } catch (_: Exception) {}

            systemSuccess
        }

    suspend fun unblockNumber(context: Context, number: String, dao: DialerDao? = null): Boolean =
        withContext(Dispatchers.IO) {
            val trimmed = number.trim()
            if (trimmed.isEmpty()) return@withContext false

            val cleanNum = if (trimmed.contains("*")) trimmed else trimmed.filter { it.isDigit() || it == '+' }
            var systemSuccess = false

            try {
                if (BlockedNumberContract.canCurrentUserBlockNumbers(context)) {
                    val count = context.contentResolver.delete(
                        BlockedNumberContract.BlockedNumbers.CONTENT_URI,
                        "${BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER} = ? OR ${BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER} = ?",
                        arrayOf(trimmed, cleanNum)
                    )
                    systemSuccess = (count > 0)
                }
            } catch (_: Exception) {
                systemSuccess = false
            }

            // Delete matching entries from local DB (including formatted equivalents)
            try {
                if (cleanNum.isNotEmpty()) {
                    dao?.deleteBlockedNumber(BlockedNumber(number = cleanNum))
                }
                dao?.deleteBlockedNumber(BlockedNumber(number = trimmed))
                dao?.getBlockedNumbersList()?.filter {
                    it.number == trimmed || it.number == cleanNum || (!trimmed.contains("*") && matchesRule(trimmed, it.number) && !it.number.contains("*"))
                }?.forEach { existing ->
                    dao.deleteBlockedNumber(existing)
                }
                invalidateCaches()
            } catch (_: Exception) {}

            systemSuccess
        }
}