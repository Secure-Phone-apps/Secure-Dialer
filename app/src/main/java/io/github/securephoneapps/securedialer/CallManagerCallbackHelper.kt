/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.content.Context
import android.os.Bundle
import android.telecom.Call
import io.github.securephoneapps.securedialer.util.CallManagerHelper
import io.github.securephoneapps.securedialer.util.OutgoingCallDisconnectCoordinator
import io.github.securephoneapps.securedialer.util.PhoneFormatHelper
import io.github.securephoneapps.securedialer.util.PlatformTelecomCallHandle
import io.github.securephoneapps.securedialer.util.compatState

/**
 * Extracts Telecom [Call.Callback] wiring and caller metadata resolution out of [CallManager].
 */
internal object CallManagerCallbackHelper {

    fun createCallCallback(
        disconnectCoordinator: OutgoingCallDisconnectCoordinator,
        getCurrentCall: () -> Call?,
        getWaitingCall: () -> Call?,
        onClearWaitingCall: () -> Unit,
        onUpdateCallState: (Int) -> Unit,
        getActiveStartTimestamp: () -> Long,
        onSetActiveStartTimestamp: (Long) -> Unit,
        onNotifyCallsChanged: () -> Unit,
        onCapturePostCallData: (Call) -> Unit,
        onRemoveCall: (Call) -> Unit,
        onStopDisconnectWatchdog: () -> Unit,
        onStartDisconnectWatchdog: () -> Unit,
        onAutoSelectCurrentCall: () -> Unit,
        onValidateWaitingCallState: () -> Unit
    ): Call.Callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            super.onStateChanged(call, state)
            onNotifyCallsChanged()

            val handle = PlatformTelecomCallHandle(call)
            val wasPreCancelled = disconnectCoordinator.isPreCancelled(call)
            val isDisconnectMarked = disconnectCoordinator.isDisconnectRequested(call)
            val shouldRetryDisconnect = disconnectCoordinator.onCallStateUpdated(handle, state)

            if (state == Call.STATE_DISCONNECTED) {
                if (!wasPreCancelled) onCapturePostCallData(call)
                onRemoveCall(call)
                if (!disconnectCoordinator.hasAnyPendingDisconnects()) {
                    onStopDisconnectWatchdog()
                }
                return
            }

            if (shouldRetryDisconnect) {
                disconnectCoordinator.terminateCallHandle(handle)
                onStartDisconnectWatchdog()
            }

            if (call == getCurrentCall()) {
                onUpdateCallState(if (isDisconnectMarked) Call.STATE_DISCONNECTING else state)
                if (state == Call.STATE_ACTIVE && !isDisconnectMarked) {
                    if (getActiveStartTimestamp() == 0L) {
                        val connect = call.details?.connectTimeMillis ?: 0L
                        onSetActiveStartTimestamp(if (connect > 0L) connect else System.currentTimeMillis())
                    }
                }
            }

            val waiting = getWaitingCall()
            if (waiting == call && state != Call.STATE_RINGING) onClearWaitingCall()
            if (waiting == getCurrentCall()) onClearWaitingCall()

            onAutoSelectCurrentCall()
            onValidateWaitingCallState()
        }

        override fun onParentChanged(call: Call, parent: Call?) {
            super.onParentChanged(call, parent)
            onNotifyCallsChanged()
            onAutoSelectCurrentCall()
        }

        override fun onChildrenChanged(call: Call, children: List<Call>) {
            super.onChildrenChanged(call, children)
            onNotifyCallsChanged()
            onAutoSelectCurrentCall()
        }

        override fun onDetailsChanged(call: Call, details: Call.Details) {
            super.onDetailsChanged(call, details)
            val handle = PlatformTelecomCallHandle(call)
            if (disconnectCoordinator.shouldRetryOnDetailsChange(handle, call.compatState())) {
                disconnectCoordinator.terminateCallHandle(handle)
            }
            onNotifyCallsChanged()
            onAutoSelectCurrentCall()
        }

        override fun onConferenceableCallsChanged(call: Call, conferenceableCalls: List<Call>) {
            super.onConferenceableCallsChanged(call, conferenceableCalls)
            onNotifyCallsChanged()
        }

        override fun onConnectionEvent(call: Call, event: String, extras: Bundle?) {
            super.onConnectionEvent(call, event, extras)
            onNotifyCallsChanged()
            onAutoSelectCurrentCall()
        }
    }

    fun applySelectedCallMetadata(
        call: Call,
        ctx: Context?,
        onCallerNumber: (String) -> Unit,
        onCallerName: (String) -> Unit,
        onCallerPhotoUri: (String) -> Unit,
        onCallerLabel: (String) -> Unit,
        onSimSlotResolved: (Int) -> Unit,
        onCallerCnapName: (String) -> Unit,
        onPersistCnap: (String, String) -> Unit,
        onResolveCnapAsync: (String) -> Unit,
        onResolveCallerDetailsAsync: (String, String) -> Unit,
        onIdentitySourceResolved: (CallerIdentitySource) -> Unit = {}
    ) {
        val snapshot = CallManagerHelper.resolveImmediateCallerSnapshot(call, ctx)
        onCallerNumber(snapshot.number)
        onCallerName(snapshot.name)
        onCallerPhotoUri(snapshot.photoUri)
        onCallerLabel(snapshot.label)
        onIdentitySourceResolved(snapshot.identitySource)
        snapshot.resolvedSimSlot?.let(onSimSlotResolved)

        val rawCnap = call.details?.callerDisplayName ?: ""
        val cnap = if (rawCnap.isNotBlank() && !PhoneFormatHelper.isSameCallerNumberText(rawCnap, snapshot.number, ctx)) {
            rawCnap
        } else {
            ""
        }
        if (cnap.isNotBlank() && snapshot.number.isNotEmpty()) {
            ContactCache.putCnapName(snapshot.number, cnap)
            onCallerCnapName(cnap)
            onPersistCnap(snapshot.number, cnap)
        } else if (snapshot.number.isNotEmpty()) {
            val cached = ContactCache.getCnapName(snapshot.number)
            if (!cached.isNullOrBlank()) onCallerCnapName(cached)
            else onResolveCnapAsync(snapshot.number)
        } else {
            onCallerCnapName("")
        }

        if (snapshot.number.isNotEmpty() && snapshot.identitySource != CallerIdentitySource.SAVED_CONTACT) {
            onResolveCallerDetailsAsync(snapshot.number, cnap)
        }
    }
}
