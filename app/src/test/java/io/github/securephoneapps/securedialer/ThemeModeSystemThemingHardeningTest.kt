/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.model.ThemeMode
import io.github.securephoneapps.securedialer.ui.components.AppearanceSettings
import io.github.securephoneapps.securedialer.ui.theme.MyApplicationTheme
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThemeModeSystemThemingHardeningTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        val prefs = io.github.securephoneapps.securedialer.util.DirectBootPrefs.getPrefs(app, "dialer_prefs")
        prefs.edit { clear() }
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
        val prefs = io.github.securephoneapps.securedialer.util.DirectBootPrefs.getPrefs(app, "dialer_prefs")
        
        // 1. Existing install with is_dark_theme = false
        prefs.edit {
            putBoolean("is_dark_theme", false)
            remove("theme_mode")
        }
        val vmLight = DialerViewModel(app)
        assertEquals(ThemeMode.LIGHT, vmLight.themeMode.value)
        assertFalse(vmLight.isDarkTheme.value)

        // 2. Existing install with is_dark_theme = true
        prefs.edit {
            putBoolean("is_dark_theme", true)
            remove("theme_mode")
        }
        val vmDark = DialerViewModel(app)
        assertEquals(ThemeMode.DARK, vmDark.themeMode.value)
        assertTrue(vmDark.isDarkTheme.value)

        // 3. Fresh install without prior prefs defaults to SYSTEM
        prefs.edit { clear() }
        val vmFresh = DialerViewModel(app)
        assertEquals(ThemeMode.SYSTEM, vmFresh.themeMode.value)
    }

    @Test
    fun updateThemeMode_dualWritesToLegacyPreferencesAndState() {
        val viewModel = DialerViewModel(app)
        val prefs = io.github.securephoneapps.securedialer.util.DirectBootPrefs.getPrefs(app, "dialer_prefs")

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
    fun amoledAutoActivation_preservesDarkThemeEngagement() {
        val viewModel = DialerViewModel(app)
        val prefs = io.github.securephoneapps.securedialer.util.DirectBootPrefs.getPrefs(app, "dialer_prefs")

        // Force LIGHT mode
        viewModel.updateThemeMode(ThemeMode.LIGHT)
        assertFalse(viewModel.isDarkTheme.value)

        // Enable AMOLED: must engage dark theme & set ThemeMode.DARK
        viewModel.updateAmoledMode(true)
        assertTrue(viewModel.isAmoledMode.value)
        assertTrue(viewModel.isDarkTheme.value)
        assertEquals(ThemeMode.DARK, viewModel.themeMode.value)
        assertTrue(prefs.getBoolean("is_amoled_mode", false))
        assertTrue(prefs.getBoolean("is_dark_theme", false))
        assertEquals("DARK", prefs.getString("theme_mode", null))
    }

    @Test
    fun appearanceSettings_themeModeSegmentedButtons_interactive() {
        val viewModel = DialerViewModel(app)
        viewModel.updateThemeMode(ThemeMode.SYSTEM)

        composeRule.setContent {
            MyApplicationTheme {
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

        // Click Light
        composeRule.onNodeWithTag("theme_mode_light").performClick()
        composeRule.waitForIdle()
        assertEquals(ThemeMode.LIGHT, viewModel.themeMode.value)

        // Click Dark
        composeRule.onNodeWithTag("theme_mode_dark").performClick()
        composeRule.waitForIdle()
        assertEquals(ThemeMode.DARK, viewModel.themeMode.value)

        // Click System
        composeRule.onNodeWithTag("theme_mode_system").performClick()
        composeRule.waitForIdle()
        assertEquals(ThemeMode.SYSTEM, viewModel.themeMode.value)
    }
}
