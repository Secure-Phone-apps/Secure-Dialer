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

import android.content.Context
import android.text.format.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

object DateTimeFormatHelper {

    private val patternCache = ConcurrentHashMap<String, String>()
    private val threadLocalFormatters = object : ThreadLocal<HashMap<String, SimpleDateFormat>>() {
        override fun initialValue(): HashMap<String, SimpleDateFormat> = HashMap()
    }

    fun getCachedPattern(locale: Locale, skeleton: String): String {
        val key = "${locale.toLanguageTag()}|$skeleton"
        patternCache[key]?.let { return it }
        val resolved = try {
            DateFormat.getBestDateTimePattern(locale, skeleton)
        } catch (_: Exception) {
            skeleton
        }
        patternCache.putIfAbsent(key, resolved)
        return resolved
    }

    fun getThreadFormatter(locale: Locale, skeleton: String): SimpleDateFormat {
        val tz = TimeZone.getDefault()
        val map = threadLocalFormatters.get()
            ?: HashMap<String, SimpleDateFormat>().also { threadLocalFormatters.set(it) }
        val key = "skel|${tz.id}|${tz.rawOffset}|${locale.toLanguageTag()}|$skeleton"
        val formatter = map.getOrPut(key) {
            SimpleDateFormat(getCachedPattern(locale, skeleton), locale).apply {
                timeZone = tz
            }
        }
        if (formatter.timeZone != tz) {
            formatter.timeZone = tz
        }
        return formatter
    }

    fun getThreadFormatterForPattern(locale: Locale, pattern: String): SimpleDateFormat {
        val tz = TimeZone.getDefault()
        val map = threadLocalFormatters.get()
            ?: HashMap<String, SimpleDateFormat>().also { threadLocalFormatters.set(it) }
        val key = "pat|${tz.id}|${tz.rawOffset}|${locale.toLanguageTag()}|$pattern"
        val formatter = map.getOrPut(key) {
            SimpleDateFormat(pattern, locale).apply {
                timeZone = tz
            }
        }
        if (formatter.timeZone != tz) {
            formatter.timeZone = tz
        }
        return formatter
    }

    fun formatShortDateTime(context: Context, timeMs: Long): String {
        val locale = io.github.securephoneapps.securedialer.ui.components.getCurrentLocale(context)
        val skeleton = if (DateFormat.is24HourFormat(context)) "MMM d, HH:mm" else "MMM d, h:mm a"
        return getThreadFormatter(locale, skeleton).format(Date(timeMs))
    }

    fun formatCallLogDateTime(context: Context, timeMs: Long): String {
        val locale = io.github.securephoneapps.securedialer.ui.components.getCurrentLocale(context)
        val skeleton = if (DateFormat.is24HourFormat(context)) "MMM d, yy, HH:mm" else "MMM d, yy, h:mm a"
        return getThreadFormatter(locale, skeleton).format(Date(timeMs))
    }

    fun formatFullDateTime(context: Context, timeMs: Long): String {
        val locale = io.github.securephoneapps.securedialer.ui.components.getCurrentLocale(context)
        val skeleton = if (DateFormat.is24HourFormat(context)) "MMM d, yyyy, HH:mm" else "MMM d, yyyy, h:mm a"
        return getThreadFormatter(locale, skeleton).format(Date(timeMs))
    }

    fun formatTimeOnly(context: Context, timeMs: Long): String {
        val locale = io.github.securephoneapps.securedialer.ui.components.getCurrentLocale(context)
        val skeleton = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
        return getThreadFormatter(locale, skeleton).format(Date(timeMs))
    }

    fun formatDateOnly(context: Context, timeMs: Long): String {
        val locale = io.github.securephoneapps.securedialer.ui.components.getCurrentLocale(context)
        return getThreadFormatter(locale, "EEE, MMM d, yyyy").format(Date(timeMs))
    }

    fun formatStoredTimestampForDisplay(context: Context, storedTimestamp: String): String {
        val trimmed = storedTimestamp.trim()
        if (trimmed.length >= 10 && trimmed.all { it.isDigit() }) {
            val epochMs = trimmed.toLongOrNull()
            if (epochMs != null && epochMs > 0L) {
                return formatShortDateTime(context, epochMs)
            }
        }
        return storedTimestamp
    }
}
