/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.model

import androidx.compose.runtime.Immutable

/**
 * Visual theme mode preference for the application.
 * - [SYSTEM]: Dynamically follows the Android system-wide night mode setting.
 * - [LIGHT]: Forces the application into light theme.
 * - [DARK]: Forces the application into dark theme.
 */
@Immutable
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK;

    companion object {
        fun fromString(value: String?): ThemeMode {
            if (value.isNullOrBlank()) return SYSTEM
            return entries.find { it.name.equals(value, ignoreCase = true) } ?: SYSTEM
        }
    }
}
