/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.app.Application
import android.content.res.Configuration
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.model.AppSetting
import io.github.securephoneapps.securedialer.model.ThemeMode
import io.github.securephoneapps.securedialer.ui.components.AppearanceSettings
import io.github.securephoneapps.securedialer.ui.theme.MyApplicationTheme
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.DirectBootPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThemeModeSystemThemingHardeningTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private val viewModelStore = ViewModelStore()

    private fun createManagedViewModel(key: String = "vm_${System.nanoTime()}"): DialerViewModel {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return DialerViewModel(app) as T
            }
        }
        return ViewModelProvider(viewModelStore, factory)[key, DialerViewModel::class.java]
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        val prefs = DirectBootPrefs.getPrefs(app, "dialer_prefs")
        prefs.edit(commit = true) { clear() }
        runBlocking(Dispatchers.IO) {
            AppDatabase.getDatabase(app).clearAllTables()
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        DialerRepository.resetForTesting()
        runBlocking(Dispatchers.IO) {
            AppDatabase.getDatabase(app).clearAllTables()
        }
        AppDatabase.resetForTesting()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun themeModeEnum_deserializesSafelyWithFallback() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromString("SYSTEM"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromString("system"))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromString("LIGHT"))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromString("light"))
        assertEquals(ThemeMode.DARK, ThemeMode.fromString("DARK"))
        assertEquals(ThemeMode.DARK, ThemeMode.fromString("dark"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromString(null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromString("UNKNOWN_VALUE"))
    }

    @Test
    fun legacyBooleanMigration_infersThemeModeCorrectly() {
        val prefs = DirectBootPrefs.getPrefs(app, "dialer_prefs")

        // 1. Existing install with is_dark_theme = false
        prefs.edit(commit = true) {
            putBoolean("is_dark_theme", false)
            remove("theme_mode")
        }
        val vmLight = createManagedViewModel("vm_light")
        assertEquals(ThemeMode.LIGHT, vmLight.themeMode.value)
        assertFalse(vmLight.isDarkTheme.value)

        // 2. Existing install with is_dark_theme = true
        prefs.edit(commit = true) {
            putBoolean("is_dark_theme", true)
            remove("theme_mode")
        }
        val vmDark = createManagedViewModel("vm_dark")
        assertEquals(ThemeMode.DARK, vmDark.themeMode.value)
        assertTrue(vmDark.isDarkTheme.value)

        // 3. Fresh install without prior prefs defaults to SYSTEM
        prefs.edit(commit = true) { clear() }
        val vmFresh = createManagedViewModel("vm_fresh")
        assertEquals(ThemeMode.SYSTEM, vmFresh.themeMode.value)
    }

    @Test
    fun updateThemeMode_dualWritesToLegacyPreferencesAndState() {
        val viewModel = createManagedViewModel()
        val prefs = DirectBootPrefs.getPrefs(app, "dialer_prefs")

        // Update to LIGHT
        viewModel.updateThemeMode(ThemeMode.LIGHT)
        assertEquals(ThemeMode.LIGHT, viewModel.themeMode.value)
        assertFalse(viewModel.isDarkTheme.value)
        assertEquals("LIGHT", prefs.getString("theme_mode", null))
        assertFalse(prefs.getBoolean("is_dark_theme", true))

        // Update to DARK
        viewModel.updateThemeMode(ThemeMode.DARK)
        assertEquals(ThemeMode.DARK, viewModel.themeMode.value)
        assertTrue(viewModel.isDarkTheme.value)
        assertEquals("DARK", prefs.getString("theme_mode", null))
        assertTrue(prefs.getBoolean("is_dark_theme", false))

        // Update to SYSTEM
        viewModel.updateThemeMode(ThemeMode.SYSTEM)
        assertEquals(ThemeMode.SYSTEM, viewModel.themeMode.value)
        assertEquals("SYSTEM", prefs.getString("theme_mode", null))
    }

    @Test
    fun amoledMode_preservesThemeModeWithoutForcingDarkTheme() {
        val viewModel = createManagedViewModel()
        val prefs = DirectBootPrefs.getPrefs(app, "dialer_prefs")

        // Force LIGHT mode
        viewModel.updateThemeMode(ThemeMode.LIGHT)
        assertFalse(viewModel.isDarkTheme.value)

        // Enable AMOLED: must persist AMOLED preference without forcing ThemeMode.DARK
        viewModel.updateAmoledMode(true)
        assertTrue(viewModel.isAmoledMode.value)
        assertFalse(viewModel.isDarkTheme.value)
        assertEquals(ThemeMode.LIGHT, viewModel.themeMode.value)
        assertTrue(prefs.getBoolean("is_amoled_mode", false))
        assertFalse(prefs.getBoolean("is_dark_theme", true))
        assertEquals("LIGHT", prefs.getString("theme_mode", null))
    }

    @Test
    fun appearanceSettings_themeModeSegmentedButtons_interactive() {
        val viewModel = createManagedViewModel()
        viewModel.updateThemeMode(ThemeMode.SYSTEM, isSystemDark = false)

        val pureBlackEnabledDesc = app.getString(R.string.settings_pure_black_sub)
        val pureBlackDisabledDesc = app.getString(R.string.settings_pure_black_sub_disabled_dark)

        composeRule.setContent {
            val mode by viewModel.themeMode
            val amoled by viewModel.isAmoledMode
            MyApplicationTheme(
                themeMode = mode,
                isAmoledMode = amoled
            ) {
                AppearanceSettings(
                    viewModel = viewModel,
                    cardBgColor = androidx.compose.material3.MaterialTheme.colorScheme.surface
                )
            }
        }
        composeRule.waitForIdle()

        // Verify segmented buttons exist
        composeRule.onNodeWithTag("theme_mode_system").assertIsDisplayed()
        composeRule.onNodeWithTag("theme_mode_light").assertIsDisplayed()
        composeRule.onNodeWithTag("theme_mode_dark").assertIsDisplayed()

        // Click Light -> Pure Black description must immediately show requires-dark prompt
        composeRule.onNodeWithTag("theme_mode_light").performClick()
        composeRule.waitForIdle()
        assertEquals(ThemeMode.LIGHT, viewModel.themeMode.value)
        composeRule.onNodeWithText(pureBlackDisabledDesc).assertIsDisplayed()

        // Click Dark -> Pure Black description must immediately switch to active OLED description
        composeRule.onNodeWithTag("theme_mode_dark").performClick()
        composeRule.waitForIdle()
        assertEquals(ThemeMode.DARK, viewModel.themeMode.value)
        composeRule.onNodeWithText(pureBlackEnabledDesc).assertIsDisplayed()

        // Click System -> respects system light immediately
        composeRule.onNodeWithTag("theme_mode_system").performClick()
        composeRule.waitForIdle()
        assertEquals(ThemeMode.SYSTEM, viewModel.themeMode.value)
        composeRule.onNodeWithText(pureBlackDisabledDesc).assertIsDisplayed()
    }

    @Test
    fun pureBlackDescription_reactsInstantlyWhenSystemNightModeTogglesInSystemMode() {
        val viewModel = createManagedViewModel()
        viewModel.updateThemeMode(ThemeMode.SYSTEM, isSystemDark = false)

        val pureBlackEnabledDesc = app.getString(R.string.settings_pure_black_sub)
        val pureBlackDisabledDesc = app.getString(R.string.settings_pure_black_sub_disabled_dark)
        var simulatedSystemNight by mutableStateOf(false)

        composeRule.setContent {
            val mode by viewModel.themeMode
            val amoled by viewModel.isAmoledMode
            val effectiveDark = when (mode) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> simulatedSystemNight
            }
            val overriddenConfig = Configuration(app.resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    if (simulatedSystemNight) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            }
            CompositionLocalProvider(LocalConfiguration provides overriddenConfig) {
                MyApplicationTheme(
                    themeMode = mode,
                    darkTheme = effectiveDark,
                    isAmoledMode = amoled
                ) {
                    AppearanceSettings(
                        viewModel = viewModel,
                        cardBgColor = androidx.compose.material3.MaterialTheme.colorScheme.surface
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // System Light -> shows disabled prompt
        composeRule.onNodeWithText(pureBlackDisabledDesc).assertIsDisplayed()

        // System flips to Dark -> description updates in 0ms without Activity recreation
        simulatedSystemNight = true
        composeRule.waitForIdle()
        composeRule.onNodeWithText(pureBlackEnabledDesc).assertIsDisplayed()

        // System flips back to Light -> tapping Pure Black toggle persists AMOLED while preserving SYSTEM mode
        simulatedSystemNight = false
        composeRule.waitForIdle()
        composeRule.onNodeWithText(pureBlackDisabledDesc).assertIsDisplayed()

        composeRule.onNodeWithText(app.getString(R.string.settings_pure_black)).performClick()
        composeRule.waitForIdle()
        assertTrue(viewModel.isAmoledMode.value)
        assertEquals(ThemeMode.SYSTEM, viewModel.themeMode.value)
        composeRule.onNodeWithText(pureBlackDisabledDesc).assertIsDisplayed()

        // Once system switches back to Dark, Pure Black activates automatically without re-toggling
        simulatedSystemNight = true
        composeRule.waitForIdle()
        composeRule.onNodeWithText(pureBlackEnabledDesc).assertIsDisplayed()
    }

    @Test
    fun mainActivity_onConfigurationChanged_syncsSystemNightModeWithoutRecreation() {
        val prefs = DirectBootPrefs.getPrefs(app, "dialer_prefs")
        prefs.edit(commit = true) {
            putString("theme_mode", ThemeMode.SYSTEM.name)
            putBoolean("is_dark_theme", false)
        }

        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        val activity = controller.get()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val vm = ViewModelProvider(activity)[DialerViewModel::class.java]
        assertEquals(ThemeMode.SYSTEM, vm.themeMode.value)

        val nightConfig = Configuration(activity.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
        }
        activity.onConfigurationChanged(nightConfig)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertFalse(activity.isDestroyed)
        assertEquals(ThemeMode.SYSTEM, vm.themeMode.value)
        assertTrue(vm.isDarkTheme.value)
        assertTrue(prefs.getBoolean("is_dark_theme", false))

        val dayConfig = Configuration(activity.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_NO
        }
        activity.onConfigurationChanged(dayConfig)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(ThemeMode.SYSTEM, vm.themeMode.value)
        assertFalse(vm.isDarkTheme.value)
        assertFalse(prefs.getBoolean("is_dark_theme", true))

        controller.pause().stop().destroy()
    }

    @Test
    fun hydrateFromRoom_whenThemeModeSystem_ignoresStaleCachedDarkBoolean() {
        val originalUiMode = app.resources.configuration.uiMode
        try {
            app.resources.configuration.uiMode =
                (originalUiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_NO

            runBlocking(Dispatchers.IO) {
                val dao = AppDatabase.getDatabase(app).dialerDao()
                dao.insertSetting(AppSetting("theme_mode", ThemeMode.SYSTEM.name))
                dao.insertSetting(AppSetting("is_dark_theme", "true"))
            }

            val vm = createManagedViewModel()
            runBlocking {
                vm.hydrateSettingsFromRoom()
            }

            assertEquals(ThemeMode.SYSTEM, vm.themeMode.value)
            assertFalse(
                "Hydrating SYSTEM mode must evaluate current system night state instead of stale Room boolean",
                vm.isDarkTheme.value
            )
        } finally {
            app.resources.configuration.uiMode = originalUiMode
        }
    }
}
