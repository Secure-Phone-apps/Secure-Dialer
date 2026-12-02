/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example

import android.content.Context
import android.os.Build
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.TelecomManager
import com.example.model.CallRecording
import com.example.model.PostCallData
import com.example.util.CallAudioRouteCoordinator
import com.example.util.CallDisconnectOrchestrator
import com.example.util.CallDtmfToneCoordinator
import com.example.util.CallManagerHelper
import com.example.util.OutgoingCallDisconnectCoordinator
import com.example.util.OutgoingCallPlacementCoordinator
import com.example.util.PlatformTelecomCallHandle
import com.example.util.compatState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

object CallManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var resolveDetailsJob: Job? = null
    private var resolveCnapJob: Job? = null
    private var disconnectWatchdogJob: Job? = null

    internal val disconnectCoordinator = OutgoingCallDisconnectCoordinator()
    private val dtmfCoordinator = CallDtmfToneCoordinator(scope)

    fun isDisconnectRequested(call: Call): Boolean = disconnectCoordinator.isDisconnectRequested(call)
    fun isPreCancelledCall(call: Call): Boolean = disconnectCoordinator.isPreCancelled(call)
    fun hasPendingOutgoingCancel(): Boolean = disconnectCoordinator.hasPendingOutgoingCancel()
    fun isInPreAttachPlacementWindow(): Boolean = disconnectCoordinator.isInPreAttachPlacementWindow()

    internal fun isOutgoingCall(call: Call): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val direction = call.details?.callDirection
                if (direction == Call.Details.DIRECTION_OUTGOING) return true
                if (direction == Call.Details.DIRECTION_INCOMING) return false
            } catch (_: Exception) {}
        }
        return call.compatState() != Call.STATE_RINGING
    }

    fun onInCallServiceUnbound(service: InCallService) {
        if (inCallService === service) inCallService = null
        if (_calls.value.isEmpty()) {
            disconnectWatchdogJob?.cancel()
            disconnectWatchdogJob = null
            disconnectCoordinator.reset()
            releaseToneGenerator()
        }
    }

    private val _completedRecordings = MutableSharedFlow<CallRecording>(extraBufferCapacity = 4)
    val completedRecordings: SharedFlow<CallRecording> = _completedRecordings.asSharedFlow()

    fun hasLiveSystemCall(): Boolean =
        _calls.value.any { it.compatState() != Call.STATE_DISCONNECTED } ||
            (_currentCall.value?.let { it.compatState() != Call.STATE_DISCONNECTED } == true)

    internal fun shouldCleanupAudioOnUiDispose(
        hasLiveSystemCall: Boolean,
        isFakeCall: Boolean,
        isFakeActive: Boolean
    ): Boolean = !hasLiveSystemCall && (!isFakeCall || !isFakeActive)

    private val _isMainActivityInForeground = MutableStateFlow(false)
    val isMainActivityInForeground: StateFlow<Boolean> = _isMainActivityInForeground.asStateFlow()

    private val _isInCallUiVisible = MutableStateFlow(false)
    val isInCallUiVisible: StateFlow<Boolean> = _isInCallUiVisible.asStateFlow()

    private val _isAppInForeground = MutableStateFlow(false)
    val isAppInForeground: StateFlow<Boolean> = _isAppInForeground.asStateFlow()

    fun setMainActivityInForeground(inForeground: Boolean) {
        _isMainActivityInForeground.value = inForeground
        _isAppInForeground.value = _isMainActivityInForeground.value || _isInCallUiVisible.value
    }

    fun setInCallUiVisible(visible: Boolean) {
        _isInCallUiVisible.value = visible
        _isAppInForeground.value = _isMainActivityInForeground.value || _isInCallUiVisible.value
    }

    fun setAppInForeground(inForeground: Boolean) = setMainActivityInForeground(inForeground)

    var isAppInForegroundValue: Boolean
        get() = _isAppInForeground.value
        set(value) = setMainActivityInForeground(value)

    private val _currentCall = MutableStateFlow<Call?>(null)
    val currentCall: StateFlow<Call?> = _currentCall.asStateFlow()

    private val _waitingCall = MutableStateFlow<Call?>(null)
    val waitingCall: StateFlow<Call?> = _waitingCall.asStateFlow()

    private val _calls = MutableStateFlow<List<Call>>(emptyList())
    val calls: StateFlow<List<Call>> = _calls.asStateFlow()

    private val _callState = MutableStateFlow(Call.STATE_DISCONNECTED)
    val callState: StateFlow<Int> = _callState.asStateFlow()

    private val _audioState = MutableStateFlow<CallAudioState?>(null)
    val audioState: StateFlow<CallAudioState?> = _audioState.asStateFlow()

    private val _callerNumber = MutableStateFlow("")
    val callerNumber: StateFlow<String> = _callerNumber.asStateFlow()

    private val _callerName = MutableStateFlow("")
    val callerName: StateFlow<String> = _callerName.asStateFlow()

    private val _callerCnapName = MutableStateFlow("")
    val callerCnapName: StateFlow<String> = _callerCnapName.asStateFlow()

    private val _callerPhotoUri = MutableStateFlow("")
    val callerPhotoUri: StateFlow<String> = _callerPhotoUri.asStateFlow()

    private val _callerLabel = MutableStateFlow("")
    val callerLabel: StateFlow<String> = _callerLabel.asStateFlow()

    fun setCallerName(name: String) {
        if (name.isNotBlank()) _callerName.value = name
    }

    fun setCallerDetails(name: String, photoUri: String = "", label: String = "") {
        if (name.isNotBlank()) _callerName.value = name
        if (photoUri.isNotBlank()) _callerPhotoUri.value = photoUri
        if (label.isNotBlank()) _callerLabel.value = label
    }

    private val _activeStartTimestamp = MutableStateFlow(0L)
    val activeStartTimestamp: StateFlow<Long> = _activeStartTimestamp.asStateFlow()

    private val _currentSimSlot = MutableStateFlow(1)
    val currentSimSlot: StateFlow<Int> = _currentSimSlot.asStateFlow()

    private val _isConferenceActive = MutableStateFlow(false)
    val isConferenceActive: StateFlow<Boolean> = _isConferenceActive.asStateFlow()

    private val _postCallData = MutableStateFlow<PostCallData?>(null)
    val postCallData: StateFlow<PostCallData?> = _postCallData.asStateFlow()

    fun dismissPostCallData() {
        _postCallData.value = null
    }

    private fun capturePostCallData(call: Call) {
        CallManagerHelper.capturePostCallData(
            call = call,
            callerNumber = _callerNumber.value,
            callerName = _callerName.value,
            callerPhotoUri = _callerPhotoUri.value,
            activeStartTimestamp = _activeStartTimestamp.value,
            isEmergency = { isEmergencyNumber(it) }
        )?.let { _postCallData.value = it }
    }

    fun isConference(call: Call?): Boolean = CallManagerHelper.isConferenceCall(call)

    @Volatile
    var appContext: Context? = null

    @Volatile
    private var cachedEndpoints: List<Any> = emptyList()

    var inCallService: InCallService? = null
        set(value) {
            field = value
            if (value != null) {
                appContext = value.applicationContext
            } else {
                _audioState.value = null
                cachedEndpoints = emptyList()
                CallAudioRouteCoordinator.clearUserIntent()
            }
        }

    private val callCallback: Call.Callback = CallManagerCallbackHelper.createCallCallback(
        disconnectCoordinator = disconnectCoordinator,
        getCurrentCall = { _currentCall.value },
        getWaitingCall = { _waitingCall.value },
        onClearWaitingCall = { _waitingCall.value = null },
        onUpdateCallState = { _callState.value = it },
        getActiveStartTimestamp = { _activeStartTimestamp.value },
        onSetActiveStartTimestamp = { _activeStartTimestamp.value = it },
        onAutoStartRecording = ::autoStartRecordingIfNeeded,
        onNotifyCallsChanged = ::notifyCallsChanged,
        onCapturePostCallData = ::capturePostCallData,
        onRemoveCall = ::removeCall,
        onStopDisconnectWatchdog = {
            disconnectWatchdogJob?.cancel()
            disconnectWatchdogJob = null
        },
        onStartDisconnectWatchdog = ::startDisconnectWatchdog,
        onAutoSelectCurrentCall = ::autoSelectCurrentCall,
        onValidateWaitingCallState = ::validateWaitingCallState
    )

    private fun notifyCallsChanged() {
        val currentList = ArrayList(_calls.value)
        _calls.value = currentList
        _isConferenceActive.value = currentList.any { it.compatState() != Call.STATE_DISCONNECTED && isConference(it) } ||
            isConference(_currentCall.value)
    }

    fun addCall(call: Call) {
        if (_calls.value.none { it === call }) {
            _calls.value = _calls.value + call
            call.registerCallback(callCallback)
        }

        val handle = PlatformTelecomCallHandle(call)
        if (disconnectCoordinator.shouldAutoDisconnectOnAdd(handle, isOutgoingCall(call))) {
            disconnectCoordinator.terminateCallHandle(handle)
            startDisconnectWatchdog()
            notifyCallsChanged()
            autoSelectCurrentCall()
            validateWaitingCallState()
            return
        }

        notifyCallsChanged()
        val acceptAsWaiting = CallManagerHelper.shouldAcceptCallAsWaiting(
            call = call,
            currentCall = _currentCall.value,
            allCalls = _calls.value,
            callerNumber = _callerNumber.value,
            callerName = _callerName.value,
            appContext = appContext,
            isEmergencyFn = ::isEmergencyNumber
        )
        if (call.compatState() == Call.STATE_RINGING && acceptAsWaiting) {
            updateWaitingCall(call)
        } else {
            if (call.compatState() == Call.STATE_RINGING && _waitingCall.value === call) {
                _waitingCall.value = null
            }
            autoSelectCurrentCall()
        }
        validateWaitingCallState()
    }

    fun removeCall(call: Call) {
        if (call.compatState() == Call.STATE_DISCONNECTED && !disconnectCoordinator.isPreCancelled(call)) {
            capturePostCallData(call)
        }
        disconnectCoordinator.clearCall(call)
        if (!disconnectCoordinator.hasAnyPendingDisconnects()) {
            disconnectWatchdogJob?.cancel()
            disconnectWatchdogJob = null
        }
        if (_calls.value.any { it === call }) {
            _calls.value = _calls.value.filterNot { it === call }
            try { call.unregisterCallback(callCallback) } catch (_: Exception) {}
        }
        notifyCallsChanged()
        if (_currentCall.value === call) autoStopRecordingIfNeeded()
        if (_waitingCall.value === call) updateWaitingCall(null)
        autoSelectCurrentCall()
        validateWaitingCallState()
    }

    fun autoSelectCurrentCall() {
        val activeCalls = _calls.value.filter {
            it.compatState() != Call.STATE_DISCONNECTED && !disconnectCoordinator.isPreCancelled(it)
        }
        if (activeCalls.isEmpty()) {
            updateCall(null)
            return
        }
        val target = CallManagerHelper.selectPreferredActiveCall(activeCalls)
        if (_currentCall.value !== target) {
            updateCall(target)
        } else {
            _isConferenceActive.value = activeCalls.any { isConference(it) } || isConference(target)
        }
    }

    fun updateCall(call: Call?) {
        _currentCall.value = call
        if (call != null) {
            if (_waitingCall.value == call) _waitingCall.value = null
            _callState.value = call.compatState()
            _isConferenceActive.value = _calls.value.any { it.compatState() != Call.STATE_DISCONNECTED && isConference(it) } || isConference(call)
            _activeStartTimestamp.value = if (call.compatState() == Call.STATE_ACTIVE) {
                if (_activeStartTimestamp.value != 0L) _activeStartTimestamp.value
                else (call.details?.connectTimeMillis?.takeIf { it > 0L } ?: System.currentTimeMillis())
            } else 0L

            if (call.compatState() == Call.STATE_HOLDING) {
                try { call.unhold() } catch (_: Exception) {}
            }

            val ctx = appContext ?: inCallService?.applicationContext
            CallManagerCallbackHelper.applySelectedCallMetadata(
                call = call,
                ctx = ctx,
                onCallerNumber = { _callerNumber.value = it },
                onCallerName = { _callerName.value = it },
                onCallerPhotoUri = { _callerPhotoUri.value = it },
                onCallerLabel = { _callerLabel.value = it },
                onSimSlotResolved = { _currentSimSlot.value = it },
                onCallerCnapName = { _callerCnapName.value = it },
                onPersistCnap = ::persistCnap,
                onResolveCnapAsync = ::resolveCnapAsync,
                onResolveCallerDetailsAsync = ::resolveCallerDetailsAsync
            )
            validateWaitingCallState()
        } else {
            autoStopRecordingIfNeeded()
            stopDtmf()
            releaseToneGenerator()
            resolveDetailsJob?.cancel(); resolveDetailsJob = null
            resolveCnapJob?.cancel(); resolveCnapJob = null
            _callState.value = Call.STATE_DISCONNECTED
            _callerNumber.value = ""; _callerName.value = ""; _callerCnapName.value = ""
            _callerPhotoUri.value = ""; _callerLabel.value = ""
            _activeStartTimestamp.value = 0L; _isConferenceActive.value = false
        }
    }

    private fun resolveCallerDetailsAsync(number: String, cnap: String) {
        val ctx = appContext ?: inCallService?.applicationContext ?: return
        resolveDetailsJob?.cancel()
        resolveDetailsJob = CallManagerHelper.resolveCallerDetailsAsync(
            scope = scope, ctx = ctx, number = number, cnap = cnap,
            onNameResolved = { _callerName.value = it },
            onPhotoResolved = { _callerPhotoUri.value = it },
            onLabelResolved = { _callerLabel.value = it }
        )
    }

    private fun persistCnap(number: String, cnap: String) {
        val ctx = appContext ?: inCallService?.applicationContext ?: return
        CallManagerHelper.persistCnap(scope, ctx, number, cnap)
    }

    private fun resolveCnapAsync(number: String) {
        val ctx = appContext ?: inCallService?.applicationContext ?: return
        resolveCnapJob?.cancel()
        resolveCnapJob = CallManagerHelper.resolveCnapAsync(scope, ctx, number) { _callerCnapName.value = it }
    }

    fun autoStartRecordingIfNeeded() {
        val ctx = appContext ?: inCallService?.applicationContext ?: return
        CallManagerHelper.autoStartRecordingIfNeeded(ctx, inCallService, _audioState.value, _callerNumber.value)
    }

    fun autoStopRecordingIfNeeded(context: Context? = null): Job? {
        val ctx = context?.applicationContext ?: appContext ?: inCallService?.applicationContext ?: return null
        return CallManagerHelper.autoStopRecordingIfNeeded(
            scope = scope, ctx = ctx, inCallService = inCallService,
            callerNumber = _callerNumber.value, callerName = _callerName.value,
            completedRecordings = _completedRecordings
        )
    }

    fun mergeCalls() = CallManagerHelper.mergeActiveOrFallbackCalls(_calls.value, _currentCall.value)

    fun updateWaitingCall(call: Call?) {
        if (call == null) {
            _waitingCall.value = null
            return
        }
        val accept = CallManagerHelper.shouldAcceptCallAsWaiting(
            call = call,
            currentCall = _currentCall.value,
            allCalls = _calls.value,
            callerNumber = _callerNumber.value,
            callerName = _callerName.value,
            appContext = appContext,
            isEmergencyFn = ::isEmergencyNumber
        )
        _waitingCall.value = if (accept) call else null
    }

    fun ensureMicrophoneForegroundForRecording(): Boolean =
        (inCallService as? MyInCallService)?.elevateForegroundForMicrophone() ?: false

    fun refreshActiveCallNotification() {
        (inCallService as? MyInCallService)?.refreshActiveCallNotificationIfLive()
    }

    private fun validateWaitingCallState() {
        val waiting = _waitingCall.value ?: return
        val keep = CallManagerHelper.shouldKeepWaitingCall(
            waiting = waiting, current = _currentCall.value, allCalls = _calls.value,
            callerNumber = _callerNumber.value, callerName = _callerName.value, appContext = appContext
        )
        if (!keep) _waitingCall.value = null
    }

    fun updateAudioState(state: CallAudioState?) { _audioState.value = state }
    fun updateAvailableEndpoints(endpoints: List<Any>) { cachedEndpoints = endpoints }
    fun getAvailableEndpointsSnapshot(): List<Any> = cachedEndpoints

    fun routeAudio(targetRoute: Int, isUserAction: Boolean = true) {
        CallAudioRouteCoordinator.routeAudio(inCallService, targetRoute, cachedEndpoints, isUserAction)
    }

    fun answer() {
        CallDisconnectOrchestrator.answerPrimaryRingingCall(
            currentCall = _currentCall.value,
            allCalls = _calls.value,
            waitingCall = _waitingCall.value,
            onUpdateCall = ::updateCall,
            onValidateWaiting = ::validateWaitingCallState
        )
    }

    fun rejectWaitingCall() {
        try { _waitingCall.value?.reject(false, null) } catch (_: Exception) {}
        _waitingCall.value = null
    }

    fun answerWaitingCall(holdCurrent: Boolean) {
        CallDisconnectOrchestrator.answerWaitingCallAction(
            waitingCall = _waitingCall.value,
            currentCall = _currentCall.value,
            holdCurrent = holdCurrent,
            onUpdateCall = ::updateCall,
            onClearWaiting = { _waitingCall.value = null },
            onValidateWaiting = ::validateWaitingCallState
        )
    }

    fun disconnect() {
        CallDisconnectOrchestrator.executeDisconnect(
            disconnectCoordinator = disconnectCoordinator,
            trackedCalls = _calls.value,
            inCallService = inCallService,
            currentCall = _currentCall.value,
            waitingCall = _waitingCall.value,
            onCancelJobsAndDtmf = {
                stopDtmf()
                resolveDetailsJob?.cancel(); resolveDetailsJob = null
                resolveCnapJob?.cancel(); resolveCnapJob = null
            },
            onClearCurrentCall = { updateCall(null) },
            onRegisterStrayCall = { call ->
                if (_calls.value.none { it === call }) {
                    _calls.value = _calls.value + call
                    try { call.registerCallback(callCallback) } catch (_: Exception) {}
                }
            },
            onMarkDisconnectingState = { _callState.value = Call.STATE_DISCONNECTING },
            onStartWatchdog = ::startDisconnectWatchdog
        )
    }

    private fun startDisconnectWatchdog() {
        if (disconnectWatchdogJob?.isActive == true) return
        disconnectWatchdogJob = CallDisconnectOrchestrator.launchWatchdogJob(
            scope = scope,
            disconnectCoordinator = disconnectCoordinator,
            getTrackedCalls = { _calls.value },
            getInCallService = { inCallService },
            onRemoveCall = ::removeCall
        )
    }

    fun setMuted(muted: Boolean) { inCallService?.setMuted(muted) }

    fun setSpeaker(speaker: Boolean) {
        val defaultRoute = CallAudioRouteCoordinator.resolveDefaultFallbackRoute(_audioState.value?.supportedRouteMask ?: 0)
        routeAudio(if (speaker) CallAudioState.ROUTE_SPEAKER else defaultRoute, isUserAction = true)
    }

    fun setBluetooth(bluetooth: Boolean) {
        val defaultRoute = CallAudioRouteCoordinator.resolveDefaultFallbackRoute(_audioState.value?.supportedRouteMask ?: 0)
        routeAudio(if (bluetooth) CallAudioState.ROUTE_BLUETOOTH else defaultRoute, isUserAction = true)
    }

    fun setHold(hold: Boolean) {
        if (hold) _currentCall.value?.hold() else _currentCall.value?.unhold()
    }

    fun silenceRinger(context: Context) {
        try { (context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager)?.silenceRinger() } catch (_: Exception) {}
        try { (inCallService as? MyInCallService)?.silence() } catch (_: Exception) {}
    }

    internal fun hasActiveToneGeneratorForTest(): Boolean = dtmfCoordinator.hasActiveToneGenerator()
    fun releaseToneGenerator() = dtmfCoordinator.releaseToneGenerator()
    fun playDtmf(key: Char) = dtmfCoordinator.playDtmf(key, _currentCall.value)
    fun stopDtmf() = dtmfCoordinator.stopDtmf(_currentCall.value)

    fun formatOutgoingNumberWithClir(number: String, isHideCallerId: Boolean, clirPrefix: String): String =
        OutgoingCallPlacementCoordinator.formatOutgoingNumberWithClir(number, isHideCallerId, clirPrefix, appContext)

    fun isEmergencyNumber(number: String, context: Context? = null): Boolean =
        OutgoingCallPlacementCoordinator.isEmergencyNumber(number, context ?: appContext)

    fun placeCall(context: Context, number: String, preferredSim: String = "Ask") {
        appContext = context.applicationContext
        OutgoingCallPlacementCoordinator.placeCall(
            context = context, number = number, preferredSim = preferredSim,
            currentCall = _currentCall.value, disconnectCoordinator = disconnectCoordinator,
            onSimSlotResolved = { _currentSimSlot.value = it }
        )
    }

    fun rejectCallWithMessage(context: Context, number: String, textMessage: String) {
        OutgoingCallPlacementCoordinator.rejectCallWithMessage(context, number, textMessage, _currentCall.value)
    }
}