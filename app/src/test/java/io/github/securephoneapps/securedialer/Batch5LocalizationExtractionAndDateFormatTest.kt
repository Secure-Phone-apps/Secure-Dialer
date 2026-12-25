package io.github.securephoneapps.securedialer

import android.app.NotificationManager
import android.content.Context
import android.content.res.Configuration
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.util.DateTimeFormatHelper
import io.github.securephoneapps.securedialer.util.MissedCallNotificationReceiver
import io.github.securephoneapps.securedialer.util.UssdManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Batch5LocalizationExtractionAndDateFormatTest {

    private fun localizedContext(base: Context, langTag: String): Context {
        val locale = Locale.forLanguageTag(langTag)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }

    @After
    fun tearDown() {
        UssdManager.dismissDialog()
    }

    @Test
    fun batch5ExtractedStringsResolveAndFormatAcrossLocales() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val enCtx = localizedContext(base, "en")

        val testLocales = listOf("de", "ar", "ja", "tr", "fr", "es", "hi", "pl", "pt", "ru", "zh")
        for (lang in testLocales) {
            val ctx = localizedContext(base, lang)

            // Task 5.1: Settings search categories & items resolve cleanly
            assertNotEquals(
                "search_cat_appearance should be localized for $lang",
                enCtx.getString(R.string.search_cat_appearance),
                ctx.getString(R.string.search_cat_appearance)
            )
            assertTrue(ctx.getString(R.string.search_item_biometric_app_lock).isNotBlank())
            assertTrue(ctx.getString(R.string.search_desc_biometric_app_lock).isNotBlank())

            // Task 5.2: Biometric, Privacy Tabs, Post-Call, USSD & Encrypted Backup
            assertTrue(ctx.getString(R.string.biometric_enable_title).isNotBlank())
            assertTrue(ctx.getString(R.string.biometric_disable_title).isNotBlank())
            assertTrue(ctx.getString(R.string.privacy_tab_security).isNotBlank())
            assertTrue(ctx.getString(R.string.privacy_tab_contacts_source).isNotBlank())
            assertTrue(ctx.getString(R.string.backup_encrypted_prompt).isNotBlank())

            val postCallMinSec = ctx.getString(R.string.post_call_ended_min_sec, 2, 15)
            assertTrue("post_call_ended_min_sec missing values in $lang: $postCallMinSec", postCallMinSec.contains(Regex("[2٢]")) && postCallMinSec.contains(Regex("(15|١٥)")))
            val postCallSec = ctx.getString(R.string.post_call_ended_sec, 42)
            assertTrue("post_call_ended_sec missing value in $lang: $postCallSec", postCallSec.contains(Regex("(42|٤٢)")))
            assertTrue(ctx.getString(R.string.post_call_sms_chip).isNotBlank())

            assertTrue(ctx.getString(R.string.ussd_device_info_title).isNotBlank())
            assertTrue(ctx.getString(R.string.ussd_imei_line, 1, "123456789012345").contains("123456789012345"))
            assertTrue(ctx.getString(R.string.ussd_failed_message, "Error", "*123#").contains("*123#"))

            // Task 5.3: Notifications & Active Call Alerts
            assertTrue(ctx.getString(R.string.notif_incoming_call_from, "Alice").contains("Alice"))
            assertTrue(ctx.getString(R.string.notif_conference_active_text, 3).contains(Regex("[3٣]")))
            assertTrue(ctx.getString(R.string.notif_channel_incoming_name).isNotBlank())
            assertTrue(ctx.getString(R.string.notif_channel_active_name).isNotBlank())
            assertTrue(ctx.getString(R.string.notif_channel_missed_name).isNotBlank())
        }
    }

    @Test
    fun ussdManagerProducesLocalizedDeviceInfoTitle() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val enCtx = localizedContext(base, "en")
        assertTrue(UssdManager.handleUssdOrMmi(enCtx, "*#06#"))
        assertEquals("Device Information", UssdManager.ussdDialogData.value?.title)
        UssdManager.dismissDialog()

        val deCtx = localizedContext(base, "de")
        assertTrue(UssdManager.handleUssdOrMmi(deCtx, "*#06#"))
        val deTitle = UssdManager.ussdDialogData.value?.title
        assertNotNull(deTitle)
        assertNotEquals("Device Information", deTitle)
    }

    @Test
    fun formatShortDateTimeRespectsSystem12hAnd24hSettings() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val enCtx = localizedContext(base, "en-US")

        val cal = Calendar.getInstance(Locale.US).apply {
            set(2026, Calendar.MAY, 15, 17, 5, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val testTimeMs = cal.timeInMillis

        Settings.System.putString(enCtx.contentResolver, Settings.System.TIME_12_24, "24")
        val formatted24 = DateTimeFormatHelper.formatShortDateTime(enCtx, testTimeMs)
        assertTrue("Expected 24-hour '17:05' pattern in '$formatted24'", formatted24.contains("17"))
        assertFalse("Did not expect AM/PM marker in 24-hour '$formatted24'", formatted24.contains("PM", ignoreCase = true))

        Settings.System.putString(enCtx.contentResolver, Settings.System.TIME_12_24, "12")
        val formatted12 = DateTimeFormatHelper.formatShortDateTime(enCtx, testTimeMs)
        assertTrue("Expected 12-hour '5:05' pattern in '$formatted12'", formatted12.contains("5:05"))
        assertTrue("Expected PM marker in 12-hour '$formatted12'", formatted12.contains("PM", ignoreCase = true))
    }

    @Test
    fun formatCallLogDateTimeIncludesTwoDigitYearAndRespectsClockFormat() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val enCtx = localizedContext(base, "en-US")

        val cal = Calendar.getInstance(Locale.US).apply {
            set(2026, Calendar.MAY, 15, 17, 5, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val testTimeMs = cal.timeInMillis

        Settings.System.putString(enCtx.contentResolver, Settings.System.TIME_12_24, "24")
        val formatted24 = DateTimeFormatHelper.formatCallLogDateTime(enCtx, testTimeMs)
        assertTrue("Expected 2-digit year '26' in '$formatted24'", formatted24.contains("26"))
        assertTrue("Expected 24-hour '17:05' pattern in '$formatted24'", formatted24.contains("17"))
        assertFalse("Did not expect AM/PM marker in 24-hour '$formatted24'", formatted24.contains("PM", ignoreCase = true))

        Settings.System.putString(enCtx.contentResolver, Settings.System.TIME_12_24, "12")
        val formatted12 = DateTimeFormatHelper.formatCallLogDateTime(enCtx, testTimeMs)
        assertTrue("Expected 2-digit year '26' in '$formatted12'", formatted12.contains("26"))
        assertTrue("Expected 12-hour '5:05' pattern in '$formatted12'", formatted12.contains("5:05"))
        assertTrue("Expected PM marker in 12-hour '$formatted12'", formatted12.contains("PM", ignoreCase = true))
    }

    @Test
    fun missedCallNotificationChannelUsesLocalizedStrings() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val esCtx = localizedContext(base, "es")
        val nm = esCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        MissedCallNotificationReceiver.ensureMissedCallChannel(esCtx, nm)
        val channel = nm.getNotificationChannel(MyInCallService.CHANNEL_MISSED)
        assertNotNull(channel)
        assertEquals(esCtx.getString(R.string.notif_channel_missed_name), channel?.name?.toString())
        assertEquals(esCtx.getString(R.string.notif_channel_missed_desc), channel?.description)
    }

    @Test
    fun tier3ExtractedStringsResolveAcrossAll11Locales() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val locales = listOf("en", "ar", "de", "es", "fr", "hi", "ja", "pl", "pt", "ru", "tr", "zh")

        for (lang in locales) {
            val ctx = localizedContext(base, lang)

            assertTrue(ctx.getString(R.string.label_potential_spoofed_number).isNotBlank())
            assertTrue(ctx.getString(R.string.desc_restore_call_pill).isNotBlank())
            assertTrue(ctx.getString(R.string.desc_minimize_camera_dot).isNotBlank())
            assertTrue(ctx.getString(R.string.label_sim_slot, 2).contains(Regex("[2٢]")))
            assertTrue(ctx.getString(R.string.whatsapp_web_link_suffix).isNotBlank())
            assertTrue(ctx.getString(R.string.whatsapp_auto_detected, "WhatsApp").contains("WhatsApp"))
            assertTrue(ctx.getString(R.string.whatsapp_business_label).isNotBlank())

            // Fake call scripts localized
            val officeScript = io.github.securephoneapps.securedialer.util.FakeCallVoicePlayer.getScript(ctx, "OFFICE")
            val familyScript = io.github.securephoneapps.securedialer.util.FakeCallVoicePlayer.getScript(ctx, "FAMILY")
            val friendScript = io.github.securephoneapps.securedialer.util.FakeCallVoicePlayer.getScript(ctx, "FRIEND")
            assertTrue("Office script empty in $lang", officeScript.isNotBlank())
            assertTrue("Family script empty in $lang", familyScript.isNotBlank())
            assertTrue("Friend script empty in $lang", friendScript.isNotBlank())

            // Language settings strings
            assertTrue(ctx.getString(R.string.settings_app_language).isNotBlank())
            assertTrue(ctx.getString(R.string.settings_app_language_sub).isNotBlank())
            assertTrue(ctx.getString(R.string.language_system_default).isNotBlank())

            // Up-to-date result whitespace trimmed
            val upToDate = ctx.getString(R.string.up_to_date_result, "2.0.0")
            assertFalse("up_to_date_result should not start with newline in $lang", upToDate.startsWith("\n"))
            assertFalse("up_to_date_result should not end with newline in $lang", upToDate.endsWith("\n"))
        }
    }

    @Test
    fun multiSimUssdHandlingAttachesRoutingExtras() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        // Verify isMmiOrUssdCode
        assertTrue(UssdManager.isMmiOrUssdCode("*123#"))
        assertTrue(UssdManager.isMmiOrUssdCode("*#06#"))
        assertTrue(UssdManager.isMmiOrUssdCode("#123#"))
        assertFalse(UssdManager.isMmiOrUssdCode("+15551234567"))
        assertFalse(UssdManager.isMmiOrUssdCode("123456"))

        // Invoking with multi-SIM params on IMEI code
        val handled = UssdManager.handleUssdOrMmi(
            context = base,
            code = "*#06#",
            subscriptionId = 2,
            simSlot = 2
        )
        assertTrue(handled)
        assertNotNull(UssdManager.ussdDialogData.value)
    }
}
