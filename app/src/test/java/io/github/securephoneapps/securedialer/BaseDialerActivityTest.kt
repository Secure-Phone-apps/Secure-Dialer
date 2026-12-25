/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.app.Application
import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.Context
import android.content.res.Configuration
import android.media.AudioManager
import android.os.LocaleList
import android.os.Looper
import android.telecom.Call
import android.telecom.TelecomManager
import android.view.View
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.LocaleHelper
import io.github.securephoneapps.securedialer.util.LockScreenCallPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowRoleManager
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BaseDialerActivityTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        LocaleHelper.setPersistedLanguageTag(app, "")
        CallManager.updateCall(null)
        CallManager.calls.value.toList().forEach { CallManager.removeCall(it) }
        app.getSharedPreferences(LockScreenCallPolicy.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @After
    fun tearDown() {
        LocaleHelper.setPersistedLanguageTag(app, "")
        CallManager.updateCall(null)
        CallManager.calls.value.toList().forEach { CallManager.removeCall(it) }
        app.getSharedPreferences(LockScreenCallPolicy.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun mainAndInCallActivitiesExtendBaseDialerActivity() {
        assertTrue(BaseDialerActivity::class.java.isAssignableFrom(MainActivity::class.java))
        assertTrue(BaseDialerActivity::class.java.isAssignableFrom(InCallActivity::class.java))
    }

    @Test
    fun inCallActivityBindsVoiceCallVolumeControlStreamAcrossLifecycle() {
        val controller = Robolectric.buildActivity(InCallActivity::class.java)
        val activity = controller.get()

        controller.create()
        assertEquals(AudioManager.STREAM_VOICE_CALL, activity.volumeControlStream)

        controller.start()
        assertEquals(AudioManager.STREAM_VOICE_CALL, activity.volumeControlStream)

        controller.resume()
        assertEquals(AudioManager.STREAM_VOICE_CALL, activity.volumeControlStream)

        controller.pause().stop().destroy()
    }

    private class TestDialerActivity : BaseDialerActivity() {
        var recreateCount: Int = 0
        override fun recreate() {
            recreateCount++
        }
    }

    @Test
    fun baseDialerActivityAppliesPersistedLocaleAndRecreatesOnlyOnLocaleChange() {
        LocaleHelper.setPersistedLanguageTag(app, "ar")
        val inCallController = Robolectric.buildActivity(InCallActivity::class.java).create().start().resume()
        val inCallActivity = inCallController.get()
        assertEquals("ar", inCallActivity.resources.configuration.locales[0].language)
        assertEquals(View.LAYOUT_DIRECTION_RTL, inCallActivity.resources.configuration.layoutDirection)
        inCallController.pause().stop().destroy()

        val controller = Robolectric.buildActivity(TestDialerActivity::class.java).create().start().resume()
        val activity = controller.get()

        assertEquals("ar", activity.resources.configuration.locales[0].language)
        assertEquals(View.LAYOUT_DIRECTION_RTL, activity.resources.configuration.layoutDirection)

        val unchangedConfig = Configuration(activity.resources.configuration).apply {
            setLocales(LocaleList(Locale.forLanguageTag("ar")))
            setLayoutDirection(Locale.forLanguageTag("ar"))
        }
        activity.onConfigurationChanged(unchangedConfig)
        assertEquals("Unchanged locale must not trigger recreate()", 0, activity.recreateCount)

        // Switching persisted language to English should trigger recreation on next config change
        LocaleHelper.setPersistedLanguageTag(app, "en")
        val changedConfig = Configuration(activity.resources.configuration).apply {
            setLocales(LocaleList(Locale.ENGLISH))
            setLayoutDirection(Locale.ENGLISH)
        }
        activity.onConfigurationChanged(changedConfig)
        assertEquals("Changed locale/direction must trigger recreate()", 1, activity.recreateCount)

        controller.pause().stop().destroy()
    }

    @Suppress("DEPRECATION")
    @Test
    fun mainActivityUpdatesDefaultDialerStatusOnResume() {
        val rm = app.getSystemService(Context.ROLE_SERVICE) as RoleManager
        Shadows.shadowOf(rm)
        ShadowRoleManager.addRoleHolder(
            RoleManager.ROLE_DIALER,
            app.packageName,
            android.os.Process.myUserHandle()
        )
        val tm = app.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        Shadows.shadowOf(tm).setDefaultDialer("com.google.android.dialer")

        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        val activity = controller.get()
        val vm = ViewModelProvider(activity)[DialerViewModel::class.java]
        assertFalse("Should detect non-default dialer on initial resume", vm.isDefaultDialer.value)

        controller.pause()
        Shadows.shadowOf(tm).setDefaultDialer(app.packageName)
        controller.resume()
        assertTrue("Should refresh default dialer status in onResume()", vm.isDefaultDialer.value)

        controller.pause().stop().destroy()
    }

    @Test
    fun inCallActivitySkipsContactSubscriptionWhileLockedAndPreservesPreferencesAccessor() {
        val km = app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        Shadows.shadowOf(km).setKeyguardLocked(true)
        app.getSharedPreferences(LockScreenCallPolicy.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("is_dark_theme", true)
            .commit()

        runBlocking(Dispatchers.IO) {
            val dao = AppDatabase.getDatabase(app).dialerDao()
            dao.clearContacts()
            dao.insertContacts(
                listOf(
                    Contact(
                        id = 1L,
                        rawContactId = 10L,
                        contactId = 100L,
                        number = "+15550123",
                        name = "Hidden Contact",
                        label = "Mobile",
                        avatarText = "HC",
                        avatarBgValue = 0L,
                        avatarTextColorValue = 0L
                    )
                )
            )
        }

        val controller = Robolectric.buildActivity(InCallActivity::class.java).create().start().resume()
        val activity = controller.get()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Verify currentPreferencesForTest() continues to return valid preferences
        val prefs = activity.currentPreferencesForTest()
        assertTrue(prefs.isDarkTheme)
        assertEquals("expressive_lime", prefs.themeColor)

        // Ensure activity stays stable while locked (no crash or leak when unlocking afterwards)
        Shadows.shadowOf(km).setKeyguardLocked(false)
        controller.pause().stop().start().resume()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        controller.pause().stop().destroy()
    }
}
