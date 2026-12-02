/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example.ui.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telecom.CallAudioState
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.core.content.ContextCompat
import com.example.CallManager
import com.example.R
import com.example.util.CallAudioHelper
import com.example.util.CallAudioRecorder
import com.example.util.FakeCallVoicePlayer
import com.example.util.RecordingFeedbackHelper
import com.example.util.launchWithReLockBypass

@Composable
internal fun InCallAudioAndRecordingLifecycleEffects(
    context: Context,
    isRecording: Boolean,
    isFake: Boolean,
    fakeState: String,
    fakeVoiceType: String,
    fakeAudioUri: String?,
    isSpeakerOn: Boolean,
    isMuted: Boolean,
    alwaysRecordEnabled: Boolean,
    recordingChimeEnabled: Boolean,
    contactNumber: String,
    onSaveRecording: (Long, String) -> Unit,
    onFakeActiveStarted: (Long) -> Unit
) {
    val currentIsRecording by rememberUpdatedState(isRecording)
    val currentOnSaveRecording by rememberUpdatedState(onSaveRecording)
    val currentIsFake by rememberUpdatedState(isFake)
    val currentIsFakeActive by rememberUpdatedState(isFake && fakeState != "DISCONNECTED")

    DisposableEffect(Unit) {
        onDispose {
            val shouldCleanup = CallManager.shouldCleanupAudioOnUiDispose(
                hasLiveSystemCall = CallManager.hasLiveSystemCall(),
                isFakeCall = currentIsFake,
                isFakeActive = currentIsFakeActive
            )
            if (!shouldCleanup) return@onDispose

            FakeCallVoicePlayer.stop(context)
            if (currentIsRecording || CallAudioRecorder.isRecording.value) {
                val result = CallAudioRecorder.stopRecording()
                CallAudioHelper.restoreAudioState(context, CallManager.inCallService)
                val file = result.file
                if (file != null && file.exists() && file.length() > 0L) {
                    currentOnSaveRecording(result.durationSeconds.coerceAtLeast(1L), file.absolutePath)
                }
            } else {
                CallAudioHelper.restoreAudioState(context, CallManager.inCallService)
            }
        }
    }

    LaunchedEffect(isFake, fakeState) {
        if (isFake && fakeState == "ACTIVE") {
            onFakeActiveStarted(System.currentTimeMillis())
            FakeCallVoicePlayer.playVoice(
                context = context,
                voiceType = fakeVoiceType,
                customAudioUri = fakeAudioUri,
                isSpeakerOn = isSpeakerOn
            )
            if (alwaysRecordEnabled && !CallAudioRecorder.isRecording.value) {
                val hasAudioPerm = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (hasAudioPerm) {
                    CallManager.ensureMicrophoneForegroundForRecording()
                    RecordingFeedbackHelper.triggerRecordingStartFeedback(context, recordingChimeEnabled)
                    CallAudioRecorder.startRecording(context, contactNumber)
                    CallManager.refreshActiveCallNotification()
                }
            }
        }
    }

    LaunchedEffect(isSpeakerOn, isFake, fakeState) {
        if (isFake && fakeState == "ACTIVE") {
            FakeCallVoicePlayer.setSpeaker(context, isSpeakerOn)
        }
    }

    LaunchedEffect(isMuted, isFake, fakeState) {
        if (isFake && fakeState == "ACTIVE") {
            FakeCallVoicePlayer.setMute(isMuted)
        }
    }
}

internal fun executeInCallRecordingToggle(
    context: Context,
    isCurrentlyRecording: Boolean,
    recordingChimeEnabled: Boolean,
    autoTuneVolume: Boolean,
    isSpeakerOn: Boolean,
    audioState: CallAudioState?,
    contactNumber: String,
    isDeviceLocked: Boolean,
    onRequestUnlock: ((() -> Unit) -> Unit)?,
    recordAudioPermissionLauncher: ActivityResultLauncher<String>,
    onSaveRecording: (Long, String) -> Unit,
    onUpdateRecordingState: (isRecording: Boolean, startTimeMs: Long) -> Unit
) {
    if (isCurrentlyRecording || CallAudioRecorder.isRecording.value) {
        RecordingFeedbackHelper.triggerRecordingStopFeedback(context, recordingChimeEnabled)
        val result = CallAudioRecorder.stopRecording()
        CallManager.refreshActiveCallNotification()
        if (autoTuneVolume) {
            CallAudioHelper.restoreAudioState(context, CallManager.inCallService)
        }
        val file = result.file
        if (file != null && file.exists() && file.length() > 0L) {
            onSaveRecording(result.durationSeconds.coerceAtLeast(1L), file.absolutePath)
            Toast.makeText(context, context.getString(R.string.recording_saved), Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, context.getString(R.string.toast_recording_failed_empty), Toast.LENGTH_SHORT).show()
        }
        onUpdateRecordingState(false, 0L)
        return
    }

    val hasAudioPermission = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED

    if (!hasAudioPermission) {
        if (isDeviceLocked && onRequestUnlock != null) {
            Toast.makeText(context, context.getString(R.string.lockscreen_unlock_for_action), Toast.LENGTH_SHORT).show()
            onRequestUnlock {
                recordAudioPermissionLauncher.launchWithReLockBypass(Manifest.permission.RECORD_AUDIO)
            }
        } else {
            Toast.makeText(context, context.getString(R.string.toast_mic_permission_required), Toast.LENGTH_SHORT).show()
            recordAudioPermissionLauncher.launchWithReLockBypass(Manifest.permission.RECORD_AUDIO)
        }
        return
    }

    CallManager.ensureMicrophoneForegroundForRecording()
    RecordingFeedbackHelper.triggerRecordingStartFeedback(context, recordingChimeEnabled)
    val currentRoute = audioState?.route ?: CallAudioState.ROUTE_EARPIECE
    val isHeadset = currentRoute == CallAudioState.ROUTE_BLUETOOTH || currentRoute == CallAudioState.ROUTE_WIRED_HEADSET

    if (autoTuneVolume && !isHeadset) {
        CallAudioHelper.prepareSpeakerForRecording(
            context = context,
            inCallService = CallManager.inCallService,
            currentAudioState = audioState
        )
    }
    val started = CallAudioRecorder.startRecording(context, contactNumber)
    CallManager.refreshActiveCallNotification()
    if (started) {
        onUpdateRecordingState(true, System.currentTimeMillis())
        val toastMsg = when {
            isHeadset -> context.getString(R.string.headset_recording_warning)
            autoTuneVolume -> context.getString(R.string.toast_recording_started_autotune)
            !isSpeakerOn -> context.getString(R.string.toast_recording_started_speaker_tip)
            else -> context.getString(R.string.recording_started)
        }
        val duration = if (isHeadset || (!autoTuneVolume && !isSpeakerOn)) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
        Toast.makeText(context, toastMsg, duration).show()
    } else {
        if (autoTuneVolume && !isHeadset) {
            CallAudioHelper.restoreAudioState(context, CallManager.inCallService)
        }
        Toast.makeText(context, context.getString(R.string.toast_recording_cannot_start_mic), Toast.LENGTH_LONG).show()
    }
}
