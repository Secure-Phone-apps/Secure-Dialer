/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.app.ActivityManager
import android.app.Application
import android.app.Notification
import android.content.ComponentCallbacks2
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.net.Uri
import android.os.Build
import android.os.ParcelUuid
import android.provider.Settings
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.util.Base64
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.data.BackupPayloadFormat
import io.github.securephoneapps.securedialer.data.BackupRestoreManager
import io.github.securephoneapps.securedialer.data.DatabaseKeyManager
import io.github.securephoneapps.securedialer.data.isBackupPayloadEncrypted
import io.github.securephoneapps.securedialer.model.BlockedNumber
import io.github.securephoneapps.securedialer.model.CallNote
import io.github.securephoneapps.securedialer.model.CallReminder
import io.github.securephoneapps.securedialer.model.LabeledNumber
import io.github.securephoneapps.securedialer.model.PrivateContact
import io.github.securephoneapps.securedialer.model.QuickResponse
import io.github.securephoneapps.securedialer.model.SpamNumber
import io.github.securephoneapps.securedialer.ui.components.ActiveCallScreen
import io.github.securephoneapps.securedialer.ui.components.BluetoothDevicePickerSheet
import io.github.securephoneapps.securedialer.ui.components.DynamicIslandPill
import io.github.securephoneapps.securedialer.ui.components.ExportBackupPasswordDialog
import io.github.securephoneapps.securedialer.ui.components.InCallWaitingCallDialog
import io.github.securephoneapps.securedialer.ui.components.findConferenceParticipantCall
import io.github.securephoneapps.securedialer.ui.theme.MyApplicationTheme
import io.github.securephoneapps.securedialer.util.BlockedNumberContractManager
import io.github.securephoneapps.securedialer.util.CallDisconnectOrchestrator
import io.github.securephoneapps.securedialer.util.CallGestureSensorManager
import io.github.securephoneapps.securedialer.util.DynamicIslandOverlayManager
import io.github.securephoneapps.securedialer.util.InCallNotificationCoordinator
import io.github.securephoneapps.securedialer.util.IncomingCallPresentationDecision
import io.github.securephoneapps.securedialer.util.VaultBiometricAuthHelper
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.ShadowSensor
import org.robolectric.util.ReflectionHelpers
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Turn1P0HardeningTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application

    @Implements(Call::class)
    class ShadowTrackableCall {
        @RealObject
        private lateinit var realCall: Call

        @Implementation
        fun hold() {
            heldCalls.add(realCall)
        }

        @Implementation
        fun unhold() {
            unheldCalls.add(realCall)
        }

        @Implementation
        fun splitFromConference() {
            splitCalls.add(realCall)
        }

        @Implementation
        fun disconnect() {
            disconnectedCalls.add(realCall)
        }

        companion object {
            val heldCalls = mutableListOf<Call>()
            val unheldCalls = mutableListOf<Call>()
            val splitCalls = mutableListOf<Call>()
            val disconnectedCalls = mutableListOf<Call>()

            fun reset() {
                heldCalls.clear()
                unheldCalls.clear()
                splitCalls.clear()
                disconnectedCalls.clear()
            }
        }
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        ShadowTrackableCall.reset()
        DynamicIslandOverlayManager.stopCallMonitoring()
        CallManager.calls.value.toList().forEach { CallManager.removeCall(it) }
        CallManager.updateCall(null)
        CallManager.updateWaitingCall(null)
        CallManager.updateAudioState(null)
        CallManager.updateAvailableEndpoints(emptyList())
        CallManager.updateCurrentCallEndpoint(null)
        CallManager.setInCallUiVisible(false)
        CallManager.setMainActivityInForeground(false)
        CallManager.setInAppPillVisible(false)
        DatabaseKeyManager.wipeInMemoryKey()
    }

    @After
    fun tearDown() {
        ShadowTrackableCall.reset()
        DynamicIslandOverlayManager.stopCallMonitoring()
        CallManager.setInCallUiVisible(false)
        CallManager.setMainActivityInForeground(false)
        CallManager.setInAppPillVisible(false)
        DatabaseKeyManager.wipeInMemoryKey()
    }

    private fun setFieldIfExists(target: Any, fieldName: String, value: Any?) {
        var cls: Class<*>? = target.javaClass
        while (cls != null) {
            try {
                val f = cls.getDeclaredField(fieldName)
                f.isAccessible = true
                f.set(target, value)
                return
            } catch (_: NoSuchFieldException) {
                cls = cls.superclass
            }
        }
    }

    private fun createFakeTelecomCall(
        state: Int,
        number: String,
        callId: String = UUID.randomUUID().toString(),
        properties: Int = 0,
        children: ArrayList<Call> = ArrayList()
    ): Call {
        val call = ReflectionHelpers.newInstance(Call::class.java)
        setFieldIfExists(call, "mState", state)
        setFieldIfExists(call, "mCallbackRecords", java.util.concurrent.CopyOnWriteArrayList<Any>())
        setFieldIfExists(call, "mCallbacks", java.util.concurrent.CopyOnWriteArrayList<Any>())
        setFieldIfExists(call, "mChildren", children)
        setFieldIfExists(call, "mUnmodifiableChildren", java.util.Collections.unmodifiableList(children))
        setFieldIfExists(call, "mChildrenCached", true)
        setFieldIfExists(call, "mChildrenIds", ArrayList<String>())
        setFieldIfExists(call, "mConferenceableCalls", ArrayList<Call>())
        setFieldIfExists(call, "mUnmodifiableConferenceableCalls", ArrayList<Call>())
        val details = ReflectionHelpers.newInstance(Call.Details::class.java)
        setFieldIfExists(details, "mTelecomCallId", callId)
        setFieldIfExists(details, "mCallProperties", properties)
        if (number.isNotBlank()) {
            setFieldIfExists(details, "mHandle", Uri.fromParts("tel", number, null))
        }
        setFieldIfExists(call, "mDetails", details)
        return call
    }

    // 1. Dual-call swap holds active call AND unholds held line
    @Test
    @Config(sdk = [34], shadows = [ShadowTrackableCall::class])
    fun dualCallSwap_holdsActiveCallAndUnholdsHeldCall() {
        val activeCall = createFakeTelecomCall(Call.STATE_ACTIVE, "+15550101", "active")
        val heldCall = createFakeTelecomCall(Call.STATE_HOLDING, "+15550202", "held")
        var updatedCall: Call? = null
        var notifyCount = 0

        CallDisconnectOrchestrator.swapHeldAndActiveCalls(
            currentCall = activeCall,
            heldCall = heldCall,
            allCalls = listOf(activeCall, heldCall),
            onUpdateCall = { updatedCall = it },
            onNotifyCallsChanged = { notifyCount++ }
        )

        assertTrue("Active call must be placed on hold", ShadowTrackableCall.heldCalls.any { it === activeCall })
        assertTrue("Held call must be unheld on swap", ShadowTrackableCall.unheldCalls.any { it === heldCall })
        assertSame(heldCall, updatedCall)
        assertEquals(1, notifyCount)
    }

    // 2. Flip-to-Silence gating & Pocket Protection ringing check
    @Test
    fun gestureSensors_accelerometerGatedByFlipPreference_andProximityStoppedOnRingingWithoutPocketProtection() {
        val sensorManager = app.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val shadowSm = Shadows.shadowOf(sensorManager)
        val proxSensor = ShadowSensor.newInstance(Sensor.TYPE_PROXIMITY)
        val accelSensor = ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER)
        shadowSm.addSensor(proxSensor)
        shadowSm.addSensor(accelSensor)

        val gestureManager = CallGestureSensorManager(
            context = app,
            onProximityChanged = {},
            onFlipFaceDown = {},
            onShake = {}
        )

        gestureManager.startListening(enableProximity = true, enableFlipToSilence = false, enableShake = false)
        assertTrue(shadowSm.hasListener(gestureManager, proxSensor))
        assertFalse(
            "Accelerometer must NOT be registered when flip-to-silence is disabled",
            shadowSm.hasListener(gestureManager, accelSensor)
        )
        gestureManager.stopListening()

        gestureManager.startListening(enableProximity = false, enableFlipToSilence = true, enableShake = false)
        assertFalse(shadowSm.hasListener(gestureManager, proxSensor))
        assertTrue(
            "Accelerometer MUST be registered when flip-to-silence is enabled",
            shadowSm.hasListener(gestureManager, accelSensor)
        )
        gestureManager.stopListening()

        // Ensure ActiveCallScreen does NOT activate proximity WakeLock or Pocket Lock during STATE_RINGING when Pocket Protection is OFF
        val powerManager = app.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        Shadows.shadowOf(powerManager).setIsWakeLockLevelSupported(android.os.PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, true)
        val earpieceState = CallAudioState(false, CallAudioState.ROUTE_EARPIECE, CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER)
        CallManager.updateAudioState(earpieceState)
        composeRule.setContent {
            MyApplicationTheme {
                ActiveCallScreen(
                    contactName = "Caller",
                    contactNumber = "+15550111",
                    preferredSim = "SIM 1",
                    quickResponses = emptyList(),
                    onHangUp = {},
                    onQuickDecline = {},
                    isIncoming = true,
                    callState = Call.STATE_RINGING,
                    isPocketProtectionEnabled = false,
                    isFlipToSilenceEnabled = false
                )
            }
        }
        composeRule.waitForIdle()
        val latestWakeLock = org.robolectric.shadows.ShadowPowerManager.getLatestWakeLock()
        assertFalse(
            "Proximity WakeLock must not be held on ringing call when Pocket Protection is disabled",
            latestWakeLock?.isHeld == true
        )
        val pocketLockTextNodes = composeRule
            .onAllNodes(androidx.compose.ui.test.hasText(app.getString(R.string.pocket_lock_active)), useUnmergedTree = true)
            .fetchSemanticsNodes()
        assertTrue(
            "Pocket lock overlay must never appear when Pocket Protection is disabled",
            pocketLockTextNodes.isEmpty()
        )
    }

    // 3. Power-button ringer silencing under Notification display mode
    @Test
    fun screenOffSilencePolicy_silencesInNotificationDisplayModeAfterGraceWindow() {
        assertFalse(
            MyInCallService.shouldSilenceRingerOnScreenOff(
                hasRingingCall = true,
                elapsedSinceRingMs = 500L,
                pocketProtectionEnabled = false,
                isInCallUiVisible = false,
                isNotificationDisplayMode = true
            )
        )
        assertTrue(
            "Notification display mode must allow power-button silence even with Pocket Protection ON and full-screen UI hidden",
            MyInCallService.shouldSilenceRingerOnScreenOff(
                hasRingingCall = true,
                elapsedSinceRingMs = 1800L,
                pocketProtectionEnabled = true,
                isInCallUiVisible = false,
                isNotificationDisplayMode = true
            )
        )
        assertFalse(
            "Locked pocket protection without Notification mode ignores initial screen-off when in-call UI isn't visible",
            MyInCallService.shouldSilenceRingerOnScreenOff(
                hasRingingCall = true,
                elapsedSinceRingMs = 1800L,
                pocketProtectionEnabled = true,
                isInCallUiVisible = false,
                isNotificationDisplayMode = false
            )
        )
        assertTrue(
            MyInCallService.shouldSilenceRingerOnScreenOff(
                hasRingingCall = true,
                elapsedSinceRingMs = 1800L,
                pocketProtectionEnabled = true,
                isInCallUiVisible = true,
                isNotificationDisplayMode = false
            )
        )
    }

    // 4. Demote incoming & waiting heads-up banners when InCallActivity is visible
    @Test
    fun incomingNotification_demotedWhenInCallUiIsVisible() {
        val controller = Robolectric.buildService(MyInCallService::class.java).create()
        val service = controller.get()
        try {
            val ringingCall = createFakeTelecomCall(Call.STATE_RINGING, "+15550123", "ring_demote")
            val fullDecision = IncomingCallPresentationDecision(
                launchFullScreenUi = true,
                wakeScreen = true,
                attachFullScreenIntent = true,
                useSilentShadeNotification = false
            )

            CallManager.setInCallUiVisible(false)
            val normalNotif = InCallNotificationCoordinator.buildIncomingCallNotification(
                service = service,
                call = ringingCall,
                isCallWaiting = false,
                decision = fullDecision
            )
            assertEquals(MyInCallService.CHANNEL_INCOMING, normalNotif.channelId)
            assertNotNull("Expected fullScreenIntent when InCall UI is not yet visible", normalNotif.fullScreenIntent)
            assertEquals(Notification.CATEGORY_CALL, normalNotif.category)
            assertEquals(0, normalNotif.flags and Notification.FLAG_ONLY_ALERT_ONCE)

            CallManager.setInCallUiVisible(true)
            val demotedNotif = InCallNotificationCoordinator.buildIncomingCallNotification(
                service = service,
                call = ringingCall,
                isCallWaiting = false,
                decision = fullDecision
            )
            assertEquals(MyInCallService.CHANNEL_INCOMING_SHADE, demotedNotif.channelId)
            assertNull("Must strip fullScreenIntent when InCall UI is already visible", demotedNotif.fullScreenIntent)
            assertEquals(Notification.CATEGORY_CALL, demotedNotif.category)
            assertTrue((demotedNotif.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0)

            val waitingDemoted = InCallNotificationCoordinator.buildIncomingCallNotification(
                service = service,
                call = ringingCall,
                isCallWaiting = true,
                decision = fullDecision
            )
            assertEquals(MyInCallService.CHANNEL_INCOMING_SHADE, waitingDemoted.channelId)
            assertNull("Call waiting shade notification must not attach fullScreenIntent", waitingDemoted.fullScreenIntent)
            assertEquals(Notification.CATEGORY_CALL, waitingDemoted.category)
            assertTrue((waitingDemoted.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0)
        } finally {
            controller.destroy()
        }
    }

    // 5. InCallWaitingCallDialog adapts vertically on compact widths + large fonts with 48dp buttons
    @Test
    fun waitingCallDialog_compactWidthLargeFont_rendersAllActionsAtMinTouchSize() {
        var declinedCount = 0
        var answeredHoldCount = 0

        composeRule.setContent {
            val curDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(curDensity.density, fontScale = 1.5f)) {
                MyApplicationTheme {
                    Box(modifier = Modifier.requiredSize(width = 320.dp, height = 560.dp)) {
                        InCallWaitingCallDialog(
                            simulatedWaitingName = "Alex Mercer",
                            simulatedWaitingNumber = "+15550188",
                            contacts = emptyList(),
                            onSimulatedAnswerHold = { answeredHoldCount++ },
                            onSimulatedDecline = { declinedCount++ }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("waiting_answer_hold_btn")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, answeredHoldCount)

        composeRule.onNodeWithTag("waiting_end_answer_btn")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)

        composeRule.onNodeWithTag("waiting_decline_btn")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, declinedCount)
    }

    // 6. Reactive BluetoothDevicePickerSheet endpoint tracking on API 34+
    @Test
    fun bluetoothDevicePickerSheet_reactivelyTracksAvailableEndpoints() {
        val buds = CallEndpoint("Pixel Buds Pro", CallEndpoint.TYPE_BLUETOOTH, ParcelUuid(UUID.randomUUID()))
        val car = CallEndpoint("Car Audio", CallEndpoint.TYPE_BLUETOOTH, ParcelUuid(UUID.randomUUID()))
        CallManager.updateAudioState(
            CallAudioState(
                false,
                CallAudioState.ROUTE_BLUETOOTH,
                CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER or CallAudioState.ROUTE_BLUETOOTH
            )
        )
        CallManager.updateAvailableEndpoints(listOf(buds, car))
        CallManager.updateCurrentCallEndpoint(buds)

        composeRule.setContent {
            MyApplicationTheme {
                BluetoothDevicePickerSheet(isOpen = true, onDismiss = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("audio_device_${buds.identifier}", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("audio_device_${car.identifier}", useUnmergedTree = true).assertIsDisplayed()

        // Headset disconnects mid-call -> sheet updates reactively without reopening
        CallManager.updateAvailableEndpoints(listOf(buds))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("audio_device_${car.identifier}", useUnmergedTree = true).assertDoesNotExist()
    }

    // 7. Normalized child-call matching in ConferenceParticipantManagementSheet
    @Test
    @Config(sdk = [34], shadows = [ShadowTrackableCall::class])
    fun conferenceParticipantLookup_matchesNormalizedCallerAcrossFormattingAndSplitsCleanly() {
        val childAlice = createFakeTelecomCall(Call.STATE_ACTIVE, "5551234567", "child_alice")
        val childBob = createFakeTelecomCall(Call.STATE_ACTIVE, "+1-555-987-6543", "child_bob")
        val confCall = createFakeTelecomCall(
            state = Call.STATE_ACTIVE,
            number = "",
            callId = "conf_parent",
            properties = Call.Details.PROPERTY_CONFERENCE,
            children = arrayListOf(childAlice, childBob)
        )

        val matchedAlice = findConferenceParticipantCall(
            allCalls = listOf(confCall),
            number = "+1 (555) 123-4567",
            context = app
        )
        assertSame(childAlice, matchedAlice)

        CallManager.splitCallFromConference(matchedAlice!!)
        assertTrue(ShadowTrackableCall.splitCalls.any { it === childAlice })
    }

    // 8. Block bare '*' wildcard rules & exempt emergency numbers
    @Test
    fun wildcardBlockValidation_rejectsBareWildcardsAndNeverBlocksEmergencyNumbers() = runBlocking {
        assertFalse(BlockedNumberContractManager.isValidBlockRule("*"))
        assertFalse(BlockedNumberContractManager.isValidBlockRule("  ***  "))
        assertFalse(BlockedNumberContractManager.isValidBlockRule("+*"))
        assertFalse(BlockedNumberContractManager.isValidBlockRule(""))
        assertTrue(BlockedNumberContractManager.isValidBlockRule("+1800*"))

        val db = AppDatabase.getDatabase(app)
        val dao = db.dialerDao()
        db.clearAllTables()

        // Even if "*" somehow existed in SQLite, isBlockedSql and shouldBlockIncomingCall must never match it
        dao.insertBlockedNumber(BlockedNumber("*"))
        assertFalse(dao.isBlockedSql("+15551234567"))
        assertFalse(BlockedNumberContractManager.shouldBlockIncomingCall(app, "+15551234567", dao))

        // Emergency numbers bypass every rule
        assertFalse(BlockedNumberContractManager.matchesAnyRule("911", listOf("911", "*911*", "*"), app))
        assertFalse(BlockedNumberContractManager.shouldBlockIncomingCall(app, "112", dao))
    }

    // 9. Safe URI encoding preserves #/* MMI/USSD codes
    @Test
    fun uriFromParts_preservesHashAndStarCharactersWithoutTruncation() {
        val telUri = Uri.fromParts("tel", "*#06#", null)
        assertEquals("tel", telUri.scheme)
        assertEquals("*#06#", telUri.schemeSpecificPart)
        assertNull(telUri.fragment)

        val smsUri = Uri.fromParts("smsto", "+1555*123#", null)
        assertEquals("smsto", smsUri.scheme)
        assertEquals("+1555*123#", smsUri.schemeSpecificPart)
    }

    // 10. DynamicIslandOverlayManager FLAG_SECURE, Low-RAM gate, collision gate, Fake Call overlay
    @Test
    fun dynamicIslandOverlay_enforcesFlagSecureLowRamGateNoCollisionAndFakeCallSupport() {
        val releaseFlags = DynamicIslandOverlayManager.computeOverlayWindowFlags(isDebug = false)
        assertTrue(
            "Release overlay must enforce FLAG_SECURE",
            (releaseFlags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        )
        val debugFlags = DynamicIslandOverlayManager.computeOverlayWindowFlags(isDebug = true)
        assertEquals(0, debugFlags and WindowManager.LayoutParams.FLAG_SECURE)

        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val shadowAm = Shadows.shadowOf(am)
        try {
            shadowAm.setIsLowRamDevice(true)
            assertFalse(DynamicIslandOverlayManager.isDeviceOverlaySupported(app))
            assertFalse(DynamicIslandOverlayManager.canDrawOverlay(app))

            shadowAm.setIsLowRamDevice(false)
            assertTrue(DynamicIslandOverlayManager.isDeviceOverlaySupported(app))
        } finally {
            shadowAm.setIsLowRamDevice(false)
        }

        // Collision elimination: when in-app pill is visible, system overlay must stay suppressed
        assertFalse(
            DynamicIslandOverlayManager.shouldShowOverlayWindow(
                isRealCallActive = true,
                realCallState = Call.STATE_ACTIVE,
                isFakeCallActive = false,
                fakeCallState = "RINGING",
                inForeground = false,
                inAppPillVisible = true,
                isEnabled = true,
                speakerOnly = false,
                audioRoute = CallAudioState.ROUTE_EARPIECE,
                canDraw = true,
                isKeyguardLocked = false,
                isDeviceSupported = true
            )
        )

        // Fake Call overlay allowed when backgrounded and unlocked
        assertTrue(
            DynamicIslandOverlayManager.shouldShowOverlayWindow(
                isRealCallActive = false,
                realCallState = Call.STATE_DISCONNECTED,
                isFakeCallActive = true,
                fakeCallState = "ACTIVE",
                inForeground = false,
                inAppPillVisible = false,
                isEnabled = true,
                speakerOnly = false,
                audioRoute = CallAudioState.ROUTE_EARPIECE,
                canDraw = true,
                isKeyguardLocked = false,
                isDeviceSupported = true
            )
        )

        // DynamicIslandPill Fake Call controls expand capsule & invoke answer / fullscreen cleanly
        var answered = 0
        var expandedToFull = 0
        var expandedCardShown = 0
        composeRule.setContent {
            MyApplicationTheme {
                DynamicIslandPill(
                    callerName = "Fake Executive",
                    callerNumber = "+15550999",
                    callState = Call.STATE_RINGING,
                    audioState = null,
                    startTimestampOverrideMs = null,
                    onAnswer = { answered++ },
                    onExpandedChange = { if (it) expandedCardShown++ },
                    onExpandToFullScreen = { expandedToFull++ },
                    onHangUp = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dynamic_island_pill").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(app.getString(R.string.btn_answer)).performClick()
        assertEquals(1, answered)
        composeRule.onNodeWithText("Fake Executive", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals(1, expandedCardShown)
        composeRule.onNodeWithTag("dynamic_island_expanded_card").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(app.getString(R.string.desc_expand_full_screen)).performClick()
        assertEquals(1, expandedToFull)
    }

    // 11. DatabaseKeyManager wipe, DialerApplication onTrimMemory, Backup V2 600k PBKDF2, VCard/Corrupt detection & Dedup
    @Test
    fun backupAndKeySecurity_wipesKeysOnTrimMemory_upgradesPbkdf2AndProtectsPrivateVault() = runBlocking {
        // Test wipeInMemoryKey + DialerApplication.onTrimMemory
        val cachedField = DatabaseKeyManager::class.java.getDeclaredField("cachedKey").apply { isAccessible = true }
        cachedField.set(DatabaseKeyManager, ByteArray(32) { 0x42 })
        assertTrue(DatabaseKeyManager.hasCachedKeyForTesting())

        val appInstance = app as DialerApplication
        // Running-level trim (< TRIM_MEMORY_UI_HIDDEN) without referencing deprecated TRIM_MEMORY_RUNNING_MODERATE
        appInstance.onTrimMemory(5)
        assertTrue("Non-background trim level must keep cached DB key hot", DatabaseKeyManager.hasCachedKeyForTesting())

        appInstance.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertTrue("TRIM_MEMORY_UI_HIDDEN must keep cached DB key hot to avoid Keystore IPC on brief switches", DatabaseKeyManager.hasCachedKeyForTesting())

        appInstance.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        assertFalse("TRIM_MEMORY_BACKGROUND must zero & wipe cached DB key", DatabaseKeyManager.hasCachedKeyForTesting())

        // Test format classification rejects VCF and corrupt payloads
        val vcard = "BEGIN:VCARD\nVERSION:3.0\nFN:Alice\nTEL:+15550123\nEND:VCARD"
        assertEquals(BackupPayloadFormat.VCARD, BackupRestoreManager.detectBackupFormat(vcard))
        assertFalse(isBackupPayloadEncrypted(vcard))
        assertFalse(BackupRestoreManager.importBackup(app, vcard, "pass"))

        val corrupt = "not a valid backup file @@##!!"
        assertEquals(BackupPayloadFormat.INVALID, BackupRestoreManager.detectBackupFormat(corrupt))
        assertFalse(isBackupPayloadEncrypted(corrupt))
        assertFalse(BackupRestoreManager.importBackup(app, corrupt, ""))

        // Test V1 legacy backup backwards compatibility (250k) & V2 (600k)
        val db = AppDatabase.getDatabase(app)
        val dao = db.dialerDao()
        db.clearAllTables()

        dao.insertBlockedNumber(BlockedNumber("+15551112222"))
        dao.insertQuickResponse(QuickResponse(message = "Call you back shortly"))
        dao.insertCallNote(CallNote(number = "+1 (555) 111-2222", note = "VIP client", lastUpdated = 100L))
        dao.insertSpamNumber(SpamNumber("+18005559999"))
        dao.insertReminder(CallReminder(number = "+15551112222", name = "VIP", reminderTime = 999999L, note = "Follow up"))
        dao.insertPrivateContact(
            PrivateContact(
                number = "+15557778888",
                name = "Vault Secret",
                label = "Mobile",
                avatarText = "VS",
                avatarBgValue = 0L,
                avatarTextColorValue = 0L,
                numbers = listOf(LabeledNumber("+15557778888", "Mobile", true))
            )
        )

        // Plaintext backup must exclude private_contacts completely
        val plaintextExport = BackupRestoreManager.exportBackup(app, "")
        assertEquals(BackupPayloadFormat.PLAINTEXT_JSON, BackupRestoreManager.detectBackupFormat(plaintextExport))
        assertFalse("Plaintext backup must NOT include Private Vault records", plaintextExport.contains("Vault Secret"))
        assertFalse(JSONObject(plaintextExport).has("private_contacts"))

        // Generic VCF export excludes Private Vault contacts
        val genericVcf = BackupRestoreManager.exportContactsToVcf(app, contactsOverride = null)
        assertFalse("Plaintext settings VCF export must exclude Private Vault contacts", genericVcf.contains("Vault Secret"))

        // Encrypted backup must use V2 with 600,000 PBKDF2 iterations and preserve Private Vault
        val encryptedExport = BackupRestoreManager.exportBackup(app, "StrongVaultPass!2026")
        assertEquals(BackupPayloadFormat.ENCRYPTED_V2, BackupRestoreManager.detectBackupFormat(encryptedExport))
        assertTrue(isBackupPayloadEncrypted(encryptedExport))
        val envelope = JSONObject(encryptedExport)
        assertEquals(2, envelope.getInt("v"))
        assertEquals(600_000, envelope.getInt("iterations"))
        assertFalse(encryptedExport.contains("Vault Secret"))

        // Restore encrypted backup TWICE -> zero duplicates, private contact restored
        db.clearAllTables()
        assertTrue(BackupRestoreManager.importBackup(app, encryptedExport, "StrongVaultPass!2026"))
        assertTrue(BackupRestoreManager.importBackup(app, encryptedExport, "StrongVaultPass!2026"))
        assertEquals(1, dao.getBlockedNumbersList().size)
        assertEquals(1, dao.getQuickResponsesList().size)
        assertEquals(1, dao.getAllCallNotesList().size)
        assertEquals(1, dao.getAllSpamNumbersList().size)
        assertEquals(1, dao.getAllRemindersList().size)
        assertEquals(1, dao.getAllPrivateContactsList().size)

        // Wildcard "*" inside external backup JSON must be ignored on import
        val injectedJson = JSONObject().apply {
            put("blocked_numbers", JSONArray(listOf("*", "***", "+15553334444")))
        }.toString()
        assertTrue(BackupRestoreManager.importBackup(app, injectedJson, ""))
        assertFalse(dao.getBlockedNumbersList().any { it.number == "*" || it.number == "***" })
        assertTrue(dao.getBlockedNumbersList().any { it.number == "+15553334444" })

        // Verify legacy V1 (250k Base64) decrypts cleanly
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val legacySpec = PBEKeySpec("LegacyPass".toCharArray(), salt, 250_000, 256)
        val legacyKey = SecretKeySpec(
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(legacySpec).encoded,
            "AES"
        )
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, legacyKey, GCMParameterSpec(128, iv))
        val legacyPlain = JSONObject().apply { put("quick_responses", JSONArray(listOf("Legacy Ping"))) }.toString()
        val encryptedBytes = cipher.doFinal(legacyPlain.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(salt.size + iv.size + encryptedBytes.size)
        System.arraycopy(salt, 0, combined, 0, salt.size)
        System.arraycopy(iv, 0, combined, salt.size, iv.size)
        System.arraycopy(encryptedBytes, 0, combined, salt.size + iv.size, encryptedBytes.size)
        val v1Payload = Base64.encodeToString(combined, Base64.NO_WRAP)

        assertEquals(BackupPayloadFormat.ENCRYPTED_V1, BackupRestoreManager.detectBackupFormat(v1Payload))
        assertTrue(BackupRestoreManager.importBackup(app, v1Payload, "LegacyPass"))
        assertTrue(dao.getQuickResponsesList().any { it.message == "Legacy Ping" })
    }

    // 12. ExportBackupPasswordDialog displays Private Vault warning banner only when blank
    @Test
    fun exportBackupDialog_showsPlaintextPrivateVaultWarningWhenBlank() {
        var password by mutableStateOf("")
        composeRule.setContent {
            MyApplicationTheme {
                ExportBackupPasswordDialog(
                    passwordInput = password,
                    onPasswordChange = { password = it },
                    onDismiss = {},
                    onConfirmSave = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("backup_private_vault_plaintext_warning").assertIsDisplayed()

        password = "MyStrongPassword!"
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("backup_private_vault_plaintext_warning").assertDoesNotExist()
    }

    // 13. VaultBiometricAuthHelper fails closed on API 28 when activity is finishing
    @Test
    @Config(sdk = [Build.VERSION_CODES.P])
    fun vaultBiometricAuth_api28FinishingActivityFailsClosed() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        activity.finish()

        var succeeded = false
        var errored = false
        VaultBiometricAuthHelper.authenticate(
            activity = activity,
            onSuccess = { succeeded = true },
            onError = { errored = true }
        )

        assertFalse("Finishing activity must never silently succeed auth", succeeded)
        assertTrue("Finishing activity must invoke fail-closed onError", errored)
        controller.destroy()
    }
}
