/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.app.Application
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.util.LocaleHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE])
class Option1LocalizationOverhaulTest {

    private lateinit var app: Application

    private val allLocales = listOf("en", "ar", "de", "es", "fr", "hi", "ja", "pl", "pt", "ru", "tr", "zh")

    private class TrackingDialerActivity : BaseDialerActivity() {
        var recreateCount: Int = 0
        override fun recreate() {
            recreateCount++
        }
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        LocaleHelper.setPersistedLanguageTag(app, "")
    }

    @After
    fun tearDown() {
        LocaleHelper.setPersistedLanguageTag(app, "")
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun localizedContext(langTag: String): Context {
        val locale = Locale.forLanguageTag(langTag)
        val config = Configuration(app.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return app.createConfigurationContext(config)
    }

    @Test
    fun rewrittenGermanJapaneseArabicFrenchChineseStringsAreAccurateAndNonTruncated() {
        val de = localizedContext("de")
        assertTrue(de.getString(R.string.settings_call_log_filters_sub).contains("Schnellfilter-Chips"))
        assertTrue(de.getString(R.string.settings_call_log_dashboard_sub).contains("Gesprächszeit"))
        assertTrue(de.getString(R.string.settings_backup_restore_sub).contains("JSON-Datei"))
        assertTrue(de.getString(R.string.app_locked_desc).contains("Gerätesperre"))
        assertTrue(de.getString(R.string.about_app_desc).contains("lokal auf Ihrem Gerät"))
        assertTrue(de.getString(R.string.settings_support_desc).contains("Übersetzungen"))
        assertTrue(de.getString(R.string.vcf_migration_desc).contains(".vcf"))
        assertTrue(de.getString(R.string.backup_export_desc).contains("AES-256"))
        assertTrue(de.getString(R.string.backup_restore_desc).contains("Sicherung wiederherstellen"))
        assertTrue(de.getString(R.string.no_blocked_numbers_desc).contains("nicht mehr anrufen"))
        assertTrue(de.getString(R.string.settings_pocket_protection_sub).contains("Näherungssensor"))
        assertTrue(de.getString(R.string.about_mission_desc).contains("Datenschutz"))

        val ja = localizedContext("ja")
        assertEquals("不在着信", ja.getString(R.string.filter_missed))
        assertEquals("非通知", ja.getString(R.string.private_number))

        val ar = localizedContext("ar")
        assertEquals("اسأل دائماً", ar.getString(R.string.sim_ask))
        assertEquals("الخصوصية وحول التطبيق", ar.getString(R.string.cat_privacy_security_about))

        val fr = localizedContext("fr")
        assertEquals("En attente", fr.getString(R.string.hold))
        assertTrue(fr.getString(R.string.settings_backup_restore_sub).startsWith("Restaurer"))

        val zh = localizedContext("zh")
        assertEquals("隐藏号码", zh.getString(R.string.private_number))
    }

    @Test
    fun all22PluralsResolveAndFormatCleanlyAcrossAll11LocalesAndQuantities() {
        val pluralIds = listOf(
            R.plurals.search_results_count,
            R.plurals.calls_count,
            R.plurals.conference,
            R.plurals.spam_numbers_blocked,
            R.plurals.blocklist_import_count_success,
            R.plurals.spam_import_count_success,
            R.plurals.call_notes_count_title,
            R.plurals.call_notes_count_badge,
            R.plurals.timer_seconds_format,
            R.plurals.schedule_sequential_calls,
            R.plurals.schedule_escape_call,
            R.plurals.callback_reminders_active,
            R.plurals.callback_reminders_completed,
            R.plurals.multi_select_title,
            R.plurals.confirm_delete_contacts_title,
            R.plurals.confirm_delete_contacts_msg,
            R.plurals.vcf_imported_summary,
            R.plurals.toast_moved_to_private_vault,
            R.plurals.toast_deleted_contacts,
            R.plurals.missed_calls_notification_title,
            R.plurals.conference_participants_count
        )
        val quantities = listOf(0, 1, 2, 3, 5, 11, 22)

        for (lang in allLocales) {
            val ctx = localizedContext(lang)
            for (pId in pluralIds) {
                for (qty in quantities) {
                    val formatted = ctx.resources.getQuantityString(pId, qty, qty)
                    assertTrue("Empty plural output for $lang/$pId qty=$qty", formatted.isNotBlank())
                    assertFalse("Unresolved format placeholder in $lang/$pId qty=$qty: $formatted", formatted.contains("%1"))
                }
            }
            for (qty in quantities) {
                val missedAndTime = ctx.resources.getQuantityString(R.plurals.summary_missed_and_time, qty, qty, "04:12")
                assertTrue(missedAndTime.contains("04:12"))
                assertFalse(missedAndTime.contains("%2"))
            }
        }

        // Verify distinct Polish CLDR forms at runtime
        val pl = localizedContext("pl")
        assertEquals("1 połączenie", pl.resources.getQuantityString(R.plurals.calls_count, 1, 1))
        assertEquals("2 połączenia", pl.resources.getQuantityString(R.plurals.calls_count, 2, 2))
        assertEquals("5 połączeń", pl.resources.getQuantityString(R.plurals.calls_count, 5, 5))

        // Verify distinct Russian CLDR forms at runtime
        val ru = localizedContext("ru")
        assertEquals("1 вызов", ru.resources.getQuantityString(R.plurals.calls_count, 1, 1))
        assertEquals("2 вызова", ru.resources.getQuantityString(R.plurals.calls_count, 2, 2))
        assertEquals("5 вызовов", ru.resources.getQuantityString(R.plurals.calls_count, 5, 5))

        // Verify Arabic CLDR forms at runtime
        val ar = localizedContext("ar")
        assertNotEquals(
            ar.resources.getQuantityString(R.plurals.calls_count, 1, 1),
            ar.resources.getQuantityString(R.plurals.calls_count, 2, 2)
        )
        assertNotEquals(
            ar.resources.getQuantityString(R.plurals.calls_count, 2, 2),
            ar.resources.getQuantityString(R.plurals.calls_count, 5, 5)
        )
    }

    @Test
    fun android13PlusExternalLocaleManagerChangeSyncsWithLocaleHelperAndActivityResume() {
        val lm = app.getSystemService(LocaleManager::class.java)

        // Start in System Default
        LocaleHelper.setPersistedLanguageTag(app, "")
        assertEquals("", LocaleHelper.getPersistedLanguageTag(app))

        // Launch activity in System Default
        val controller = Robolectric.buildActivity(TrackingDialerActivity::class.java).create().start().resume()
        val activity = controller.get()
        assertEquals(0, activity.recreateCount)

        // Simulate user changing App Language externally in OS Settings -> App Languages to Japanese
        lm.applicationLocales = LocaleList.forLanguageTags("ja")
        assertEquals("ja", LocaleHelper.getPersistedLanguageTag(app))

        val jaApplied = LocaleHelper.applyLocale(app)
        assertEquals("ja", jaApplied.resources.configuration.locales[0].language)

        // Returning to activity triggers recreation automatically via onResume()
        controller.pause().resume()
        assertEquals("External OS App Language change should trigger recreate()", 1, activity.recreateCount)

        // Simulate user reverting App Language externally back to System Default
        lm.applicationLocales = LocaleList.getEmptyLocaleList()
        assertEquals("", LocaleHelper.getPersistedLanguageTag(app))

        controller.pause().stop().destroy()
    }

    @Test
    fun extractedDefaultAndCarrierStringsResolveAcrossAll11Locales() {
        for (lang in allLocales) {
            val ctx = localizedContext(lang)
            assertTrue(ctx.getString(R.string.label_default_number).isNotBlank())
            assertTrue(ctx.getString(R.string.badge_default_short).isNotBlank())
            assertTrue(ctx.getString(R.string.cd_set_default_number).isNotBlank())
            assertTrue(ctx.getString(R.string.label_main).isNotBlank())
            assertTrue(ctx.getString(R.string.label_custom).isNotBlank())
            assertTrue(ctx.getString(R.string.label_default_carrier).isNotBlank())
            assertTrue(ctx.getString(R.string.label_mobile_network).isNotBlank())
            assertEquals("A, B", localizedContext("en").getString(R.string.callback_reminders_stats_format, "A", "B"))
        }
    }
}
