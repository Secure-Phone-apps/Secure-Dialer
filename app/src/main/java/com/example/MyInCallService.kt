/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.DisconnectCause
import android.telecom.InCallService
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import com.example.data.AppDatabase
import com.example.model.CallRecording
import com.example.util.BlockedNumberContractManager
import com.example.util.CallAudioHelper
import com.example.util.CallAudioRecorder
import com.example.util.CallAudioRouteCoordinator
import com.example.util.DynamicIslandOverlayManager
import com.example.util.FlashLightManager
import com.example.util.InCallNotificationCoordinator
import com.example.util.IncomingCallPresentationDecision
import com.example.util.LockScreenCallPolicy
import com.example.util.PhoneFormatHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Collections
import java.util.IdentityHashMap

class MyInCallService : InCallService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val nm by lazy { getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager }
    private var isForegroundServiceRunning = false
    private var isScreenOffReceiverRegistered = false
    private val serviceCallbacks = IdentityHashMap<Call, Call.Callback>()
    private val blockedRejectedCalls: MutableSet<Call> =
        Collections.synchronizedSet(Collections.newSetFromMap(IdentityHashMap()))
    private val mainHandler = Handler(Looper.getMainLooper())
    private var ringingStartedAtMs: Long = 0L
    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                val elapsedSinceRing = android.os.SystemClock.elapsedRealtime() - ringingStartedAtMs
                val hasRingingCall = CallManager.calls.value.any { it.state == Call.STATE_RINGING } ||
                    CallManager.waitingCall.value?.state == Call.STATE_RINGING
                val prefs = com.example.util.DirectBootPrefs.getPrefs(this@MyInCallService, LockScreenCallPolicy.PREFS_NAME)
                val pocketProtection = prefs.getBoolean("is_pocket_protection_enabled", false)
                if (hasRingingCall && elapsedSinceRing >= 1500L && !(pocketProtection && !CallManager.isInCallUiVisible.value)) {
                    silence()
                }
            }
        }
    }
    private val audioCoordinator = com.example.util.InCallServiceAudioCoordinator(this, mainHandler, serviceScope)

    private fun registerActiveCallAudioMonitors() {
        audioCoordinator.registerActiveCallAudioMonitors()
    }

    private fun unregisterActiveCallAudioMonitors() {
        audioCoordinator.unregisterActiveCallAudioMonitors()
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
            } catch (_: Exception) {}
        }
    }

    private fun unregisterScreenOffReceiver() {
        if (isScreenOffReceiverRegistered) {
            try {
                unregisterReceiver(screenOffReceiver)
            } catch (_: Exception) {}
            isScreenOffReceiverRegistered = false
        }
    }

    @Synchronized
    private fun playCallWaitingTone() {
        audioCoordinator.playCallWaitingTone()
    }

    @Synchronized
    private fun stopCallWaitingTone() {
        audioCoordinator.stopCallWaitingTone()
    }

    @Synchronized
    private fun startRinging() {
        audioCoordinator.startRinging()
    }

    @Synchronized
    fun silence() {
        stopRinging()
        FlashLightManager.stopFlashing(this)
        unregisterScreenOffReceiver()
    }

    @Synchronized
    internal fun silenceWaitingToneOnly() {
        stopCallWaitingTone()
    }

    override fun onSilenceRinger() {
        super.onSilenceRinger()
        silence()
    }

    @Synchronized
    private fun stopRinging() {
        audioCoordinator.stopRinging()
    }

    @Synchronized
    private fun acquireScreenWakeLock() {
        audioCoordinator.acquireScreenWakeLock()
    }

    @Synchronized
    private fun acquireCpuWakeLock() {
        audioCoordinator.acquireCpuWakeLock()
    }

    @Synchronized
    private fun releaseAllWakeLocks() {
        audioCoordinator.releaseAllWakeLocks()
    }

    @Synchronized
    private fun startInCallForeground(
        notification: Notification,
        requireMicrophone: Boolean = CallAudioRecorder.isRecording.value
    ) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val isRecording = requireMicrophone || CallAudioRecorder.isRecording.value
                val hasMicPermission = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                val fgsType = if (isRecording && hasMicPermission) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
                }
                try {
                    startForeground(NOTIFICATION_ID_ACTIVE, notification, fgsType)
                } catch (_: SecurityException) {
                    startForeground(
                        NOTIFICATION_ID_ACTIVE,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
                    )
                }
            } else {
                startForeground(NOTIFICATION_ID_ACTIVE, notification)
            }
            isForegroundServiceRunning = true
        } catch (_: Exception) {
            nm.notify(NOTIFICATION_ID_ACTIVE, notification)
        }
    }

    @Synchronized
    internal fun elevateForegroundForMicrophone(): Boolean {
        val liveCall = CallManager.currentCall.value?.takeIf { it.state != Call.STATE_DISCONNECTED }
            ?: CallManager.calls.value.firstOrNull { it.state != Call.STATE_DISCONNECTED }
            ?: return false
        val notification = InCallNotificationCoordinator.buildActiveCallNotification(
            service = this,
            call = liveCall,
            recordingOverride = true
        )
        startInCallForeground(notification, requireMicrophone = true)
        return true
    }

    internal fun refreshActiveCallNotificationIfLive() {
        val liveCall = CallManager.currentCall.value?.takeIf { it.state != Call.STATE_DISCONNECTED }
            ?: CallManager.calls.value.firstOrNull { it.state != Call.STATE_DISCONNECTED }
        if (liveCall != null && !CallManager.isDisconnectRequested(liveCall)) {
            showActiveCallNotification(liveCall)
        }
    }

    @Synchronized
    private fun stopInCallForeground() {
        try {
            if (isForegroundServiceRunning) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } else {
                    @Suppress("DEPRECATION")
                    stopForeground(true)
                }
                isForegroundServiceRunning = false
            }
        } catch (_: Exception) {}
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(com.example.util.LocaleHelper.applyLocale(newBase))
    }

    override fun onCreate() {
        super.onCreate()
        initNotificationChannels()
    }

    override fun onDestroy() {
        unregisterScreenOffReceiver()
        unregisterActiveCallAudioMonitors()
        stopRinging()
        stopCallWaitingTone()
        releaseAllWakeLocks()
        stopInCallForeground()
        DynamicIslandOverlayManager.stopCallMonitoring()
        FlashLightManager.stopFlashing(this)
        cachedApi34Endpoints.clear()
        cachedApi34CurrentEndpoint = null
        cachedApi34Muted = null
        nm.cancel(NOTIFICATION_ID_INCOMING)
        nm.cancel(NOTIFICATION_ID_ACTIVE)
        CallManager.onInCallServiceUnbound(this)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        unregisterScreenOffReceiver()
        unregisterActiveCallAudioMonitors()
        stopRinging()
        stopCallWaitingTone()
        CallManager.releaseToneGenerator()
        releaseAllWakeLocks()
        stopInCallForeground()
        DynamicIslandOverlayManager.stopCallMonitoring()
        FlashLightManager.stopFlashing(this)
        cachedApi34Endpoints.clear()
        cachedApi34CurrentEndpoint = null
        cachedApi34Muted = null
        CallManager.onInCallServiceUnbound(this)
        return super.onUnbind(intent)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HANG_UP, ACTION_DECLINE -> {
                stopRinging()
                FlashLightManager.stopFlashing(this)
                nm.cancel(NOTIFICATION_ID_INCOMING)
                CallManager.disconnect()

                val hasPendingTelecomCalls = try {
                    calls.any { it.state != Call.STATE_DISCONNECTED } ||
                        CallManager.calls.value.any { it.state != Call.STATE_DISCONNECTED }
                } catch (_: Exception) {
                    CallManager.calls.value.any { it.state != Call.STATE_DISCONNECTED }
                }

                if (!hasPendingTelecomCalls) {
                    releaseAllWakeLocks()
                    stopInCallForeground()
                    nm.cancel(NOTIFICATION_ID_ACTIVE)
                } else {
                    serviceScope.launch {
                        delay(6000)
                        val stillAlive = try {
                            calls.any { it.state != Call.STATE_DISCONNECTED }
                        } catch (_: Exception) {
                            false
                        }
                        if (!stillAlive) {
                            releaseAllWakeLocks()
                            stopInCallForeground()
                            nm.cancel(NOTIFICATION_ID_ACTIVE)
                        }
                    }
                }
            }
            ACTION_DECLINE_WAITING -> {
                stopCallWaitingTone()
                CallManager.rejectWaitingCall()
                nm.cancel(NOTIFICATION_ID_INCOMING)
            }
            ACTION_ANSWER_WAITING -> {
                stopCallWaitingTone()
                nm.cancel(NOTIFICATION_ID_INCOMING)
                if (LockScreenCallPolicy.shouldPromptUnlockBeforeAnswering(this)) {
                    launchCallScreen(answerOnLaunch = false, answerWaitingOnLaunch = true)
                } else {
                    CallManager.answerWaitingCall(holdCurrent = true)
                    launchCallScreen(answerOnLaunch = false)
                }
            }
            ACTION_ANSWER -> {
                stopRinging()
                if (LockScreenCallPolicy.shouldPromptUnlockBeforeAnswering(this)) {
                    launchCallScreen(answerOnLaunch = true)
                } else {
                    CallManager.answer()
                    launchCallScreen(answerOnLaunch = false)
                }
            }
            ACTION_TOGGLE_MUTE -> {
                val isMuted = CallManager.audioState.value?.isMuted ?: false
                CallManager.setMuted(!isMuted)
                val activeCall = CallManager.currentCall.value
                if (activeCall != null && activeCall.state in listOf(Call.STATE_ACTIVE, Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_HOLDING)) {
                    showActiveCallNotification(activeCall)
                } else {
                    nm.cancel(NOTIFICATION_ID_ACTIVE)
                }
            }
            ACTION_TOGGLE_SPEAKER -> {
                val isSpeaker = (CallManager.audioState.value?.route ?: CallAudioState.ROUTE_EARPIECE) == CallAudioState.ROUTE_SPEAKER
                CallManager.setSpeaker(!isSpeaker)
                val activeCall = CallManager.currentCall.value
                if (activeCall != null && activeCall.state in listOf(Call.STATE_ACTIVE, Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_HOLDING)) {
                    showActiveCallNotification(activeCall)
                } else {
                    nm.cancel(NOTIFICATION_ID_ACTIVE)
                }
            }
            ACTION_TOGGLE_RECORD -> toggleCallRecordingFromNotification()
        }
        return START_STICKY
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        CallManager.inCallService = this
        CallManager.addCall(call)

        val wasAutoCancelled = CallManager.isPreCancelledCall(call) || CallManager.isDisconnectRequested(call)

        val callback = object : Call.Callback() {
            private var wasRinging = (call.state == Call.STATE_RINGING)

            override fun onStateChanged(c: Call, state: Int) {
                super.onStateChanged(c, state)
                if (state == Call.STATE_RINGING) wasRinging = true

                if (blockedRejectedCalls.contains(c) && state != Call.STATE_DISCONNECTED) {
                    return
                }

                if (CallManager.isPreCancelledCall(c) && state != Call.STATE_DISCONNECTED) {
                    return
                }

                if (state == Call.STATE_ACTIVE || state == Call.STATE_DISCONNECTING || state == Call.STATE_DISCONNECTED) {
                    unregisterScreenOffReceiver()
                    stopRinging()
                    nm.cancel(NOTIFICATION_ID_INCOMING)
                    FlashLightManager.stopFlashing(this@MyInCallService)
                }

                if (state in listOf(
                        Call.STATE_ACTIVE,
                        Call.STATE_DIALING,
                        Call.STATE_CONNECTING,
                        Call.STATE_NEW,
                        Call.STATE_SELECT_PHONE_ACCOUNT,
                        Call.STATE_HOLDING
                    ) && !CallManager.isDisconnectRequested(c)
                ) {
                    stopRinging()
                    stopCallWaitingTone()
                    if (CallManager.waitingCall.value === c) {
                        CallManager.updateWaitingCall(null)
                    }
                    showActiveCallNotification(c)
                }

                if (state == Call.STATE_DISCONNECTED) {
                    stopRinging()
                    val wasBlocked = blockedRejectedCalls.remove(c)
                    val remaining = CallManager.calls.value.filter { it !== c && it.state != Call.STATE_DISCONNECTED }
                    if (remaining.isEmpty()) {
                        releaseAllWakeLocks()
                        stopInCallForeground()
                        nm.cancel(NOTIFICATION_ID_ACTIVE)
                    }
                    if (wasRinging && !wasBlocked && !CallManager.isPreCancelledCall(c)) {
                        val cause = c.details?.disconnectCause?.code
                        if (cause != DisconnectCause.REJECTED && cause != DisconnectCause.LOCAL) {
                            val disconnectedAtMs = System.currentTimeMillis()
                            val callerNum = c.details?.handle?.schemeSpecificPart ?: ""
                            val resolvedName = resolveCallerDisplayName(c, callerNum)
                            serviceScope.launch {
                                delay(450L)
                                val prefs = com.example.util.DirectBootPrefs.getPrefs(applicationContext, "dialer_prefs")
                                val lastTelecomBroadcastMs = prefs.getLong(
                                    com.example.util.MissedCallNotificationReceiver.PREF_LAST_TELECOM_MISSED_BROADCAST_MS,
                                    0L
                                )
                                if (lastTelecomBroadcastMs < disconnectedAtMs - 500L) {
                                    com.example.util.MissedCallNotificationReceiver.postMissedCallNotification(
                                        context = applicationContext,
                                        nm = nm,
                                        count = 1,
                                        rawNumber = callerNum,
                                        displayName = resolvedName
                                    )
                                }
                            }
                        }
                    }
                    if (CallManager.waitingCall.value === c) {
                        CallManager.updateWaitingCall(null)
                    }
                    serviceCallbacks.remove(c)
                    try { c.unregisterCallback(this) } catch (_: Exception) {}
                }

                if (state == Call.STATE_ACTIVE) wasRinging = false
            }
        }
        serviceCallbacks[call] = callback
        call.registerCallback(callback)

        if (wasAutoCancelled) {
            return
        }

        val num = call.details?.handle?.schemeSpecificPart ?: ""
        val presentation = call.details?.handlePresentation ?: TelecomManager.PRESENTATION_ALLOWED
        val isEmergency = num.isNotEmpty() && CallManager.isEmergencyNumber(num, this)

        if (call.state == Call.STATE_RINGING && !isEmergency) {
            // Pre-presentation blocklist + offline spam screening fallback across Android 9-17 and all OEMs
            serviceScope.launch {
                val shouldBlock = try {
                    withTimeoutOrNull(350L) {
                        AppDatabase.retryOpenOnTransientRecoveryIfUnlocked(applicationContext)
                        val dao = AppDatabase.getDatabase(applicationContext).dialerDao()
                        BlockedNumberContractManager.shouldBlockIncomingCall(
                            context = applicationContext,
                            number = num,
                            dao = dao,
                            presentation = presentation
                        )
                    } ?: false
                } catch (_: Exception) {
                    false
                }

                withContext(Dispatchers.Main) {
                    if (call.state == Call.STATE_DISCONNECTED || CallManager.isPreCancelledCall(call)) {
                        return@withContext
                    }
                    if (shouldBlock) {
                        blockedRejectedCalls.add(call)
                        stopRinging()
                        FlashLightManager.stopFlashing(this@MyInCallService)
                        nm.cancel(NOTIFICATION_ID_INCOMING)
                        try {
                            call.reject(false, null)
                        } catch (_: Exception) {
                            try { call.disconnect() } catch (_: Exception) {}
                        }
                        return@withContext
                    }
                    presentAllowedCall(call, num)
                }
            }
        } else {
            presentAllowedCall(call, num)
        }
    }

    private fun presentAllowedCall(call: Call, num: String) {
        if (call.state == Call.STATE_DISCONNECTED || blockedRejectedCalls.contains(call)) return
        acquireCpuWakeLock()
        registerActiveCallAudioMonitors()
        val resolvedName = resolveCallerDisplayName(call, num)
        if (resolvedName.isNotBlank() && resolvedName != num && resolvedName != "Unknown") {
            CallManager.setCallerName(resolvedName)
        }
        DynamicIslandOverlayManager.startCallMonitoring(this)
        persistCnapIfPresent(call)
        handleCallState(call)
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        blockedRejectedCalls.remove(call)
        stopRinging()
        serviceCallbacks.remove(call)?.let { cb ->
            try { call.unregisterCallback(cb) } catch (_: Exception) {}
        }
        CallManager.removeCall(call)
        FlashLightManager.stopFlashing(this)
        nm.cancel(NOTIFICATION_ID_INCOMING)

        val remainingActiveCalls = CallManager.calls.value.filter { it.state != Call.STATE_DISCONNECTED }
        if (remainingActiveCalls.isEmpty()) {
            unregisterActiveCallAudioMonitors()
            CallAudioRouteCoordinator.clearStaleBluetoothHal(this)
            CallAudioRouteCoordinator.clearUserIntent()
            lastAudioRoute = CallAudioState.ROUTE_EARPIECE
            cachedApi34Endpoints.clear()
            cachedApi34CurrentEndpoint = null
            cachedApi34Muted = null
            releaseAllWakeLocks()
            stopInCallForeground()
            DynamicIslandOverlayManager.stopCallMonitoring()
            nm.cancel(NOTIFICATION_ID_ACTIVE)

            if (CallAudioRecorder.isRecording.value) {
                try {
                    CallAudioRecorder.stopRecording()
                    CallAudioHelper.restoreAudioState(this, this)
                } catch (_: Exception) {}
            }
        } else {
            val nextCall = remainingActiveCalls.firstOrNull()
            if (nextCall != null && !CallManager.isPreCancelledCall(nextCall)) {
                showActiveCallNotification(nextCall)
            } else {
                nm.cancel(NOTIFICATION_ID_ACTIVE)
            }
        }
    }

    private var lastAudioRoute = CallAudioState.ROUTE_EARPIECE
    private val cachedApi34Endpoints = ArrayList<Any>()
    private var cachedApi34CurrentEndpoint: Any? = null
    private var cachedApi34Muted: Boolean? = null

    override fun onAvailableCallEndpointsChanged(availableEndpoints: MutableList<CallEndpoint>) {
        super.onAvailableCallEndpointsChanged(availableEndpoints)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            cachedApi34Endpoints.clear()
            cachedApi34Endpoints.addAll(availableEndpoints)
            CallManager.updateAvailableEndpoints(cachedApi34Endpoints.toList())
        }
    }

    override fun onCallEndpointChanged(callEndpoint: CallEndpoint) {
        super.onCallEndpointChanged(callEndpoint)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            cachedApi34CurrentEndpoint = callEndpoint
            val typedList = cachedApi34Endpoints.filterIsInstance<CallEndpoint>()
            val synthesized = CallAudioRouteCoordinator.Api34EndpointBridge.synthesizeCallAudioState(
                previousState = CallManager.audioState.value,
                currentEndpoint = callEndpoint,
                availableEndpoints = typedList,
                mutedOverride = cachedApi34Muted
            )
            processUpdatedCallAudioState(synthesized)
        }
    }

    override fun onMuteStateChanged(isMuted: Boolean) {
        super.onMuteStateChanged(isMuted)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            cachedApi34Muted = isMuted
            val typedList = cachedApi34Endpoints.filterIsInstance<CallEndpoint>()
            val currentEndpoint = cachedApi34CurrentEndpoint as? CallEndpoint
            val synthesized = CallAudioRouteCoordinator.Api34EndpointBridge.synthesizeMuteStateChange(
                previousState = CallManager.audioState.value,
                currentEndpoint = currentEndpoint,
                availableEndpoints = typedList,
                isMuted = isMuted
            )
            processUpdatedCallAudioState(synthesized)
        }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        super.onCallAudioStateChanged(audioState)
        processUpdatedCallAudioState(audioState)
    }

    private fun processUpdatedCallAudioState(audioState: CallAudioState?) {
        val currentRoute = audioState?.route ?: CallAudioState.ROUTE_EARPIECE
        val supportedMask = audioState?.supportedRouteMask ?: 0

        if (lastAudioRoute == CallAudioState.ROUTE_BLUETOOTH && currentRoute != CallAudioState.ROUTE_BLUETOOTH) {
            CallAudioRouteCoordinator.clearStaleBluetoothHal(this)
        }

        val recoveryRoute = CallAudioRouteCoordinator.selectRecoveryRoute(
            previousRoute = lastAudioRoute,
            currentRoute = currentRoute,
            supportedRouteMask = supportedMask
        )
        if (recoveryRoute != null) {
            CallAudioRouteCoordinator.routeAudio(
                inCallService = this,
                targetRoute = recoveryRoute,
                availableEndpoints = CallManager.getAvailableEndpointsSnapshot(),
                isUserAction = false
            )
            serviceScope.launch {
                delay(250)
                try {
                    val stateNow = CallManager.audioState.value
                    val hasLiveCall = CallManager.calls.value.any { it.state != Call.STATE_DISCONNECTED }
                    if (hasLiveCall && stateNow != null && stateNow.route != recoveryRoute &&
                        stateNow.route != CallAudioState.ROUTE_BLUETOOTH &&
                        stateNow.route != CallAudioState.ROUTE_WIRED_HEADSET &&
                        stateNow.route != CallAudioState.ROUTE_SPEAKER
                    ) {
                        withContext(Dispatchers.Main) {
                            CallAudioRouteCoordinator.routeAudio(
                                inCallService = this@MyInCallService,
                                targetRoute = recoveryRoute,
                                availableEndpoints = CallManager.getAvailableEndpointsSnapshot(),
                                isUserAction = false
                            )
                        }
                    }
                } catch (_: Exception) {}
            }
        }
        lastAudioRoute = currentRoute

        CallManager.updateAudioState(audioState)
        val activeCall = CallManager.currentCall.value
        if (activeCall != null && activeCall.state in listOf(Call.STATE_ACTIVE, Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_HOLDING)) {
            showActiveCallNotification(activeCall)
        } else {
            nm.cancel(NOTIFICATION_ID_ACTIVE)
        }
    }

    private fun handleCallState(call: Call) {
        when (call.state) {
            Call.STATE_RINGING -> {
                registerScreenOffReceiver()
                val activeCalls = CallManager.calls.value.filter {
                    it != call && it.state in listOf(Call.STATE_ACTIVE, Call.STATE_HOLDING, Call.STATE_DIALING, Call.STATE_CONNECTING)
                }
                val current = CallManager.currentCall.value
                val isCurrentlyOnCall = activeCalls.isNotEmpty() || (current != null && current != call && current.state in listOf(Call.STATE_ACTIVE, Call.STATE_HOLDING, Call.STATE_DIALING, Call.STATE_CONNECTING))

                val isSameCallerAsActive = activeCalls.any {
                    PhoneFormatHelper.isSameCallOrCaller(call, it, CallManager.callerNumber.value, CallManager.callerName.value, this)
                } || (current != null && current != call && PhoneFormatHelper.isSameCallOrCaller(call, current, CallManager.callerNumber.value, CallManager.callerName.value, this))

                if (isCurrentlyOnCall) {
                    val incomingNum = call.details?.handle?.schemeSpecificPart ?: ""
                    val isEmergency = incomingNum.isNotEmpty() && CallManager.isEmergencyNumber(incomingNum, this)
                    val isCallWaitingEnabled = com.example.util.CallManagerHelper.isCallWaitingEnabled(this)
                    if (isSameCallerAsActive || (!isCallWaitingEnabled && !isEmergency)) {
                        // SAME CALLER or Call Waiting disabled: suppress second-call alert cleanly
                        CallManager.updateWaitingCall(null)
                        stopCallWaitingTone()
                        unregisterScreenOffReceiver()
                        if (!isCallWaitingEnabled && !isEmergency) {
                            blockedRejectedCalls.add(call)
                            try {
                                call.reject(false, null)
                            } catch (_: Exception) {
                                try { call.disconnect() } catch (_: Exception) {}
                            }
                        }
                    } else {
                        // DIFFERENT CALLER: Genuine call waiting alert
                        CallManager.updateWaitingCall(call)
                        playCallWaitingTone()
                        showIncomingCallNotification(call, isCallWaiting = true)
                    }
                } else {
                    // Capture pre-wake display & keyguard state BEFORE waking the screen or posting notifications
                    // so Android SystemUI never pops a competing heads-up banner on top of full-screen InCallActivity.
                    val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                    val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                    val isScreenInteractive = pm?.isInteractive ?: false
                    val isKeyguardLocked = km?.isKeyguardLocked ?: false
                    val decision = LockScreenCallPolicy.resolveIncomingCallPresentation(
                        context = this,
                        isScreenInteractive = isScreenInteractive,
                        isKeyguardLocked = isKeyguardLocked
                    )

                    ringingStartedAtMs = android.os.SystemClock.elapsedRealtime()
                    FlashLightManager.startFlashing(this)
                    startRinging()
                    showIncomingCallNotification(
                        call = call,
                        isCallWaiting = false,
                        decision = decision
                    )

                    if (decision.launchFullScreenUi) {
                        val launched = launchCallScreen(answerOnLaunch = false)
                        if (!launched && !decision.attachFullScreenIntent) {
                            showIncomingCallNotification(
                                call = call,
                                isCallWaiting = false,
                                decision = decision.copy(
                                    attachFullScreenIntent = true,
                                    useSilentShadeNotification = false
                                )
                            )
                        }
                    }
                    if (decision.wakeScreen) {
                        acquireScreenWakeLock()
                    }
                }
            }
            Call.STATE_ACTIVE,
            Call.STATE_DIALING,
            Call.STATE_CONNECTING,
            Call.STATE_NEW,
            Call.STATE_SELECT_PHONE_ACCOUNT,
            Call.STATE_HOLDING -> {
                unregisterScreenOffReceiver()
                stopRinging()
                stopCallWaitingTone()
                if (CallManager.waitingCall.value === call) {
                    CallManager.updateWaitingCall(null)
                }
                FlashLightManager.stopFlashing(this)
                if (!CallManager.isDisconnectRequested(call)) {
                    showActiveCallNotification(call)
                    if (call.state in listOf(
                            Call.STATE_ACTIVE,
                            Call.STATE_DIALING,
                            Call.STATE_CONNECTING,
                            Call.STATE_HOLDING
                        )
                    ) {
                        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                        val isKeyguardLocked = km?.isKeyguardLocked ?: false
                        if (isKeyguardLocked) {
                            launchCallScreen(answerOnLaunch = false)
                        }
                    }
                }
            }
            Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED -> {
                unregisterScreenOffReceiver()
                stopRinging()
                stopCallWaitingTone()
                FlashLightManager.stopFlashing(this)
                nm.cancel(NOTIFICATION_ID_INCOMING)
            }
        }
    }

    private fun showIncomingCallNotification(
        call: Call,
        isCallWaiting: Boolean = false,
        decision: IncomingCallPresentationDecision = IncomingCallPresentationDecision(
            launchFullScreenUi = false,
            wakeScreen = false,
            attachFullScreenIntent = false,
            useSilentShadeNotification = false
        )
    ) {
        InCallNotificationCoordinator.showIncomingCallNotification(
            service = this,
            nm = nm,
            call = call,
            isCallWaiting = isCallWaiting,
            decision = decision
        )
    }

    private fun showActiveCallNotification(call: Call) {
        if (call.state == Call.STATE_DISCONNECTED || CallManager.calls.value.none { it == call && it.state != Call.STATE_DISCONNECTED }) {
            nm.cancel(NOTIFICATION_ID_ACTIVE)
            return
        }
        val notification = InCallNotificationCoordinator.buildActiveCallNotification(this, call)
        startInCallForeground(notification)
    }

    private fun toggleCallRecordingFromNotification() {
        InCallNotificationCoordinator.toggleCallRecordingFromNotification(
            service = this,
            serviceScope = serviceScope,
            refreshActiveNotification = { showActiveCallNotification(it) }
        )
    }

    private fun resolveCallerDisplayName(call: Call, number: String): String =
        InCallNotificationCoordinator.resolveCallerDisplayName(this, call, number)

    private fun persistCnapIfPresent(call: Call) {
        InCallNotificationCoordinator.persistCnapIfPresent(applicationContext, serviceScope, call)
    }

    private fun launchCallScreen(
        answerOnLaunch: Boolean,
        answerWaitingOnLaunch: Boolean = false
    ): Boolean {
        return try {
            val intent = Intent(this, InCallActivity::class.java).apply {
                action = when {
                    answerWaitingOnLaunch -> ACTION_ANSWER_WAITING
                    answerOnLaunch -> ACTION_ANSWER
                    else -> ACTION_INCOMING_CALL
                }
                setPackage(packageName)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_NO_USER_ACTION
                putExtra(EXTRA_SHOW_CALL, true)
                if (answerOnLaunch) putExtra(EXTRA_ANSWER, true)
                if (answerWaitingOnLaunch) putExtra(EXTRA_ANSWER_WAITING, true)
            }
            startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun initNotificationChannels() {
        InCallNotificationCoordinator.initNotificationChannels(this, nm)
    }

    companion object {
        const val CHANNEL_INCOMING = "incoming_call_channel_v4"
        const val CHANNEL_INCOMING_SHADE = "incoming_call_shade_channel_v1"
        const val CHANNEL_ACTIVE = "active_call_channel"
        const val CHANNEL_MISSED = "missed_call_channel"

        const val NOTIFICATION_ID_INCOMING = 1
        const val NOTIFICATION_ID_MISSED = 2
        const val NOTIFICATION_ID_ACTIVE = 3

        const val ACTION_HANG_UP = "com.example.ACTION_HANG_UP"
        const val ACTION_ANSWER = "com.example.ACTION_ANSWER"
        const val ACTION_DECLINE = "com.example.ACTION_DECLINE"
        const val ACTION_DECLINE_WAITING = "com.example.ACTION_DECLINE_WAITING"
        const val ACTION_ANSWER_WAITING = "com.example.ACTION_ANSWER_WAITING"
        const val ACTION_TOGGLE_RECORD = "com.example.ACTION_TOGGLE_RECORD"
        const val ACTION_TOGGLE_SPEAKER = "com.example.ACTION_TOGGLE_SPEAKER"
        const val ACTION_TOGGLE_MUTE = "com.example.ACTION_TOGGLE_MUTE"
        const val ACTION_INCOMING_CALL = "com.example.INCOMING_CALL"

        const val EXTRA_SHOW_CALL = "SHOW_CALL_SCREEN"
        const val EXTRA_ANSWER = "ANSWER_ON_LAUNCH"
        const val EXTRA_ANSWER_WAITING = "ANSWER_WAITING_ON_LAUNCH"

        internal suspend fun persistNotificationRecording(
            context: Context,
            dao: com.example.data.DialerDao,
            recording: CallRecording,
            file: java.io.File,
            autoExportFallback: Boolean = true
        ) {
            InCallNotificationCoordinator.persistNotificationRecording(
                context = context,
                dao = dao,
                recording = recording,
                file = file,
                autoExportFallback = autoExportFallback
            )
        }
    }
}