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

package com.example.util

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import android.text.TextUtils
import android.view.View
import java.util.Locale

data class SupportedLanguage(
    val tag: String,
    val nativeName: String,
    val englishName: String
)

object LocaleHelper {
    private const val PREFS_NAME = "secure_dialer_locale"
    private const val KEY_LANG = "app_language_tag"
    private val INITIAL_SYSTEM_LOCALE: Locale = readSystemConfigurationLocale()

    val SUPPORTED_LANGUAGES = listOf(
        SupportedLanguage("", "System Default", "System Default"),
        SupportedLanguage("en", "English", "English"),
        SupportedLanguage("ar", "العربية", "Arabic"),
        SupportedLanguage("de", "Deutsch", "German"),
        SupportedLanguage("es", "Español", "Spanish"),
        SupportedLanguage("fr", "Français", "French"),
        SupportedLanguage("hi", "हिन्दी", "Hindi"),
        SupportedLanguage("ja", "日本語", "Japanese"),
        SupportedLanguage("pl", "Polski", "Polish"),
        SupportedLanguage("pt", "Português", "Portuguese"),
        SupportedLanguage("tr", "Türkçe", "Turkish"),
        SupportedLanguage("zh", "中文", "Chinese")
    )

    private fun readSystemConfigurationLocale(): Locale {
        return try {
            val sysConfig = Resources.getSystem().configuration
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                if (!sysConfig.locales.isEmpty) sysConfig.locales.get(0) else Locale.getDefault()
            } else {
                @Suppress("DEPRECATION")
                sysConfig.locale ?: Locale.getDefault()
            }
        } catch (_: Throwable) {
            Locale.getDefault()
        }
    }

    internal fun getSystemDefaultLocale(): Locale {
        return try {
            val sysConfig = Resources.getSystem().configuration
            val sysLocale = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                if (!sysConfig.locales.isEmpty) sysConfig.locales.get(0) else null
            } else {
                @Suppress("DEPRECATION")
                sysConfig.locale
            }
            sysLocale ?: INITIAL_SYSTEM_LOCALE
        } catch (_: Throwable) {
            INITIAL_SYSTEM_LOCALE
        }
    }

    internal fun normalizeToSupportedTag(rawTag: String): String {
        val cleaned = rawTag.trim()
        if (cleaned.isEmpty()) return ""
        val exact = SUPPORTED_LANGUAGES.firstOrNull { it.tag.equals(cleaned, ignoreCase = true) }
        if (exact != null) return exact.tag
        val langPart = cleaned.substringBefore('-').substringBefore('_')
        val byLanguage = SUPPORTED_LANGUAGES.firstOrNull { it.tag.equals(langPart, ignoreCase = true) }
        return byLanguage?.tag ?: cleaned
    }

    fun getPersistedLanguageTag(context: Context): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                val lm = context.getSystemService(LocaleManager::class.java)
                val appLocales = lm?.applicationLocales
                if (appLocales != null && !appLocales.isEmpty) {
                    val primary = appLocales.get(0)?.toLanguageTag().orEmpty()
                    if (primary.isNotBlank()) {
                        return normalizeToSupportedTag(primary)
                    }
                }
            } catch (_: Throwable) {}
        }
        return normalizeToSupportedTag(
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LANG, "") ?: ""
        )
    }

    fun setPersistedLanguageTag(context: Context, languageTag: String) {
        val normalized = normalizeToSupportedTag(languageTag)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANG, normalized)
            .apply()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                val lm = context.getSystemService(LocaleManager::class.java)
                val localeList = if (normalized.isBlank()) {
                    LocaleList.getEmptyLocaleList()
                } else {
                    LocaleList.forLanguageTags(normalized)
                }
                lm?.applicationLocales = localeList
            } catch (_: Throwable) {}
        }
    }

    fun getActiveLocale(context: Context): Locale {
        val tag = getPersistedLanguageTag(context)
        return if (tag.isBlank()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val locales = context.resources.configuration.locales
                if (!locales.isEmpty) locales.get(0) else getSystemDefaultLocale()
            } else {
                @Suppress("DEPRECATION")
                context.resources.configuration.locale ?: getSystemDefaultLocale()
            }
        } else {
            Locale.forLanguageTag(tag)
        }
    }

    fun applyLocale(context: Context): Context {
        val tag = getPersistedLanguageTag(context)
        val targetLocale = if (tag.isBlank()) {
            getSystemDefaultLocale()
        } else {
            Locale.forLanguageTag(tag)
        }
        Locale.setDefault(targetLocale)

        val config = Configuration(context.resources.configuration)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            config.setLocales(LocaleList(targetLocale))
        } else {
            @Suppress("DEPRECATION")
            config.locale = targetLocale
        }
        config.setLayoutDirection(targetLocale)

        return context.createConfigurationContext(config)
    }

    fun isRtlLocale(locale: Locale = Locale.getDefault()): Boolean {
        return TextUtils.getLayoutDirectionFromLocale(locale) == View.LAYOUT_DIRECTION_RTL
    }

    fun formatLtrIsolate(value: String, forceIsolate: Boolean = isRtlLocale()): String {
        if (value.isEmpty() || !forceIsolate) return value
        if (value.startsWith('\u2066') && value.endsWith('\u2069')) return value
        return "\u2066$value\u2069"
    }
}
