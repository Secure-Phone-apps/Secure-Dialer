/*
 * Copyright (C) 2026 MovStore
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

package com.example.ui.components

import android.telecom.Call
import android.telecom.CallAudioState
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.CallManager
import com.example.R
import com.example.model.Contact
import com.example.ui.theme.LocalAdaptiveLayout
import com.example.ui.theme.LocalAmoledMode
import com.example.ui.theme.computeAdaptiveLayoutMetrics
import com.example.util.CallAudioRecorder
import com.example.util.RichHapticEngine
import com.example.util.compatState

@Composable
fun ActiveCallScreen(
    contactName: String,
    contactNumber: String,
    preferredSim: String,
    quickResponses: List<String>,
    onHangUp: () -> Unit,
    onQuickDecline: (String) -> Unit,
    isIncoming: Boolean = false,
    contacts: List<Contact> = emptyList(),
    onAnswer: () -> Unit = {},
    callState: Int = Call.STATE_DISCONNECTED,
    recordingEnabled: Boolean = false,
    autoTuneVolume: Boolean = true,
    recordingChimeEnabled: Boolean = false,
    alwaysRecordEnabled: Boolean = false,
    onSaveRecording: (Long, String) -> Unit = { _, _ -> },
    callNotesEnabled: Boolean = true,
    onSaveNote: (String) -> Unit = {},
    onMinimize: (() -> Unit)? = null,
    avatarShapeType: String = "circular",
    isPocketProtectionEnabled: Boolean = false,
    isFake: Boolean = false,
    fakeState: String = "RINGING",
    fakeAudioUri: String? = null,
    fakeVoiceType: String = "NONE",
    onFakeAnswer: () -> Unit = {},
    onFakeHangUp: () -> Unit = {},
    simulatedWaitingName: String? = null,
    simulatedWaitingNumber: String? = null,
    simulatedHeldName: String? = null,
    simulatedHeldNumber: String? = null,
    onSimulatedAnswerHold: (() -> Unit)? = null,
    onSimulatedEndAnswer: (() -> Unit)? = null,
    onSimulatedDecline: (() -> Unit)? = null,
    onSimulatedSwap: (() -> Unit)? = null,
    onSimulatedMerge: (() -> Unit)? = null,
    onTriggerSimulatedCallWaiting: ((String, String) -> Unit)? = null,
    isDeviceLocked: Boolean = false,
    onRequestUnlock: ((() -> Unit) -> Unit)? = null
) {
    BackHandler(enabled = onMinimize != null || isDeviceLocked) {
        onMinimize?.invoke()
    }

    val context = LocalContext.current
    val activeStartTimestamp by CallManager.activeStartTimestamp.collectAsStateWithLifecycle()
    val audioState by CallManager.audioState.collectAsStateWithLifecycle()
    val waitingCall by CallManager.waitingCall.collectAsStateWithLifecycle()
    val allCalls by CallManager.calls.collectAsStateWithLifecycle()
    val currentCall by CallManager.currentCall.collectAsStateWithLifecycle()
    val recorderIsActive by CallAudioRecorder.isRecording.collectAsStateWithLifecycle()
    val isConferenceActiveFlow by CallManager.isConferenceActive.collectAsStateWithLifecycle()

    var isMuted by remember { mutableStateOf(false) }
    var isSpeakerOn by remember { mutableStateOf(false) }
    var isBluetoothOn by remember { mutableStateOf(false) }
    var isBluetoothDevicePickerOpen by remember { mutableStateOf(false) }
    var isOnHold by remember { mutableStateOf(false) }
    var isAddCallDialogOpen by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var recordingStartTime by remember { mutableLongStateOf(0L) }
    var fakeActiveStartTimestamp by remember { mutableLongStateOf(0L) }

    LaunchedEffect(audioState) {
        audioState?.let {
            isBluetoothOn = (it.route == CallAudioState.ROUTE_BLUETOOTH)
            isSpeakerOn = (it.route == CallAudioState.ROUTE_SPEAKER)
            isMuted = it.isMuted
        }
    }

    val currentCallState = if (isFake) {
        if (fakeState == "ACTIVE") Call.STATE_ACTIVE else Call.STATE_RINGING
    } else {
        callState
    }

    LaunchedEffect(currentCallState) {
        isOnHold = (currentCallState == Call.STATE_HOLDING)
    }

    LaunchedEffect(recorderIsActive) {
        if (recorderIsActive) {
            isRecording = true
            if (recordingStartTime == 0L) recordingStartTime = System.currentTimeMillis()
        } else {
            isRecording = false
            recordingStartTime = 0L
        }
    }

    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        val msg = if (isGranted) R.string.toast_mic_permission_granted else R.string.toast_mic_permission_required
        Toast.makeText(context, context.getString(msg), Toast.LENGTH_SHORT).show()
    }

    InCallAudioAndRecordingLifecycleEffects(
        context = context,
        isRecording = isRecording,
        isFake = isFake,
        fakeState = fakeState,
        fakeVoiceType = fakeVoiceType,
        fakeAudioUri = fakeAudioUri,
        isSpeakerOn = isSpeakerOn,
        isMuted = isMuted,
        alwaysRecordEnabled = alwaysRecordEnabled,
        recordingChimeEnabled = recordingChimeEnabled,
        contactNumber = contactNumber,
        onSaveRecording = onSaveRecording,
        onFakeActiveStarted = { fakeActiveStartTimestamp = it }
    )

    val isAmoled = LocalAmoledMode.current
    val surfaceColor = if (isAmoled) Color.Black else MaterialTheme.colorScheme.surfaceColorAtElevation(2.dp)
    val heldCall = remember(allCalls) { allCalls.firstOrNull { it.compatState() == Call.STATE_HOLDING } }

    var isQuickDeclineMenuOpen by remember { mutableStateOf(false) }
    var isInCallDialpadOpen by remember { mutableStateOf(false) }
    var isNoteDialogOpen by remember { mutableStateOf(false) }
    var fakeParticipants by remember(contactName, contactNumber) {
        mutableStateOf(listOf(Pair(contactName, contactNumber)))
    }

    val participants = remember(isFake, currentCall, allCalls, contactName, contactNumber, contacts, fakeParticipants) {
        computeInCallParticipants(isFake, fakeParticipants, allCalls, currentCall, contactName, contactNumber, contacts, context)
    }

    val isConference = remember(isFake, fakeParticipants, currentCall, allCalls, isConferenceActiveFlow) {
        if (isFake) {
            fakeParticipants.size > 1
        } else {
            isConferenceActiveFlow || CallManager.isConference(currentCall) || allCalls.any {
                it.compatState() != Call.STATE_DISCONNECTED && CallManager.isConference(it)
            }
        }
    }

    var isNear by remember { mutableStateOf(false) }
    val isHeadsetOn = remember(audioState) { audioState?.route == CallAudioState.ROUTE_WIRED_HEADSET }
    val isEarpieceActive = (audioState?.route == CallAudioState.ROUTE_EARPIECE) ||
        (audioState == null && !isSpeakerOn && !isBluetoothOn && !isHeadsetOn)
    val shouldActivateProximity = isEarpieceActive && !isSpeakerOn && !isBluetoothOn && !isHeadsetOn &&
        (currentCallState in listOf(Call.STATE_ACTIVE, Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_RINGING))

    InCallProximityAndGestureEffects(
        context = context,
        shouldActivateProximity = shouldActivateProximity,
        currentCallState = currentCallState,
        onNearChanged = { isNear = it }
    )

    Box(modifier = Modifier.fillMaxSize()) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = surfaceColor
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
            ) {
                val fontScale = LocalDensity.current.fontScale
                val adaptive = remember(maxWidth, maxHeight, fontScale) {
                    computeAdaptiveLayoutMetrics(maxWidth, maxHeight, fontScale)
                }

                val isWaitingCallValid = isDistinctWaitingCall(waitingCall, currentCall, contactNumber, contactName, context)
                LaunchedEffect(waitingCall, isWaitingCallValid) {
                    if (waitingCall != null && !isWaitingCallValid) {
                        CallManager.updateWaitingCall(null)
                    }
                }

                val onToggleRecordingAction: () -> Unit = {
                    executeInCallRecordingToggle(
                        context = context,
                        isCurrentlyRecording = isRecording,
                        recordingChimeEnabled = recordingChimeEnabled,
                        autoTuneVolume = autoTuneVolume,
                        isSpeakerOn = isSpeakerOn,
                        audioState = audioState,
                        contactNumber = contactNumber,
                        isDeviceLocked = isDeviceLocked,
                        onRequestUnlock = onRequestUnlock,
                        recordAudioPermissionLauncher = recordAudioPermissionLauncher,
                        onSaveRecording = onSaveRecording,
                        onUpdateRecordingState = { active, startMs ->
                            isRecording = active
                            recordingStartTime = startMs
                        }
                    )
                }

                CompositionLocalProvider(LocalAdaptiveLayout provides adaptive) {
                    val renderHeader: @Composable () -> Unit = {
                        InCallHeader(
                            isOnHold = isOnHold,
                            callState = currentCallState,
                            participants = participants,
                            preferredSim = preferredSim,
                            contactName = contactName,
                            contactNumber = contactNumber,
                            heldCall = heldCall,
                            contacts = contacts,
                            onMerge = {
                                if (isFake || !simulatedHeldName.isNullOrBlank()) {
                                    onSimulatedMerge?.invoke()
                                    Toast.makeText(context, context.getString(R.string.toast_call_merged), Toast.LENGTH_SHORT).show()
                                } else {
                                    CallManager.mergeCalls()
                                }
                            },
                            isConference = isConference,
                            isRecording = isRecording,
                            activeStartTimestamp = activeStartTimestamp,
                            isFake = isFake,
                            fakeState = fakeState,
                            fakeActiveStartTimestamp = fakeActiveStartTimestamp,
                            simulatedHeldName = simulatedHeldName,
                            simulatedHeldNumber = simulatedHeldNumber,
                            onSimulatedSwap = onSimulatedSwap
                        )
                    }

                    val renderWaitingBanner: @Composable () -> Unit = {
                        if (isWaitingCallValid) {
                            waitingCall?.let { call ->
                                InCallWaitingCallDialog(
                                    waitingCall = call,
                                    contacts = contacts,
                                    avatarShapeType = avatarShapeType
                                )
                            }
                        } else if (!simulatedWaitingNumber.isNullOrBlank()) {
                            InCallWaitingCallDialog(
                                waitingCall = null,
                                simulatedWaitingName = simulatedWaitingName,
                                simulatedWaitingNumber = simulatedWaitingNumber,
                                contacts = contacts,
                                avatarShapeType = avatarShapeType,
                                onSimulatedAnswerHold = onSimulatedAnswerHold,
                                onSimulatedEndAnswer = onSimulatedEndAnswer,
                                onSimulatedDecline = onSimulatedDecline
                            )
                        }
                    }

                    val renderControlGrid: @Composable () -> Unit = {
                        InCallControlGrid(
                            isInCallDialpadOpen = isInCallDialpadOpen,
                            onToggleDialpad = {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                isInCallDialpadOpen = !isInCallDialpadOpen
                            },
                            isMuted = isMuted,
                            onToggleMute = {
                                val next = !isMuted
                                RichHapticEngine.performHaptic(context, if (next) RichHapticEngine.HapticStyle.WARNING else RichHapticEngine.HapticStyle.CLICK)
                                isMuted = next
                                CallManager.setMuted(next)
                            },
                            isSpeakerOn = isSpeakerOn,
                            onToggleSpeaker = {
                                val next = !isSpeakerOn
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                                isSpeakerOn = next
                                CallManager.setSpeaker(next)
                            },
                            isOnHold = isOnHold,
                            onToggleHold = {
                                val next = !isOnHold
                                RichHapticEngine.performHaptic(context, if (next) RichHapticEngine.HapticStyle.WARNING else RichHapticEngine.HapticStyle.CLICK)
                                isOnHold = next
                                CallManager.setHold(next)
                            },
                            isBluetoothOn = isBluetoothOn,
                            onToggleBluetooth = {
                                val next = !isBluetoothOn
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                                isBluetoothOn = next
                                CallManager.setBluetooth(next)
                            },
                            isAddCallDialogOpen = isAddCallDialogOpen,
                            onOpenAddCallDialog = {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                                if (isDeviceLocked && onRequestUnlock != null) {
                                    Toast.makeText(context, context.getString(R.string.lockscreen_unlock_for_action), Toast.LENGTH_SHORT).show()
                                    onRequestUnlock { isAddCallDialogOpen = true }
                                } else {
                                    isAddCallDialogOpen = true
                                }
                            },
                            recordingEnabled = recordingEnabled,
                            callNotesEnabled = callNotesEnabled,
                            isRecording = isRecording,
                            onToggleRecording = onToggleRecordingAction,
                            isNoteDialogOpen = isNoteDialogOpen,
                            onOpenNoteDialog = {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                                if (isDeviceLocked && onRequestUnlock != null) {
                                    Toast.makeText(context, context.getString(R.string.lockscreen_unlock_for_action), Toast.LENGTH_SHORT).show()
                                    onRequestUnlock { isNoteDialogOpen = true }
                                } else {
                                    isNoteDialogOpen = true
                                }
                            },
                            avatarShapeType = avatarShapeType,
                            onLongClickBluetooth = { isBluetoothDevicePickerOpen = true }
                        )
                    }

                    val renderBottomBar: @Composable () -> Unit = {
                        InCallBottomBar(
                            isIncoming = if (isFake) (fakeState == "RINGING") else isIncoming,
                            onAnswer = if (isFake) onFakeAnswer else onAnswer,
                            onHangUp = if (isFake) onFakeHangUp else onHangUp,
                            onToggleQuickDeclineMenu = { isQuickDeclineMenuOpen = !isQuickDeclineMenuOpen },
                            avatarShapeType = avatarShapeType,
                            isDisconnecting = !isFake && (
                                currentCallState == Call.STATE_DISCONNECTING ||
                                    currentCallState == Call.STATE_DISCONNECTED
                                )
                        )
                    }

                    InCallScreenAdaptiveBody(
                        adaptive = adaptive,
                        isIncoming = isIncoming,
                        isQuickDeclineMenuOpen = isQuickDeclineMenuOpen,
                        isInCallDialpadOpen = isInCallDialpadOpen,
                        contactName = contactName,
                        contactNumber = contactNumber,
                        quickResponses = quickResponses,
                        participants = participants,
                        contacts = contacts,
                        avatarShapeType = avatarShapeType,
                        isConference = isConference,
                        onCloseQuickDecline = { isQuickDeclineMenuOpen = false },
                        onQuickDecline = onQuickDecline,
                        onCloseDialpad = { isInCallDialpadOpen = false },
                        renderHeader = renderHeader,
                        renderWaitingBanner = renderWaitingBanner,
                        renderControlGrid = renderControlGrid,
                        renderBottomBar = renderBottomBar
                    )

                    if (isAddCallDialogOpen) {
                        InCallAddCallDialog(
                            contacts = contacts,
                            onDismiss = { isAddCallDialogOpen = false },
                            onAddCall = { finalName, number ->
                                if (isFake) {
                                    fakeParticipants = fakeParticipants + Pair(finalName, number)
                                } else {
                                    CallManager.placeCall(context, number)
                                }
                            },
                            avatarShapeType = avatarShapeType,
                            currentCallerNumber = contactNumber,
                            onSimulateCallWaiting = onTriggerSimulatedCallWaiting
                        )
                    }

                    if (isNoteDialogOpen) {
                        InCallNoteDialog(
                            onDismiss = { isNoteDialogOpen = false },
                            onSaveNote = onSaveNote
                        )
                    }
                }
            }
        }

        if (onMinimize != null && !isDeviceLocked) {
            SquircleIconButton(
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                    onMinimize()
                },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(8.dp)
                    .size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.desc_minimize_call),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(32.dp)
                )
            }
        }

        InCallPocketLockOverlay(
            isVisible = isNear && shouldActivateProximity,
            isPocketProtectionEnabled = isPocketProtectionEnabled
        )

        BluetoothDevicePickerSheet(
            isOpen = isBluetoothDevicePickerOpen,
            onDismiss = { isBluetoothDevicePickerOpen = false }
        )
    }
}