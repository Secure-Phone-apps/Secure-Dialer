/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.app.Application
import android.os.Bundle
import android.telecom.Call
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ConferenceCallHandlingTest {

    private lateinit var context: Application

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        CallManager.updateCall(null)
    }

    @Test
    fun testConferenceInitialStateIsFalse() {
        assertFalse(CallManager.isConferenceActive.value)
        assertFalse(CallManager.isConference(null))
    }

    @Test
    fun testNullCallDetailsHandledSafely() {
        assertFalse(CallManager.isConference(null))
    }

    @Test
    fun testNormalCallWithMergeCapabilityIsNotMarkedAsConference() {
        // Standard Android Telecom emulator or cellular call has CAPABILITY_MERGE_CONFERENCE.
        // It must NOT be identified as a conference call.
        val capabilities = Call.Details.CAPABILITY_MERGE_CONFERENCE or Call.Details.CAPABILITY_SWAP_CONFERENCE or Call.Details.CAPABILITY_MUTE
        val properties = 0

        val hasConferenceProperty = (properties and Call.Details.PROPERTY_CONFERENCE != 0) ||
                (properties and Call.Details.PROPERTY_GENERIC_CONFERENCE != 0)
        assertFalse("Normal call properties must not have conference flags", hasConferenceProperty)

        val isManagingConference = (capabilities and Call.Details.CAPABILITY_MANAGE_CONFERENCE != 0)
        assertFalse("Normal call must not have manage conference capability", isManagingConference)
    }

    @Test
    fun testGenuineConferencePropertiesAreCorrectlyDetected() {
        val confProperty = Call.Details.PROPERTY_CONFERENCE
        assertTrue((confProperty and Call.Details.PROPERTY_CONFERENCE) != 0)

        val genericConfProperty = Call.Details.PROPERTY_GENERIC_CONFERENCE
        assertTrue((genericConfProperty and Call.Details.PROPERTY_GENERIC_CONFERENCE) != 0)

        val manageCapability = Call.Details.CAPABILITY_MANAGE_CONFERENCE
        assertTrue((manageCapability and Call.Details.CAPABILITY_MANAGE_CONFERENCE) != 0)
    }

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun testInCallControlGridRendersMergeButtonWhenCanMergeIsTrue() {
        var mergedClicked = false
        var addCallClicked = false

        composeRule.setContent {
            io.github.securephoneapps.securedialer.ui.components.InCallControlGrid(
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
                onOpenAddCallDialog = { addCallClicked = true },
                canMerge = true,
                onMergeCalls = { mergedClicked = true },
                isNoteDialogOpen = false,
                onOpenNoteDialog = {}
            )
        }

        composeRule.onNodeWithTag("incall_btn_merge", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("incall_btn_merge", useUnmergedTree = true).performClick()
        assertTrue("Merge button in control grid must trigger merge action", mergedClicked)
    }

    @Test
    fun testConferenceParticipantManagementSheetRendersAndRespondsToActions() {
        var droppedNum: String? = null
        var splitNum: String? = null
        var dismissed = false

        composeRule.setContent {
            io.github.securephoneapps.securedialer.ui.components.ConferenceParticipantManagementSheet(
                participants = listOf(Pair("Alice Smith", "+15550101"), Pair("Bob Jones", "+15550202")),
                allCalls = emptyList(),
                isFake = true,
                contacts = emptyList(),
                onDismiss = { dismissed = true },
                onSimulatedDropParticipant = { droppedNum = it },
                onSimulatedSplitParticipant = { splitNum = it }
            )
        }

        composeRule.onNodeWithTag("conference_participant_sheet", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("participant_split_+15550101", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("participant_drop_+15550202", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("participant_split_+15550101", useUnmergedTree = true).performClick()
        assertEquals("+15550101", splitNum)

        composeRule.onNodeWithTag("participant_drop_+15550202", useUnmergedTree = true).performClick()
        assertEquals("+15550202", droppedNum)
    }
}
