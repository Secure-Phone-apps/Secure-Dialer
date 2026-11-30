/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example.ui

import android.app.NotificationManager
import android.content.Context
import android.telecom.Call
import android.telecom.CallAudioState
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.CallManager
import com.example.R
import com.example.model.CallRecording
import com.example.model.CallType
import com.example.model.PostCallData
import com.example.ui.components.ActiveCallScreen
import com.example.ui.components.DialpadOverlay
import com.example.ui.components.DynamicIslandPill
import com.example.ui.components.PostCallSheet
import com.example.ui.components.SettingsPanel
import com.example.ui.components.UssdResponseDialog
import com.example.ui.components.WhatsAppAccountChooserDialog
import com.example.ui.theme.AdaptiveLayoutMetrics
import com.example.ui.theme.MotionTokens
import com.example.ui.viewmodel.DialerViewModel
import com.example.util.CallAudioHelper
import com.example.util.CallAudioRecorder
import com.example.util.FakeCallVoicePlayer
import com.example.util.UssdManager
import com.example.util.WhatsAppHelper
import com.example.ui.theme.AppShapes

@Composable
internal fun BoxScope.MainScreenDynamicIslandAndSettingsOverlays(
    context: Context,
    viewModel: DialerViewModel,
    isCallActive: Boolean,
    isCallMinimized: Boolean,
    isInCallUiVisible: Boolean,
    isSettingsVisible: Boolean,
    callingContactName: String,
    callingContactNumber: String,
    preferredSim: String,
    systemCallState: Int,
    systemAudioState: CallAudioState?,
    onExpandCall: () -> Unit,
    onMinimizeCall: () -> Unit,
    onClearCallActive: () -> Unit,
    onCloseSettings: () -> Unit
) {
    val isDynamicIsland = viewModel.isDynamicIslandEnabled.value
    val speakerOnly = viewModel.isDynamicIslandSpeakerOnly.value
    val isSpeakerOn = systemAudioState?.route == CallAudioState.ROUTE_SPEAKER
    val isPlacedOrAnswered = systemCallState == Call.STATE_ACTIVE ||
            systemCallState == Call.STATE_DIALING ||
            systemCallState == Call.STATE_CONNECTING ||
            systemCallState == Call.STATE_NEW ||
            systemCallState == Call.STATE_SELECT_PHONE_ACCOUNT ||
            systemCallState == Call.STATE_DISCONNECTING ||
            systemCallState == Call.STATE_HOLDING

    if (isCallActive && isCallMinimized && isDynamicIsland && isPlacedOrAnswered && (!speakerOnly || isSpeakerOn)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 8.dp)
                .align(Alignment.TopCenter)
        ) {
            DynamicIslandPill(
                callerName = callingContactName,
                callerNumber = callingContactNumber,
                callState = systemCallState,
                audioState = systemAudioState,
                photoUri = CallManager.callerPhotoUri.value,
                callerLabel = CallManager.callerLabel.value,
                simSlot = CallManager.currentSimSlot.value,
                onExpandToFullScreen = onExpandCall,
                onHangUp = {
                    CallManager.disconnect()
                    if (CallManager.currentCall.value == null && CallManager.calls.value.isEmpty()) {
                        onClearCallActive()
                    }
                }
            )
        }
    }

    val isFakeCallActive by viewModel.isFakeCallActive
    val fakeCallerName by viewModel.fakeCallerName
    val fakeCallerNumber by viewModel.fakeCallerNumber
    val fakeCallState by viewModel.fakeCallState

    AnimatedVisibility(
        visible = isSettingsVisible && !isFakeCallActive && (!isCallActive || isCallMinimized),
        enter = slideInVertically(
            initialOffsetY = { it },
            animationSpec = MotionTokens.sheetEnterOffsetSpring()
        ) + fadeIn(animationSpec = tween(MotionTokens.FADE_ENTER_MS)),
        exit = slideOutVertically(
            targetOffsetY = { it },
            animationSpec = MotionTokens.sheetExitOffsetSpring()
        ) + fadeOut(animationSpec = tween(MotionTokens.FADE_EXIT_MS))
    ) {
        SettingsPanel(
            viewModel = viewModel,
            onClose = onCloseSettings
        )
    }

    AnimatedVisibility(
        visible = (isCallActive && !isCallMinimized && !isInCallUiVisible) || isFakeCallActive,
        enter = fadeIn(animationSpec = tween(MotionTokens.FADE_ENTER_MS)) +
            scaleIn(initialScale = 0.95f, animationSpec = MotionTokens.modalScaleSpring()),
        exit = fadeOut(animationSpec = tween(MotionTokens.FADE_EXIT_MS)) +
            scaleOut(targetScale = 0.95f, animationSpec = MotionTokens.modalScaleSpring())
    ) {
        val allContacts by viewModel.allContactsFlow.collectAsStateWithLifecycle()
        val quickResponsesEntities by viewModel.quickResponsesFlow.collectAsStateWithLifecycle()
        val quickResponses = remember(quickResponsesEntities) { quickResponsesEntities.map { it.message } }

        fun cleanupAndEndFakeCall(logCall: Boolean) {
            viewModel.clearSimulatedMultiCallState()
            FakeCallVoicePlayer.stop(context)
            if (CallAudioRecorder.isRecording.value) {
                val recResult = CallAudioRecorder.stopRecording()
                CallAudioHelper.restoreAudioState(context, CallManager.inCallService)
                val recFile = recResult.file
                if (recFile != null && recFile.exists() && recFile.length() > 128L) {
                    viewModel.saveCallRecording(
                        CallRecording(
                            name = fakeCallerName,
                            number = fakeCallerNumber,
                            timestamp = CallAudioRecorder.formatRecordingTimestamp(context),
                            duration = recResult.durationSeconds.coerceAtLeast(1L),
                            filePath = recFile.absolutePath
                        )
                    )
                }
            } else {
                CallAudioHelper.restoreAudioState(context, CallManager.inCallService)
            }
            try {
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.cancel(9999)
            } catch (_: Exception) {}
            if (logCall) {
                val durationSeconds = if (fakeCallState == "ACTIVE" && viewModel.fakeCallStartTimestamp > 0L) {
                    (System.currentTimeMillis() - viewModel.fakeCallStartTimestamp) / 1000
                } else {
                    0L
                }
                val callType = if (fakeCallState == "ACTIVE") CallType.INCOMING else CallType.MISSED
                viewModel.logFakeCall(fakeCallerName, fakeCallerNumber, callType, durationSeconds)
            }
            viewModel.fakeCallStartTimestamp = 0L
            viewModel.isFakeCallActive.value = false
            viewModel.fakeCallState.value = "DISCONNECTED"
        }

        ActiveCallScreen(
            contactName = if (isFakeCallActive) fakeCallerName else callingContactName,
            contactNumber = if (isFakeCallActive) fakeCallerNumber else callingContactNumber,
            preferredSim = preferredSim,
            quickResponses = quickResponses,
            onHangUp = {
                viewModel.clearSimulatedMultiCallState()
                if (isFakeCallActive) {
                    cleanupAndEndFakeCall(logCall = true)
                } else {
                    CallManager.disconnect()
                    if (CallManager.currentCall.value == null && CallManager.calls.value.isEmpty()) {
                        onClearCallActive()
                    }
                }
            },
            onAnswer = { CallManager.answer() },
            onQuickDecline = {
                viewModel.clearSimulatedMultiCallState()
                if (isFakeCallActive) {
                    cleanupAndEndFakeCall(logCall = false)
                } else {
                    CallManager.disconnect()
                    if (CallManager.currentCall.value == null && CallManager.calls.value.isEmpty()) {
                        onClearCallActive()
                    }
                }
            },
            isIncoming = if (isFakeCallActive) (fakeCallState == "RINGING") else (systemCallState == Call.STATE_RINGING),
            contacts = allContacts,
            callState = if (isFakeCallActive) {
                if (fakeCallState == "ACTIVE") Call.STATE_ACTIVE else Call.STATE_RINGING
            } else {
                systemCallState
            },
            recordingEnabled = viewModel.recordingEnabled.value,
            autoTuneVolume = viewModel.autoTuneRecordingVolume.value,
            recordingChimeEnabled = viewModel.recordingChimeEnabled.value,
            alwaysRecordEnabled = viewModel.isAutoRecordCallsEnabled.value,
            callNotesEnabled = viewModel.isCallNotesEnabled.value,
            onSaveRecording = { duration, filePath ->
                viewModel.saveCallRecording(
                    CallRecording(
                        name = if (isFakeCallActive) fakeCallerName else callingContactName,
                        number = if (isFakeCallActive) fakeCallerNumber else callingContactNumber,
                        timestamp = CallAudioRecorder.formatRecordingTimestamp(context),
                        duration = duration,
                        filePath = filePath
                    )
                )
            },
            onSaveNote = { content ->
                viewModel.saveCallNote(if (isFakeCallActive) fakeCallerNumber else callingContactNumber, content)
            },
            onMinimize = if (isFakeCallActive) null else onMinimizeCall,
            avatarShapeType = viewModel.avatarShapeType.value,
            isPocketProtectionEnabled = viewModel.isPocketProtectionEnabled.value,
            isFake = isFakeCallActive,
            fakeState = fakeCallState,
            fakeAudioUri = viewModel.fakeCallAudioUri.value,
            fakeVoiceType = viewModel.fakeCallVoiceType.value,
            onFakeAnswer = {
                try {
                    (context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.cancel(9999)
                } catch (_: Exception) {}
                viewModel.fakeCallStartTimestamp = System.currentTimeMillis()
                viewModel.fakeCallState.value = "ACTIVE"
            },
            onFakeHangUp = {
                cleanupAndEndFakeCall(logCall = true)
            },
            simulatedWaitingName = viewModel.simulatedWaitingCallName.value,
            simulatedWaitingNumber = viewModel.simulatedWaitingCallNumber.value,
            simulatedHeldName = viewModel.simulatedHeldCallName.value,
            simulatedHeldNumber = viewModel.simulatedHeldCallNumber.value,
            onSimulatedAnswerHold = { viewModel.answerSimulatedWaitingCall(holdCurrent = true) },
            onSimulatedEndAnswer = { viewModel.answerSimulatedWaitingCall(holdCurrent = false) },
            onSimulatedDecline = { viewModel.rejectSimulatedWaitingCall() },
            onSimulatedSwap = { viewModel.swapSimulatedCalls() },
            onSimulatedMerge = { viewModel.mergeSimulatedCalls() },
            onTriggerSimulatedCallWaiting = { name, number ->
                viewModel.triggerSimulatedCallWaiting(name, number, delayMillis = 3000L, context = context)
            }
        )
    }
}

