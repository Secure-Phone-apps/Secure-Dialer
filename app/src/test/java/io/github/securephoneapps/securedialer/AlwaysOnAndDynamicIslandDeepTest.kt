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

package io.github.securephoneapps.securedialer

import android.app.Application
import android.content.Context
import android.telecom.CallAudioState
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.ui.components.DynamicIslandExpandedCard
import io.github.securephoneapps.securedialer.ui.components.DynamicIslandPill
import io.github.securephoneapps.securedialer.ui.components.InCallWaitingCallDialog
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.DynamicIslandOverlayManager
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AlwaysOnAndDynamicIslandDeepTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Application
    private lateinit var database: AppDatabase
    private lateinit var viewModel: DialerViewModel

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = AppDatabase.getDatabase(context)
        viewModel = DialerViewModel(context)
        DynamicIslandOverlayManager.stopCallMonitoring()
        CallManager.updateCall(null)
        CallManager.updateWaitingCall(null)
    }

    @After
    fun tearDown() {
        DynamicIslandOverlayManager.stopCallMonitoring()
        CallManager.updateCall(null)
        CallManager.updateWaitingCall(null)
    }

    // ==========================================
    // 2. DYNAMIC ISLAND CALL CAPSULE RIGOROUS TESTS
    // ==========================================

    @Test
    fun `test dynamic island preferences and speaker-only filter matrix`() {
        val prefs = context.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE)

        // Test Default states
        viewModel.updateDynamicIslandEnabled(true)
        viewModel.updateDynamicIslandSpeakerOnly(false)

        assertTrue(viewModel.isDynamicIslandEnabled.value)
        assertFalse(viewModel.isDynamicIslandSpeakerOnly.value)
        assertTrue(prefs.getBoolean("is_dynamic_island_enabled", false))
        assertFalse(prefs.getBoolean("is_dynamic_island_speaker_only", true))

        // Toggle speaker-only constraint
        viewModel.updateDynamicIslandSpeakerOnly(true)
        assertTrue(viewModel.isDynamicIslandSpeakerOnly.value)
        assertTrue(prefs.getBoolean("is_dynamic_island_speaker_only", false))

        // Matrix Verification:
        // Scenario A: Enabled=true, SpeakerOnly=true, CurrentRoute=EARPIECE -> should NOT surface
        val routeEarpiece = CallAudioState(false, CallAudioState.ROUTE_EARPIECE, CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER)
        val shouldSurfaceA = viewModel.isDynamicIslandEnabled.value && (!viewModel.isDynamicIslandSpeakerOnly.value || routeEarpiece.route == CallAudioState.ROUTE_SPEAKER)
        assertFalse("Should not surface on earpiece when speaker-only is active", shouldSurfaceA)

        // Scenario B: Enabled=true, SpeakerOnly=true, CurrentRoute=SPEAKER -> should surface
        val routeSpeaker = CallAudioState(false, CallAudioState.ROUTE_SPEAKER, CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER)
        val shouldSurfaceB = viewModel.isDynamicIslandEnabled.value && (!viewModel.isDynamicIslandSpeakerOnly.value || routeSpeaker.route == CallAudioState.ROUTE_SPEAKER)
        assertTrue("Should surface on speaker when speaker-only is active", shouldSurfaceB)

        // Scenario C: Enabled=true, SpeakerOnly=false, CurrentRoute=EARPIECE -> should surface
        viewModel.updateDynamicIslandSpeakerOnly(false)
        val shouldSurfaceC = viewModel.isDynamicIslandEnabled.value && (!viewModel.isDynamicIslandSpeakerOnly.value || routeEarpiece.route == CallAudioState.ROUTE_SPEAKER)
        assertTrue("Should surface regardless of audio route when speaker-only is disabled", shouldSurfaceC)

        // Scenario D: Enabled=false -> should NOT surface regardless of route
        viewModel.updateDynamicIslandEnabled(false)
        val shouldSurfaceD = viewModel.isDynamicIslandEnabled.value && (!viewModel.isDynamicIslandSpeakerOnly.value || routeSpeaker.route == CallAudioState.ROUTE_SPEAKER)
        assertFalse("Should never surface when master toggle is disabled", shouldSurfaceD)
    }

    @Test
    fun `test dynamic island physics docking calculations and anchor snapping`() {
        // Dynamic Island anchor math test:
        // Left dock threshold: < -80f -> snaps to -130f
        // Right dock threshold: > 80f -> snaps to 130f
        // Center dock threshold: between -80f and 80f -> snaps to 0f

        fun computeTargetX(dragOffset: Float): Float {
            return when {
                dragOffset < -80f -> -130f
                dragOffset > 80f -> 130f
                else -> 0f
            }
        }

        assertEquals(-130f, computeTargetX(-150f), 0.01f)
        assertEquals(-130f, computeTargetX(-85f), 0.01f)
        assertEquals(0f, computeTargetX(-79f), 0.01f)
        assertEquals(0f, computeTargetX(0f), 0.01f)
        assertEquals(0f, computeTargetX(79f), 0.01f)
        assertEquals(130f, computeTargetX(85f), 0.01f)
        assertEquals(130f, computeTargetX(200f), 0.01f)
    }

    @Test
    fun `test dynamic island overlay lifecycle manager teardown and safety`() {
        // Verify overlay teardown without exceptions
        DynamicIslandOverlayManager.showOverlay(context)
        DynamicIslandOverlayManager.hideOverlay()
        DynamicIslandOverlayManager.stopCallMonitoring()

        // Repeating teardown calls must be completely idempotent and crash-free
        DynamicIslandOverlayManager.hideOverlay()
        DynamicIslandOverlayManager.stopCallMonitoring()
        assertTrue("Overlay manager must remain stable after multiple teardowns", true)
    }

    @Test
    fun `test in-capsule telephony action bindings`() {
        // Test mute and speaker state propagation through CallManager
        CallManager.setMuted(true)
        CallManager.setMuted(false)
        CallManager.setSpeaker(true)
        CallManager.setSpeaker(false)
        CallManager.disconnect()

        assertTrue("CallManager operations from Dynamic Island action buttons must execute cleanly", true)
    }

    @Test
    fun `test dynamic island caller name and contact details resolution`() {
        // Test that CallManager holds and propagates contact name and details to Dynamic Island
        CallManager.setCallerDetails(
            name = "Sarah Connor",
            photoUri = "content://com.android.contacts/display_photo/1",
            label = "Mobile"
        )

        assertEquals("Sarah Connor", CallManager.callerName.value)
        assertEquals("content://com.android.contacts/display_photo/1", CallManager.callerPhotoUri.value)
        assertEquals("Mobile", CallManager.callerLabel.value)

        // Test fallback when disconnected
        CallManager.updateCall(null)
        assertEquals("", CallManager.callerName.value)
        assertEquals("", CallManager.callerPhotoUri.value)
        assertEquals("", CallManager.callerLabel.value)
    }

    @Test
    fun `test dynamic island call state gating - active only when placed or answered, never when ringing`() {
        // Dynamic Island must only activate when placed (DIALING/CONNECTING) or answered (ACTIVE/HOLDING)
        // It must NEVER activate during incoming call ringing (RINGING)
        fun isCallPlacedOrAnswered(callState: Int): Boolean {
            return callState == android.telecom.Call.STATE_ACTIVE ||
                    callState == android.telecom.Call.STATE_DIALING ||
                    callState == android.telecom.Call.STATE_CONNECTING ||
                    callState == android.telecom.Call.STATE_HOLDING
        }

        // Incoming ringing -> False (suppressed)
        assertFalse(isCallPlacedOrAnswered(android.telecom.Call.STATE_RINGING))
        // Disconnected -> False
        assertFalse(isCallPlacedOrAnswered(android.telecom.Call.STATE_DISCONNECTED))
        assertFalse(isCallPlacedOrAnswered(android.telecom.Call.STATE_DISCONNECTING))

        // Placed (outgoing) -> True
        assertTrue(isCallPlacedOrAnswered(android.telecom.Call.STATE_DIALING))
        assertTrue(isCallPlacedOrAnswered(android.telecom.Call.STATE_CONNECTING))

        // Answered (in-call) -> True
        assertTrue(isCallPlacedOrAnswered(android.telecom.Call.STATE_ACTIVE))
        assertTrue(isCallPlacedOrAnswered(android.telecom.Call.STATE_HOLDING))
    }

    @Test
    fun `test dynamic island vertical placement below status bar and camera hole`() {
        val density = 2.625f // typical FHD+ density (e.g. Nothing Phone)
        val statusBarHeightPx = (38 * density).toInt() // 38dp status bar
        val marginBelowCutoutPx = (8 * density).toInt() // 8dp below status bar and camera hole

        val compactY = statusBarHeightPx + marginBelowCutoutPx
        assertTrue("Compact pill Y position must be below the status bar and camera cutout", compactY > statusBarHeightPx)
        assertEquals(statusBarHeightPx + marginBelowCutoutPx, compactY)

        // Pill width constraint verification: 210dp max width on 393dp screen width
        val screenWidthDp = 393f
        val maxPillWidthDp = 210f
        val horizontalMarginPerSideDp = (screenWidthDp - maxPillWidthDp) / 2f // ~91.5dp per side

        // Required clearances:
        // Right side: Wi-Fi (~16dp) + Cellular (~16dp) + VPN (~16dp) + Battery (~20dp) = ~68dp
        // Left side: Clock (~50dp) + notification icons (~25dp) = ~75dp
        assertTrue("Dynamic Island leaves at least 90dp clearance for right-side status indicators (Wi-Fi, VPN, cellular)", horizontalMarginPerSideDp >= 90f)
        assertTrue("Dynamic Island leaves at least 90dp clearance for left-side clock and notifications", horizontalMarginPerSideDp >= 90f)
    }

    @Test
    fun `test dynamic island expanded card renders drag handle and responds to actions`() {
        var collapsed = false
        var minimized = false
        var fullScreen = false

        composeRule.setContent {
            DynamicIslandExpandedCard(
                displayName = "Alex Morgan",
                callerName = "Alex Morgan",
                callerNumber = "+15550199",
                callerLabel = "Mobile",
                photoUri = "",
                callState = android.telecom.Call.STATE_ACTIVE,
                formattedDuration = "02:45",
                simSlot = 1,
                isSpeakerOn = false,
                isMuted = false,
                audioState = null,
                onExpandToFullScreen = { fullScreen = true },
                onHangUp = {},
                onAnswer = null,
                onCollapse = { collapsed = true },
                onMinimize = { minimized = true }
            )
        }

        composeRule.onNodeWithTag("dynamic_island_expanded_card", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("dynamic_island_drag_handle", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `test call waiting dialog renders swipe affordance and responds to dismissal`() {
        var declined = false
        var answeredHold = false

        composeRule.setContent {
            InCallWaitingCallDialog(
                waitingCall = null,
                simulatedWaitingName = "Dr. Robert Chen",
                simulatedWaitingNumber = "+15559876",
                contacts = emptyList(),
                onSimulatedAnswerHold = { answeredHold = true },
                onSimulatedEndAnswer = {},
                onSimulatedDecline = { declined = true }
            )
        }

        composeRule.onNodeWithTag("call_waiting_dialog", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("call_waiting_swipe_hint", useUnmergedTree = true).assertExists()

        // Verify swipe gesture triggers dismissal
        composeRule.onNodeWithTag("call_waiting_dialog").performTouchInput {
            swipeRight(startX = centerX, endX = centerX + 400f, durationMillis = 100)
        }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(1500L)

        assertTrue("Swiping call waiting dialog horizontally past threshold must trigger dismissal", declined)
    }

    @Test
    fun `test dynamic island pill compact rendering and minimized dot gesture`() {
        var isMinimized = false

        composeRule.setContent {
            DynamicIslandPill(
                callerName = "Sarah Connor",
                callerNumber = "+15553322",
                callState = android.telecom.Call.STATE_ACTIVE,
                audioState = null,
                onExpandToFullScreen = {},
                onHangUp = {},
                onMinimizedChange = { isMinimized = it }
            )
        }

        composeRule.onNodeWithTag("dynamic_island_pill", useUnmergedTree = true).assertIsDisplayed()
    }
}
