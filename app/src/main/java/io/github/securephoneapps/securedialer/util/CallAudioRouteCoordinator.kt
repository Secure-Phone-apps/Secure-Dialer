/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.util

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.OutcomeReceiver
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.CallEndpointException
import android.telecom.InCallService
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat

/**
 * Coordinates in-call audio routing, user-intent tracking, and Bluetooth SCO / LE Audio / Wired Headset
 * disconnect recovery across Android 9–17 (API 28–37+) and aggressive OEM HAL stacks.
 */
object CallAudioRouteCoordinator {

    private const val USER_INTENT_WINDOW_MS = 2500L

    const val PREFS_NAME = "dialer_prefs"
    const val AUDIO_PREFS_NAME = "dialer_audio_prefs"
    const val PREF_AUTO_ROUTE_BLUETOOTH = "auto_route_bluetooth_enabled"
    const val PREF_PREFERRED_BLUETOOTH_ID = "preferred_bluetooth_id"

    // Mirror CallEndpoint.TYPE_* constants for safe SDK-agnostic evaluation on Android 9-13 (API 28-33)
    const val ENDPOINT_TYPE_EARPIECE = 1
    const val ENDPOINT_TYPE_BLUETOOTH = 2
    const val ENDPOINT_TYPE_WIRED_HEADSET = 3
    const val ENDPOINT_TYPE_SPEAKER = 4
    const val ENDPOINT_TYPE_STREAMING = 5

    data class BluetoothPresenceState(
        val wasAvailable: Boolean,
        val hasDropped: Boolean,
        val shouldResetAutoRoute: Boolean
    )

    @Volatile
    private var lastUserRequestedRoute: Int? = null

    @Volatile
    private var lastUserRequestedAtMs: Long = 0L

    fun noteUserRequestedRoute(route: Int, nowMs: Long = System.currentTimeMillis()) {
        lastUserRequestedRoute = route
        lastUserRequestedAtMs = nowMs
    }

    fun clearUserIntent() {
        lastUserRequestedRoute = null
        lastUserRequestedAtMs = 0L
    }

    fun isAutoRouteBluetoothEnabled(context: Context?): Boolean {
        if (context == null) return true
        return try {
            DirectBootPrefs.getPrefs(context, PREFS_NAME)
                .getBoolean(PREF_AUTO_ROUTE_BLUETOOTH, true)
        } catch (_: Exception) {
            true
        }
    }

