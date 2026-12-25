/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui

import android.app.NotificationManager
import android.content.Context
import android.telecom.Call
import android.telecom.CallAudioState
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.securephoneapps.securedialer.CallManager
import io.github.securephoneapps.securedialer.FakeCallOverlayAction
import io.github.securephoneapps.securedialer.FakeCallOverlayState
import io.github.securephoneapps.securedialer.model.CallType
import io.github.securephoneapps.securedialer.model.PostCallData
import io.github.securephoneapps.securedialer.ui.components.ActiveCallScreen
import io.github.securephoneapps.securedialer.ui.components.DialpadOverlay
import io.github.securephoneapps.securedialer.ui.components.DynamicIslandPill
import io.github.securephoneapps.securedialer.ui.components.PostCallSheet
import io.github.securephoneapps.securedialer.ui.components.SettingsPanel
import io.github.securephoneapps.securedialer.ui.components.UssdResponseDialog
import io.github.securephoneapps.securedialer.ui.components.WhatsAppAccountChooserDialog
import io.github.securephoneapps.securedialer.ui.theme.AdaptiveLayoutMetrics
import io.github.securephoneapps.securedialer.ui.theme.MotionTokens
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.FakeCallVoicePlayer
import io.github.securephoneapps.securedialer.util.UssdManager
import io.github.securephoneapps.securedialer.util.WhatsAppHelper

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

    val isFakeCallActive by viewModel.isFakeCallActive
    val fakeCallerName by viewModel.fakeCallerName
    val fakeCallerNumber by viewModel.fakeCallerNumber
    val fakeCallState by viewModel.fakeCallState
    val fakeVoiceType by viewModel.fakeCallVoiceType
    val fakeAudioUri by viewModel.fakeCallAudioUri

    fun cleanupAndEndFakeCall(logCall: Boolean) {
        viewModel.clearSimulatedMultiCallState()
        FakeCallVoicePlayer.stop(context)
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

    LaunchedEffect(
        isFakeCallActive,
        fakeCallerName,
        fakeCallerNumber,
        fakeCallState,
        fakeVoiceType,
        fakeAudioUri
    ) {
        CallManager.updateFakeCallOverlayState(
            FakeCallOverlayState(
                isActive = isFakeCallActive,
                callerName = fakeCallerName,
                callerNumber = fakeCallerNumber,
                fakeState = fakeCallState,
                startTimestampMs = viewModel.fakeCallStartTimestamp,
                voiceType = fakeVoiceType,
                audioUri = fakeAudioUri
            )
        )
    }

    LaunchedEffect(Unit) {
        CallManager.fakeCallOverlayActions.collect { action ->
            if (!viewModel.isFakeCallActive.value) return@collect
            when (action) {
                FakeCallOverlayAction.ANSWER -> {
                    try {
                        (context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.cancel(9999)
                    } catch (_: Exception) {}
                    if (viewModel.fakeCallStartTimestamp == 0L) {
                        viewModel.fakeCallStartTimestamp = System.currentTimeMillis()
                    }
                    viewModel.fakeCallState.value = "ACTIVE"
                }
                FakeCallOverlayAction.HANG_UP -> {
                    cleanupAndEndFakeCall(logCall = true)
                }
            }
        }
    }

    val showRealInAppPill = isCallActive && isCallMinimized && isDynamicIsland && isPlacedOrAnswered && (!speakerOnly || isSpeakerOn)
    val showFakeInAppPill = !showRealInAppPill &&
        isFakeCallActive &&
        isCallMinimized &&
        isDynamicIsland &&
        (fakeCallState == "RINGING" || fakeCallState == "ACTIVE") &&
        (fakeCallState == "RINGING" || !speakerOnly || isSpeakerOn)
    val showAnyInAppPill = showRealInAppPill || showFakeInAppPill

    DisposableEffect(showAnyInAppPill) {
        CallManager.setInAppPillVisible(showAnyInAppPill)
        onDispose {
            CallManager.setInAppPillVisible(false)
        }
    }

    if (showRealInAppPill) {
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
    } else if (showFakeInAppPill) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 8.dp)
                .align(Alignment.TopCenter)
        ) {
            DynamicIslandPill(
                callerName = fakeCallerName,
                callerNumber = fakeCallerNumber,
                callState = if (fakeCallState == "ACTIVE") Call.STATE_ACTIVE else Call.STATE_RINGING,
                audioState = systemAudioState,
                startTimestampOverrideMs = viewModel.fakeCallStartTimestamp,
                onExpandToFullScreen = onExpandCall,
                onAnswer = {
                    try {
                        (context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.cancel(9999)
                    } catch (_: Exception) {}
                    if (viewModel.fakeCallStartTimestamp == 0L) {
                        viewModel.fakeCallStartTimestamp = System.currentTimeMillis()
                    }
                    viewModel.fakeCallState.value = "ACTIVE"
                },
                onHangUp = {
                    cleanupAndEndFakeCall(logCall = true)
                }
            )
        }
    }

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
        visible = (isCallActive && !isCallMinimized && !isInCallUiVisible) || (isFakeCallActive && !isCallMinimized),
        enter = fadeIn(animationSpec = tween(MotionTokens.FADE_ENTER_MS)) +
            scaleIn(initialScale = 0.95f, animationSpec = MotionTokens.modalScaleSpring()),
        exit = fadeOut(animationSpec = tween(MotionTokens.FADE_EXIT_MS)) +
            scaleOut(targetScale = 0.95f, animationSpec = MotionTokens.modalScaleSpring())
    ) {
        val allContacts by viewModel.allContactsFlow.collectAsStateWithLifecycle()
        val quickResponsesEntities by viewModel.quickResponsesFlow.collectAsStateWithLifecycle()
        val quickResponses = remember(quickResponsesEntities) { quickResponsesEntities.map { it.message } }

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
            } else if (CallManager.isInPreAttachPlacementWindow() && (systemCallState == Call.STATE_DISCONNECTED || systemCallState == 0)) {
                Call.STATE_DIALING
            } else {
                systemCallState
            },
            callNotesEnabled = viewModel.isCallNotesEnabled.value,
            onSaveNote = { content ->
                viewModel.saveCallNote(if (isFakeCallActive) fakeCallerNumber else callingContactNumber, content)
            },
            onMinimize = onMinimizeCall,
            avatarShapeType = viewModel.avatarShapeType.value,
            isPocketProtectionEnabled = viewModel.isPocketProtectionEnabled.value,
            isFlipToSilenceEnabled = viewModel.flipToSilenceEnabled.value,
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
    ussdDialogData: io.github.securephoneapps.securedialer.util.UssdDialogData?,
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

    AnimatedVisibility(
        visible = isDialpadVisible,
        enter = fadeIn(animationSpec = tween(MotionTokens.FADE_ENTER_MS)),
        exit = fadeOut(animationSpec = tween(MotionTokens.FADE_EXIT_MS))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    onHideDialpad()
                }
                .testTag("dialpad_overlay_scrim")
        )
    }

    AnimatedVisibility(
        visible = isDialpadVisible,
        enter = slideInVertically(
            initialOffsetY = { it },
            animationSpec = MotionTokens.sheetEnterOffsetSpring()
        ) + scaleIn(
            initialScale = 0.96f,
            animationSpec = MotionTokens.tactileSurfaceSpring()
        ) + fadeIn(animationSpec = tween(MotionTokens.FADE_ENTER_MS)),
        exit = slideOutVertically(
            targetOffsetY = { it },
            animationSpec = MotionTokens.sheetExitOffsetSpring()
        ) + scaleOut(
            targetScale = 0.97f,
            animationSpec = MotionTokens.modalScaleSpring()
        ) + fadeOut(animationSpec = tween(MotionTokens.FADE_EXIT_MS)),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(start = if (adaptiveMetrics.useNavigationRail) 80.dp else 0.dp)
    ) {
        val dialpadTonesEnabled by viewModel.dialpadTonesEnabled
        val voicemailNumber by viewModel.voicemailNumber
        val speedDialEntities by viewModel.speedDialFlow.collectAsStateWithLifecycle()
        val speedDialMap = remember(speedDialEntities) { speedDialEntities.associate { it.key to it.number } }
        val dialpadMatches by viewModel.dialpadMatches.collectAsStateWithLifecycle()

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
                onPlayDtmf = onPlayDtmf,
                dialpadMatches = dialpadMatches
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
