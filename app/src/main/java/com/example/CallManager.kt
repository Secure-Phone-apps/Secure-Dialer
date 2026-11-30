/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import com.example.model.CallRecording
import com.example.model.PostCallData
import com.example.util.CallAudioRouteCoordinator
import com.example.util.CallDtmfToneCoordinator
import com.example.util.CallManagerHelper
import com.example.util.MultiSimManager
import com.example.util.OutgoingCallDisconnectCoordinator
import com.example.util.OutgoingCallPlacementCoordinator
import com.example.util.PhoneFormatHelper
import com.example.util.PlatformTelecomCallHandle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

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
        return call.state != Call.STATE_RINGING
    }

    fun onInCallServiceUnbound(service: InCallService) {
        if (inCallService === service) {
            inCallService = null
        }
        if (_calls.value.isEmpty()) {
            disconnectWatchdogJob?.cancel()
            disconnectWatchdogJob = null
            disconnectCoordinator.reset()
            releaseToneGenerator()
        }
    }

    private val _completedRecordings = MutableSharedFlow<CallRecording>(extraBufferCapacity = 4)
    val completedRecordings: SharedFlow<CallRecording> = _completedRecordings.asSharedFlow()

    fun hasLiveSystemCall(): Boolean {
        return _calls.value.any { it.state != Call.STATE_DISCONNECTED } ||
            (_currentCall.value?.let { it.state != Call.STATE_DISCONNECTED } == true)
    }

    internal fun shouldCleanupAudioOnUiDispose(
        hasLiveSystemCall: Boolean,
        isFakeCall: Boolean,
        isFakeActive: Boolean
    ): Boolean {
        return !hasLiveSystemCall && (!isFakeCall || !isFakeActive)
    }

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

    fun setAppInForeground(inForeground: Boolean) {
        setMainActivityInForeground(inForeground)
    }

    var isAppInForegroundValue: Boolean
        get() = _isAppInForeground.value
        set(value) {
            setMainActivityInForeground(value)
        }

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
        if (name.isNotBlank()) {
            _callerName.value = name
        }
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

    private val callCallback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            super.onStateChanged(call, state)
            notifyCallsChanged()

            val handle = PlatformTelecomCallHandle(call)
            val wasPreCancelled = disconnectCoordinator.isPreCancelled(call)
            val isDisconnectMarked = disconnectCoordinator.isDisconnectRequested(call)
            val shouldRetryDisconnect = disconnectCoordinator.onCallStateUpdated(handle, state)

            if (state == Call.STATE_DISCONNECTED) {
                if (!wasPreCancelled) {
                    capturePostCallData(call)
                }
                removeCall(call)
                if (!disconnectCoordinator.hasAnyPendingDisconnects()) {
                    disconnectWatchdogJob?.cancel()
                    disconnectWatchdogJob = null
                }
                return
            }

            if (shouldRetryDisconnect) {
                disconnectCoordinator.terminateCallHandle(handle)
                startDisconnectWatchdog()
            }

            if (call == _currentCall.value) {
                _callState.value = if (isDisconnectMarked) Call.STATE_DISCONNECTING else state
                if (state == Call.STATE_ACTIVE && !isDisconnectMarked) {
                    if (_activeStartTimestamp.value == 0L) {
                        val connect = call.details?.connectTimeMillis ?: 0L
                        _activeStartTimestamp.value = if (connect > 0L) connect else System.currentTimeMillis()
                    }
                    autoStartRecordingIfNeeded()
                }
            }

            // If the waiting call is no longer ringing (e.g. answered, holding, disconnected),
            // immediately clear waitingCall so it can never be presented as waiting once received
            if (_waitingCall.value == call && state != Call.STATE_RINGING) {
                _waitingCall.value = null
            }
            if (_waitingCall.value == _currentCall.value) {
                _waitingCall.value = null
            }

            autoSelectCurrentCall()
            validateWaitingCallState()
        }

        override fun onParentChanged(call: Call, parent: Call?) {
            super.onParentChanged(call, parent)
            notifyCallsChanged()
            autoSelectCurrentCall()
        }

        override fun onChildrenChanged(call: Call, children: List<Call>) {
            super.onChildrenChanged(call, children)
            notifyCallsChanged()
            autoSelectCurrentCall()
        }

        override fun onDetailsChanged(call: Call, details: Call.Details) {
            super.onDetailsChanged(call, details)
            val handle = PlatformTelecomCallHandle(call)
            if (disconnectCoordinator.shouldRetryOnDetailsChange(handle, call.state)) {
                disconnectCoordinator.terminateCallHandle(handle)
            }
            notifyCallsChanged()
            autoSelectCurrentCall()
        }

        override fun onConferenceableCallsChanged(call: Call, conferenceableCalls: List<Call>) {
            super.onConferenceableCallsChanged(call, conferenceableCalls)
            notifyCallsChanged()
        }

        override fun onConnectionEvent(call: Call, event: String, extras: Bundle?) {
            super.onConnectionEvent(call, event, extras)
            notifyCallsChanged()
            autoSelectCurrentCall()
        }
    }

    private fun notifyCallsChanged() {
        val currentList = ArrayList(_calls.value)
        _calls.value = currentList
        _isConferenceActive.value = currentList.any { it.state != Call.STATE_DISCONNECTED && isConference(it) } ||
                isConference(_currentCall.value)
    }

    fun addCall(call: Call) {
        if (_calls.value.none { it === call }) {
            _calls.value = _calls.value + call
            call.registerCallback(callCallback)
        }

        val handle = PlatformTelecomCallHandle(call)
        val outgoing = isOutgoingCall(call)
        if (disconnectCoordinator.shouldAutoDisconnectOnAdd(handle, outgoing)) {
            disconnectCoordinator.terminateCallHandle(handle)
            startDisconnectWatchdog()
            notifyCallsChanged()
            autoSelectCurrentCall()
            validateWaitingCallState()
            return
        }

        notifyCallsChanged()

        val activeCalls = _calls.value.filter {
            it !== call && it.state in listOf(
                Call.STATE_ACTIVE,
                Call.STATE_HOLDING,
                Call.STATE_DIALING,
                Call.STATE_CONNECTING,
                Call.STATE_NEW,
                Call.STATE_SELECT_PHONE_ACCOUNT
            )
        }
        val current = _currentCall.value

        val isSameCallerAsActive = activeCalls.any {
            PhoneFormatHelper.isSameCallOrCaller(call, it, _callerNumber.value, _callerName.value, appContext)
        } || (current != null && current !== call && PhoneFormatHelper.isSameCallOrCaller(call, current, _callerNumber.value, _callerName.value, appContext))

        if (call.state == Call.STATE_RINGING) {
            val hasActiveCall = activeCalls.isNotEmpty() || (current != null && current !== call && current.state in listOf(
                Call.STATE_ACTIVE,
                Call.STATE_HOLDING,
                Call.STATE_DIALING,
                Call.STATE_CONNECTING,
                Call.STATE_NEW,
                Call.STATE_SELECT_PHONE_ACCOUNT
            ))
            if (hasActiveCall) {
                val num = call.details?.handle?.schemeSpecificPart ?: ""
                val isEmergency = num.isNotEmpty() && isEmergencyNumber(num, appContext)
                val allowWaiting = isEmergency || CallManagerHelper.isCallWaitingEnabled(appContext)
                if (isSameCallerAsActive || !allowWaiting) {
                    // Same caller as active call or Call Waiting disabled: Suppress second call waiting alert
                    _waitingCall.value = null
                    autoSelectCurrentCall()
                } else {
                    // Genuine different caller: alert as waiting call
                    updateWaitingCall(call)
                }
            } else {
                autoSelectCurrentCall()
            }
        } else {
            autoSelectCurrentCall()
        }
        validateWaitingCallState()
    }

    fun removeCall(call: Call) {
        val wasPreCancelled = disconnectCoordinator.isPreCancelled(call)
        if (call.state == Call.STATE_DISCONNECTED && !wasPreCancelled) {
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
        if (_currentCall.value === call) {
            autoStopRecordingIfNeeded()
        }
        if (_waitingCall.value === call) {
            updateWaitingCall(null)
        }
        autoSelectCurrentCall()
        validateWaitingCallState()
    }

    fun autoSelectCurrentCall() {
        val activeCalls = _calls.value.filter {
            it.state != Call.STATE_DISCONNECTED && !disconnectCoordinator.isPreCancelled(it)
        }
        if (activeCalls.isEmpty()) {
            updateCall(null)
            return
        }

        val target = CallManagerHelper.selectPreferredActiveCall(activeCalls)

        if (_currentCall.value !== target) {
            updateCall(target)
        } else {
            // Re-evaluate conference status
            _isConferenceActive.value = activeCalls.any { isConference(it) } || isConference(target)
        }
    }

    fun updateCall(call: Call?) {
        _currentCall.value = call
        if (call != null) {
            if (_waitingCall.value == call) {
                _waitingCall.value = null
            }
            _callState.value = call.state
            _isConferenceActive.value = _calls.value.any { it.state != Call.STATE_DISCONNECTED && isConference(it) } || isConference(call)
            if (call.state == Call.STATE_ACTIVE) {
                if (_activeStartTimestamp.value == 0L) {
                    val connect = call.details?.connectTimeMillis ?: 0L
                    _activeStartTimestamp.value = if (connect > 0L) connect else System.currentTimeMillis()
                }
            } else {
                _activeStartTimestamp.value = 0L
            }

            if (call.state == Call.STATE_HOLDING) {
                try { call.unhold() } catch (_: Exception) {}
            }

            val number = call.details?.handle?.schemeSpecificPart ?: ""
            _callerNumber.value = number
            val cnap = call.details?.callerDisplayName ?: ""

            // 1. Immediate resolution from in-memory ContactCache
            val cachedContact = if (number.isNotEmpty()) ContactCache.getContact(number) else null
            if (cachedContact != null && cachedContact.name.isNotBlank()) {
                _callerName.value = cachedContact.name
                _callerPhotoUri.value = cachedContact.photoUri
                _callerLabel.value = cachedContact.label
            } else if (cnap.isNotBlank()) {
                _callerName.value = cnap
                _callerPhotoUri.value = ""
                _callerLabel.value = ""
            } else {
                val cachedCnap = if (number.isNotEmpty()) ContactCache.getCnapName(number) else null
                _callerName.value = cachedCnap ?: ""
                _callerPhotoUri.value = ""
                _callerLabel.value = ""
            }

            // SIM Slot resolution (handle equality + ID/componentName + API 30+ subId + OEM ID patterns)
            val accountHandle = call.details?.accountHandle
            val ctx = appContext ?: inCallService?.applicationContext
            if (accountHandle != null && ctx != null) {
                try {
                    val activeSims = MultiSimManager.getActiveSimAccounts(ctx)
                    val resolvedSlot = MultiSimManager.inferSlotFromPhoneAccountHandle(accountHandle, ctx, activeSims)
                    if (resolvedSlot != null && resolvedSlot in 1..2) {
                        _currentSimSlot.value = resolvedSlot
                    }
                } catch (_: Exception) {}
            }

            if (cnap.isNotBlank() && number.isNotEmpty()) {
                ContactCache.putCnapName(number, cnap)
                _callerCnapName.value = cnap
                persistCnap(number, cnap)
            } else if (number.isNotEmpty()) {
                val cached = ContactCache.getCnapName(number)
                if (!cached.isNullOrBlank()) {
                    _callerCnapName.value = cached
                } else {
                    resolveCnapAsync(number)
                }
            } else {
                _callerCnapName.value = ""
            }

            // 2. Asynchronous contact resolution via system ContactsProvider if needed
            if (number.isNotEmpty() && (_callerName.value.isEmpty() || _callerName.value == number)) {
                resolveCallerDetailsAsync(number, cnap)
            }
            validateWaitingCallState()
        } else {
            autoStopRecordingIfNeeded()
            stopDtmf()
            releaseToneGenerator()
            resolveDetailsJob?.cancel()
            resolveDetailsJob = null
            resolveCnapJob?.cancel()
            resolveCnapJob = null
            _callState.value = Call.STATE_DISCONNECTED
            _callerNumber.value = ""
            _callerName.value = ""
            _callerCnapName.value = ""
            _callerPhotoUri.value = ""
            _callerLabel.value = ""
            _activeStartTimestamp.value = 0L
            _isConferenceActive.value = false
        }
    }

    private fun resolveCallerDetailsAsync(number: String, cnap: String) {
        val ctx = appContext ?: inCallService?.applicationContext ?: return
        resolveDetailsJob?.cancel()
        resolveDetailsJob = CallManagerHelper.resolveCallerDetailsAsync(
            scope = scope,
            ctx = ctx,
            number = number,
            cnap = cnap,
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
            scope = scope,
            ctx = ctx,
            inCallService = inCallService,
            callerNumber = _callerNumber.value,
            callerName = _callerName.value,
            completedRecordings = _completedRecordings
        )
    }

    fun mergeCalls() {
        val all = _calls.value.filter { it.state != Call.STATE_DISCONNECTED }
        val active = all.find { it.state == Call.STATE_ACTIVE }
        val held = all.find { it.state == Call.STATE_HOLDING }

        if (active != null && held != null) {
            try { active.conference(held) } catch (_: Exception) { held.conference(active) }
        } else {
            val current = _currentCall.value
            val other = all.firstOrNull { it != current }
            if (current != null && other != null) {
                try { current.conference(other) } catch (_: Exception) {}
            }
        }
    }

    fun updateWaitingCall(call: Call?) {
        if (call == null) {
            _waitingCall.value = null
            return
        }
        val current = _currentCall.value
        val isCurrentActive = current != null && current != call &&
                current.state in listOf(Call.STATE_ACTIVE, Call.STATE_HOLDING, Call.STATE_DIALING, Call.STATE_CONNECTING)

        val isSameCallerAsActive = isCurrentActive && (
            PhoneFormatHelper.isSameCallOrCaller(call, current, _callerNumber.value, _callerName.value, appContext) ||
            _calls.value.any { it != call && it.state in listOf(Call.STATE_ACTIVE, Call.STATE_HOLDING, Call.STATE_DIALING, Call.STATE_CONNECTING) &&
                PhoneFormatHelper.isSameCallOrCaller(call, it, _callerNumber.value, _callerName.value, appContext) }
        )

        val num = call.details?.handle?.schemeSpecificPart ?: ""
        val isEmergency = num.isNotEmpty() && isEmergencyNumber(num, appContext)
        val allowWaiting = isEmergency || CallManagerHelper.isCallWaitingEnabled(appContext)

        if (call.state != Call.STATE_RINGING || !isCurrentActive || isSameCallerAsActive || !allowWaiting) {
            _waitingCall.value = null
        } else {
            _waitingCall.value = call
        }
    }

    fun ensureMicrophoneForegroundForRecording(): Boolean {
        return (inCallService as? MyInCallService)?.elevateForegroundForMicrophone() ?: false
    }

    fun refreshActiveCallNotification() {
        (inCallService as? MyInCallService)?.refreshActiveCallNotificationIfLive()
    }

    private fun validateWaitingCallState() {
        val waiting = _waitingCall.value ?: return
        val keep = CallManagerHelper.shouldKeepWaitingCall(
            waiting = waiting,
            current = _currentCall.value,
            allCalls = _calls.value,
            callerNumber = _callerNumber.value,
            callerName = _callerName.value,
            appContext = appContext
        )
        if (!keep) _waitingCall.value = null
    }

    fun updateAudioState(state: CallAudioState?) { _audioState.value = state }

    fun updateAvailableEndpoints(endpoints: List<Any>) {
        cachedEndpoints = endpoints
    }

    fun getAvailableEndpointsSnapshot(): List<Any> = cachedEndpoints

    fun routeAudio(targetRoute: Int, isUserAction: Boolean = true) {
        CallAudioRouteCoordinator.routeAudio(
            inCallService = inCallService,
            targetRoute = targetRoute,
            availableEndpoints = cachedEndpoints,
            isUserAction = isUserAction
        )
    }

    fun answer() {
        try {
            // When user answers incoming call, only answer the ringing primary call.
            // Waiting calls are NEVER auto-answered by answer(); they require explicit user selection in dialog/notification.
            val callToAnswer = _currentCall.value?.takeIf { it.state == Call.STATE_RINGING }
                ?: _calls.value.find { it != _waitingCall.value && it.state == Call.STATE_RINGING }
                ?: _calls.value.find { it.state == Call.STATE_RINGING }

            callToAnswer?.answer(VideoProfile.STATE_AUDIO_ONLY)
            if (callToAnswer != null) {
                updateCall(callToAnswer)
            }
        } catch (_: Exception) {}
        validateWaitingCallState()
    }

    fun rejectWaitingCall() {
        try {
            _waitingCall.value?.reject(false, null)
        } catch (_: Exception) {}
        _waitingCall.value = null
    }

    fun answerWaitingCall(holdCurrent: Boolean) {
        try {
            val waiting = _waitingCall.value ?: return
            val current = _currentCall.value
            if (holdCurrent) {
                current?.hold()
            } else {
                current?.disconnect()
            }
            waiting.answer(VideoProfile.STATE_AUDIO_ONLY)
            updateCall(waiting)
            _waitingCall.value = null
        } catch (_: Exception) {}
        validateWaitingCallState()
    }

    fun disconnect() {
        try {
            stopDtmf()
            resolveDetailsJob?.cancel()
            resolveDetailsJob = null
            resolveCnapJob?.cancel()
            resolveCnapJob = null

            val trackedHandles = _calls.value.map { PlatformTelecomCallHandle(it) }
            val serviceHandles = try {
                inCallService?.calls?.map { PlatformTelecomCallHandle(it) }.orEmpty()
            } catch (_: Exception) {
                emptyList()
            }
            val currentHandle = _currentCall.value?.let { PlatformTelecomCallHandle(it) }
            val waitingHandle = _waitingCall.value?.let { PlatformTelecomCallHandle(it) }

            val targets = disconnectCoordinator.collectDisconnectTargets(
                trackedCalls = trackedHandles,
                serviceCalls = serviceHandles,
                currentCall = currentHandle,
                waitingCall = waitingHandle
            )

            if (targets.isEmpty()) {
                disconnectCoordinator.armPreAttachCancel()
                if (_currentCall.value != null) {
                    updateCall(null)
                }
                return
            }

            // Ensure any stray call discovered only inside InCallService.calls is also tracked for callbacks
            targets.forEach { target ->
                val call = (target as PlatformTelecomCallHandle).call
                if (_calls.value.none { it === call }) {
                    _calls.value = _calls.value + call
                    try { call.registerCallback(callCallback) } catch (_: Exception) {}
                }
            }

            disconnectCoordinator.markDisconnectRequested(targets)

            val current = _currentCall.value
            if (current != null && targets.any { it.identityKey === current } && current.state != Call.STATE_DISCONNECTED) {
                _callState.value = Call.STATE_DISCONNECTING
            }

            targets.forEach { target ->
                disconnectCoordinator.terminateCallHandle(target)
            }

            startDisconnectWatchdog()
        } catch (_: Exception) {}
    }

    private fun startDisconnectWatchdog() {
        if (disconnectWatchdogJob?.isActive == true) return
        disconnectWatchdogJob = scope.launch {
            val retryDelaysMs = longArrayOf(250L, 450L, 800L, 1200L, 1500L, 1500L)
            for (waitMs in retryDelaysMs) {
                delay(waitMs)

                val allKnownCalls = CallManagerHelper.collectAllKnownCalls(_calls.value, inCallService)

                val pendingCalls = allKnownCalls.filter {
                    disconnectCoordinator.isDisconnectRequested(it) && it.state != Call.STATE_DISCONNECTED
                }

                if (pendingCalls.isEmpty()) {
                    val staleDisconnected = allKnownCalls.filter {
                        disconnectCoordinator.isDisconnectRequested(it) && it.state == Call.STATE_DISCONNECTED
                    }
                    staleDisconnected.forEach { removeCall(it) }
                    if (!disconnectCoordinator.hasAnyPendingDisconnects()) return@launch
                    continue
                }

                pendingCalls.forEach { call ->
                    disconnectCoordinator.terminateCallHandle(PlatformTelecomCallHandle(call))
                }
            }

            // Bounded failsafe (after ~5.7s): prevent frozen call screen if a broken OEM Telecom stack
            // dropped onCallRemoved/STATE_DISCONNECTED callbacks permanently.
            val allKnownCalls = CallManagerHelper.collectAllKnownCalls(_calls.value, inCallService)
            val stuckCalls = allKnownCalls.filter { disconnectCoordinator.isDisconnectRequested(it) }
            stuckCalls.forEach { call ->
                try {
                    if (call.state != Call.STATE_DISCONNECTED) {
                        disconnectCoordinator.terminateCallHandle(PlatformTelecomCallHandle(call))
                    }
                } catch (_: Exception) {}
                removeCall(call)
            }
        }
    }

    fun setMuted(muted: Boolean) { inCallService?.setMuted(muted) }
    fun setSpeaker(speaker: Boolean) {
        val supportedMask = _audioState.value?.supportedRouteMask ?: 0
        val defaultRoute = CallAudioRouteCoordinator.resolveDefaultFallbackRoute(supportedMask)
        val targetRoute = if (speaker) CallAudioState.ROUTE_SPEAKER else defaultRoute
        routeAudio(targetRoute, isUserAction = true)
    }
    fun setBluetooth(bluetooth: Boolean) {
        val supportedMask = _audioState.value?.supportedRouteMask ?: 0
        val defaultRoute = CallAudioRouteCoordinator.resolveDefaultFallbackRoute(supportedMask)
        val targetRoute = if (bluetooth) CallAudioState.ROUTE_BLUETOOTH else defaultRoute
        routeAudio(targetRoute, isUserAction = true)
    }
    fun setHold(hold: Boolean) {
        if (hold) _currentCall.value?.hold() else _currentCall.value?.unhold()
    }

    fun silenceRinger(context: Context) {
        try {
            (context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager)?.silenceRinger()
        } catch (_: Exception) {}
        try {
            (inCallService as? MyInCallService)?.silence()
        } catch (_: Exception) {}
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
            context = context,
            number = number,
            preferredSim = preferredSim,
            currentCall = _currentCall.value,
            disconnectCoordinator = disconnectCoordinator,
            onSimSlotResolved = { _currentSimSlot.value = it }
        )
    }

    fun rejectCallWithMessage(context: Context, number: String, textMessage: String) {
        OutgoingCallPlacementCoordinator.rejectCallWithMessage(
            context = context,
            number = number,
            textMessage = textMessage,
            currentCall = _currentCall.value
        )
    }
}