    fun getPreferredBluetoothId(context: Context?): String {
        if (context == null) return ""
        return try {
            DirectBootPrefs.getPrefs(context, AUDIO_PREFS_NAME)
                .getString(PREF_PREFERRED_BLUETOOTH_ID, "") ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    fun hasActiveCommunicationBluetoothDevice(context: Context?): Boolean {
        val am = context?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return try {
            val hasOutputBt = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .any { isCommunicationBluetoothDevice(it.type) }
            if (hasOutputBt) return true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.availableCommunicationDevices
                    .any { isCommunicationBluetoothDevice(it.type) }
            } else {
                false
            }
        } catch (e: Exception) {
            DebugLog.d("CallAudioRouteCoordinator", "hasActiveCommunicationBluetoothDevice skipped: ${e.message}")
            false
        }
    }

    fun resolveDefaultFallbackRoute(supportedRouteMask: Int): Int {
        return when {
            (supportedRouteMask and CallAudioState.ROUTE_WIRED_HEADSET) != 0 ->
                CallAudioState.ROUTE_WIRED_HEADSET
            (supportedRouteMask and CallAudioState.ROUTE_EARPIECE) != 0 || supportedRouteMask == 0 ->
                CallAudioState.ROUTE_EARPIECE
            (supportedRouteMask and CallAudioState.ROUTE_SPEAKER) != 0 ->
                CallAudioState.ROUTE_SPEAKER
            else -> CallAudioState.ROUTE_EARPIECE
        }
    }

    /**
     * Resolves the preferred audio route when leaving Speaker mode.
     * Returns Bluetooth when enabled and connected, otherwise Wired Headset -> Earpiece -> Speaker.
     */
    fun resolveDefaultNonSpeakerRoute(supportedRouteMask: Int, preferBluetooth: Boolean): Int {
        if (preferBluetooth && (supportedRouteMask and CallAudioState.ROUTE_BLUETOOTH) != 0) {
            return CallAudioState.ROUTE_BLUETOOTH
        }
        return resolveDefaultFallbackRoute(supportedRouteMask)
    }

    /**
     * Determines whether a one-time automatic switch to Bluetooth should fire for a live call.
     * Never overrides an existing wired headset or an explicit manual route choice by the user.
     */
    fun shouldAutoRouteToBluetooth(
        autoRouteEnabled: Boolean,
        hasAlreadyAttemptedForCall: Boolean,
        currentRoute: Int,
        supportedRouteMask: Int,
        hasLiveRoutableCall: Boolean,
        userRequestedRoute: Int? = lastUserRequestedRoute
    ): Boolean {
        if (!autoRouteEnabled || hasAlreadyAttemptedForCall || !hasLiveRoutableCall) return false
        if ((supportedRouteMask and CallAudioState.ROUTE_BLUETOOTH) == 0) return false
        if (currentRoute == CallAudioState.ROUTE_BLUETOOTH) return false
        if (currentRoute == CallAudioState.ROUTE_WIRED_HEADSET) return false
        if (userRequestedRoute != null && userRequestedRoute != CallAudioState.ROUTE_BLUETOOTH) return false
        return true
    }

    /**
     * Tracks Bluetooth availability across a live call and signals when auto-route eligibility
     * should reset after a genuine disconnect-and-reconnect cycle (available -> absent -> available).
     */
    fun updateBluetoothPresence(
        wasAvailable: Boolean,
        hasDropped: Boolean,
        isNowAvailable: Boolean
    ): BluetoothPresenceState {
        return if (isNowAvailable) {
            BluetoothPresenceState(
                wasAvailable = true,
                hasDropped = false,
                shouldResetAutoRoute = hasDropped
            )
        } else {
            BluetoothPresenceState(
                wasAvailable = false,
                hasDropped = wasAvailable || hasDropped,
                shouldResetAutoRoute = false
            )
        }
    }

    /**
     * Only resets one-time Bluetooth auto-routing on reconnect when the user has not manually
     * picked a non-Bluetooth route (Earpiece, Wired Headset, or Speaker).
     */
    fun canResetAutoBluetoothOnReconnect(
        userRequestedRoute: Int? = lastUserRequestedRoute
    ): Boolean {
        return userRequestedRoute == null || userRequestedRoute == CallAudioState.ROUTE_BLUETOOTH
    }

    /**
     * Returns true when disabling Speaker will route back to Bluetooth instead of Earpiece/Wired,
     * keeping notification action labels truthful to [resolveDefaultNonSpeakerRoute].
     */
    fun shouldLabelSpeakerOffAsBluetooth(
        isSpeaker: Boolean,
        supportedRouteMask: Int,
        autoRouteEnabled: Boolean
    ): Boolean {
        return isSpeaker &&
            resolveDefaultNonSpeakerRoute(supportedRouteMask, preferBluetooth = autoRouteEnabled) ==
            CallAudioState.ROUTE_BLUETOOTH
    }

    /**
     * Determines whether an automatic audio-route recovery transition should fire when Bluetooth
     * (HFP/SCO/LE Audio) or a Wired Headset disconnects unexpectedly during an active call.
     *
     * Respects intentional user switches (e.g. tapping Speaker or Earpiece), avoids forcing
     * Earpiece on transient Bluetooth blips while BT remains supported, and prefers a connected
     * wired headset before falling back to Earpiece (or Speaker on earpiece-less tablets).
     */
    fun selectRecoveryRoute(
        previousRoute: Int,
        currentRoute: Int,
        supportedRouteMask: Int,
        userRequestedRoute: Int? = lastUserRequestedRoute,
        userRequestAgeMs: Long = System.currentTimeMillis() - lastUserRequestedAtMs
    ): Int? {
        val isRecentUserSwitch = userRequestedRoute != null &&
            userRequestAgeMs in 0L..USER_INTENT_WINDOW_MS &&
            currentRoute == userRequestedRoute

        if (isRecentUserSwitch) return null

        // Never override when the user explicitly kept Speaker active
        if (currentRoute == CallAudioState.ROUTE_SPEAKER && userRequestedRoute == CallAudioState.ROUTE_SPEAKER) {
            return null
        }

        // Case 1: Unexpected drop off Bluetooth (buds powered off, out of range, SCO failure)
        if (previousRoute == CallAudioState.ROUTE_BLUETOOTH && currentRoute != CallAudioState.ROUTE_BLUETOOTH) {
            // Transient SCO blip / car-stereo renegotiation: do not force Earpiece while BT is still supported
            // and the current fallback route is actually supported (never trap earpiece-less tablets on ROUTE_EARPIECE).
            val isCurrentRouteSupported = currentRoute != 0 && (supportedRouteMask and currentRoute) != 0
            if ((supportedRouteMask and CallAudioState.ROUTE_BLUETOOTH) != 0 && isCurrentRouteSupported) return null
            val wiredSupported = (supportedRouteMask and CallAudioState.ROUTE_WIRED_HEADSET) != 0
            if (currentRoute == CallAudioState.ROUTE_WIRED_HEADSET) return null
            if (currentRoute == CallAudioState.ROUTE_SPEAKER && !wiredSupported &&
                userRequestedRoute == CallAudioState.ROUTE_SPEAKER
            ) {
                return null
            }
            val preferredFallback = resolveDefaultFallbackRoute(supportedRouteMask)
            return if (currentRoute != preferredFallback) preferredFallback else null
        }

        // Case 2: Wired headset unplugged during call
        if (previousRoute == CallAudioState.ROUTE_WIRED_HEADSET &&
            currentRoute != CallAudioState.ROUTE_WIRED_HEADSET &&
            currentRoute != CallAudioState.ROUTE_BLUETOOTH &&
            currentRoute != CallAudioState.ROUTE_SPEAKER
        ) {
            val preferredFallback = resolveDefaultFallbackRoute(
                supportedRouteMask and CallAudioState.ROUTE_WIRED_HEADSET.inv()
            )
            return if (currentRoute != preferredFallback) preferredFallback else null
        }

        return null
    }

    fun selectScoDropRecoveryRoute(
        currentRoute: Int,
        supportedRouteMask: Int
    ): Int? {
        if (currentRoute == CallAudioState.ROUTE_SPEAKER || currentRoute == CallAudioState.ROUTE_WIRED_HEADSET) {
            return null
        }
        val maskWithoutBt = supportedRouteMask and CallAudioState.ROUTE_BLUETOOTH.inv()
        return resolveDefaultFallbackRoute(maskWithoutBt)
    }

    fun mapEndpointTypeToRoute(endpointType: Int): Int {
        return when (endpointType) {
            ENDPOINT_TYPE_BLUETOOTH -> CallAudioState.ROUTE_BLUETOOTH
            ENDPOINT_TYPE_WIRED_HEADSET -> CallAudioState.ROUTE_WIRED_HEADSET
            ENDPOINT_TYPE_SPEAKER -> CallAudioState.ROUTE_SPEAKER
            ENDPOINT_TYPE_EARPIECE -> CallAudioState.ROUTE_EARPIECE
            else -> CallAudioState.ROUTE_EARPIECE
        }
    }

    fun mapRouteToEndpointType(route: Int): Int {
        return when (route) {
            CallAudioState.ROUTE_BLUETOOTH -> ENDPOINT_TYPE_BLUETOOTH
            CallAudioState.ROUTE_WIRED_HEADSET -> ENDPOINT_TYPE_WIRED_HEADSET
            CallAudioState.ROUTE_SPEAKER -> ENDPOINT_TYPE_SPEAKER
            else -> ENDPOINT_TYPE_EARPIECE
        }
    }

    fun computeSupportedRouteMask(endpointTypes: Iterable<Int>): Int {
        var mask = 0
        for (type in endpointTypes) {
            when (type) {
                ENDPOINT_TYPE_EARPIECE -> mask = mask or CallAudioState.ROUTE_EARPIECE
                ENDPOINT_TYPE_BLUETOOTH -> mask = mask or CallAudioState.ROUTE_BLUETOOTH
                ENDPOINT_TYPE_WIRED_HEADSET -> mask = mask or CallAudioState.ROUTE_WIRED_HEADSET
                ENDPOINT_TYPE_SPEAKER -> mask = mask or CallAudioState.ROUTE_SPEAKER
            }
        }
        return mask
    }

    /**
     * Releases any stuck legacy SCO or API 31+ communication-device lock held by OEM audio HALs
     * after a Bluetooth headset abruptly powers off or drops out of range.
     */
    fun clearStaleBluetoothHal(context: Context?, force: Boolean = true) {
        if (!force && hasActiveCommunicationBluetoothDevice(context)) {
            DebugLog.d("CallAudioRouteCoordinator", "Skipping clearStaleBluetoothHal: active BT device remains present")
            return
        }
        val am = context?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                am.clearCommunicationDevice()
            } catch (e: Exception) {
                DebugLog.d("CallAudioRouteCoordinator", "clearCommunicationDevice not supported: ${e.message}")
            }
        }
        try {
            @Suppress("DEPRECATION")
            am.stopBluetoothSco()
        } catch (e: Exception) {
            DebugLog.d("CallAudioRouteCoordinator", "stopBluetoothSco skipped: ${e.message}")
        }
        try {
            @Suppress("DEPRECATION")
            if (am.isBluetoothScoOn) {
                am.isBluetoothScoOn = false
            }
        } catch (e: Exception) {
            DebugLog.d("CallAudioRouteCoordinator", "isBluetoothScoOn adjustment skipped: ${e.message}")
        }
    }

    fun isCommunicationBluetoothDevice(deviceType: Int): Boolean {
        return deviceType == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            deviceType == 26 || // AudioDeviceInfo.TYPE_BLE_HEADSET (API 31)
            deviceType == 27 || // AudioDeviceInfo.TYPE_BLE_SPEAKER (API 31)
            deviceType == AudioDeviceInfo.TYPE_HEARING_AID
    }

    fun isWiredHeadsetDevice(deviceType: Int): Boolean {
        return deviceType == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            deviceType == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            deviceType == AudioDeviceInfo.TYPE_USB_HEADSET
    }

    /**
     * Counts available Bluetooth endpoints safely across API 28–37+.
     * Uses Telecom CallEndpoints on API 34+ and falls back to supportedRouteMask otherwise.
     */
    fun countBluetoothEndpoints(endpointsRaw: List<Any>, supportedRouteMask: Int): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val count = endpointsRaw.filterIsInstance<CallEndpoint>()
                .count { it.endpointType == CallEndpoint.TYPE_BLUETOOTH }
            if (count > 0) return count
        }
        return if ((supportedRouteMask and CallAudioState.ROUTE_BLUETOOTH) != 0) 1 else 0
    }

    /**
     * Resolves the display name of the active Bluetooth [CallEndpoint] on Android 14+ (API 34+).
     * Callers should invoke this only when the current route is Bluetooth; if [currentEndpointRaw]
     * is null, falls back to the sole available Bluetooth endpoint name when unambiguous.
     */
    fun resolveActiveBluetoothEndpointName(
        currentEndpointRaw: Any?,
        endpointsRaw: List<Any> = emptyList()
    ): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        val current = currentEndpointRaw as? CallEndpoint
        if (current != null) {
            return if (current.endpointType == CallEndpoint.TYPE_BLUETOOTH) {
                current.endpointName.toString().trim().takeIf { it.isNotBlank() }
            } else {
                null
            }
        }
        val btEndpoints = endpointsRaw.filterIsInstance<CallEndpoint>()
            .filter { it.endpointType == CallEndpoint.TYPE_BLUETOOTH }
        return if (btEndpoints.size == 1) {
            btEndpoints[0].endpointName.toString().trim().takeIf { it.isNotBlank() }
        } else {
            null
        }
    }

    private fun applyLegacyAudioManagerSpeakerFallback(am: AudioManager, targetRoute: Int) {
        @Suppress("DEPRECATION")
        try {
            if (targetRoute == CallAudioState.ROUTE_SPEAKER) {
                am.isSpeakerphoneOn = true
            } else if (targetRoute == CallAudioState.ROUTE_EARPIECE) {
                am.isSpeakerphoneOn = false
            }
        } catch (e: Exception) {
            DebugLog.w("CallAudioRouteCoordinator", "Legacy AudioManager speakerphone fallback failed", e)
        }
    }

    private fun applyLegacyCallAudioRoute(inCallService: InCallService, targetRoute: Int) {
        try {
            @Suppress("DEPRECATION")
            inCallService.setAudioRoute(targetRoute)
        } catch (e: Exception) {
            DebugLog.w("CallAudioRouteCoordinator", "Legacy InCallService.setAudioRoute failed", e)
        }
    }

    /**
     * Routes call audio using [InCallService.requestCallEndpointChange] on Android 14–17 (API 34+)
     * when a matching [CallEndpoint] is known, and falls back to [InCallService.setAudioRoute] on
     * Android 9–13 (API 28–33) or if endpoint metadata is unavailable.
     */
    fun routeAudio(
        inCallService: InCallService?,
        targetRoute: Int,
        availableEndpoints: List<Any> = emptyList(),
        isUserAction: Boolean = true,
        preferredBluetoothId: String = ""
    ) {
        if (isUserAction) {
            noteUserRequestedRoute(targetRoute)
        }
        if (inCallService == null) {
            val ctx = io.github.securephoneapps.securedialer.CallManager.appContext
            val am = ctx?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (am != null) {
                applyLegacyAudioManagerSpeakerFallback(am, targetRoute)
            }
            return
        }

        if (targetRoute != CallAudioState.ROUTE_BLUETOOTH && isUserAction) {
            // Defensively clear stuck SCO flags only when the user explicitly switches away from Bluetooth
            try {
                clearStaleBluetoothHal(inCallService, force = true)
            } catch (e: Exception) {
                DebugLog.d("CallAudioRouteCoordinator", "Clearing stale BT HAL skipped: ${e.message}")
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val targetEndpointType = mapRouteToEndpointType(targetRoute)
            val switched = Api34EndpointBridge.tryRequestEndpoint(
                inCallService = inCallService,
                endpointsRaw = availableEndpoints,
                targetEndpointType = targetEndpointType,
                preferredBluetoothId = preferredBluetoothId
            )
            if (switched) return
        }

        applyLegacyCallAudioRoute(inCallService, targetRoute)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    object Api34EndpointBridge {

        fun synthesizeCallAudioState(
            previousState: CallAudioState?,
            currentEndpoint: CallEndpoint,
            availableEndpoints: List<CallEndpoint>,
            mutedOverride: Boolean? = null
        ): CallAudioState {
            val isMuted = mutedOverride ?: previousState?.isMuted ?: false
            val currentRoute = mapEndpointTypeToRoute(currentEndpoint.endpointType)
            val mask = computeSupportedRouteMask(availableEndpoints.map { it.endpointType })
                .let { if (it == 0) currentRoute else (it or currentRoute) }
            @Suppress("DEPRECATION")
            return CallAudioState(isMuted, currentRoute, mask)
        }

        fun synthesizeMuteStateChange(
            previousState: CallAudioState?,
            currentEndpoint: CallEndpoint?,
            availableEndpoints: List<CallEndpoint>,
            isMuted: Boolean
        ): CallAudioState {
            if (currentEndpoint != null) {
                return synthesizeCallAudioState(
                    previousState = previousState,
                    currentEndpoint = currentEndpoint,
                    availableEndpoints = availableEndpoints,
                    mutedOverride = isMuted
                )
            }
            @Suppress("DEPRECATION")
            val currentRoute = previousState?.route ?: CallAudioState.ROUTE_EARPIECE
            @Suppress("DEPRECATION")
            val mask = previousState?.supportedRouteMask?.takeIf { it != 0 }
                ?: computeSupportedRouteMask(availableEndpoints.map { it.endpointType }).let {
                    if (it == 0) currentRoute else (it or currentRoute)
                }
            @Suppress("DEPRECATION")
            return CallAudioState(isMuted, currentRoute, mask)
        }

        fun tryRequestSpecificEndpoint(
            inCallService: InCallService,
            targetEndpoint: CallEndpoint
        ): Boolean {
            return try {
                inCallService.requestCallEndpointChange(
                    targetEndpoint,
                    ContextCompat.getMainExecutor(inCallService),
                    object : OutcomeReceiver<Void, CallEndpointException> {
                        override fun onResult(result: Void?) {}
                        override fun onError(error: CallEndpointException) {
                            try {
                                @Suppress("DEPRECATION")
                                inCallService.setAudioRoute(mapEndpointTypeToRoute(targetEndpoint.endpointType))
                            } catch (_: Exception) {}
                        }
                    }
                )
                true
            } catch (_: Exception) {
                false
            }
        }

        fun selectMatchingEndpoint(
            endpointsRaw: List<Any>,
            targetEndpointType: Int,
            preferredBluetoothId: String = ""
        ): CallEndpoint? {
            val endpoints = endpointsRaw.filterIsInstance<CallEndpoint>()
            if (targetEndpointType == ENDPOINT_TYPE_BLUETOOTH && preferredBluetoothId.isNotBlank()) {
                val preferredMatch = endpoints.firstOrNull {
                    it.endpointType == targetEndpointType &&
                        it.identifier.toString() == preferredBluetoothId
                }
                if (preferredMatch != null) return preferredMatch
            }
            return endpoints.firstOrNull { it.endpointType == targetEndpointType }
        }

        fun tryRequestEndpoint(
            inCallService: InCallService,
            endpointsRaw: List<Any>,
            targetEndpointType: Int,
            preferredBluetoothId: String = ""
        ): Boolean {
            val match = selectMatchingEndpoint(endpointsRaw, targetEndpointType, preferredBluetoothId) ?: return false
            return tryRequestSpecificEndpoint(inCallService, match)
        }
    }
}
