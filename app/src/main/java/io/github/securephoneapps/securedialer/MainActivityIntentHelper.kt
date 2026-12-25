/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.provider.CallLog
import android.telecom.Call
import android.telecom.TelecomManager
import android.view.KeyEvent
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.LockScreenCallPolicy
import io.github.securephoneapps.securedialer.util.MissedCallNotificationReceiver
import io.github.securephoneapps.securedialer.util.compatState

/**
 * Handles incoming launch intents and in-call volume hardware key events for [MainActivity].
 */
internal object MainActivityIntentHelper {

    fun requiresImmediateIntentHandling(intent: Intent?): Boolean {
        if (CallManager.currentCall.value != null || CallManager.calls.value.isNotEmpty()) {
            return true
        }
        if (intent == null) return false
        if (intent.getBooleanExtra("TRIGGER_FAKE_CALL", false) ||
            intent.getBooleanExtra("RESUME_FAKE_CALL", false) ||
            intent.getBooleanExtra("ANSWER_ON_LAUNCH", false) ||
            intent.getBooleanExtra("SHOW_CALL_LOG", false) ||
            intent.getBooleanExtra("MISSED_CALL", false)
        ) {
            return true
        }
        val action = intent.action
        if (action == MyInCallService.ACTION_ANSWER ||
            action == "io.github.securephoneapps.securedialer.dialer.ACTION_MISSED_CALLS" ||
            action == TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION ||
            action == Intent.ACTION_CALL ||
            action == Intent.ACTION_DIAL
        ) {
            return true
        }
        if (action == Intent.ACTION_VIEW) {
            val data = intent.data
            return intent.type == CallLog.Calls.CONTENT_TYPE ||
                intent.type == CallLog.Calls.CONTENT_ITEM_TYPE ||
                data?.scheme == "tel" ||
                data?.toString()?.startsWith(CallLog.Calls.CONTENT_URI.toString()) == true
        }
        return false
    }

    fun handleIntent(
        activity: Activity,
        intent: Intent?,
        viewModel: DialerViewModel,
        onFakeCallLaunched: () -> Unit,
        onLaunchedForCall: () -> Unit
    ) {
        if (intent == null) return

        if (intent.getBooleanExtra("TRIGGER_FAKE_CALL", false)) {
            if (viewModel.isFakeCallSimulatorEnabled.value) {
                viewModel.isFakeCallActive.value = true
                viewModel.fakeCallerName.value = intent.getStringExtra("FAKE_CALLER_NAME") ?: "Unknown"
                viewModel.fakeCallerNumber.value = intent.getStringExtra("FAKE_CALLER_NUMBER") ?: "Unknown"
                viewModel.fakeCallAudioUri.value = intent.getStringExtra("FAKE_CALL_AUDIO_URI")
                viewModel.fakeCallVoiceType.value = intent.getStringExtra("FAKE_CALL_VOICE_TYPE") ?: "NONE"
                viewModel.fakeCallState.value = "RINGING"
                viewModel.isSettingsVisible.value = false
                viewModel.isCallMinimized.value = false
                onFakeCallLaunched()
            }
        } else if (intent.getBooleanExtra("RESUME_FAKE_CALL", false) && viewModel.isFakeCallActive.value) {
            viewModel.isSettingsVisible.value = false
            viewModel.isCallMinimized.value = false
            onFakeCallLaunched()
        }

        if (intent.getBooleanExtra("ANSWER_ON_LAUNCH", false) || intent.action == MyInCallService.ACTION_ANSWER) {
            if (LockScreenCallPolicy.shouldPromptUnlockBeforeAnswering(activity)) {
                LockScreenCallPolicy.requestUnlockThen(activity) { CallManager.answer() }
            } else {
                CallManager.answer()
            }
            onLaunchedForCall()
            viewModel.isLaunchedForCall.value = true
            viewModel.isCallMinimized.value = false
        }

        val hasGenuineActiveCall = CallManager.currentCall.value != null ||
            CallManager.calls.value.isNotEmpty() ||
            viewModel.isFakeCallActive.value
        if (hasGenuineActiveCall) {
            onLaunchedForCall()
            viewModel.isLaunchedForCall.value = true
            viewModel.isCallMinimized.value = false
            if (viewModel.isFakeCallActive.value) {
                onFakeCallLaunched()
            }
        }

        val action = intent.action
        val data = intent.data
        val isCallLogViewIntent = action == Intent.ACTION_VIEW && (
            intent.type == CallLog.Calls.CONTENT_TYPE ||
                intent.type == CallLog.Calls.CONTENT_ITEM_TYPE ||
                data?.toString()?.startsWith(CallLog.Calls.CONTENT_URI.toString()) == true
            )
        val isMissedOrCallLogIntent = intent.getBooleanExtra("SHOW_CALL_LOG", false) ||
            intent.getBooleanExtra("MISSED_CALL", false) ||
            action == "io.github.securephoneapps.securedialer.dialer.ACTION_MISSED_CALLS" ||
            action == TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION ||
            isCallLogViewIntent

        if (isMissedOrCallLogIntent) {
            viewModel.selectTabBySlotKey("RECENTS")
            viewModel.syncData(force = true)
            MissedCallNotificationReceiver.clearMissedCallNotifications(activity)
        }

        if (action == Intent.ACTION_CALL || action == Intent.ACTION_DIAL || action == Intent.ACTION_VIEW) {
            if (data?.scheme == "tel") {
                val number = data.schemeSpecificPart ?: ""
                if (number.isNotEmpty()) {
                    viewModel.handleExternalNumber(number)
                }
            }
        }
    }

    fun handleHardwareKeyEvent(
        context: Context,
        event: KeyEvent,
        viewModel: DialerViewModel
    ): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        val isVolumeKey = event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            event.keyCode == KeyEvent.KEYCODE_VOLUME_UP
        if (!isVolumeKey) return false

        val isRinging = CallManager.currentCall.value?.compatState() == Call.STATE_RINGING ||
            CallManager.calls.value.any { it.compatState() == Call.STATE_RINGING } ||
            CallManager.waitingCall.value?.compatState() == Call.STATE_RINGING ||
            (viewModel.isFakeCallActive.value && viewModel.fakeCallState.value == "RINGING")

        if (isRinging) {
            CallManager.silenceRinger(context)
            if (viewModel.isFakeCallActive.value) {
                viewModel.fakeCallState.value = "SILENCED"
            }
            return true
        }

        val isActiveCall = CallManager.currentCall.value?.compatState() == Call.STATE_ACTIVE ||
            CallManager.calls.value.any { it.compatState() == Call.STATE_ACTIVE } ||
            (viewModel.isFakeCallActive.value && viewModel.fakeCallState.value == "ACTIVE")

        if (isActiveCall) {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val direction = if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                AudioManager.ADJUST_RAISE
            } else {
                AudioManager.ADJUST_LOWER
            }
            audioManager?.adjustStreamVolume(AudioManager.STREAM_VOICE_CALL, direction, AudioManager.FLAG_SHOW_UI)
            return true
        }

        return false
    }
}
