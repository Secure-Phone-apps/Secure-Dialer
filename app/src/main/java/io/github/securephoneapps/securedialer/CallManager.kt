/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.InCallService
import android.telecom.TelecomManager
import androidx.compose.runtime.Immutable
import io.github.securephoneapps.securedialer.model.PostCallData
import io.github.securephoneapps.securedialer.util.CallAudioRouteCoordinator
import io.github.securephoneapps.securedialer.util.CallDisconnectOrchestrator
import io.github.securephoneapps.securedialer.util.CallDtmfToneCoordinator
import io.github.securephoneapps.securedialer.util.CallManagerHelper
import io.github.securephoneapps.securedialer.util.OutgoingCallDisconnectCoordinator
import io.github.securephoneapps.securedialer.util.OutgoingCallPlacementCoordinator
import io.github.securephoneapps.securedialer.util.PlatformTelecomCallHandle
import io.github.securephoneapps.securedialer.util.SimAccountInfo
import io.github.securephoneapps.securedialer.util.compatState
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
import java.lang.ref.WeakReference

@Immutable
data class FakeCallOverlayState(
    val isActive: Boolean = false,
    val callerName: String = "",
    val callerNumber: String = "",
    val fakeState: String = "RINGING",
    val startTimestampMs: Long = 0L,
    val voiceType: String = "NONE",
    val audioUri: String? = null
)

enum class FakeCallOverlayAction {
    ANSWER,
    HANG_UP
}

/**
 * Origin of the displayed caller identity, ordered from least to most authoritative
 * so async lookups can upgrade certainty without downgrading a resolved contact.
 */
