/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.DisconnectCause
import android.telecom.InCallService
import android.telecom.TelecomManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import io.github.securephoneapps.securedialer.util.CallAudioRouteCoordinator
import io.github.securephoneapps.securedialer.util.DebugLog
import io.github.securephoneapps.securedialer.util.DirectBootPrefs
import io.github.securephoneapps.securedialer.util.DynamicIslandOverlayManager
import io.github.securephoneapps.securedialer.util.FlashLightManager
import io.github.securephoneapps.securedialer.util.InCallNotificationCoordinator
import io.github.securephoneapps.securedialer.util.InCallServiceAudioCoordinator
import io.github.securephoneapps.securedialer.util.InCallServiceCallCoordinator
import io.github.securephoneapps.securedialer.util.IncomingCallPresentationDecision
import io.github.securephoneapps.securedialer.util.LocaleHelper
import io.github.securephoneapps.securedialer.util.LockScreenCallPolicy
import io.github.securephoneapps.securedialer.util.compatState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.util.Collections
import java.util.IdentityHashMap

class MyInCallService : InCallService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val nm by lazy { getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager }
    private var isScreenOffReceiverRegistered = false
    private val serviceCallbacks: MutableMap<Call, Call.Callback> =
        Collections.synchronizedMap(IdentityHashMap())
    private val blockedRejectedCalls: MutableSet<Call> =
        Collections.synchronizedSet(Collections.newSetFromMap(IdentityHashMap()))
    private val ringingPresentedCalls: MutableSet<Call> =
        Collections.synchronizedSet(Collections.newSetFromMap(IdentityHashMap()))
    private val mainHandler = Handler(Looper.getMainLooper())
    private var ringingStartedAtMs: Long = 0L
    @Volatile
    private var lastRingingPresentationDecision: IncomingCallPresentationDecision? = null

    private val audioCoordinator = InCallServiceAudioCoordinator(this, mainHandler, serviceScope)
    private val callCoordinator by lazy {
        InCallServiceCallCoordinator(this, nm, serviceScope, audioCoordinator)
    }

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                val elapsedSinceRing = android.os.SystemClock.elapsedRealtime() - ringingStartedAtMs
                val hasRingingCall = CallManager.calls.value.any { it.compatState() == Call.STATE_RINGING } ||
                    CallManager.waitingCall.value?.compatState() == Call.STATE_RINGING
                val prefs = DirectBootPrefs.getPrefs(this@MyInCallService, LockScreenCallPolicy.PREFS_NAME)
                val pocketProtection = prefs.getBoolean("is_pocket_protection_enabled", false)
                val decision = lastRingingPresentationDecision
                val isNotificationMode = decision != null && !decision.launchFullScreenUi
                if (shouldSilenceRingerOnScreenOff(
                        hasRingingCall = hasRingingCall,
                        elapsedSinceRingMs = elapsedSinceRing,
                        pocketProtectionEnabled = pocketProtection,
                        isInCallUiVisible = CallManager.isInCallUiVisible.value,
                        isNotificationDisplayMode = isNotificationMode
                    )
                ) {
                    silence()
                }
            }
        }
    }

    private fun registerScreenOffReceiver() {
        if (!isScreenOffReceiverRegistered) {
            try {
                ContextCompat.registerReceiver(
                    this,
                    screenOffReceiver,
                    IntentFilter(Intent.ACTION_SCREEN_OFF),
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                isScreenOffReceiverRegistered = true
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed to register screen-off receiver", e)
            }
        }
    }

    private fun unregisterScreenOffReceiver() {
        if (isScreenOffReceiverRegistered) {
            try {
                unregisterReceiver(screenOffReceiver)
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed to unregister screen-off receiver", e)
            }
            isScreenOffReceiverRegistered = false
        }
    }

    @Synchronized
    fun silence() {
        audioCoordinator.stopRinging()
        FlashLightManager.stopFlashing(this)
        unregisterScreenOffReceiver()
        lastRingingPresentationDecision = null
    }

    @Synchronized
    internal fun silenceWaitingToneOnly() {
        audioCoordinator.stopCallWaitingTone()
    }

    override fun onSilenceRinger() {
        super.onSilenceRinger()
        silence()
    }

    internal fun refreshActiveCallNotificationIfLive() {
        val liveCall = CallManager.currentCall.value?.takeIf { it.compatState() != Call.STATE_DISCONNECTED }
            ?: CallManager.calls.value.firstOrNull { it.compatState() != Call.STATE_DISCONNECTED }
        if (liveCall != null && !CallManager.isDisconnectRequested(liveCall)) {
            showActiveCallNotification(liveCall)
        }
    }

    internal fun refreshIncomingNotificationIfRinging() {
        val waiting = CallManager.waitingCall.value?.takeIf { it.compatState() == Call.STATE_RINGING }
        if (waiting != null) {
            showIncomingCallNotification(
                call = waiting,
                isCallWaiting = true,
                decision = IncomingCallPresentationDecision(false, false, false, false)
            )
            return
        }
        val ringingCall = CallManager.currentCall.value?.takeIf { it.compatState() == Call.STATE_RINGING }
            ?: CallManager.calls.value.firstOrNull { it.compatState() == Call.STATE_RINGING }
            ?: return
        if (CallManager.isDisconnectRequested(ringingCall) || blockedRejectedCalls.contains(ringingCall)) return
        val decision = lastRingingPresentationDecision ?: run {
            val pm = getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
            val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            LockScreenCallPolicy.resolveIncomingCallPresentation(
                context = this,
                isScreenInteractive = pm?.isInteractive ?: true,
                isKeyguardLocked = km?.isKeyguardLocked ?: false
            )
        }
        showIncomingCallNotification(ringingCall, isCallWaiting = false, decision = decision)
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.applyLocale(newBase))
    }

    override fun onCreate() {
        super.onCreate()
        InCallNotificationCoordinator.initNotificationChannels(this, nm)
        try {
            io.github.securephoneapps.securedialer.data.AppDatabase.warmUpAsync(applicationContext)
        } catch (t: Throwable) {
            DebugLog.w(TAG, "AppDatabase warmUpAsync failed", t)
        }
    }

    override fun onDestroy() {
        tearDownServiceBindings()
        nm.cancel(NOTIFICATION_ID_INCOMING)
        nm.cancel(NOTIFICATION_ID_ACTIVE)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        CallManager.releaseToneGenerator()
        tearDownServiceBindings()
        return super.onUnbind(intent)
    }

    private fun tearDownServiceBindings() {
        unregisterScreenOffReceiver()
        val callbacksToUnregister = synchronized(serviceCallbacks) {
            serviceCallbacks.entries.map { it.key to it.value }.also { serviceCallbacks.clear() }
        }
        for ((trackedCall, callback) in callbacksToUnregister) {
            try {
                trackedCall.unregisterCallback(callback)
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed to unregister call callback during teardown", e)
            }
        }
        audioCoordinator.unregisterActiveCallAudioMonitors()
        audioCoordinator.stopRinging()
        audioCoordinator.stopCallWaitingTone()
        audioCoordinator.releaseAllWakeLocks()
        callCoordinator.stopInCallForeground()
        DynamicIslandOverlayManager.stopCallMonitoring()
        FlashLightManager.stopFlashing(this)
        audioCoordinator.clearAudioRouteAndEndpointCaches()
        CallManager.onInCallServiceUnbound(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        callCoordinator.handleStartAction(
            action = intent?.action,
            showActiveNotification = ::showActiveCallNotification
        )
        return START_STICKY
    }

    private fun isIncomingInitializingCall(call: Call): Boolean {
        val state = call.compatState()
        if (state != Call.STATE_NEW && state != Call.STATE_SELECT_PHONE_ACCOUNT) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                if (call.details?.callDirection == Call.Details.DIRECTION_INCOMING) return true
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed to read callDirection", e)
            }
        }
        return false
    }

    private fun isLiveNotificationState(state: Int): Boolean = when (state) {
        Call.STATE_ACTIVE,
        Call.STATE_DIALING,
        Call.STATE_CONNECTING,
        Call.STATE_NEW,
        Call.STATE_SELECT_PHONE_ACCOUNT,
        Call.STATE_HOLDING -> true
        else -> false
    }

    private fun isKeyguardActiveCallState(state: Int): Boolean = when (state) {
        Call.STATE_ACTIVE,
        Call.STATE_DIALING,
        Call.STATE_CONNECTING,
        Call.STATE_HOLDING -> true
        else -> false
    }

    private fun isAutoBluetoothRoutableState(state: Int): Boolean = when (state) {
        Call.STATE_DIALING,
        Call.STATE_CONNECTING,
        Call.STATE_ACTIVE -> true
        else -> false
    }

    private fun initiateIncomingOrPresent(call: Call) {
        if (call.compatState() == Call.STATE_DISCONNECTED ||
            blockedRejectedCalls.contains(call) ||
            CallManager.isPreCancelledCall(call) ||
            CallManager.isDisconnectRequested(call)
        ) {
            return
        }
        if (!ringingPresentedCalls.add(call)) return

        val num = call.details?.handle?.schemeSpecificPart ?: ""
        val presentation = call.details?.handlePresentation ?: TelecomManager.PRESENTATION_ALLOWED
        val isEmergency = num.isNotEmpty() && CallManager.isEmergencyNumber(num, this)

        if (!isEmergency) {
            callCoordinator.screenIncomingCallAndPresent(
                call = call,
                num = num,
                presentation = presentation,
                blockedRejectedCalls = blockedRejectedCalls,
                onPresentAllowed = ::presentAllowedCall
            )
        } else {
            presentAllowedCall(call, num)
        }
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        try {
            CallManager.inCallService = this
            CallManager.addCall(call)

            val wasAutoCancelled = CallManager.isPreCancelledCall(call) || CallManager.isDisconnectRequested(call)

            val callback = object : Call.Callback() {
                private var wasRinging = (call.compatState() == Call.STATE_RINGING)

                override fun onStateChanged(c: Call, state: Int) {
                    super.onStateChanged(c, state)
                    try {
                        if (state == Call.STATE_RINGING) wasRinging = true
                        if (blockedRejectedCalls.contains(c) && state != Call.STATE_DISCONNECTED) return
                        if (CallManager.isPreCancelledCall(c) && state != Call.STATE_DISCONNECTED) return

                        if (state == Call.STATE_RINGING) {
                            initiateIncomingOrPresent(c)
                        }

                        if (state == Call.STATE_ACTIVE || state == Call.STATE_DISCONNECTING || state == Call.STATE_DISCONNECTED) {
                            unregisterScreenOffReceiver()
                            audioCoordinator.stopRinging()
                            nm.cancel(NOTIFICATION_ID_INCOMING)
                            FlashLightManager.stopFlashing(this@MyInCallService)
                        }

                        val skipIncomingPreRing = (state == Call.STATE_NEW || state == Call.STATE_SELECT_PHONE_ACCOUNT) &&
                            isIncomingInitializingCall(c)
                        if (isLiveNotificationState(state) && !skipIncomingPreRing && !CallManager.isDisconnectRequested(c)) {
                            audioCoordinator.stopRinging()
                            audioCoordinator.stopCallWaitingTone()
                            if (CallManager.waitingCall.value === c) {
                                CallManager.updateWaitingCall(null)
                            }
                            showActiveCallNotification(c)
                        }
                        if (isAutoBluetoothRoutableState(state) && !CallManager.isDisconnectRequested(c)) {
                            audioCoordinator.maybeAutoRouteToBluetoothIfReady()
                        }

                        if (state == Call.STATE_DISCONNECTED) {
                            audioCoordinator.stopRinging()
                            val wasBlocked = blockedRejectedCalls.remove(c)
                            ringingPresentedCalls.remove(c)
                            val remaining = CallManager.calls.value.filter { it !== c && it.compatState() != Call.STATE_DISCONNECTED }
                            if (remaining.isEmpty()) {
                                audioCoordinator.releaseAllWakeLocks()
                                callCoordinator.stopInCallForeground()
                                nm.cancel(NOTIFICATION_ID_ACTIVE)
                            }
                            if (wasRinging && !wasBlocked && !CallManager.isPreCancelledCall(c)) {
                                val cause = c.details?.disconnectCause?.code
                                if (cause != DisconnectCause.REJECTED && cause != DisconnectCause.LOCAL) {
                                    val callerNum = c.details?.handle?.schemeSpecificPart ?: ""
                                    val resolvedName = InCallNotificationCoordinator.resolveCallerDisplayName(this@MyInCallService, c, callerNum)
                                    callCoordinator.scheduleMissedCallFallbackIfNeeded(c, callerNum, resolvedName)
                                }
                            }
                            if (CallManager.waitingCall.value === c) {
                                CallManager.updateWaitingCall(null)
                            }
                            serviceCallbacks.remove(c)
                            try {
                                c.unregisterCallback(this)
                            } catch (e: Exception) {
                                DebugLog.w(TAG, "Failed to unregister callback on disconnect", e)
                            }
                        }

                        if (state == Call.STATE_ACTIVE) wasRinging = false
                    } catch (e: Exception) {
                        DebugLog.w(TAG, "Error handling onStateChanged", e)
                    }
                }

                override fun onDetailsChanged(c: Call, details: Call.Details) {
                    super.onDetailsChanged(c, details)
                    try {
                        if (c.compatState() == Call.STATE_RINGING &&
                            !blockedRejectedCalls.contains(c) &&
                            !CallManager.isPreCancelledCall(c)
                        ) {
                            audioCoordinator.refreshRingingForCallDetailsIfNeeded(c)
                        }
                    } catch (e: Exception) {
                        DebugLog.w(TAG, "Error handling onDetailsChanged", e)
                    }
                }
            }
            val previousCallback = serviceCallbacks.put(call, callback)
            if (previousCallback != null) {
                try {
                    call.unregisterCallback(previousCallback)
                } catch (e: Exception) {
                    DebugLog.w(TAG, "Failed to unregister previous callback on call re-add", e)
                }
            }
            call.registerCallback(callback)

            if (wasAutoCancelled) return

            val num = call.details?.handle?.schemeSpecificPart ?: ""
            if (call.compatState() == Call.STATE_RINGING) {
                initiateIncomingOrPresent(call)
            } else if (!isIncomingInitializingCall(call)) {
                presentAllowedCall(call, num)
            }
        } catch (e: Exception) {
            DebugLog.w(TAG, "Error handling onCallAdded", e)
        }
    }

    private fun presentAllowedCall(call: Call, num: String) {
        try {
            if (call.compatState() == Call.STATE_DISCONNECTED || blockedRejectedCalls.contains(call)) return
            audioCoordinator.acquireCpuWakeLock()
            audioCoordinator.registerActiveCallAudioMonitors()
            val resolvedName = InCallNotificationCoordinator.resolveCallerDisplayName(this, call, num)
            if (resolvedName.isNotBlank() && resolvedName != num && resolvedName != "Unknown") {
                CallManager.setCallerName(resolvedName)
            }
            DynamicIslandOverlayManager.startCallMonitoring(this)
            InCallNotificationCoordinator.persistCnapIfPresent(applicationContext, serviceScope, call)
            handleCallState(call)
        } catch (e: Exception) {
            DebugLog.w(TAG, "Error in presentAllowedCall", e)
        }
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        try {
            blockedRejectedCalls.remove(call)
            ringingPresentedCalls.remove(call)
            audioCoordinator.stopRinging()
            serviceCallbacks.remove(call)?.let { cb ->
                try {
                    call.unregisterCallback(cb)
                } catch (e: Exception) {
                    DebugLog.w(TAG, "Failed to unregister callback on call removed", e)
                }
            }
            CallManager.removeCall(call)
            FlashLightManager.stopFlashing(this)
            nm.cancel(NOTIFICATION_ID_INCOMING)

            val remainingActiveCalls = CallManager.calls.value.filter { it.compatState() != Call.STATE_DISCONNECTED }
            if (remainingActiveCalls.isEmpty()) {
                audioCoordinator.unregisterActiveCallAudioMonitors()
                CallAudioRouteCoordinator.clearStaleBluetoothHal(this)
                CallAudioRouteCoordinator.clearUserIntent()
                audioCoordinator.clearAudioRouteAndEndpointCaches()
                audioCoordinator.releaseAllWakeLocks()
                callCoordinator.stopInCallForeground()
                DynamicIslandOverlayManager.stopCallMonitoring()
                nm.cancel(NOTIFICATION_ID_ACTIVE)
            } else {
                val nextCall = remainingActiveCalls.firstOrNull()
                if (nextCall != null && !CallManager.isPreCancelledCall(nextCall)) {
                    showActiveCallNotification(nextCall)
                } else {
                    nm.cancel(NOTIFICATION_ID_ACTIVE)
                }
            }
        } catch (e: Exception) {
            DebugLog.w(TAG, "Error handling onCallRemoved", e)
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    override fun onAvailableCallEndpointsChanged(availableEndpoints: MutableList<CallEndpoint>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        super.onAvailableCallEndpointsChanged(availableEndpoints)
        audioCoordinator.onAvailableCallEndpointsChanged(availableEndpoints)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    override fun onCallEndpointChanged(callEndpoint: CallEndpoint) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        super.onCallEndpointChanged(callEndpoint)
        audioCoordinator.onCallEndpointChanged(
            callEndpoint = callEndpoint,
            onShowActiveNotification = ::showActiveCallNotification,
            onCancelActiveNotification = { nm.cancel(NOTIFICATION_ID_ACTIVE) }
        )
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    override fun onMuteStateChanged(isMuted: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        super.onMuteStateChanged(isMuted)
        audioCoordinator.onMuteStateChanged(
            isMuted = isMuted,
            onShowActiveNotification = ::showActiveCallNotification,
            onCancelActiveNotification = { nm.cancel(NOTIFICATION_ID_ACTIVE) }
        )
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        super.onCallAudioStateChanged(audioState)
        audioCoordinator.processUpdatedCallAudioState(
            audioState = audioState,
            onShowActiveNotification = ::showActiveCallNotification,
            onCancelActiveNotification = { nm.cancel(NOTIFICATION_ID_ACTIVE) }
        )
    }

    private fun handleCallState(call: Call) {
        val state = call.compatState()
        when (state) {
            Call.STATE_RINGING -> {
                callCoordinator.handleRingingState(
                    call = call,
                    blockedRejectedCalls = blockedRejectedCalls,
                    registerScreenOff = ::registerScreenOffReceiver,
                    unregisterScreenOff = ::unregisterScreenOffReceiver,
                    onRingingStarted = { ringingStartedAtMs = it },
                    onPresentationDecisionResolved = { lastRingingPresentationDecision = it },
                    showIncomingNotification = ::showIncomingCallNotification
                )
            }
            Call.STATE_ACTIVE,
            Call.STATE_DIALING,
            Call.STATE_CONNECTING,
            Call.STATE_NEW,
            Call.STATE_SELECT_PHONE_ACCOUNT,
            Call.STATE_HOLDING -> {
                unregisterScreenOffReceiver()
                lastRingingPresentationDecision = null
                audioCoordinator.stopRinging()
                audioCoordinator.stopCallWaitingTone()
                if (CallManager.waitingCall.value === call) {
                    CallManager.updateWaitingCall(null)
                }
                FlashLightManager.stopFlashing(this)
                if (!CallManager.isDisconnectRequested(call)) {
                    showActiveCallNotification(call)
                    if (isAutoBluetoothRoutableState(state)) {
                        audioCoordinator.maybeAutoRouteToBluetoothIfReady()
                    }
                    if (isKeyguardActiveCallState(state)) {
                        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                        if (km?.isKeyguardLocked == true) {
                            callCoordinator.launchCallScreen(answerOnLaunch = false)
                        }
                    }
                }
            }
            Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED -> {
                unregisterScreenOffReceiver()
                lastRingingPresentationDecision = null
                audioCoordinator.stopRinging()
                audioCoordinator.stopCallWaitingTone()
                FlashLightManager.stopFlashing(this)
                nm.cancel(NOTIFICATION_ID_INCOMING)
            }
        }
    }

    private fun showIncomingCallNotification(
        call: Call,
        isCallWaiting: Boolean = false,
        decision: IncomingCallPresentationDecision = IncomingCallPresentationDecision(false, false, false, false)
    ): Boolean {
        return InCallNotificationCoordinator.showIncomingCallNotification(
            service = this,
            nm = nm,
            call = call,
            isCallWaiting = isCallWaiting,
            decision = decision
        )
    }

    private fun showActiveCallNotification(call: Call) {
        if (call.compatState() == Call.STATE_DISCONNECTED || CallManager.calls.value.none { it === call && it.compatState() != Call.STATE_DISCONNECTED }) {
            nm.cancel(NOTIFICATION_ID_ACTIVE)
            return
        }
        val notification = InCallNotificationCoordinator.buildActiveCallNotification(this, call)
        callCoordinator.startInCallForeground(notification)
    }

    companion object {
        private const val TAG = "MyInCallService"
        const val CHANNEL_INCOMING = "incoming_call_channel_v4"
        const val CHANNEL_INCOMING_SHADE = "incoming_call_shade_channel_v2"
        const val CHANNEL_ACTIVE = "active_call_channel"
        const val CHANNEL_MISSED = "missed_call_channel"

        const val NOTIFICATION_ID_INCOMING = 1
        const val NOTIFICATION_ID_MISSED = 2
        const val NOTIFICATION_ID_ACTIVE = 3

        const val ACTION_HANG_UP = "io.github.securephoneapps.securedialer.ACTION_HANG_UP"
        const val ACTION_ANSWER = "io.github.securephoneapps.securedialer.ACTION_ANSWER"
        const val ACTION_DECLINE = "io.github.securephoneapps.securedialer.ACTION_DECLINE"
        const val ACTION_DECLINE_WAITING = "io.github.securephoneapps.securedialer.ACTION_DECLINE_WAITING"
        const val ACTION_ANSWER_WAITING = "io.github.securephoneapps.securedialer.ACTION_ANSWER_WAITING"
        const val ACTION_TOGGLE_SPEAKER = "io.github.securephoneapps.securedialer.ACTION_TOGGLE_SPEAKER"
        const val ACTION_TOGGLE_MUTE = "io.github.securephoneapps.securedialer.ACTION_TOGGLE_MUTE"
        const val ACTION_INCOMING_CALL = "io.github.securephoneapps.securedialer.INCOMING_CALL"

        const val EXTRA_SHOW_CALL = "SHOW_CALL_SCREEN"
        const val EXTRA_ANSWER = "ANSWER_ON_LAUNCH"
        const val EXTRA_ANSWER_WAITING = "ANSWER_WAITING_ON_LAUNCH"

        internal fun shouldSilenceRingerOnScreenOff(
            hasRingingCall: Boolean,
            elapsedSinceRingMs: Long,
            pocketProtectionEnabled: Boolean,
            isInCallUiVisible: Boolean,
            isNotificationDisplayMode: Boolean
        ): Boolean {
            if (!hasRingingCall || elapsedSinceRingMs < 1500L) return false
            if (isNotificationDisplayMode) return true
            return !pocketProtectionEnabled || isInCallUiVisible
        }
    }
}