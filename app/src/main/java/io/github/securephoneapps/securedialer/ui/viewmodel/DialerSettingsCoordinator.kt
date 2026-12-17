/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.viewmodel

import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.securephoneapps.securedialer.*
import io.github.securephoneapps.securedialer.model.AppSetting
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class DialerSettingsCoordinator(
    private val repository: DialerRepository,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope
) {

    fun updateSettingString(key: String, value: String) {
        prefs.edit { putString(key, value) }
        scope.launch(Dispatchers.IO) {
            try {
                repository.awaitDao().insertSetting(AppSetting(key, value))
            } catch (_: Exception) {}
        }
    }

    fun updateSettingBoolean(key: String, value: Boolean) {
        prefs.edit { putBoolean(key, value) }
        scope.launch(Dispatchers.IO) {
            try {
                repository.awaitDao().insertSetting(AppSetting(key, value.toString()))
            } catch (_: Exception) {}
        }
    }

    fun updateSettingInt(key: String, value: Int) {
        prefs.edit { putInt(key, value) }
        scope.launch(Dispatchers.IO) {
            try {
                repository.awaitDao().insertSetting(AppSetting(key, value.toString()))
            } catch (_: Exception) {}
        }
    }

    fun updateThemeMode(
        mode: io.github.securephoneapps.securedialer.model.ThemeMode,
        systemDarkOverride: Boolean? = null,
        onDarkThemeEvaluated: (Boolean) -> Unit
    ) {
        updateSettingString("theme_mode", mode.name)
        val legacyDark = when (mode) {
            io.github.securephoneapps.securedialer.model.ThemeMode.DARK -> true
            io.github.securephoneapps.securedialer.model.ThemeMode.LIGHT -> false
            io.github.securephoneapps.securedialer.model.ThemeMode.SYSTEM -> {
                systemDarkOverride ?: run {
                    val uiMode = repository.context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
                    uiMode == android.content.res.Configuration.UI_MODE_NIGHT_YES
                }
            }
        }
        onDarkThemeEvaluated(legacyDark)
        updateSettingBoolean("is_dark_theme", legacyDark)
    }

    fun updateDarkTheme(dark: Boolean) {
        val mode = if (dark) io.github.securephoneapps.securedialer.model.ThemeMode.DARK else io.github.securephoneapps.securedialer.model.ThemeMode.LIGHT
        updateSettingString("theme_mode", mode.name)
        updateSettingBoolean("is_dark_theme", dark)
    }

    fun updateAmoledMode(amoled: Boolean, isDarkTheme: Boolean, onDarkThemeForceTrue: () -> Unit) {
        updateSettingBoolean("is_amoled_mode", amoled)
        if (amoled && !isDarkTheme) {
            onDarkThemeForceTrue()
            updateSettingString("theme_mode", io.github.securephoneapps.securedialer.model.ThemeMode.DARK.name)
            updateSettingBoolean("is_dark_theme", true)
        }
    }

    fun updateCustomColorHex(hex: String) {
        updateSettingString("custom_color_hex", hex)
    }

    fun updateM3Expressive(expressive: Boolean) {
        updateSettingBoolean("is_m3_expressive", expressive)
    }

    fun updateAvatarShapeType(shapeType: String) {
        updateSettingString("avatar_shape_type", shapeType)
    }

    fun updateUseDynamicColor(dynamic: Boolean) {
        updateSettingBoolean("use_dynamic_color", dynamic)
    }

    fun updateThemeColor(color: String) {
        updateSettingString("theme_color", color)
    }

    fun updateRowSwipeEnabled(enabled: Boolean) {
        updateSettingBoolean("is_row_swipe_enabled", enabled)
    }

    fun updateVibrateOnClickEnabled(enabled: Boolean) {
        RichHapticEngine.setHapticsEnabled(enabled)
        updateSettingBoolean("vibrate_on_click_enabled", enabled)
    }

    fun updatePreferredSim(sim: String) {
        prefs.edit { putString("preferred_sim", sim) }
        scope.launch(Dispatchers.IO) { repository.savePreferredSim(sim) }
    }

    fun updateVoicemailNumber(num: String) {
        scope.launch(Dispatchers.IO) { repository.saveVoicemailNumber(num) }
    }
}
