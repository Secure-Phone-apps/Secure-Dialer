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

package io.github.securephoneapps.securedialer.util

import android.content.Context
import android.text.format.DateFormat
import java.text.SimpleDateFormat
import java.util.Date

object DateTimeFormatHelper {

    fun formatShortDateTime(context: Context, timeMs: Long): String {
        val locale = io.github.securephoneapps.securedialer.ui.components.getCurrentLocale(context)
        val skeleton = if (DateFormat.is24HourFormat(context)) "MMM d, HH:mm" else "MMM d, h:mm a"
        val pattern = try {
            DateFormat.getBestDateTimePattern(locale, skeleton)
        } catch (_: Exception) {
            skeleton
        }
        return SimpleDateFormat(pattern, locale).format(Date(timeMs))
    }

    fun formatFullDateTime(context: Context, timeMs: Long): String {
        val locale = io.github.securephoneapps.securedialer.ui.components.getCurrentLocale(context)
        val skeleton = if (DateFormat.is24HourFormat(context)) "MMM d, yyyy, HH:mm" else "MMM d, yyyy, h:mm a"
        val pattern = try {
            DateFormat.getBestDateTimePattern(locale, skeleton)
        } catch (_: Exception) {
            skeleton
        }
        return SimpleDateFormat(pattern, locale).format(Date(timeMs))
    }

    fun formatTimeOnly(context: Context, timeMs: Long): String {
        val locale = io.github.securephoneapps.securedialer.ui.components.getCurrentLocale(context)
        val skeleton = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
        val pattern = try {
            DateFormat.getBestDateTimePattern(locale, skeleton)
        } catch (_: Exception) {
            skeleton
        }
        return SimpleDateFormat(pattern, locale).format(Date(timeMs))
    }

    fun formatDateOnly(context: Context, timeMs: Long): String {
        val locale = io.github.securephoneapps.securedialer.ui.components.getCurrentLocale(context)
        val pattern = try {
            DateFormat.getBestDateTimePattern(locale, "EEE, MMM d, yyyy")
        } catch (_: Exception) {
            "EEE, MMM d, yyyy"
        }
        return SimpleDateFormat(pattern, locale).format(Date(timeMs))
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
