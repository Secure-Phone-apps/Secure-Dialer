/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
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
import com.example.CallManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class InCallServiceAudioCoordinator(
    private val inCallService: InCallService,
    private val mainHandler: Handler,
    private val scope: CoroutineScope
) {
    private val context: Context get() = inCallService
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var callWaitingToneGenerator: ToneGenerator? = null
    private var isAudioMonitorsRegistered = false
    private var screenWakeLock: PowerManager.WakeLock? = null
    private var cpuWakeLock: PowerManager.WakeLock? = null

    private var lastAudioRoute = CallAudioState.ROUTE_EARPIECE
    private val cachedApi34Endpoints = ArrayList<Any>()
    private var cachedApi34CurrentEndpoint: Any? = null
    private var cachedApi34Muted: Boolean? = null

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
        cachedApi34Endpoints.clear()
        cachedApi34CurrentEndpoint = null
        cachedApi34Muted = null
    }

    fun onAvailableCallEndpointsChanged(availableEndpoints: List<CallEndpoint>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            cachedApi34Endpoints.clear()
            cachedApi34Endpoints.addAll(availableEndpoints)
            CallManager.updateAvailableEndpoints(cachedApi34Endpoints.toList())
        }
    }

    fun onCallEndpointChanged(
        callEndpoint: CallEndpoint,
        onShowActiveNotification: (Call) -> Unit,
        onCancelActiveNotification: () -> Unit
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            cachedApi34CurrentEndpoint = callEndpoint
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

        if (lastAudioRoute == CallAudioState.ROUTE_BLUETOOTH && currentRoute != CallAudioState.ROUTE_BLUETOOTH) {
            CallAudioRouteCoordinator.clearStaleBluetoothHal(context)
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
                    if (hasLiveCall && stateNow != null && stateNow.route != recoveryRoute &&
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
                } catch (_: Exception) {}
            }
        }
        lastAudioRoute = currentRoute

        CallManager.updateAudioState(audioState)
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
        if (isBluetooth) {
            CallAudioRouteCoordinator.clearStaleBluetoothHal(context)
        }
        val state = CallManager.audioState.value ?: return
        val expectedRoute = if (isBluetooth) CallAudioState.ROUTE_BLUETOOTH else CallAudioState.ROUTE_WIRED_HEADSET
        if (state.route != expectedRoute) return

        val fallback = CallAudioRouteCoordinator.selectScoDropRecoveryRoute(
            currentRoute = state.route,
            supportedRouteMask = state.supportedRouteMask
        ) ?: return

        scope.launch {
            delay(200)
            val nowState = CallManager.audioState.value
            val hasLiveCall = CallManager.calls.value.any { it.compatState() != Call.STATE_DISCONNECTED }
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
        } catch (_: Exception) {}
    }

    fun unregisterActiveCallAudioMonitors() {
        if (!isAudioMonitorsRegistered) return
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            am?.unregisterAudioDeviceCallback(audioDeviceCallback)
        } catch (_: Exception) {}
        try {
            context.unregisterReceiver(scoStateReceiver)
        } catch (_: Exception) {}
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
        } catch (_: Exception) {}
    }

    @Synchronized
    fun stopCallWaitingTone() {
        try {
            callWaitingToneGenerator?.stopTone()
            callWaitingToneGenerator?.release()
            callWaitingToneGenerator = null
        } catch (_: Exception) {}
    }

    @Synchronized
    fun startRinging() {
        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val ringerMode = audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
            if (ringerMode == AudioManager.RINGER_MODE_SILENT) return

            if (ringerMode == AudioManager.RINGER_MODE_NORMAL) {
                if (ringtone == null) {
                    val uri = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE)
                        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                    ringtone = RingtoneManager.getRingtone(context, uri)?.apply {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                            audioAttributes = AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .setLegacyStreamType(AudioManager.STREAM_RING)
                                .build()
                        } else {
                            @Suppress("DEPRECATION")
                            streamType = AudioManager.STREAM_RING
                        }
                    }
                }
                if (ringtone?.isPlaying == false) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        ringtone?.isLooping = true
                    }
                    ringtone?.play()
                }
            }

            if (ringerMode == AudioManager.RINGER_MODE_NORMAL || ringerMode == AudioManager.RINGER_MODE_VIBRATE) {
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
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val effect = VibrationEffect.createWaveform(pattern, 0)
                    val audioAttrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .setLegacyStreamType(AudioManager.STREAM_RING)
                        .build()
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(effect, audioAttrs)
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(pattern, 0)
                }
            }
        } catch (_: Exception) {}
    }

    @Synchronized
    fun stopRinging() {
        try {
            if (ringtone?.isPlaying == true) {
                ringtone?.stop()
            }
            ringtone = null
        } catch (_: Exception) {}

        try {
            vibrator?.cancel()
            vibrator = null
        } catch (_: Exception) {}

        stopCallWaitingTone()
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
        } catch (_: Exception) {}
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
        } catch (_: Exception) {}
    }

    @Synchronized
    fun releaseAllWakeLocks() {
        try {
            if (screenWakeLock?.isHeld == true) {
                screenWakeLock?.release()
            }
        } catch (_: Exception) {}
        try {
            if (cpuWakeLock?.isHeld == true) {
                cpuWakeLock?.release()
            }
        } catch (_: Exception) {}
    }
}