@Composable
internal fun BoxScope.MainScreenModalOverlaysAndDialpad(
    context: Context,
    viewModel: DialerViewModel,
    adaptiveMetrics: AdaptiveLayoutMetrics,
    dialpadInput: String,
    isDialpadVisible: Boolean,
    isCallActive: Boolean,
    postCallData: PostCallData?,
    ussdDialogData: com.example.util.UssdDialogData?,
    onPlayDtmf: (String) -> Unit,
    onHideDialpad: () -> Unit,
    onInitiateCall: (name: String, number: String, simChoice: String?) -> Unit
) {
    val pendingWhatsAppChooser = WhatsAppHelper.pendingChooserRequest.value
    if (pendingWhatsAppChooser != null) {
        WhatsAppAccountChooserDialog(
            request = pendingWhatsAppChooser,
            onDismiss = { WhatsAppHelper.dismissChooser() }
        )
    }

    val pendingRecNote = viewModel.pendingPostCallRecordingNote.value
    if (pendingRecNote != null) {
        var noteInput by remember(pendingRecNote.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { viewModel.dismissPostCallRecordingNote() },
            icon = {
                Icon(
                    imageVector = Icons.Default.Mic,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text(stringResource(R.string.jot_call_note_title)) },
            text = {
                Column {
                    Text(
                        text = stringResource(
                            R.string.post_call_recording_summary,
                            pendingRecNote.name.ifEmpty { pendingRecNote.number },
                            pendingRecNote.duration
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                    OutlinedTextField(
                        value = noteInput,
                        onValueChange = { noteInput = it },
                        placeholder = { Text(stringResource(R.string.note_placeholder)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp),
                        singleLine = false
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.savePostCallRecordingNote(
                            pendingRecNote.id,
                            pendingRecNote.number,
                            noteInput.trim()
                        )
                        Toast.makeText(context, context.getString(R.string.note_saved), Toast.LENGTH_SHORT).show()
                    },
                    shape = AppShapes.Button
                ) {
                    Text(stringResource(R.string.btn_save_note))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.dismissPostCallRecordingNote() },
                    shape = AppShapes.Button
                ) {
                    Text(stringResource(R.string.btn_cancel))
                }
            },
            shape = AppShapes.Dialog
        )
    }

    if (isDialpadVisible) {
        val backdropAlpha by animateFloatAsState(
            targetValue = 0.5f,
            animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
            label = "backdrop_alpha"
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = backdropAlpha))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    onHideDialpad()
                }
        )
    }

    AnimatedVisibility(
        visible = isDialpadVisible,
        enter = slideInVertically(
            initialOffsetY = { it },
            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow)
        ) + fadeIn(animationSpec = tween(150)),
        exit = slideOutVertically(
            targetOffsetY = { it },
            animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
        ) + fadeOut(animationSpec = tween(100)),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(start = if (adaptiveMetrics.useNavigationRail) 80.dp else 0.dp)
    ) {
        val dialpadTonesEnabled by viewModel.dialpadTonesEnabled
        val voicemailNumber by viewModel.voicemailNumber
        val speedDialEntities by viewModel.speedDialFlow.collectAsStateWithLifecycle()
        val speedDialMap = remember(speedDialEntities) { speedDialEntities.associate { it.key to it.number } }

        Box(modifier = Modifier.widthIn(max = 500.dp)) {
            DialpadOverlay(
                inputValue = dialpadInput,
                onValueChange = {
                    if (it.length > dialpadInput.length) {
                        if (dialpadTonesEnabled) onPlayDtmf(it.last().toString())
                    }
                    viewModel.onDialpadInputChange(it)
                },
                onClose = onHideDialpad,
                onCallClick = { num ->
                    if (num.isNotEmpty()) {
                        onInitiateCall("Unknown", num, null)
                        viewModel.onDialpadInputChange("")
                        onHideDialpad()
                    }
                },
                onCallWithSim = { num, sim ->
                    if (num.isNotEmpty()) {
                        onInitiateCall("Unknown", num, sim)
                        viewModel.onDialpadInputChange("")
                        onHideDialpad()
                    }
                },
                onSpeedDialCall = { num ->
                    onInitiateCall("Speed Dial", num, null)
                    onHideDialpad()
                },
                speedDialMap = speedDialMap,
                voicemailNumber = voicemailNumber,
                viewModel = viewModel,
                onPlayDtmf = onPlayDtmf
            )
        }
    }

    ussdDialogData?.let { ussdData ->
        UssdResponseDialog(
            data = ussdData,
            onDismiss = { UssdManager.dismissDialog() }
        )
    }

    val isPostCallActionsEnabled by viewModel.isPostCallActionsEnabled
    val postCallDismissDuration = viewModel.postCallDismissDurationSeconds.intValue

    AnimatedVisibility(
        visible = isPostCallActionsEnabled && postCallData != null && !isCallActive,
        enter = slideInVertically(
            initialOffsetY = { it },
            animationSpec = MotionTokens.sheetEnterOffsetSpring()
        ) + fadeIn(animationSpec = tween(MotionTokens.FADE_ENTER_MS)),
        exit = slideOutVertically(
            targetOffsetY = { it },
            animationSpec = MotionTokens.sheetExitOffsetSpring()
        ) + fadeOut(animationSpec = tween(MotionTokens.FADE_EXIT_MS)),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(bottom = if (isDialpadVisible) 0.dp else 16.dp)
    ) {
        postCallData?.let { data ->
            Box(modifier = Modifier.widthIn(max = 520.dp)) {
                PostCallSheet(
                    data = data,
                    dismissDurationSeconds = postCallDismissDuration,
                    onDismiss = { CallManager.dismissPostCallData() },
                    onCallBack = { num, nm -> onInitiateCall(nm, num, null) },
                    onSaveContact = { num -> viewModel.openAddContactWithNumber(num) }
                )
            }
        }
    }
}
