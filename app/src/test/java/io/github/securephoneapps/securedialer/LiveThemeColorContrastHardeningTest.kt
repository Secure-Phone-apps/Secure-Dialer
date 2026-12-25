/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.app.Application
import android.telecom.Call
import android.telecom.CallAudioState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.CallType
import io.github.securephoneapps.securedialer.model.PostCallData
import io.github.securephoneapps.securedialer.model.ThemeMode
import io.github.securephoneapps.securedialer.ui.components.BluetoothDevicePickerSheet
import io.github.securephoneapps.securedialer.ui.components.CallGroup
import io.github.securephoneapps.securedialer.ui.components.CallLogSummaryDashboard
import io.github.securephoneapps.securedialer.ui.components.ConferenceParticipantManagementSheet
import io.github.securephoneapps.securedialer.ui.components.DialpadTabContent
import io.github.securephoneapps.securedialer.ui.components.InCallControlGrid
import io.github.securephoneapps.securedialer.ui.components.InCallHeader
import io.github.securephoneapps.securedialer.ui.components.InCallKeypad
import io.github.securephoneapps.securedialer.ui.components.InCallQuickDeclineSheet
import io.github.securephoneapps.securedialer.ui.components.PostCallSheet
import io.github.securephoneapps.securedialer.ui.components.RecentCallRow
import io.github.securephoneapps.securedialer.ui.components.RecentsFilter
import io.github.securephoneapps.securedialer.ui.components.RecentsFilterAndClearBar
import io.github.securephoneapps.securedialer.ui.theme.AmoledDragHandle
import io.github.securephoneapps.securedialer.ui.theme.AmoledOnSurfaceVariant
import io.github.securephoneapps.securedialer.ui.theme.AmoledSurfaceContainer
import io.github.securephoneapps.securedialer.ui.theme.AmoledSurfaceContainerHigh
import io.github.securephoneapps.securedialer.ui.theme.AmoledSurfaceContainerHighest
import io.github.securephoneapps.securedialer.ui.theme.AmoledSurfaceElevated
import io.github.securephoneapps.securedialer.ui.theme.AmoledSurfaceVariant
import io.github.securephoneapps.securedialer.ui.theme.BlockedCallDark
import io.github.securephoneapps.securedialer.ui.theme.BlockedCallLight
import io.github.securephoneapps.securedialer.ui.theme.CallGreenDark
import io.github.securephoneapps.securedialer.ui.theme.CallGreenLight
import io.github.securephoneapps.securedialer.ui.theme.DeclineRedDark
import io.github.securephoneapps.securedialer.ui.theme.DeclineRedLight
import io.github.securephoneapps.securedialer.ui.theme.DialedCallDark
import io.github.securephoneapps.securedialer.ui.theme.DialedCallLight
import io.github.securephoneapps.securedialer.ui.theme.LocalAmoledMode
import io.github.securephoneapps.securedialer.ui.theme.LocalIsDarkTheme
import io.github.securephoneapps.securedialer.ui.theme.MissedCallDark
import io.github.securephoneapps.securedialer.ui.theme.MissedCallLight
import io.github.securephoneapps.securedialer.ui.theme.MyApplicationTheme
import io.github.securephoneapps.securedialer.ui.theme.OnCallGreenDark
import io.github.securephoneapps.securedialer.ui.theme.OnDeclineRedDark
import io.github.securephoneapps.securedialer.ui.theme.ReceivedCallDark
import io.github.securephoneapps.securedialer.ui.theme.ReceivedCallLight
import io.github.securephoneapps.securedialer.ui.theme.RejectedCallDark
import io.github.securephoneapps.securedialer.ui.theme.RejectedCallLight
import io.github.securephoneapps.securedialer.ui.theme.WhatsAppAccentLight
import io.github.securephoneapps.securedialer.ui.theme.compositeOver
import io.github.securephoneapps.securedialer.ui.theme.contrastRatio
import io.github.securephoneapps.securedialer.ui.theme.getCallGreenColor
import io.github.securephoneapps.securedialer.ui.theme.getColorSchemeForTheme
import io.github.securephoneapps.securedialer.ui.theme.getDeclineRedColor
import io.github.securephoneapps.securedialer.ui.theme.getExpressiveColorScheme
import io.github.securephoneapps.securedialer.ui.theme.getMissedCallColor
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.DirectBootPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1000dp-h1200dp")
class LiveThemeColorContrastHardeningTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application

    private enum class VisualThemeStep {
        LIGHT, DARK, PURE_BLACK
    }

    private enum class ActiveInCallModal {
        NONE, CONFERENCE, BLUETOOTH
    }

    private val allPaletteKeys = listOf(
        "expressive_lime",
        "burgundy_plum",
        "oceanic_sapphire",
        "burnt_terracotta",
        "sleek_slate",
        "emerald_green",
        "sky_cyan",
        "violet_bloom",
        "teal_breeze",
        "electric_indigo",
        "sunset_gold",
        "rose_magenta",
        "amoled_black",
        "custom"
    )

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        DirectBootPrefs.getPrefs(app, "dialer_prefs").edit(commit = true) { clear() }
        DirectBootPrefs.getPrefs(app, "dialer_audio_prefs").edit(commit = true) { clear() }
    }

    @Test
    fun allBuiltInPalettesAndModes_passWcagAaContrastOnCoreAndTintedSurfaces() {
        for (palette in allPaletteKeys) {
            for (darkTheme in listOf(false, true)) {
                for (expressive in listOf(false, true)) {
                    val base = getColorSchemeForTheme(palette, darkTheme, customColorHex = "#68A500")
                    val scheme = if (expressive) getExpressiveColorScheme(base, darkTheme) else base
                    val tag = "palette=$palette dark=$darkTheme expressive=$expressive"

                    val baseBg = scheme.background
                    val surfBg = compositeOver(scheme.surface, baseBg)
                    val surfVarBg = compositeOver(scheme.surfaceVariant, surfBg)
                    val pContBg = compositeOver(scheme.primaryContainer, surfBg)
                    val sContBg = compositeOver(scheme.secondaryContainer, surfBg)
                    val tContBg = compositeOver(scheme.tertiaryContainer, surfBg)

                    assertTrue("$tag onBackground ratio failed", contrastRatio(scheme.onBackground, baseBg) >= 4.5f)
                    assertTrue("$tag onSurface ratio failed", contrastRatio(scheme.onSurface, surfBg) >= 4.5f)
                    assertTrue("$tag onSurfaceVariant ratio failed", contrastRatio(scheme.onSurfaceVariant, surfVarBg) >= 4.5f)
                    assertTrue("$tag onPrimaryContainer ratio failed", contrastRatio(scheme.onPrimaryContainer, pContBg) >= 4.5f)
                    assertTrue("$tag onSecondaryContainer ratio failed", contrastRatio(scheme.onSecondaryContainer, sContBg) >= 4.5f)
                    assertTrue("$tag onTertiaryContainer ratio failed", contrastRatio(scheme.onTertiaryContainer, tContBg) >= 4.5f)
                }
            }
        }

        // PURE_BLACK AMOLED surface hierarchy checks
        val amoledSurfaces = listOf(
            Color.Black,
            AmoledSurfaceContainer,
            AmoledSurfaceContainerHigh,
            AmoledSurfaceContainerHighest,
            AmoledSurfaceElevated,
            AmoledSurfaceVariant
        )
        amoledSurfaces.forEachIndexed { idx, surface ->
            assertTrue("AMOLED white text contrast failed at $idx", contrastRatio(Color.White, surface) >= 4.5f)
            assertTrue("AMOLED variant text contrast failed at $idx", contrastRatio(AmoledOnSurfaceVariant, surface) >= 4.5f)
        }
        assertNotEquals(Color.Black, AmoledSurfaceContainerHigh)
        assertNotEquals(Color.Black, AmoledSurfaceElevated)
        assertTrue("AmoledDragHandle must be clearly visible on Black", contrastRatio(AmoledDragHandle, Color.Black) >= 2.0f)
    }

    @Test
    fun semanticCallStatusColors_passWcagAaContrastAcrossLightDarkAndPureBlackCards() {
        val expressiveLightCard = compositeOver(Color(0xFFECFCCB).copy(alpha = 0.28f), Color.White)
        val expressiveLightPostCallCard = compositeOver(Color(0xFFF3F6EE), Color.White)
        val amoledCard = AmoledSurfaceContainerHigh

        val lightInkTokens = listOf(
            "MissedCallLight" to MissedCallLight,
            "CallGreenLight" to CallGreenLight,
            "WhatsAppAccentLight" to WhatsAppAccentLight,
            "DeclineRedLight" to DeclineRedLight,
            "DialedCallLight" to DialedCallLight,
            "ReceivedCallLight" to ReceivedCallLight,
            "BlockedCallLight" to BlockedCallLight,
            "RejectedCallLight" to RejectedCallLight
        )
        for ((name, ink) in lightInkTokens) {
            assertTrue("$name on White", contrastRatio(ink, Color.White) >= 4.5f)
            assertTrue("$name on Light Expressive card", contrastRatio(ink, expressiveLightCard) >= 4.5f)
            val tintedChipOverWhite = compositeOver(ink.copy(alpha = 0.22f), expressiveLightPostCallCard)
            assertTrue("$name on own 0.22f tinted chip", contrastRatio(ink, tintedChipOverWhite) >= 4.5f)
        }
        assertTrue("White on CallGreenLight", contrastRatio(Color.White, CallGreenLight) >= 4.5f)
        assertTrue("White on DeclineRedLight", contrastRatio(Color.White, DeclineRedLight) >= 4.5f)

        val darkInkTokens = listOf(
            "MissedCallDark" to MissedCallDark,
            "CallGreenDark" to CallGreenDark,
            "DeclineRedDark" to DeclineRedDark,
            "DialedCallDark" to DialedCallDark,
            "ReceivedCallDark" to ReceivedCallDark,
            "BlockedCallDark" to BlockedCallDark,
            "RejectedCallDark" to RejectedCallDark
        )
        for ((name, ink) in darkInkTokens) {
            assertTrue("$name on Pure Black", contrastRatio(ink, Color.Black) >= 4.5f)
            assertTrue("$name on AmoledSurfaceContainerHigh", contrastRatio(ink, amoledCard) >= 4.5f)
            val tintedChipOverAmoled = compositeOver(ink.copy(alpha = 0.22f), amoledCard)
            assertTrue("$name on own 0.22f AMOLED chip", contrastRatio(ink, tintedChipOverAmoled) >= 4.5f)
        }
        assertTrue("OnCallGreenDark on CallGreenDark", contrastRatio(OnCallGreenDark, CallGreenDark) >= 4.5f)
        assertTrue("OnDeclineRedDark on DeclineRedDark", contrastRatio(OnDeclineRedDark, DeclineRedDark) >= 4.5f)
    }

    @Test
    fun dialpadAndRecents_rapidLightDarkPureBlackTransitions_updateAllTokensWithoutStaleCache() {
        val viewModel = DialerViewModel(app)
        var currentStep by mutableStateOf(VisualThemeStep.LIGHT)

        var observedDark = false
        var observedAmoled = false
        var observedBg = Color.Unspecified
        var observedSurface = Color.Unspecified
        var observedSurfaceVariant = Color.Unspecified
        var observedOnSurface = Color.Unspecified
        var observedMissedColor = Color.Unspecified

        val now = System.currentTimeMillis()
        val sampleRecords = listOf(
            CallRecord(
                id = 101,
                name = "Alice",
                number = "+15551234567",
                label = "Mobile",
                timestamp = "Today",
                type = CallType.MISSED,
                avatarText = "AL",
                avatarBgValue = 0xFFD1E4FFL,
                avatarTextColorValue = 0xFF001D36L,
                duration = 0L,
                hasVoicemail = false,
                isVerified = true,
                timestampMs = now - 1000L
            ),
            CallRecord(
                id = 102,
                name = "Spammer",
                number = "+15559990000",
                label = "Mobile",
                timestamp = "Today",
                type = CallType.BLOCKED,
                avatarText = "SP",
                avatarBgValue = 0xFFFFDBCBL,
                avatarTextColorValue = 0xFF311300L,
                duration = 0L,
                hasVoicemail = false,
                timestampMs = now - 2000L
            )
        )
        val group = CallGroup(primary = sampleRecords.first(), calls = sampleRecords.take(1))

        composeRule.setContent {
            val darkTheme = currentStep != VisualThemeStep.LIGHT
            val amoled = currentStep == VisualThemeStep.PURE_BLACK
            MyApplicationTheme(
                themeMode = ThemeMode.SYSTEM,
                darkTheme = darkTheme,
                themeColor = "oceanic_sapphire",
                isAmoledMode = amoled,
                isM3Expressive = true
            ) {
                observedDark = LocalIsDarkTheme.current
                observedAmoled = LocalAmoledMode.current
                observedBg = MaterialTheme.colorScheme.background
                observedSurface = MaterialTheme.colorScheme.surface
                observedSurfaceVariant = MaterialTheme.colorScheme.surfaceVariant
                observedOnSurface = MaterialTheme.colorScheme.onSurface
                observedMissedColor = getMissedCallColor()

                Row(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                    ) {
                        RecentsFilterAndClearBar(
                            currentFilter = RecentsFilter.ALL,
                            onFilterSelected = {},
                            onClearAllLogs = {},
                            hasRecords = true
                        )
                        CallLogSummaryDashboard(callRecords = sampleRecords)
                        RecentCallRow(
                            group = group,
                            onCallClick = {},
                            onDeleteRecord = {},
                            getHistory = { emptyList() },
                            viewModel = viewModel,
                            onHistoryClick = {}
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(900.dp)
                    ) {
                        DialpadTabContent(
                            inputValue = "5550199",
                            onValueChange = {},
                            onCallClick = {},
                            onSpeedDialCall = {},
                            voicemailNumber = "*86",
                            speedDialMap = emptyMap(),
                            dialpadMatches = emptyList(),
                            onCollapseClick = {},
                            viewModel = viewModel
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // Expand row so RecentCallRowExpandedActions (History tile) renders across transitions
        composeRule.onNodeWithTag("recent_call_card_101").performClick()
        composeRule.waitForIdle()

        val sequence = listOf(
            VisualThemeStep.LIGHT,
            VisualThemeStep.DARK,
            VisualThemeStep.PURE_BLACK,
            VisualThemeStep.LIGHT,
            VisualThemeStep.PURE_BLACK,
            VisualThemeStep.DARK,
            VisualThemeStep.LIGHT
        )

        for (step in sequence) {
            currentStep = step
            composeRule.waitForIdle()

            when (step) {
                VisualThemeStep.LIGHT -> {
                    assertEquals(false, observedDark)
                    assertEquals(false, observedAmoled)
                    assertEquals(Color.White, observedBg)
                    assertEquals(MissedCallLight, observedMissedColor)
                }
                VisualThemeStep.DARK -> {
                    assertEquals(true, observedDark)
                    assertEquals(false, observedAmoled)
                    assertEquals(Color.Black, observedBg)
                    assertNotEquals(Color.Black, observedSurface)
                    assertEquals(MissedCallDark, observedMissedColor)
                }
                VisualThemeStep.PURE_BLACK -> {
                    assertEquals(true, observedDark)
                    assertEquals(true, observedAmoled)
                    assertEquals(Color.Black, observedBg)
                    assertEquals(Color.Black, observedSurface)
                    assertEquals(AmoledSurfaceVariant, observedSurfaceVariant)
                    assertEquals(Color.White, observedOnSurface)
                    assertEquals(MissedCallDark, observedMissedColor)
                }
            }

            assertTrue(
                "Contrast ratio must hold >=4.5 after transition to $step",
                contrastRatio(observedOnSurface, observedSurface) >= 4.5f
            )
            assertTrue(
                "Missed call ink must hold >=4.5 after transition to $step",
                contrastRatio(observedMissedColor, observedSurface) >= 4.5f
            )
        }

        composeRule.onNodeWithTag("dialpad_call_button").assertIsDisplayed()
        composeRule.onNodeWithTag("dialpad_create_contact_chip").assertIsDisplayed()
        composeRule.onNodeWithTag("recents_filter_missed").assertIsDisplayed()
        composeRule.onNodeWithText(app.getString(R.string.history)).assertIsDisplayed()
    }

    @Test
    fun inCallAndBottomSheets_rapidLightDarkPureBlackTransitions_maintainContrastAndSeparation() {
        var currentStep by mutableStateOf(VisualThemeStep.LIGHT)
        var activeModal by mutableStateOf(ActiveInCallModal.NONE)

        var observedDark = false
        var observedAmoled = false
        var observedSurface = Color.Unspecified
        var observedContainerHigh = Color.Unspecified
        var observedCallGreen = Color.Unspecified
        var observedDeclineRed = Color.Unspecified

        val participants = listOf("Alice" to "+15550101", "Bob" to "+15550102")

        composeRule.setContent {
            val darkTheme = currentStep != VisualThemeStep.LIGHT
            val amoled = currentStep == VisualThemeStep.PURE_BLACK
            MyApplicationTheme(
                themeMode = ThemeMode.SYSTEM,
                darkTheme = darkTheme,
                themeColor = "emerald_green",
                isAmoledMode = amoled,
                isM3Expressive = true
            ) {
                observedDark = LocalIsDarkTheme.current
                observedAmoled = LocalAmoledMode.current
                observedSurface = MaterialTheme.colorScheme.surface
                observedContainerHigh = MaterialTheme.colorScheme.surfaceContainerHigh
                observedCallGreen = getCallGreenColor()
                observedDeclineRed = getDeclineRedColor()

                Row(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                    ) {
                        InCallHeader(
                            isOnHold = false,
                            callState = Call.STATE_ACTIVE,
                            participants = participants,
                            preferredSim = "SIM 1",
                            contactName = "Conference",
                            contactNumber = "+15550101",
                            heldCall = null,
                            contacts = emptyList(),
                            isConference = true,
                            simulatedHeldName = "Charlie",
                            simulatedHeldNumber = "+15550103"
                        )
                        InCallControlGrid(
                            isInCallDialpadOpen = false,
                            onToggleDialpad = {},
                            isMuted = false,
                            onToggleMute = {},
                            isSpeakerOn = false,
                            onToggleSpeaker = {},
                            isOnHold = false,
                            onToggleHold = {},
                            isBluetoothOn = false,
                            onToggleBluetooth = {},
                            isAddCallDialogOpen = false,
                            onOpenAddCallDialog = {},
                            isNoteDialogOpen = false,
                            onOpenNoteDialog = {}
                        )
                        InCallKeypad(onClose = {})
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                    ) {
                        PostCallSheet(
                            data = PostCallData(
                                name = "",
                                number = "+15558887777",
                                durationSeconds = 95L,
                                isUnsaved = true
                            ),
                            dismissDurationSeconds = 0,
                            onDismiss = {},
                            onCallBack = { _, _ -> },
                            onSaveContact = {}
                        )
                        InCallQuickDeclineSheet(
                            contactNumber = "+15558887777",
                            quickResponses = listOf("I'll call you back shortly.", "In a meeting."),
                            onClose = {},
                            onQuickDecline = {}
                        )
                    }
                }

                when (activeModal) {
                    ActiveInCallModal.NONE -> Unit
                    ActiveInCallModal.CONFERENCE -> {
                        ConferenceParticipantManagementSheet(
                            participants = participants,
                            allCalls = emptyList(),
                            isFake = true,
                            contacts = emptyList(),
                            onDismiss = {}
                        )
                    }
                    ActiveInCallModal.BLUETOOTH -> {
                        BluetoothDevicePickerSheet(
                            isOpen = true,
                            onDismiss = {}
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val sequence = listOf(
            VisualThemeStep.LIGHT,
            VisualThemeStep.PURE_BLACK,
            VisualThemeStep.DARK,
            VisualThemeStep.PURE_BLACK,
            VisualThemeStep.LIGHT
        )

        fun assertObservedTokens(step: VisualThemeStep) {
            when (step) {
                VisualThemeStep.LIGHT -> {
                    assertEquals(false, observedDark)
                    assertEquals(false, observedAmoled)
                    assertEquals(CallGreenLight, observedCallGreen)
                    assertEquals(DeclineRedLight, observedDeclineRed)
                }
                VisualThemeStep.DARK -> {
                    assertEquals(true, observedDark)
                    assertEquals(false, observedAmoled)
                    assertEquals(CallGreenDark, observedCallGreen)
                    assertEquals(DeclineRedDark, observedDeclineRed)
                }
                VisualThemeStep.PURE_BLACK -> {
                    assertEquals(true, observedDark)
                    assertEquals(true, observedAmoled)
                    assertEquals(Color.Black, observedSurface)
                    assertEquals(AmoledSurfaceContainerHigh, observedContainerHigh)
                    assertEquals(CallGreenDark, observedCallGreen)
                    assertEquals(DeclineRedDark, observedDeclineRed)
                }
            }
        }

        for (step in sequence) {
            currentStep = step
            composeRule.waitForIdle()
            assertObservedTokens(step)
        }

        composeRule.onNodeWithTag("incall_conference_pill").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("post_call_card").performScrollTo().assertIsDisplayed()

        // Cycle ConferenceParticipantManagementSheet cleanly across LIGHT -> PURE_BLACK -> DARK
        activeModal = ActiveInCallModal.CONFERENCE
        for (step in listOf(VisualThemeStep.LIGHT, VisualThemeStep.PURE_BLACK, VisualThemeStep.DARK)) {
            currentStep = step
            composeRule.waitForIdle()
            assertObservedTokens(step)
            composeRule.onNodeWithTag("conference_participant_sheet").assertIsDisplayed()
        }

        // Cycle BluetoothDevicePickerSheet cleanly across LIGHT -> PURE_BLACK -> DARK
        activeModal = ActiveInCallModal.BLUETOOTH
        for (step in listOf(VisualThemeStep.LIGHT, VisualThemeStep.PURE_BLACK, VisualThemeStep.DARK)) {
            currentStep = step
            composeRule.waitForIdle()
            assertObservedTokens(step)
            composeRule.onNodeWithTag("audio_device_earpiece").assertIsDisplayed()
        }
    }
}