enum class CallerIdentitySource {
    UNKNOWN_UNSAVED,
    CARRIER_ID,
    SAVED_CONTACT
}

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

    internal fun isOutgoingCall(call: Call): Boolean = CallManagerHelper.isOutgoingCall(call)

    fun onInCallServiceUnbound(service: InCallService) {
        if (inCallService === service) inCallService = null
        if (_calls.value.isEmpty()) {
            disconnectWatchdogJob?.cancel()
            disconnectWatchdogJob = null
            disconnectCoordinator.reset()
            releaseToneGenerator()
        }
    }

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

    private val _isInAppPillVisible = MutableStateFlow(false)
    val isInAppPillVisible: StateFlow<Boolean> = _isInAppPillVisible.asStateFlow()

    private val _isAppInForeground = MutableStateFlow(false)
    val isAppInForeground: StateFlow<Boolean> = _isAppInForeground.asStateFlow()

    private val _fakeCallOverlayState = MutableStateFlow(FakeCallOverlayState())
    val fakeCallOverlayState: StateFlow<FakeCallOverlayState> = _fakeCallOverlayState.asStateFlow()

    private val _fakeCallOverlayActions = MutableSharedFlow<FakeCallOverlayAction>(extraBufferCapacity = 8)
    val fakeCallOverlayActions: SharedFlow<FakeCallOverlayAction> = _fakeCallOverlayActions.asSharedFlow()

    fun setInAppPillVisible(visible: Boolean) {
        _isInAppPillVisible.value = visible
    }

    fun updateFakeCallOverlayState(state: FakeCallOverlayState) {
        _fakeCallOverlayState.value = state
    }

    fun dispatchFakeCallOverlayAction(action: FakeCallOverlayAction) {
        _fakeCallOverlayActions.tryEmit(action)
    }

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

    private val _heldCall = MutableStateFlow<Call?>(null)
    val heldCall: StateFlow<Call?> = _heldCall.asStateFlow()

    private val _canMergeCalls = MutableStateFlow(false)
    val canMergeCalls: StateFlow<Boolean> = _canMergeCalls.asStateFlow()

    private val _callsRevision = MutableStateFlow(0L)
    val callsRevision: StateFlow<Long> = _callsRevision.asStateFlow()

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

    private val _callerIdentitySource = MutableStateFlow(CallerIdentitySource.UNKNOWN_UNSAVED)
    val callerIdentitySource: StateFlow<CallerIdentitySource> = _callerIdentitySource.asStateFlow()

    fun setCallerName(name: String) {
        if (name.isNotBlank()) _callerName.value = name
    }

    fun updateCallerIdentitySource(source: CallerIdentitySource, allowDowngrade: Boolean = false) {
        if (allowDowngrade || source.ordinal > _callerIdentitySource.value.ordinal) {
            _callerIdentitySource.value = source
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

    private val _availableEndpoints = MutableStateFlow<List<Any>>(emptyList())
    val availableEndpoints: StateFlow<List<Any>> = _availableEndpoints.asStateFlow()

    private val _currentCallEndpoint = MutableStateFlow<Any?>(null)
    val currentCallEndpoint: StateFlow<Any?> = _currentCallEndpoint.asStateFlow()

    private var inCallServiceRef: WeakReference<InCallService>? = null

    var inCallService: InCallService?
        get() = inCallServiceRef?.get()
        set(value) {
            inCallServiceRef = value?.let(::WeakReference)
            if (value != null) {
                appContext = value.applicationContext
            } else {
                _audioState.value = null
                cachedEndpoints = emptyList()
                _availableEndpoints.value = emptyList()
                _currentCallEndpoint.value = null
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

    private val callsLock = Any()

    private fun notifyCallsChanged() {
        synchronized(callsLock) {
            val currentList = ArrayList(_calls.value)
            _calls.value = currentList
            val liveCalls = currentList.filter { it.compatState() != Call.STATE_DISCONNECTED && !disconnectCoordinator.isPreCancelled(it) }
            val snapshot = CallManagerHelper.evaluateCallsSnapshot(liveCalls, _currentCall.value)
            _heldCall.value = snapshot.heldCall
            _canMergeCalls.value = snapshot.canMergeCalls
            _isConferenceActive.value = snapshot.isConferenceActive
            _callsRevision.value = _callsRevision.value + 1L
        }
    }

    fun addCall(call: Call) {
        val added = synchronized(callsLock) {
            if (_calls.value.none { it === call }) {
                _calls.value = _calls.value + call
                true
            } else {
                false
            }
        }
        if (added) {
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
        val removed = synchronized(callsLock) {
            if (_calls.value.any { it === call }) {
                _calls.value = _calls.value.filterNot { it === call }
                true
            } else {
                false
            }
        }
        if (removed) {
            try { call.unregisterCallback(callCallback) } catch (_: Exception) {}
        }
        notifyCallsChanged()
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
            if (_waitingCall.value === call) _waitingCall.value = null
            _callState.value = call.compatState()
            _isConferenceActive.value = _calls.value.any { it.compatState() != Call.STATE_DISCONNECTED && isConference(it) } || isConference(call)
            _activeStartTimestamp.value = CallManagerHelper.resolveActiveStartTimestamp(call, _activeStartTimestamp.value)

            resolveDetailsJob?.cancel(); resolveDetailsJob = null
            resolveCnapJob?.cancel(); resolveCnapJob = null
            val ctx = appContext ?: inCallService?.applicationContext
            CallManagerCallbackHelper.applySelectedCallMetadata(
                call = call, ctx = ctx,
                onCallerNumber = { _callerNumber.value = it }, onCallerName = { _callerName.value = it },
                onCallerPhotoUri = { _callerPhotoUri.value = it }, onCallerLabel = { _callerLabel.value = it },
                onSimSlotResolved = { _currentSimSlot.value = it }, onCallerCnapName = { _callerCnapName.value = it },
                onPersistCnap = ::persistCnap, onResolveCnapAsync = ::resolveCnapAsync,
                onResolveCallerDetailsAsync = ::resolveCallerDetailsAsync,
                onIdentitySourceResolved = { updateCallerIdentitySource(it, allowDowngrade = true) }
            )
            validateWaitingCallState()
        } else {
            stopDtmf(); releaseToneGenerator()
            resolveDetailsJob?.cancel(); resolveDetailsJob = null
            resolveCnapJob?.cancel(); resolveCnapJob = null
            _callState.value = Call.STATE_DISCONNECTED
            _callerNumber.value = ""; _callerName.value = ""; _callerCnapName.value = ""
            _callerPhotoUri.value = ""; _callerLabel.value = ""
            _callerIdentitySource.value = CallerIdentitySource.UNKNOWN_UNSAVED
            _activeStartTimestamp.value = 0L
            synchronized(callsLock) {
                _isConferenceActive.value = false
                _heldCall.value = null
                _canMergeCalls.value = false
                _callsRevision.value = _callsRevision.value + 1L
            }
        }
    }

    private fun resolveCallerDetailsAsync(number: String, cnap: String) {
        val ctx = appContext ?: inCallService?.applicationContext ?: return
        resolveDetailsJob?.cancel()
        resolveDetailsJob = CallManagerHelper.resolveCallerDetailsAsync(
            scope = scope, ctx = ctx, number = number, cnap = cnap,
            onNameResolved = { _callerName.value = it },
            onPhotoResolved = { _callerPhotoUri.value = it },
            onLabelResolved = { _callerLabel.value = it },
            onIdentitySourceResolved = { updateCallerIdentitySource(it, allowDowngrade = false) }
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

    fun mergeCalls() {
        CallManagerHelper.mergeActiveOrFallbackCalls(_calls.value, _currentCall.value)
        notifyCallsChanged()
    }

    fun swapCalls(preferredHeldCall: Call? = null) = CallDisconnectOrchestrator.swapHeldAndActiveCalls(
        currentCall = _currentCall.value,
        heldCall = preferredHeldCall ?: _heldCall.value,
        allCalls = _calls.value,
        onUpdateCall = ::updateCall,
        onNotifyCallsChanged = ::notifyCallsChanged
    )

    fun splitCallFromConference(call: Call) = CallDisconnectOrchestrator.splitConferenceCall(
        call = call,
        onNotifyCallsChanged = ::notifyCallsChanged,
        onAutoSelectCurrentCall = ::autoSelectCurrentCall
    )

    fun disconnectParticipant(call: Call) = CallDisconnectOrchestrator.disconnectParticipantCall(
        call = call,
        onNotifyCallsChanged = ::notifyCallsChanged,
        onAutoSelectCurrentCall = ::autoSelectCurrentCall
    )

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
    fun updateAvailableEndpoints(endpoints: List<Any>) {
        cachedEndpoints = endpoints
        _availableEndpoints.value = endpoints
    }
    fun updateCurrentCallEndpoint(endpoint: Any?) {
        _currentCallEndpoint.value = endpoint
    }
    fun getAvailableEndpointsSnapshot(): List<Any> = cachedEndpoints

    fun routeAudio(
        targetRoute: Int,
        isUserAction: Boolean = true,
        preferredBluetoothId: String = ""
    ) {
        CallAudioRouteCoordinator.routeAudio(
            inCallService = inCallService,
            targetRoute = targetRoute,
            availableEndpoints = cachedEndpoints,
            isUserAction = isUserAction,
            preferredBluetoothId = preferredBluetoothId
        )
    }

    fun routeToEndpoint(endpoint: Any?, fallbackRoute: Int, isUserAction: Boolean = true) {
        val service = inCallService
        if (isUserAction) {
            CallAudioRouteCoordinator.noteUserRequestedRoute(fallbackRoute)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            service != null &&
            endpoint is CallEndpoint
        ) {
            if (fallbackRoute != CallAudioState.ROUTE_BLUETOOTH && isUserAction) {
                try {
                    CallAudioRouteCoordinator.clearStaleBluetoothHal(service, force = true)
                } catch (_: Exception) {}
            }
            if (CallAudioRouteCoordinator.Api34EndpointBridge.tryRequestSpecificEndpoint(service, endpoint)) {
                return
            }
        }
        routeAudio(fallbackRoute, isUserAction = isUserAction)
    }

    fun answer() = CallDisconnectOrchestrator.answerPrimaryRingingCall(
        currentCall = _currentCall.value,
        allCalls = _calls.value,
        waitingCall = _waitingCall.value,
        onUpdateCall = ::updateCall,
        onValidateWaiting = ::validateWaitingCallState
    )

    fun rejectWaitingCall() {
        try { _waitingCall.value?.reject(false, null) } catch (_: Exception) {}
        _waitingCall.value = null
    }

    fun answerWaitingCall(holdCurrent: Boolean) = CallDisconnectOrchestrator.answerWaitingCallAction(
        waitingCall = _waitingCall.value,
        currentCall = _currentCall.value,
        holdCurrent = holdCurrent,
        onUpdateCall = ::updateCall,
        onClearWaiting = { _waitingCall.value = null },
        onValidateWaiting = ::validateWaitingCallState
    )

    fun disconnect() = CallDisconnectOrchestrator.executeDisconnect(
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
            val added = synchronized(callsLock) {
                if (_calls.value.none { it === call }) {
                    _calls.value = _calls.value + call
                    true
                } else {
                    false
                }
            }
            if (added) {
                try { call.registerCallback(callCallback) } catch (_: Exception) {}
            }
        },
        onMarkDisconnectingState = { _callState.value = Call.STATE_DISCONNECTING },
        onStartWatchdog = ::startDisconnectWatchdog
    )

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
        val mask = _audioState.value?.supportedRouteMask ?: 0
        val preferBt = CallAudioRouteCoordinator.isAutoRouteBluetoothEnabled(appContext)
        val targetRoute = if (speaker) {
            CallAudioState.ROUTE_SPEAKER
        } else {
            CallAudioRouteCoordinator.resolveDefaultNonSpeakerRoute(mask, preferBluetooth = preferBt)
        }
        val preferredBtId = if (targetRoute == CallAudioState.ROUTE_BLUETOOTH) {
            CallAudioRouteCoordinator.getPreferredBluetoothId(appContext)
        } else {
            ""
        }
        routeAudio(targetRoute, isUserAction = true, preferredBluetoothId = preferredBtId)
    }

    fun setBluetooth(bluetooth: Boolean) {
        val mask = _audioState.value?.supportedRouteMask ?: 0
        val targetRoute = if (bluetooth) {
            CallAudioState.ROUTE_BLUETOOTH
        } else {
            CallAudioRouteCoordinator.resolveDefaultFallbackRoute(mask)
        }
        val preferredBtId = if (bluetooth) {
            CallAudioRouteCoordinator.getPreferredBluetoothId(appContext)
        } else {
            ""
        }
        routeAudio(targetRoute, isUserAction = true, preferredBluetoothId = preferredBtId)
    }

    fun setHold(hold: Boolean) {
        if (hold) _currentCall.value?.hold() else _currentCall.value?.unhold()
    }

    @SuppressLint("MissingPermission")
    fun silenceRinger(context: Context) {
        try { (context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager)?.silenceRinger() } catch (_: Exception) {}
        try { (inCallService as? MyInCallService)?.silence() } catch (_: Exception) {}
    }

    fun silenceWaitingToneOnly() {
        try { (inCallService as? MyInCallService)?.silenceWaitingToneOnly() } catch (_: Exception) {}
    }

    internal fun hasActiveToneGeneratorForTest(): Boolean = dtmfCoordinator.hasActiveToneGenerator()
    fun releaseToneGenerator() = dtmfCoordinator.releaseToneGenerator()
    fun playDtmf(key: Char) = dtmfCoordinator.playDtmf(key, _currentCall.value)
    fun stopDtmf() = dtmfCoordinator.stopDtmf(_currentCall.value)

    fun formatOutgoingNumberWithClir(number: String, isHideCallerId: Boolean, clirPrefix: String): String =
        OutgoingCallPlacementCoordinator.formatOutgoingNumberWithClir(number, isHideCallerId, clirPrefix, appContext)

    fun isEmergencyNumber(number: String, context: Context? = null): Boolean =
        OutgoingCallPlacementCoordinator.isEmergencyNumber(number, context ?: appContext)

    private fun resolveOutgoingIdentitySource(number: String): CallerIdentitySource {
        if (number.isBlank()) return CallerIdentitySource.UNKNOWN_UNSAVED
        val cachedContact = ContactCache.getContact(number)
        if (cachedContact != null && cachedContact.name.isNotBlank()) {
            return CallerIdentitySource.SAVED_CONTACT
        }
        val cachedCnap = ContactCache.getCnapName(number)
        if (!cachedCnap.isNullOrBlank()) {
            return CallerIdentitySource.CARRIER_ID
        }
        return CallerIdentitySource.UNKNOWN_UNSAVED
    }

    fun prepareOutgoingCall(name: String, number: String) {
        if (name.isNotBlank()) _callerName.value = name
        _callerNumber.value = number
        _callerIdentitySource.value = resolveOutgoingIdentitySource(number)
        _callState.value = Call.STATE_DIALING
        disconnectCoordinator.onOutgoingCallPlaced()
    }

    fun placeCall(
        context: Context,
        number: String,
        preferredSim: String = "Ask",
        preResolvedActiveSims: List<SimAccountInfo>? = null
    ) {
        appContext = context.applicationContext
        val numberChanged = _callerNumber.value != number
        _callerNumber.value = number
        if (numberChanged || _callerIdentitySource.value == CallerIdentitySource.UNKNOWN_UNSAVED) {
            _callerIdentitySource.value = resolveOutgoingIdentitySource(number)
        }
        _callState.value = Call.STATE_DIALING
        disconnectCoordinator.onOutgoingCallPlaced()
        OutgoingCallPlacementCoordinator.placeCall(
            context = context,
            number = number,
            preferredSim = preferredSim,
            currentCall = _currentCall.value,
            disconnectCoordinator = disconnectCoordinator,
            onSimSlotResolved = { _currentSimSlot.value = it },
            preResolvedActiveSims = preResolvedActiveSims
        )
    }

    fun rejectCallWithMessage(context: Context, number: String, textMessage: String) {
        OutgoingCallPlacementCoordinator.rejectCallWithMessage(context, number, textMessage, _currentCall.value)
    }
}