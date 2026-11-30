/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example

import android.Manifest
import android.app.Application
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.ParcelUuid
import android.os.Looper
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.ui.components.CallRecordingsSettings
import com.example.ui.components.openSystemAppLanguageSettings
import com.example.ui.components.openSystemCallerIdSettings
import com.example.ui.components.openSystemPhoneAccountSettings
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.DialerViewModel
import com.example.util.BiometricReLockGuard
import com.example.util.CallAudioRecorder
import com.example.util.CallManagerHelper
import com.example.util.InCallNotificationCoordinator
import com.example.util.LockScreenCallPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class P0P1SecurityAndTelephonyHardeningTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        BiometricReLockGuard.clear()
        CallAudioRecorder.stopRecording()
        LockScreenCallPolicy.setRequireUnlockToAnswerEnabled(app, false)
        app.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("call_waiting_enabled", true)
            .commit()
        resetCallManager()
    }

    @After
    fun tearDown() {
        BiometricReLockGuard.clear()
        CallAudioRecorder.stopRecording()
        resetCallManager()
    }

    private fun resetCallManager() {
        CallManager.calls.value.toList().forEach { CallManager.removeCall(it) }
        CallManager.updateCall(null)
        CallManager.updateWaitingCall(null)
        CallManager.updateAudioState(null)
        CallManager.inCallService = null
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

    private fun createFakeTelecomCall(state: Int, number: String, callId: String = UUID.randomUUID().toString()): Call {
        val call = ReflectionHelpers.newInstance(Call::class.java)
        setFieldIfExists(call, "mState", state)
        setFieldIfExists(call, "mCallbackRecords", java.util.concurrent.CopyOnWriteArrayList<Any>())
        setFieldIfExists(call, "mCallbacks", java.util.concurrent.CopyOnWriteArrayList<Any>())
        setFieldIfExists(call, "mChildren", java.util.ArrayList<Call>())
        setFieldIfExists(call, "mUnmodifiableChildren", java.util.ArrayList<Call>())
        setFieldIfExists(call, "mChildrenIds", java.util.ArrayList<String>())
        setFieldIfExists(call, "mConferenceableCalls", java.util.ArrayList<Call>())
        setFieldIfExists(call, "mUnmodifiableConferenceableCalls", java.util.ArrayList<Call>())
        val details = ReflectionHelpers.newInstance(Call.Details::class.java)
        setFieldIfExists(details, "mTelecomCallId", callId)
        setFieldIfExists(details, "mHandle", Uri.fromParts("tel", number, null))
        setFieldIfExists(call, "mDetails", details)
        return call
    }

    // 1. Recording Vault biometric disable requires auth on secure devices
    @Test
    fun vaultBiometricDisable_requiresAuthenticationWhenDeviceIsSecure() {
        val km = app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        Shadows.shadowOf(km).setIsDeviceSecure(true)

        val viewModel = DialerViewModel(app)
        viewModel.updateRecordingsBiometricLockEnabled(true)
        assertTrue(viewModel.isRecordingsBiometricLockEnabled.value)

        composeRule.setContent {
            MyApplicationTheme(darkTheme = true) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    CallRecordingsSettings(
                        viewModel = viewModel,
                        cardBgColor = Color(0xFF1E1E1E)
                    )
                }
            }
        }

        // Toggle attempt on a secure device without completing biometric auth must NOT disable lock
        composeRule.onNodeWithTag("recordings_vault_biometric_switch")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(
            "Recording Vault lock must remain enabled if biometric verification did not succeed",
            viewModel.isRecordingsBiometricLockEnabled.value
        )

        // When device has no secure lockscreen configured, user must be able to disable cleanly
        Shadows.shadowOf(km).setIsDeviceSecure(false)
        composeRule.onNodeWithTag("recordings_vault_biometric_switch")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse(viewModel.isRecordingsBiometricLockEnabled.value)
    }

    // 2. BiometricReLockGuard is armed across AppearanceSettings & CallingAccountsSettings external flows
    @Test
    fun externalSettingsFlows_armBiometricReLockGuardOnLaunch() {
        val activity = composeRule.activity

        BiometricReLockGuard.clear()
        assertFalse(BiometricReLockGuard.isExternalFlowPendingForTesting())
        openSystemAppLanguageSettings(activity)
        assertTrue(
            "Appearance language settings launch must arm BiometricReLockGuard",
            BiometricReLockGuard.isExternalFlowPendingForTesting()
        )
        assertNotNull(Shadows.shadowOf(activity).nextStartedActivity)

        BiometricReLockGuard.clear()
        openSystemPhoneAccountSettings(activity)
        assertTrue(
            "Phone account settings launch must arm BiometricReLockGuard",
            BiometricReLockGuard.isExternalFlowPendingForTesting()
        )
        assertNotNull(Shadows.shadowOf(activity).nextStartedActivity)

        BiometricReLockGuard.clear()
        openSystemCallerIdSettings(activity)
        assertTrue(
            "Caller ID settings launch must arm BiometricReLockGuard",
            BiometricReLockGuard.isExternalFlowPendingForTesting()
        )
        assertNotNull(Shadows.shadowOf(activity).nextStartedActivity)
    }

    // 3. callWaitingEnabled preference suppression in CallManager + CallManagerHelper
    @Test
    fun callWaitingDisabled_suppressesSecondaryWaitingCallsExceptEmergency() {
        CallManager.appContext = app
        val prefs = app.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE)
        val activeCall = createFakeTelecomCall(Call.STATE_ACTIVE, "+15550100", "call_1")
        CallManager.addCall(activeCall)

        // When Call Waiting is disabled, a second non-emergency ringing call must not trigger waitingCall
        prefs.edit().putBoolean("call_waiting_enabled", false).commit()
        assertFalse(CallManagerHelper.isCallWaitingEnabled(app))
        val secondCaller = createFakeTelecomCall(Call.STATE_RINGING, "+15550200", "call_2")
        CallManager.addCall(secondCaller)
        assertNull("Waiting call must stay null when Call Waiting is disabled", CallManager.waitingCall.value)

        // Emergency numbers bypass Call Waiting suppression
        val emergencyWaiting = createFakeTelecomCall(Call.STATE_RINGING, "911", "call_3")
        CallManager.addCall(emergencyWaiting)
        assertEquals(emergencyWaiting, CallManager.waitingCall.value)

        // Re-enabling Call Waiting allows normal waiting calls
        CallManager.removeCall(emergencyWaiting)
        prefs.edit().putBoolean("call_waiting_enabled", true).commit()
        assertTrue(CallManagerHelper.isCallWaitingEnabled(app))
        val enabledWaiting = createFakeTelecomCall(Call.STATE_RINGING, "+15550300", "call_4")
        CallManager.addCall(enabledWaiting)
        assertEquals(enabledWaiting, CallManager.waitingCall.value)
    }

    // 4. API 34+ onMuteStateChanged + onCallEndpointChanged propagate mute bi-directionally
    @Test
    fun api34OnMuteStateChanged_updatesAudioStateAndPreservesMuteAcrossEndpointChanges() {
        val controller = Robolectric.buildService(MyInCallService::class.java).create()
        val service = controller.get()
        try {
            CallManager.inCallService = service
            val earpiece = CallEndpoint("Earpiece", CallEndpoint.TYPE_EARPIECE, ParcelUuid(UUID.randomUUID()))
            val speaker = CallEndpoint("Speaker", CallEndpoint.TYPE_SPEAKER, ParcelUuid(UUID.randomUUID()))

            service.onAvailableCallEndpointsChanged(mutableListOf(earpiece, speaker))
            service.onCallEndpointChanged(speaker)
            assertEquals(CallAudioState.ROUTE_SPEAKER, CallManager.audioState.value?.route)
            assertFalse(CallManager.audioState.value?.isMuted ?: true)

            // OS toggles mute via Bluetooth / SystemUI / API 34 callback
            service.onMuteStateChanged(true)
            assertTrue("API 34 onMuteStateChanged(true) must mute audioState", CallManager.audioState.value?.isMuted == true)
            assertEquals(CallAudioState.ROUTE_SPEAKER, CallManager.audioState.value?.route)

            // Endpoint changes afterwards must preserve cached mutedOverride = true
            service.onCallEndpointChanged(earpiece)
            assertTrue("Endpoint change must preserve muted state", CallManager.audioState.value?.isMuted == true)
            assertEquals(CallAudioState.ROUTE_EARPIECE, CallManager.audioState.value?.route)

            service.onMuteStateChanged(false)
            assertFalse(CallManager.audioState.value?.isMuted ?: true)
        } finally {
            controller.destroy()
        }
    }

    // 5. Notification answers enforce LockScreenCallPolicy for both ACTION_ANSWER and ACTION_ANSWER_WAITING
    @Test
    fun notificationAnswerActions_enforceLockScreenUnlockPolicyBeforeAnswering() {
        val km = app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        Shadows.shadowOf(km).setKeyguardLocked(true)
        LockScreenCallPolicy.setRequireUnlockToAnswerEnabled(app, true)

        val controller = Robolectric.buildService(MyInCallService::class.java).create()
        val service = controller.get()
        val shadowApp = Shadows.shadowOf(app)
        shadowApp.clearNextStartedActivities()
        try {
            service.onStartCommand(
                Intent(service, MyInCallService::class.java).apply { action = MyInCallService.ACTION_ANSWER },
                0,
                1
            )
            val answerLaunch = shadowApp.nextStartedActivity
            assertNotNull("ACTION_ANSWER while locked must route via InCallActivity unlock flow", answerLaunch)
            assertEquals(MyInCallService.ACTION_ANSWER, answerLaunch?.action)
            assertTrue(answerLaunch?.getBooleanExtra(MyInCallService.EXTRA_ANSWER, false) == true)

            service.onStartCommand(
                Intent(service, MyInCallService::class.java).apply { action = MyInCallService.ACTION_ANSWER_WAITING },
                0,
                2
            )
            val waitingLaunch = shadowApp.nextStartedActivity
            assertNotNull("ACTION_ANSWER_WAITING while locked must route via InCallActivity unlock flow", waitingLaunch)
            assertEquals(MyInCallService.ACTION_ANSWER_WAITING, waitingLaunch?.action)
            assertTrue(waitingLaunch?.getBooleanExtra(MyInCallService.EXTRA_ANSWER_WAITING, false) == true)

            // Also verify waiting call notification action Intent points to InCallActivity unlock flow
            val waitingCall = createFakeTelecomCall(Call.STATE_RINGING, "+15550777", "wait_notif")
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            InCallNotificationCoordinator.showIncomingCallNotification(
                service = service,
                nm = nm,
                call = waitingCall,
                isCallWaiting = true
            )
            val posted = Shadows.shadowOf(nm).getNotification(MyInCallService.NOTIFICATION_ID_INCOMING)
            assertNotNull(posted)
            val answerAction = posted.actions.firstOrNull { it.title == service.getString(R.string.btn_answer) }
            assertNotNull(answerAction)
            val savedIntent = Shadows.shadowOf(answerAction!!.actionIntent).savedIntent
            assertEquals(InCallActivity::class.java.name, savedIntent.component?.className)
            assertTrue(savedIntent.getBooleanExtra(MyInCallService.EXTRA_ANSWER_WAITING, false))
        } finally {
            controller.destroy()
        }
    }

    // 6. Elevate Mic FGS BEFORE recording flips active
    @Test
    fun elevateForegroundForMicrophone_promotesMicFgsTypeBeforeRecordingStarts() {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val controller = Robolectric.buildService(MyInCallService::class.java).create()
        val service = controller.get()
        try {
            CallManager.inCallService = service
            val activeCall = createFakeTelecomCall(Call.STATE_ACTIVE, "+15550888", "rec_call")
            CallManager.addCall(activeCall)
            assertFalse(CallAudioRecorder.isRecording.value)

            val elevated = CallManager.ensureMicrophoneForegroundForRecording()
            assertTrue("Mic FGS elevation must succeed for live call before startRecording", elevated)

            val shadowService = Shadows.shadowOf(service)
            val fgType = service.foregroundServiceType
            assertTrue(
                "Foreground service type must include MICROPHONE before recorder opens",
                (fgType and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) != 0
            )
            assertTrue(
                "Foreground service type must preserve PHONE_CALL",
                (fgType and ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL) != 0
            )
            val fgNotification = shadowService.lastForegroundNotification
            assertNotNull(fgNotification)
            val text = fgNotification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            val hasStopRecAction = fgNotification.actions.any {
                it.title == service.getString(R.string.notif_action_stop_rec)
            }
            assertTrue("Pre-elevated notification text should reflect [REC] status (text='$text')", text.contains("[REC]"))
            assertTrue("Pre-elevated notification must show Stop Rec action", hasStopRecAction)
        } finally {
            controller.destroy()
        }
    }

    // 7. RECEIVER_NOT_EXPORTED ScreenOff receiver registers/silences cleanly on API 34+
    @Test
    fun screenOffReceiver_registersWithNotExportedAndUnregistersCleanlyOnSdk34() {
        val controller = Robolectric.buildService(MyInCallService::class.java).create()
        val service = controller.get()
        try {
            val ringingCall = createFakeTelecomCall(Call.STATE_RINGING, "+15550999", "ring_rx")
            ReflectionHelpers.callInstanceMethod<Any>(
                service,
                "handleCallState",
                ReflectionHelpers.ClassParameter.from(Call::class.java, ringingCall)
            )
            val hasReceiver = Shadows.shadowOf(app).registeredReceivers.any { wrapper ->
                wrapper.intentFilter.hasAction(Intent.ACTION_SCREEN_OFF)
            }
            assertTrue("ACTION_SCREEN_OFF receiver must be registered without throwing on SDK 34+", hasReceiver)

            service.silence()
        } finally {
            controller.destroy()
        }
    }

    // 8. Ongoing notification uses NotificationCompat.CallStyle.forOngoingCall with chronometer
    @Test
    fun buildActiveCallNotification_configuresOngoingCallStyleWithChronometer() {
        val controller = Robolectric.buildService(MyInCallService::class.java).create()
        val service = controller.get()
        try {
            val activeCall = createFakeTelecomCall(Call.STATE_ACTIVE, "+15550444", "call_style")
            CallManager.addCall(activeCall)
            val notification = InCallNotificationCoordinator.buildActiveCallNotification(service, activeCall)

            assertEquals(Notification.CATEGORY_CALL, notification.category)
            assertTrue((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
            assertTrue(
                "Active call notification must show chronometer",
                notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
            )
            val template = notification.extras.getString(Notification.EXTRA_TEMPLATE).orEmpty()
            assertTrue(
                "Active call notification must use CallStyle template (actual='$template')",
                template.contains("CallStyle")
            )
            // CallStyle.CALL_TYPE_ONGOING == 2
            assertEquals(2, notification.extras.getInt("android.callType"))
        } finally {
            controller.destroy()
        }
    }
}
