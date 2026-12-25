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

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import android.view.View
import androidx.core.content.edit
import androidx.core.text.layoutDirection
import java.util.Locale

data class SupportedLanguage(
    val tag: String,
    val nativeName: String,
    val englishName: String
)

object LocaleHelper {
    private const val PREFS_NAME = "secure_dialer_locale"
    private const val KEY_LANG = "app_language_tag"
    private const val KEY_LM_SYNCED = "app_language_lm_synced"
    private val INITIAL_SYSTEM_LOCALE: Locale = readSystemConfigurationLocale()

    val SUPPORTED_LANGUAGES = listOf(
        SupportedLanguage("", "", ""),
        SupportedLanguage("en", "English", "English"),
        SupportedLanguage("ar", "العربية", "Arabic"),
        SupportedLanguage("de", "Deutsch", "German"),
        SupportedLanguage("es", "Español", "Spanish"),
        SupportedLanguage("fr", "Français", "French"),
        SupportedLanguage("hi", "हिन्दी", "Hindi"),
        SupportedLanguage("ja", "日本語", "Japanese"),
        SupportedLanguage("pl", "Polski", "Polish"),
        SupportedLanguage("pt", "Português", "Portuguese"),
        SupportedLanguage("ru", "Русский", "Russian"),
        SupportedLanguage("tr", "Türkçe", "Turkish"),
        SupportedLanguage("zh", "中文", "Chinese")
    )

    private fun readSystemConfigurationLocale(): Locale {
        return try {
            val sysConfig = Resources.getSystem().configuration
            if (!sysConfig.locales.isEmpty) sysConfig.locales.get(0) else Locale.getDefault()
        } catch (_: Throwable) {
            Locale.getDefault()
        }
    }

    internal fun getSystemDefaultLocale(): Locale {
        return try {
            val sysConfig = Resources.getSystem().configuration
            val sysLocale = if (!sysConfig.locales.isEmpty) sysConfig.locales.get(0) else null
            sysLocale ?: INITIAL_SYSTEM_LOCALE
        } catch (_: Throwable) {
            INITIAL_SYSTEM_LOCALE
        }
    }

    internal fun normalizeToSupportedTag(rawTag: String): String {
        val cleaned = rawTag.trim()
        if (cleaned.isEmpty()) return ""
        val bcp47Candidate = cleaned.replace('_', '-')
        val parsed = Locale.forLanguageTag(bcp47Candidate)
        if (parsed.language.equals("zh", ignoreCase = true)) {
            return when {
                parsed.script.equals("Hans", ignoreCase = true) -> "zh-Hans"
                parsed.script.equals("Hant", ignoreCase = true) -> "zh-Hant"
                parsed.country.equals("TW", ignoreCase = true) ||
                    parsed.country.equals("HK", ignoreCase = true) ||
                    parsed.country.equals("MO", ignoreCase = true) -> "zh-Hant"
                parsed.country.equals("CN", ignoreCase = true) ||
                    parsed.country.equals("SG", ignoreCase = true) -> "zh-Hans"
                else -> "zh"
            }
        }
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
                if (lm != null) {
                    val appLocales = lm.applicationLocales
                    val osTag = if (appLocales.isEmpty) {
                        ""
                    } else {
                        normalizeToSupportedTag(appLocales.get(0)?.toLanguageTag().orEmpty())
                    }
                    if (osTag.isNotEmpty()) {
                        return osTag
                    }
                    val prefs = DirectBootPrefs.getReadOnlyPrefs(context, PREFS_NAME)
                    val wasLmSynced = prefs.getBoolean(KEY_LM_SYNCED, false)
                    if (!wasLmSynced) {
                        val prefsTag = prefs.getString(KEY_LANG, null)
                            ?.let { normalizeToSupportedTag(it) }
                        if (!prefsTag.isNullOrBlank()) {
                            return prefsTag
                        }
                    }
                    return ""
                }
            } catch (_: Throwable) {}
        }

        val prefs = DirectBootPrefs.getReadOnlyPrefs(context, PREFS_NAME)
        val prefsTagRaw = prefs.getString(KEY_LANG, null)
        return prefsTagRaw?.let { normalizeToSupportedTag(it) } ?: ""
    }

    fun setPersistedLanguageTag(context: Context, languageTag: String) {
        val normalized = normalizeToSupportedTag(languageTag)
        var lmSynced = false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                val lm = context.getSystemService(LocaleManager::class.java)
                if (lm != null) {
                    val localeList = if (normalized.isBlank()) {
                        LocaleList.getEmptyLocaleList()
                    } else {
                        LocaleList.forLanguageTags(normalized)
                    }
                    lm.applicationLocales = localeList
                    lmSynced = true
                }
            } catch (_: Throwable) {}
        }

        DirectBootPrefs.getPrefs(context, PREFS_NAME).edit {
            putString(KEY_LANG, normalized)
            if (lmSynced) {
                putBoolean(KEY_LM_SYNCED, true)
            }
        }
    }

    fun getActiveLocale(context: Context): Locale {
        val tag = getPersistedLanguageTag(context)
        return if (tag.isBlank()) {
            val locales = context.resources.configuration.locales
            if (!locales.isEmpty) locales.get(0) else getSystemDefaultLocale()
        } else {
            Locale.forLanguageTag(tag)
        }
    }

    internal fun resolveEffectiveLocale(context: Context, config: Configuration? = null): Locale {
        val tag = getPersistedLanguageTag(context)
        if (tag.isNotBlank()) return Locale.forLanguageTag(tag)
        val targetConfig = config ?: Resources.getSystem().configuration
        val sysLocale = if (!targetConfig.locales.isEmpty) targetConfig.locales.get(0) else null
        return sysLocale ?: getSystemDefaultLocale()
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
        config.setLocales(LocaleList(targetLocale))
        config.setLayoutDirection(targetLocale)

        return context.createConfigurationContext(config)
    }

    fun isRtlLocale(locale: Locale = Locale.getDefault()): Boolean {
        return locale.layoutDirection == View.LAYOUT_DIRECTION_RTL
    }

    fun formatLtrIsolate(value: String, forceIsolate: Boolean = isRtlLocale()): String {
        if (value.isEmpty() || !forceIsolate) return value
        if (value.startsWith('\u2066') && value.endsWith('\u2069')) return value
        return "\u2066$value\u2069"
    }
}
