/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.ui.OutgoingCallUiDecision
import io.github.securephoneapps.securedialer.ui.components.CallSystemPermissionsCard
import io.github.securephoneapps.securedialer.ui.components.DefaultDialerGuideDialog
import io.github.securephoneapps.securedialer.ui.resolveOutgoingCallUiDecision
import io.github.securephoneapps.securedialer.ui.theme.MyApplicationTheme
import io.github.securephoneapps.securedialer.ui.theme.ThemeMode
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.CallScreenPermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DefaultDialerFlowTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        DialerRepository.resetForTesting()
        app.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        runBlocking(Dispatchers.IO) {
            AppDatabase.getDatabase(app).clearAllTables()
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun tearDown() {
        composeRule.mainClock.autoAdvance = true
        app.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        runBlocking(Dispatchers.IO) {
            AppDatabase.getDatabase(app).clearAllTables()
        }
        DialerRepository.resetForTesting()
    }

    @Test
    fun `resolveOutgoingCallUiDecision never masks outgoing call when ROLE_DIALER is missing`() {
        assertEquals(
            OutgoingCallUiDecision.WARN_NOT_DEFAULT_DIALER,
            resolveOutgoingCallUiDecision(
                isDefaultDialer = false,
                isEmergency = false,
                bypassDefaultDialerWarning = false
            )
        )
        assertEquals(
            OutgoingCallUiDecision.SYSTEM_DIALER_PASSTHROUGH,
            resolveOutgoingCallUiDecision(
                isDefaultDialer = false,
                isEmergency = false,
                bypassDefaultDialerWarning = true
            )
        )
        // Emergency calls always bypass the setup warning cleanly
        assertEquals(
            OutgoingCallUiDecision.SYSTEM_DIALER_PASSTHROUGH,
            resolveOutgoingCallUiDecision(
                isDefaultDialer = false,
                isEmergency = true,
                bypassDefaultDialerWarning = false
            )
        )
        assertEquals(
            OutgoingCallUiDecision.SECURE_DIALER_IN_APP,
            resolveOutgoingCallUiDecision(
                isDefaultDialer = true,
                isEmergency = false,
                bypassDefaultDialerWarning = false
            )
        )
    }

    @Test
    fun `restricted settings unlock step targets Android 13 through 17`() {
        for (sdk in 28..32) {
            assertFalse("SDK $sdk should not require Restricted Settings guide", CallScreenPermissionHelper.needsRestrictedSettingsUnlockStep(sdk))
        }
        for (sdk in Build.VERSION_CODES.TIRAMISU..37) {
            assertTrue("SDK $sdk must show Restricted Settings guide", CallScreenPermissionHelper.needsRestrictedSettingsUnlockStep(sdk))
        }
    }

    @Test
    fun `openDefaultAppsSettings launches safely without crashing`() {
        val result = CallScreenPermissionHelper.openDefaultAppsSettings(app)
        assertNotNull(result)
    }

    @Test
    fun `permissions card exposes setup guide button when default dialer is unset and opens dialog`() {
        val viewModel = DialerViewModel(app)
        viewModel.isDefaultDialer.value = false

        composeRule.setContent {
            MyApplicationTheme(themeMode = ThemeMode.LIGHT) {
                Box(modifier = Modifier.requiredSize(width = 360.dp, height = 640.dp)) {
                    CallSystemPermissionsCard(viewModel = viewModel)
                }
            }
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("permissions_warning_card").assertIsDisplayed()
        composeRule.onNodeWithTag("permissions_default_dialer_guide_button").assertIsDisplayed()
        composeRule.onNodeWithTag("permissions_warning_action_button").assertIsDisplayed()

        composeRule.onNodeWithTag("permissions_default_dialer_guide_button").performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("default_dialer_guide_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("guide_step1_restricted_settings_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("guide_open_app_info_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("guide_set_default_dialer_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("guide_open_default_apps_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("default_dialer_guide_close_button").assertIsDisplayed().performClick()
    }

    @Test
    fun `outgoing call default dialer guide offers system dialer bypass and restricted settings action`() {
        val showDialog = mutableStateOf(true)
        var proceededViaSystem = false

        composeRule.setContent {
            MyApplicationTheme(themeMode = ThemeMode.LIGHT) {
                if (showDialog.value) {
                    DefaultDialerGuideDialog(
                        pendingOutgoingNumber = "+1 555 0199",
                        onDismiss = { showDialog.value = false },
                        onProceedSystemDialerCall = { proceededViaSystem = true }
                    )
                }
            }
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(app.getString(R.string.default_dialer_outgoing_notice_title)).assertIsDisplayed()
        composeRule.onNodeWithTag("guide_open_app_info_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("guide_set_default_dialer_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("guide_open_default_apps_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("default_dialer_call_anyway_button").assertIsDisplayed()

        composeRule.onNodeWithTag("default_dialer_call_anyway_button").performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()

        assertTrue(proceededViaSystem)
        assertFalse(showDialog.value)
    }
}
