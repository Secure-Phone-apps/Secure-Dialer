/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.util

import android.telecom.Call
import android.telecom.InCallService
import android.telecom.VideoProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal object CallDisconnectOrchestrator {

    fun answerPrimaryRingingCall(
        currentCall: Call?,
        allCalls: List<Call>,
        waitingCall: Call?,
        onUpdateCall: (Call) -> Unit,
        onValidateWaiting: () -> Unit
    ) {
        try {
            val callToAnswer = currentCall?.takeIf { it.compatState() == Call.STATE_RINGING }
                ?: allCalls.find { it != waitingCall && it.compatState() == Call.STATE_RINGING }
                ?: allCalls.find { it.compatState() == Call.STATE_RINGING }

            callToAnswer?.answer(VideoProfile.STATE_AUDIO_ONLY)
            if (callToAnswer != null) {
                onUpdateCall(callToAnswer)
            }
        } catch (_: Exception) {}
        onValidateWaiting()
    }

    fun answerWaitingCallAction(
        waitingCall: Call?,
        currentCall: Call?,
        holdCurrent: Boolean,
        onUpdateCall: (Call) -> Unit,
        onClearWaiting: () -> Unit,
        onValidateWaiting: () -> Unit
    ) {
        try {
            val waiting = waitingCall ?: return
            if (holdCurrent) {
                currentCall?.hold()
            } else {
                currentCall?.disconnect()
            }
            waiting.answer(VideoProfile.STATE_AUDIO_ONLY)
            onUpdateCall(waiting)
            onClearWaiting()
        } catch (_: Exception) {}
        onValidateWaiting()
    }

    fun swapHeldAndActiveCalls(
        currentCall: Call?,
        heldCall: Call?,
        allCalls: List<Call>,
        onUpdateCall: (Call) -> Unit,
        onNotifyCallsChanged: () -> Unit
    ) {
        val held = heldCall ?: allCalls.firstOrNull { it.compatState() == Call.STATE_HOLDING }
        val active = currentCall?.takeIf { it !== held && it.compatState() == Call.STATE_ACTIVE }
            ?: allCalls.firstOrNull { it !== held && it.compatState() == Call.STATE_ACTIVE }
        if (held != null) {
            try { active?.hold() } catch (_: Exception) {}
            try { held.unhold() } catch (_: Exception) {}
            onUpdateCall(held)
            onNotifyCallsChanged()
        }
    }

    fun splitConferenceCall(
        call: Call,
        onNotifyCallsChanged: () -> Unit,
        onAutoSelectCurrentCall: () -> Unit
    ) {
        try {
            call.splitFromConference()
            onNotifyCallsChanged()
            onAutoSelectCurrentCall()
        } catch (_: Exception) {}
    }

    fun disconnectParticipantCall(
        call: Call,
        onNotifyCallsChanged: () -> Unit,
        onAutoSelectCurrentCall: () -> Unit
    ) {
        try {
            call.disconnect()
            onNotifyCallsChanged()
            onAutoSelectCurrentCall()
        } catch (_: Exception) {}
    }

    fun executeDisconnect(
        disconnectCoordinator: OutgoingCallDisconnectCoordinator,
        trackedCalls: List<Call>,
        inCallService: InCallService?,
        currentCall: Call?,
        waitingCall: Call?,
        onCancelJobsAndDtmf: () -> Unit,
        onClearCurrentCall: () -> Unit,
        onRegisterStrayCall: (Call) -> Unit,
        onMarkDisconnectingState: () -> Unit,
        onStartWatchdog: () -> Unit
    ) {
        try {
            onCancelJobsAndDtmf()

            val trackedHandles = trackedCalls.map { PlatformTelecomCallHandle(it) }
            val serviceHandles = try {
                inCallService?.calls?.map { PlatformTelecomCallHandle(it) }.orEmpty()
            } catch (_: Exception) {
                emptyList()
            }
            val currentHandle = currentCall?.let { PlatformTelecomCallHandle(it) }
            val waitingHandle = waitingCall?.let { PlatformTelecomCallHandle(it) }

            val targets = disconnectCoordinator.collectDisconnectTargets(
                trackedCalls = trackedHandles,
                serviceCalls = serviceHandles,
                currentCall = currentHandle,
                waitingCall = waitingHandle
            )

            if (targets.isEmpty()) {
                disconnectCoordinator.armPreAttachCancel()
                if (currentCall != null) {
                    onClearCurrentCall()
                }
                return
            }

            targets.forEach { target ->
                onRegisterStrayCall((target as PlatformTelecomCallHandle).call)
            }

            disconnectCoordinator.markDisconnectRequested(targets)

            if (currentCall != null && targets.any { it.identityKey === currentCall } && currentCall.compatState() != Call.STATE_DISCONNECTED) {
                onMarkDisconnectingState()
            }

            targets.forEach { target ->
                disconnectCoordinator.terminateCallHandle(target)
            }

            onStartWatchdog()
        } catch (_: Exception) {}
    }

    fun launchWatchdogJob(
        scope: CoroutineScope,
        disconnectCoordinator: OutgoingCallDisconnectCoordinator,
        getTrackedCalls: () -> List<Call>,
        getInCallService: () -> InCallService?,
        onRemoveCall: (Call) -> Unit
    ): Job = scope.launch {
        val retryDelaysMs = longArrayOf(250L, 450L, 800L, 1200L, 1500L, 1500L)
        for (waitMs in retryDelaysMs) {
            delay(waitMs)

            val allKnownCalls = CallManagerHelper.collectAllKnownCalls(getTrackedCalls(), getInCallService())
            val pendingCalls = allKnownCalls.filter {
                disconnectCoordinator.isDisconnectRequested(it) && it.compatState() != Call.STATE_DISCONNECTED
            }

            if (pendingCalls.isEmpty()) {
                val staleDisconnected = allKnownCalls.filter {
                    disconnectCoordinator.isDisconnectRequested(it) && it.compatState() == Call.STATE_DISCONNECTED
                }
                staleDisconnected.forEach(onRemoveCall)
                if (!disconnectCoordinator.hasAnyPendingDisconnects()) return@launch
                continue
            }

            pendingCalls.forEach { call ->
                disconnectCoordinator.terminateCallHandle(PlatformTelecomCallHandle(call))
            }
        }

        // Bounded failsafe if an OEM Telecom stack drops onCallRemoved/STATE_DISCONNECTED callbacks
        val allKnownCalls = CallManagerHelper.collectAllKnownCalls(getTrackedCalls(), getInCallService())
        val stuckCalls = allKnownCalls.filter { disconnectCoordinator.isDisconnectRequested(it) }
        stuckCalls.forEach { call ->
            try {
                if (call.compatState() != Call.STATE_DISCONNECTED) {
                    disconnectCoordinator.terminateCallHandle(PlatformTelecomCallHandle(call))
                }
            } catch (_: Exception) {}
            onRemoveCall(call)
        }
    }
}
