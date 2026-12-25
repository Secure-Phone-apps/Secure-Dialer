/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.InCallService
import io.github.securephoneapps.securedialer.CallManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class InCallServiceAudioCoordinator(
    private val inCallService: InCallService,
    private val mainHandler: Handler,
    private val scope: CoroutineScope
) {
    companion object {
        private const val TAG = "InCallServiceAudioCoordinator"
    }

    private val context: Context get() = inCallService
    private var ringtoneAudioFocusRequest: AudioFocusRequest? = null
    private var ringtone: Ringtone? = null
    private var mediaPlayer: MediaPlayer? = null
    private var activeRingingCall: Call? = null
    private var activeRingingSlot: Int? = null
    private var activeRingingResolution: ResolvedRingtone? = null
    private var ringtoneJob: Job? = null
    private var ringtoneGeneration: Long = 0L
    private var vibrator: Vibrator? = null
    private var callWaitingToneGenerator: ToneGenerator? = null
    private var isAudioMonitorsRegistered = false
    private var screenWakeLock: PowerManager.WakeLock? = null
    private var cpuWakeLock: PowerManager.WakeLock? = null

    private var lastAudioRoute = CallAudioState.ROUTE_EARPIECE
    private val cachedApi34Endpoints = ArrayList<Any>()
    private var cachedApi34CurrentEndpoint: Any? = null
    private var cachedApi34Muted: Boolean? = null
    @Volatile
    private var hasAppliedAutoBluetoothForCall = false
    @Volatile
    private var wasBluetoothPreviouslyAvailable = false
    @Volatile
    private var didBluetoothDropDuringCall = false

    private val routableCallStates = setOf(
        Call.STATE_DIALING,
        Call.STATE_CONNECTING,
        Call.STATE_ACTIVE
    )

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            val removed = removedDevices ?: return
            val lostBt = removed.any { CallAudioRouteCoordinator.isCommunicationBluetoothDevice(it.type) }
            val lostWired = removed.any { CallAudioRouteCoordinator.isWiredHeadsetDevice(it.type) }
            if (lostBt) {
                handleHardwareAudioDisconnect(isBluetooth = true)
            } else if (lostWired) {
                handleHardwareAudioDisconnect(isBluetooth = false)
            }
        }
    }

    private val scoStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED) {
                val state = intent.getIntExtra(
                    AudioManager.EXTRA_SCO_AUDIO_STATE,
                    AudioManager.SCO_AUDIO_STATE_DISCONNECTED
                )
                val previousState = intent.getIntExtra(
                    AudioManager.EXTRA_SCO_AUDIO_PREVIOUS_STATE,
                    AudioManager.SCO_AUDIO_STATE_DISCONNECTED
                )
                if (state == AudioManager.SCO_AUDIO_STATE_DISCONNECTED &&
                    previousState == AudioManager.SCO_AUDIO_STATE_CONNECTED
                ) {
                    handleHardwareAudioDisconnect(isBluetooth = true)
                }
            }
        }
    }

    fun clearAudioRouteAndEndpointCaches() {
        lastAudioRoute = CallAudioState.ROUTE_EARPIECE
        hasAppliedAutoBluetoothForCall = false
        wasBluetoothPreviouslyAvailable = false
        didBluetoothDropDuringCall = false
        cachedApi34Endpoints.clear()
        cachedApi34CurrentEndpoint = null
        cachedApi34Muted = null
        CallManager.updateAvailableEndpoints(emptyList())
        CallManager.updateCurrentCallEndpoint(null)
    }

    private fun updateBluetoothPresenceAndMaybeReset(
        supportedMask: Int,
        authoritativeMaskOnly: Boolean = false
    ) {
        val maskHasBt = (supportedMask and CallAudioState.ROUTE_BLUETOOTH) != 0
        val isBtAvailable = if (authoritativeMaskOnly) {
            maskHasBt
        } else {
            maskHasBt || CallAudioRouteCoordinator.hasActiveCommunicationBluetoothDevice(context)
        }
        val nextPresence = CallAudioRouteCoordinator.updateBluetoothPresence(
            wasAvailable = wasBluetoothPreviouslyAvailable,
            hasDropped = didBluetoothDropDuringCall,
            isNowAvailable = isBtAvailable
        )
        wasBluetoothPreviouslyAvailable = nextPresence.wasAvailable
        didBluetoothDropDuringCall = nextPresence.hasDropped
        if (nextPresence.shouldResetAutoRoute &&
            CallAudioRouteCoordinator.canResetAutoBluetoothOnReconnect()
        ) {
            hasAppliedAutoBluetoothForCall = false
        }
    }

    fun maybeAutoRouteToBluetoothIfReady() {
        val currentState = CallManager.audioState.value
        val endpointMask = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            CallAudioRouteCoordinator.computeSupportedRouteMask(
                cachedApi34Endpoints.filterIsInstance<CallEndpoint>().map { it.endpointType }
            )
        } else {
            0
        }
        val supportedMask = (currentState?.supportedRouteMask ?: 0) or endpointMask
        val currentRoute = currentState?.route ?: lastAudioRoute
        maybeAutoRouteToBluetooth(supportedMask, currentRoute)
    }

    private fun maybeAutoRouteToBluetooth(supportedMask: Int, currentRoute: Int) {
        val hasLiveRoutableCall = CallManager.calls.value.any { it.compatState() in routableCallStates }
        if (!hasLiveRoutableCall) return

        if (currentRoute == CallAudioState.ROUTE_BLUETOOTH) {
            hasAppliedAutoBluetoothForCall = true
            return
        }

        val shouldRoute = CallAudioRouteCoordinator.shouldAutoRouteToBluetooth(
            autoRouteEnabled = CallAudioRouteCoordinator.isAutoRouteBluetoothEnabled(context),
            hasAlreadyAttemptedForCall = hasAppliedAutoBluetoothForCall,
            currentRoute = currentRoute,
            supportedRouteMask = supportedMask,
            hasLiveRoutableCall = true
        )
        if (!shouldRoute) return

        hasAppliedAutoBluetoothForCall = true
        val preferredBtId = CallAudioRouteCoordinator.getPreferredBluetoothId(context)
        CallAudioRouteCoordinator.routeAudio(
            inCallService = inCallService,
            targetRoute = CallAudioState.ROUTE_BLUETOOTH,
            availableEndpoints = CallManager.getAvailableEndpointsSnapshot(),
            isUserAction = false,
            preferredBluetoothId = preferredBtId
        )
    }

    fun onAvailableCallEndpointsChanged(availableEndpoints: List<CallEndpoint>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            cachedApi34Endpoints.clear()
            cachedApi34Endpoints.addAll(availableEndpoints)
            CallManager.updateAvailableEndpoints(cachedApi34Endpoints.toList())
            val endpointMask = CallAudioRouteCoordinator.computeSupportedRouteMask(
                availableEndpoints.map { it.endpointType }
            )
            if (availableEndpoints.isNotEmpty()) {
                updateBluetoothPresenceAndMaybeReset(endpointMask, authoritativeMaskOnly = true)
            }
            val supportedMask = if (availableEndpoints.isNotEmpty()) {
                endpointMask
            } else {
                CallManager.audioState.value?.supportedRouteMask ?: 0
            }
            val currentRoute = CallManager.audioState.value?.route ?: lastAudioRoute
            maybeAutoRouteToBluetooth(supportedMask, currentRoute)
            CallManager.refreshActiveCallNotification()
        }
    }

    fun onCallEndpointChanged(
        callEndpoint: CallEndpoint,
        onShowActiveNotification: (Call) -> Unit,
        onCancelActiveNotification: () -> Unit
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            cachedApi34CurrentEndpoint = callEndpoint
            CallManager.updateCurrentCallEndpoint(callEndpoint)
            val typedList = cachedApi34Endpoints.filterIsInstance<CallEndpoint>()
            val synthesized = CallAudioRouteCoordinator.Api34EndpointBridge.synthesizeCallAudioState(
                previousState = CallManager.audioState.value,
                currentEndpoint = callEndpoint,
                availableEndpoints = typedList,
                mutedOverride = cachedApi34Muted
            )
            processUpdatedCallAudioState(synthesized, onShowActiveNotification, onCancelActiveNotification)
        }
    }

    fun onMuteStateChanged(
        isMuted: Boolean,
        onShowActiveNotification: (Call) -> Unit,
        onCancelActiveNotification: () -> Unit
    ) {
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
            processUpdatedCallAudioState(synthesized, onShowActiveNotification, onCancelActiveNotification)
        }
    }

    fun processUpdatedCallAudioState(
        audioState: CallAudioState?,
        onShowActiveNotification: (Call) -> Unit,
        onCancelActiveNotification: () -> Unit
    ) {
        val currentRoute = audioState?.route ?: CallAudioState.ROUTE_EARPIECE
        val supportedMask = audioState?.supportedRouteMask ?: 0

        val btStillSupported = (supportedMask and CallAudioState.ROUTE_BLUETOOTH) != 0
        if (lastAudioRoute == CallAudioState.ROUTE_BLUETOOTH &&
            currentRoute != CallAudioState.ROUTE_BLUETOOTH &&
            !btStillSupported
        ) {
            try {
                CallAudioRouteCoordinator.clearStaleBluetoothHal(context, force = false)
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed clearing stale Bluetooth HAL on route transition", e)
            }
        }

        val recoveryRoute = CallAudioRouteCoordinator.selectRecoveryRoute(
            previousRoute = lastAudioRoute,
            currentRoute = currentRoute,
            supportedRouteMask = supportedMask
        )
        if (recoveryRoute != null) {
            CallAudioRouteCoordinator.routeAudio(
                inCallService = inCallService,
                targetRoute = recoveryRoute,
                availableEndpoints = CallManager.getAvailableEndpointsSnapshot(),
                isUserAction = false
            )
            scope.launch {
                delay(250)
                try {
                    val stateNow = CallManager.audioState.value
                    val hasLiveCall = CallManager.calls.value.any { it.compatState() != Call.STATE_DISCONNECTED }
                    val btStillInMask = stateNow != null && (stateNow.supportedRouteMask and CallAudioState.ROUTE_BLUETOOTH) != 0
                    if (hasLiveCall && stateNow != null && !btStillInMask && stateNow.route != recoveryRoute &&
                        stateNow.route != CallAudioState.ROUTE_BLUETOOTH &&
                        stateNow.route != CallAudioState.ROUTE_WIRED_HEADSET &&
                        stateNow.route != CallAudioState.ROUTE_SPEAKER
                    ) {
                        withContext(Dispatchers.Main) {
                            CallAudioRouteCoordinator.routeAudio(
                                inCallService = inCallService,
                                targetRoute = recoveryRoute,
                                availableEndpoints = CallManager.getAvailableEndpointsSnapshot(),
                                isUserAction = false
                            )
                        }
                    }
                } catch (e: Exception) {
                    DebugLog.w(TAG, "Failed applying recovery audio route", e)
                }
            }
        }
        lastAudioRoute = currentRoute

        CallManager.updateAudioState(audioState)
        if (audioState != null && supportedMask != 0) {
            updateBluetoothPresenceAndMaybeReset(supportedMask)
        }
        if (recoveryRoute == null) {
            maybeAutoRouteToBluetooth(supportedMask, currentRoute)
        }
        val activeCall = CallManager.currentCall.value
        val activeStates = listOf(Call.STATE_ACTIVE, Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_HOLDING)
        if (activeCall != null && activeCall.compatState() in activeStates) {
            onShowActiveNotification(activeCall)
        } else {
            onCancelActiveNotification()
        }
    }

    private fun handleHardwareAudioDisconnect(isBluetooth: Boolean) {
        if (CallManager.calls.value.none { it.compatState() != Call.STATE_DISCONNECTED }) return
        val state = CallManager.audioState.value
        if (isBluetooth) {
            val btInMask = state != null && (state.supportedRouteMask and CallAudioState.ROUTE_BLUETOOTH) != 0
            if (btInMask || CallAudioRouteCoordinator.hasActiveCommunicationBluetoothDevice(context)) {
                DebugLog.d(TAG, "Ignoring transient Bluetooth disconnect while BT device remains active")
                return
            }
            try {
                CallAudioRouteCoordinator.clearStaleBluetoothHal(context, force = false)
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed clearing stale Bluetooth HAL on hardware disconnect", e)
            }
        }
        val activeState = state ?: return
        val expectedRoute = if (isBluetooth) CallAudioState.ROUTE_BLUETOOTH else CallAudioState.ROUTE_WIRED_HEADSET
        if (activeState.route != expectedRoute) return

        val fallback = CallAudioRouteCoordinator.selectScoDropRecoveryRoute(
            currentRoute = activeState.route,
            supportedRouteMask = activeState.supportedRouteMask
        ) ?: return

        scope.launch {
            delay(200)
            val nowState = CallManager.audioState.value
            val hasLiveCall = CallManager.calls.value.any { it.compatState() != Call.STATE_DISCONNECTED }
            if (isBluetooth && (
                    (nowState != null && (nowState.supportedRouteMask and CallAudioState.ROUTE_BLUETOOTH) != 0) ||
                        CallAudioRouteCoordinator.hasActiveCommunicationBluetoothDevice(context)
                    )
            ) {
                return@launch
            }
            if (hasLiveCall && nowState != null && nowState.route == expectedRoute) {
                withContext(Dispatchers.Main) {
                    CallAudioRouteCoordinator.routeAudio(
                        inCallService = inCallService,
                        targetRoute = fallback,
                        availableEndpoints = CallManager.getAvailableEndpointsSnapshot(),
                        isUserAction = false
                    )
                }
            }
        }
    }

    private fun triggerVibrationIfNeeded(ringerMode: Int) {
        if (ringerMode != AudioManager.RINGER_MODE_NORMAL && ringerMode != AudioManager.RINGER_MODE_VIBRATE) return
        try {
            if (vibrator == null) {
                vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
            }
            val pattern = longArrayOf(0, 1000, 1000, 1000)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val effect = VibrationEffect.createWaveform(pattern, 0)
                val vibAttrs = android.os.VibrationAttributes.Builder()
                    .setUsage(android.os.VibrationAttributes.USAGE_RINGTONE)
                    .build()
                vibrator?.vibrate(effect, vibAttrs)
            } else {
                val effect = VibrationEffect.createWaveform(pattern, 0)
                val audioAttrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .setLegacyStreamType(AudioManager.STREAM_RING)
                    .build()
                @Suppress("DEPRECATION")
                vibrator?.vibrate(effect, audioAttrs)
            }
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed triggering ring vibration", e)
        }
    }

    private fun requestRingtoneAudioFocus(audioManager: AudioManager?) {
        if (audioManager == null || ringtoneAudioFocusRequest != null) return
        try {
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(audioAttrs)
                .build()
            ringtoneAudioFocusRequest = req
            audioManager.requestAudioFocus(req)
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed requesting ringtone audio focus", e)
        }
    }

    private fun abandonRingtoneAudioFocus(audioManager: AudioManager?) {
        val req = ringtoneAudioFocusRequest ?: return
        try {
            audioManager?.abandonAudioFocusRequest(req)
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed abandoning ringtone audio focus", e)
        }
        ringtoneAudioFocusRequest = null
    }

    fun registerActiveCallAudioMonitors() {
        if (isAudioMonitorsRegistered) return
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            am?.registerAudioDeviceCallback(audioDeviceCallback, mainHandler)
            val filter = IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(scoStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(scoStateReceiver, filter)
            }
            isAudioMonitorsRegistered = true
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed registering audio monitors", e)
        }
    }

    fun unregisterActiveCallAudioMonitors() {
        if (!isAudioMonitorsRegistered) return
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            am?.unregisterAudioDeviceCallback(audioDeviceCallback)
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed unregistering audio device callback", e)
        }
        try {
            context.unregisterReceiver(scoStateReceiver)
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed unregistering SCO receiver", e)
        }
        isAudioMonitorsRegistered = false
    }

    @Synchronized
    fun playCallWaitingTone() {
        try {
            if (callWaitingToneGenerator == null) {
                callWaitingToneGenerator = ToneGenerator(AudioManager.STREAM_VOICE_CALL, 75)
            }
            callWaitingToneGenerator?.startTone(ToneGenerator.TONE_SUP_CALL_WAITING, 400)
            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.DOUBLE_TICK)
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed playing call waiting tone", e)
        }
    }

    @Synchronized
    fun stopCallWaitingTone() {
        try {
            callWaitingToneGenerator?.stopTone()
            callWaitingToneGenerator?.release()
            callWaitingToneGenerator = null
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed stopping call waiting tone", e)
        }
    }

    @Synchronized
    fun startRinging(call: Call? = null) {
        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val ringerMode = audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
            if (ringerMode == AudioManager.RINGER_MODE_SILENT) return

            triggerVibrationIfNeeded(ringerMode)

            if (ringerMode == AudioManager.RINGER_MODE_NORMAL) {
                requestRingtoneAudioFocus(audioManager)
                if (activeRingingCall != null && activeRingingCall !== call) {
                    stopRingtoneAudioOnlyLocked()
                }
                if (ringtone == null && mediaPlayer == null) {
                    if (ringtoneJob?.isActive == true && activeRingingCall === call) {
                        return
                    }
                    ringtoneJob?.cancel()
                    activeRingingCall = call
                    activeRingingSlot = null
                    activeRingingResolution = null
                    val generation = ++ringtoneGeneration
                    ringtoneJob = scope.launch(Dispatchers.IO) {
                        prepareAndStartRingtoneAsync(call, generation)
                    }
                } else {
                    if (ringtone?.isPlaying == false) {
                        ringtone?.isLooping = true
                        ringtone?.play()
                    }
                    if (mediaPlayer?.isPlaying == false) {
                        mediaPlayer?.start()
                    }
                }
            }
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed to start ringing", e)
        }
    }

    @Synchronized
    fun refreshRingingForCallDetailsIfNeeded(call: Call) {
        try {
            if (activeRingingCall !== call || call.compatState() != Call.STATE_RINGING) return
            if (activeRingingSlot != null) return
            val generation = ringtoneGeneration
            scope.launch(Dispatchers.IO) {
                try {
                    val simInfo = RingtoneResolver.resolveIncomingCallSimInfo(context, call)
                    val slot = simInfo.slot ?: return@launch
                    val newResolved = RingtoneResolver.resolveRingtoneForIncomingCall(context, call)
                    val shouldRestart = synchronized(this@InCallServiceAudioCoordinator) {
                        if (generation != ringtoneGeneration || activeRingingCall !== call || call.compatState() != Call.STATE_RINGING) {
                            return@launch
                        }
                        activeRingingSlot = slot
                        if (newResolved != activeRingingResolution) {
                            activeRingingResolution = newResolved
                            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                            (audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL) == AudioManager.RINGER_MODE_NORMAL
                        } else {
                            false
                        }
                    }
                    if (shouldRestart) {
                        val restartGen = synchronized(this@InCallServiceAudioCoordinator) {
                            if (generation != ringtoneGeneration || activeRingingCall !== call) return@launch
                            stopRingtoneAudioOnlyLocked()
                            ++ringtoneGeneration
                        }
                        startResolvedRingtoneOnWorker(newResolved, call, restartGen)
                    }
                } catch (e: Exception) {
                    DebugLog.w(TAG, "Failed refreshing ringing in background", e)
                }
            }
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed launching refresh ringing scope", e)
        }
    }

    private fun prepareAndStartRingtoneAsync(call: Call?, generation: Long) {
        try {
            val simInfo = RingtoneResolver.resolveIncomingCallSimInfo(context, call)
            val resolved = RingtoneResolver.resolveRingtoneForIncomingCall(context, call)
            val canStart = synchronized(this) {
                if (generation != ringtoneGeneration || activeRingingCall !== call) {
                    false
                } else {
                    activeRingingSlot = simInfo.slot
                    activeRingingResolution = resolved
                    true
                }
            }
            if (!canStart) return
            startResolvedRingtoneOnWorker(resolved, call, generation)
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed preparing ringtone async", e)
        }
    }

    private fun startResolvedRingtoneOnWorker(resolved: ResolvedRingtone, call: Call?, generation: Long) {
        when (resolved) {
            is ResolvedRingtone.Silent -> Unit
            is ResolvedRingtone.LocalFileTarget -> {
                val createdPlayer = try {
                    MediaPlayer().apply {
                        setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .setLegacyStreamType(AudioManager.STREAM_RING)
                                .build()
                        )
                        setDataSource(resolved.filePath)
                        isLooping = true
                        prepare()
                    }
                } catch (_: Throwable) {
                    null
                }
                if (createdPlayer != null) {
                    val committed = synchronized(this) {
                        if (generation == ringtoneGeneration && activeRingingCall === call) {
                            mediaPlayer = createdPlayer
                            true
                        } else {
                            false
                        }
                    }
                    if (committed) {
                        try {
                            createdPlayer.start()
                            return
                        } catch (_: Throwable) {
                            synchronized(this) {
                                if (mediaPlayer === createdPlayer) mediaPlayer = null
                            }
                        }
                    }
                    try {
                        createdPlayer.reset()
                        createdPlayer.release()
                    } catch (_: Throwable) {}
                }
                if (synchronized(this) { generation == ringtoneGeneration && activeRingingCall === call }) {
                    playUriRingtone(resolved.fallbackUri, null, call, generation)
                }
            }
            is ResolvedRingtone.UriTarget -> {
                playUriRingtone(resolved.uri, resolved.fallbackUri, call, generation)
            }
        }
    }

    private fun playUriRingtone(primaryUri: Uri?, fallbackUri: Uri?, call: Call?, generation: Long) {
        val candidates = buildList {
            if (primaryUri != null) add(primaryUri)
            if (fallbackUri != null && fallbackUri != primaryUri) add(fallbackUri)
            val defaultUri = try {
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            } catch (_: Throwable) {
                null
            }
            if (defaultUri != null && none { it == defaultUri }) add(defaultUri)
        }
        for (uri in candidates) {
            val stillValid = synchronized(this) { generation == ringtoneGeneration && activeRingingCall === call }
            if (!stillValid) return

            val candidateRingtone = try {
                RingtoneManager.getRingtone(context, uri)?.apply {
                    audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setLegacyStreamType(AudioManager.STREAM_RING)
                        .build()
                    isLooping = true
                }
            } catch (_: Throwable) {
                null
            } ?: continue

            val committed = synchronized(this) {
                if (generation == ringtoneGeneration && activeRingingCall === call) {
                    ringtone = candidateRingtone
                    true
                } else {
                    false
                }
            }
            if (!committed) {
                try { candidateRingtone.stop() } catch (_: Throwable) {}
                return
            }
            try {
                candidateRingtone.play()
                return
            } catch (_: Throwable) {
                synchronized(this) {
                    if (ringtone === candidateRingtone) ringtone = null
                }
            }
        }
    }

    private fun stopRingtoneAudioOnlyLocked() {
        ringtoneGeneration++
        ringtoneJob?.cancel()
        ringtoneJob = null
        try {
            if (ringtone?.isPlaying == true) {
                ringtone?.stop()
            }
            ringtone = null
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed stopping ringtone", e)
            ringtone = null
        }

        try {
            mediaPlayer?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.reset()
                mp.release()
            }
            mediaPlayer = null
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed stopping mediaPlayer", e)
            mediaPlayer = null
        }
    }

    @Synchronized
    fun stopRinging() {
        stopRingtoneAudioOnlyLocked()
        activeRingingCall = null
        activeRingingSlot = null
        activeRingingResolution = null

        try {
            vibrator?.cancel()
            vibrator = null
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed cancelling vibrator", e)
        }

        stopCallWaitingTone()
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        abandonRingtoneAudioFocus(audioManager)
    }

    @Synchronized
    fun acquireScreenWakeLock() {
        try {
            if (screenWakeLock == null) {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                @Suppress("DEPRECATION")
                val flags = PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                        PowerManager.ACQUIRE_CAUSES_WAKEUP or
                        PowerManager.ON_AFTER_RELEASE
                screenWakeLock = pm?.newWakeLock(flags, "SecureDialer:InCallScreenWakeLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            screenWakeLock?.acquire(30_000L)
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed acquiring screen wake lock", e)
        }
    }

    @Synchronized
    fun acquireCpuWakeLock() {
        try {
            if (cpuWakeLock == null) {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                cpuWakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SecureDialer:ActiveCallCpuWakeLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (cpuWakeLock?.isHeld != true) {
                cpuWakeLock?.acquire(6 * 60 * 60 * 1000L)
            }
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed acquiring CPU wake lock", e)
        }
    }

    @Synchronized
    fun releaseAllWakeLocks() {
        try {
            if (screenWakeLock?.isHeld == true) {
                screenWakeLock?.release()
            }
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed releasing screen wake lock", e)
        }
        try {
            if (cpuWakeLock?.isHeld == true) {
                cpuWakeLock?.release()
            }
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed releasing CPU wake lock", e)
        }
    }
}
