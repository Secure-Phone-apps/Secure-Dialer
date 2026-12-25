/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.util

import android.util.Log
import androidx.annotation.VisibleForTesting
import io.github.securephoneapps.securedialer.BuildConfig

/**
 * Privacy-safe diagnostic logger that emits logs ONLY in debug builds and
 * strips/redacts potential PII (phone numbers, ICCIDs, emails, tel/sms URIs).
 * Never pass caller names, raw numbers, ICCIDs, emails, or call notes to this logger.
 */
object DebugLog {

    @VisibleForTesting
    internal var debugOverrideForTests: Boolean? = null

    private val emailRegex = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val piiUriRegex = Regex("(?i)(?:tel|smsto|sms|mailto|content|file):[^\\s,;)]+")
    private val contactNameRegex = Regex("(?i)\\b(contact|caller)\\s+(?:name\\s*[:=]\\s*)?(?-i:[A-Z][A-Za-z.'-]*(?:\\s+[A-Z][A-Za-z.'-]*){0,2})")
    private val phoneOrIccidRegex = Regex("\\+?(?:\\d[\\s\\-().]*){5,}\\d")

    internal fun isLoggingEnabled(): Boolean = debugOverrideForTests ?: BuildConfig.DEBUG

    @VisibleForTesting
    internal fun sanitizeMessage(message: String): String {
        if (message.isEmpty()) return ""
        return message
            .replace(piiUriRegex, "<redacted-uri>")
            .replace(emailRegex, "<redacted-email>")
            .replace(contactNameRegex) { match -> "${match.groupValues[1]} <redacted-name>" }
            .replace(phoneOrIccidRegex, "<redacted-number>")
    }

    @VisibleForTesting
    internal fun formatSafeMessage(message: String, throwable: Throwable? = null): String {
        val base = sanitizeMessage(message)
        if (throwable == null) return base
        val exName = throwable.javaClass.simpleName.ifBlank { "Exception" }
        val exMsg = sanitizeMessage(throwable.message.orEmpty()).take(160)
        return if (exMsg.isNotBlank()) "$base [$exName: $exMsg]" else "$base [$exName]"
    }

    fun d(tag: String, message: String, throwable: Throwable? = null) {
        if (!isLoggingEnabled()) return
        val formatted = formatSafeMessage(message, throwable)
        try {
            Log.d(tag, formatted)
        } catch (_: Throwable) {
            // Pure JVM unit test without Android Log stub
        }
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        if (!isLoggingEnabled()) return
        val formatted = formatSafeMessage(message, throwable)
        try {
            Log.w(tag, formatted)
        } catch (_: Throwable) {
            // Pure JVM unit test without Android Log stub
        }
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        if (!isLoggingEnabled()) return
        val formatted = formatSafeMessage(message, throwable)
        try {
            Log.e(tag, formatted)
        } catch (_: Throwable) {
            // Pure JVM unit test without Android Log stub
        }
    }
}
