/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.app.Application
import android.content.Context
import android.os.ParcelUuid
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.util.CallAudioRouteCoordinator
import io.github.securephoneapps.securedialer.util.DirectBootPrefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BluetoothAutoRouteTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        DirectBootPrefs.getPrefs(app, CallAudioRouteCoordinator.PREFS_NAME).edit().clear().commit()
        DirectBootPrefs.getPrefs(app, CallAudioRouteCoordinator.AUDIO_PREFS_NAME).edit().clear().commit()
        CallAudioRouteCoordinator.clearUserIntent()
        CallManager.inCallService = null
        CallManager.appContext = app
        CallManager.updateAudioState(null)
        CallManager.updateAvailableEndpoints(emptyList())
        CallManager.updateCurrentCallEndpoint(null)
    }

    @After
    fun tearDown() {
        DirectBootPrefs.getPrefs(app, CallAudioRouteCoordinator.PREFS_NAME).edit().clear().commit()
        DirectBootPrefs.getPrefs(app, CallAudioRouteCoordinator.AUDIO_PREFS_NAME).edit().clear().commit()
        CallAudioRouteCoordinator.clearUserIntent()
        CallManager.inCallService = null
        CallManager.updateAudioState(null)
        CallManager.updateAvailableEndpoints(emptyList())
        CallManager.updateCurrentCallEndpoint(null)
    }

    @Test
    fun selectRecoveryRoute_transientBtBlipWhileBtStillSupported_returnsNull() {
        val maskWithBt = CallAudioState.ROUTE_BLUETOOTH or
            CallAudioState.ROUTE_EARPIECE or
            CallAudioState.ROUTE_SPEAKER

        assertNull(
            CallAudioRouteCoordinator.selectRecoveryRoute(
                previousRoute = CallAudioState.ROUTE_BLUETOOTH,
                currentRoute = CallAudioState.ROUTE_EARPIECE,
                supportedRouteMask = maskWithBt,
                userRequestedRoute = null,
                userRequestAgeMs = 10_000L
            )
        )
    }

    @Test
    fun selectRecoveryRoute_genuineBtDropWithWiredHeadset_fallsBackToWiredHeadset() {
        val maskWithoutBt = CallAudioState.ROUTE_WIRED_HEADSET or
            CallAudioState.ROUTE_EARPIECE or
            CallAudioState.ROUTE_SPEAKER

        assertEquals(
            CallAudioState.ROUTE_WIRED_HEADSET,
            CallAudioRouteCoordinator.selectRecoveryRoute(
                previousRoute = CallAudioState.ROUTE_BLUETOOTH,
                currentRoute = CallAudioState.ROUTE_SPEAKER,
                supportedRouteMask = maskWithoutBt,
                userRequestedRoute = null,
                userRequestAgeMs = 10_000L
            )
        )
    }

    @Test
    fun resolveDefaultNonSpeakerRoute_respectsPreferenceAndAvailability() {
        val fullMask = CallAudioState.ROUTE_BLUETOOTH or
            CallAudioState.ROUTE_WIRED_HEADSET or
            CallAudioState.ROUTE_EARPIECE or
            CallAudioState.ROUTE_SPEAKER
        val wiredAndEarpiece = CallAudioState.ROUTE_WIRED_HEADSET or
            CallAudioState.ROUTE_EARPIECE or
            CallAudioState.ROUTE_SPEAKER
        val earpieceOnly = CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER
        val tabletMask = CallAudioState.ROUTE_SPEAKER

        assertEquals(
            CallAudioState.ROUTE_BLUETOOTH,
            CallAudioRouteCoordinator.resolveDefaultNonSpeakerRoute(fullMask, preferBluetooth = true)
        )
        assertEquals(
            CallAudioState.ROUTE_WIRED_HEADSET,
            CallAudioRouteCoordinator.resolveDefaultNonSpeakerRoute(fullMask, preferBluetooth = false)
        )
        assertEquals(
            CallAudioState.ROUTE_WIRED_HEADSET,
            CallAudioRouteCoordinator.resolveDefaultNonSpeakerRoute(wiredAndEarpiece, preferBluetooth = true)
        )
        assertEquals(
            CallAudioState.ROUTE_EARPIECE,
            CallAudioRouteCoordinator.resolveDefaultNonSpeakerRoute(earpieceOnly, preferBluetooth = true)
        )
        assertEquals(
            CallAudioState.ROUTE_SPEAKER,
            CallAudioRouteCoordinator.resolveDefaultNonSpeakerRoute(tabletMask, preferBluetooth = true)
        )
    }

    @Test
    fun shouldAutoRouteToBluetooth_guardsDisabledAttemptedRingingWiredAndManualChoice() {
        val btMask = CallAudioState.ROUTE_BLUETOOTH or
            CallAudioState.ROUTE_EARPIECE or
            CallAudioState.ROUTE_SPEAKER

        assertTrue(
            CallAudioRouteCoordinator.shouldAutoRouteToBluetooth(
                autoRouteEnabled = true,
                hasAlreadyAttemptedForCall = false,
                currentRoute = CallAudioState.ROUTE_EARPIECE,
                supportedRouteMask = btMask,
                hasLiveRoutableCall = true,
                userRequestedRoute = null
            )
        )
        assertFalse(
            CallAudioRouteCoordinator.shouldAutoRouteToBluetooth(
                autoRouteEnabled = false,
                hasAlreadyAttemptedForCall = false,
                currentRoute = CallAudioState.ROUTE_EARPIECE,
                supportedRouteMask = btMask,
                hasLiveRoutableCall = true,
                userRequestedRoute = null
            )
        )
        assertFalse(
            CallAudioRouteCoordinator.shouldAutoRouteToBluetooth(
                autoRouteEnabled = true,
                hasAlreadyAttemptedForCall = true,
                currentRoute = CallAudioState.ROUTE_EARPIECE,
                supportedRouteMask = btMask,
                hasLiveRoutableCall = true,
                userRequestedRoute = null
            )
        )
        assertFalse(
            CallAudioRouteCoordinator.shouldAutoRouteToBluetooth(
                autoRouteEnabled = true,
                hasAlreadyAttemptedForCall = false,
                currentRoute = CallAudioState.ROUTE_EARPIECE,
                supportedRouteMask = btMask,
                hasLiveRoutableCall = false,
                userRequestedRoute = null
            )
        )
        assertFalse(
            CallAudioRouteCoordinator.shouldAutoRouteToBluetooth(
                autoRouteEnabled = true,
                hasAlreadyAttemptedForCall = false,
                currentRoute = CallAudioState.ROUTE_BLUETOOTH,
                supportedRouteMask = btMask,
                hasLiveRoutableCall = true,
                userRequestedRoute = null
            )
        )
        assertFalse(
            CallAudioRouteCoordinator.shouldAutoRouteToBluetooth(
                autoRouteEnabled = true,
                hasAlreadyAttemptedForCall = false,
                currentRoute = CallAudioState.ROUTE_WIRED_HEADSET,
                supportedRouteMask = btMask or CallAudioState.ROUTE_WIRED_HEADSET,
                hasLiveRoutableCall = true,
                userRequestedRoute = null
            )
        )
        assertFalse(
            CallAudioRouteCoordinator.shouldAutoRouteToBluetooth(
                autoRouteEnabled = true,
                hasAlreadyAttemptedForCall = false,
                currentRoute = CallAudioState.ROUTE_SPEAKER,
                supportedRouteMask = btMask,
                hasLiveRoutableCall = true,
                userRequestedRoute = CallAudioState.ROUTE_SPEAKER
            )
        )
    }

    @Test
    fun api34EndpointBridge_honorsPreferredBluetoothIdAndCountsEndpoints() {
        val watchId = ParcelUuid(UUID.fromString("00000000-0000-0000-0000-000000000001"))
        val carId = ParcelUuid(UUID.fromString("00000000-0000-0000-0000-000000000002"))
        val earpiece = CallEndpoint("Earpiece", CallEndpoint.TYPE_EARPIECE, ParcelUuid(UUID.randomUUID()))
        val watch = CallEndpoint("Smartwatch", CallEndpoint.TYPE_BLUETOOTH, watchId)
        val car = CallEndpoint("Car Audio", CallEndpoint.TYPE_BLUETOOTH, carId)
        val endpoints = listOf<Any>(earpiece, watch, car)

        assertEquals(2, CallAudioRouteCoordinator.countBluetoothEndpoints(endpoints, CallAudioState.ROUTE_BLUETOOTH))
        assertEquals(1, CallAudioRouteCoordinator.countBluetoothEndpoints(emptyList(), CallAudioState.ROUTE_BLUETOOTH))
        assertEquals(0, CallAudioRouteCoordinator.countBluetoothEndpoints(emptyList(), CallAudioState.ROUTE_EARPIECE))

        assertEquals(
            car,
            CallAudioRouteCoordinator.Api34EndpointBridge.selectMatchingEndpoint(
                endpointsRaw = endpoints,
                targetEndpointType = CallAudioRouteCoordinator.ENDPOINT_TYPE_BLUETOOTH,
                preferredBluetoothId = carId.toString()
            )
        )
        assertEquals(
            watch,
            CallAudioRouteCoordinator.Api34EndpointBridge.selectMatchingEndpoint(
                endpointsRaw = endpoints,
                targetEndpointType = CallAudioRouteCoordinator.ENDPOINT_TYPE_BLUETOOTH,
                preferredBluetoothId = "00000000-0000-0000-0000-ffffffffffff"
            )
        )
    }

    @Test
    fun callManagerSetSpeakerOff_routesToBluetoothOnlyWhenAutoRoutePreferenceEnabled() {
        val btMask = CallAudioState.ROUTE_BLUETOOTH or
            CallAudioState.ROUTE_EARPIECE or
            CallAudioState.ROUTE_SPEAKER
        @Suppress("DEPRECATION")
        CallManager.updateAudioState(CallAudioState(false, CallAudioState.ROUTE_SPEAKER, btMask))

        DirectBootPrefs.getPrefs(app, CallAudioRouteCoordinator.PREFS_NAME)
            .edit()
            .putBoolean(CallAudioRouteCoordinator.PREF_AUTO_ROUTE_BLUETOOTH, true)
            .commit()
        CallManager.setSpeaker(false)
        assertTrue(
            CallAudioRouteCoordinator.shouldAutoRouteToBluetooth(
                autoRouteEnabled = true,
                hasAlreadyAttemptedForCall = false,
                currentRoute = CallAudioState.ROUTE_EARPIECE,
                supportedRouteMask = btMask,
                hasLiveRoutableCall = true
            )
        )

        DirectBootPrefs.getPrefs(app, CallAudioRouteCoordinator.PREFS_NAME)
            .edit()
            .putBoolean(CallAudioRouteCoordinator.PREF_AUTO_ROUTE_BLUETOOTH, false)
            .commit()
        CallManager.setSpeaker(false)
        assertFalse(
            CallAudioRouteCoordinator.shouldAutoRouteToBluetooth(
                autoRouteEnabled = true,
                hasAlreadyAttemptedForCall = false,
                currentRoute = CallAudioState.ROUTE_EARPIECE,
                supportedRouteMask = btMask,
                hasLiveRoutableCall = true
            )
        )
    }

    @Test
    fun prefsDefaultValues_autoRouteEnabledByDefault() {
        assertTrue(CallAudioRouteCoordinator.isAutoRouteBluetoothEnabled(app))
        assertEquals("", CallAudioRouteCoordinator.getPreferredBluetoothId(app))
        assertEquals(true, CallAudioRouteCoordinator.isAutoRouteBluetoothEnabled(null))
        assertEquals("", CallAudioRouteCoordinator.getPreferredBluetoothId(null))
    }

    @Test
    fun shouldLabelSpeakerOffAsBluetooth_matchesSpeakerOffDestination() {
        val maskWithBt = CallAudioState.ROUTE_BLUETOOTH or
            CallAudioState.ROUTE_EARPIECE or
            CallAudioState.ROUTE_SPEAKER
        val maskWithoutBt = CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER

        assertTrue(
            CallAudioRouteCoordinator.shouldLabelSpeakerOffAsBluetooth(
                isSpeaker = true,
                supportedRouteMask = maskWithBt,
                autoRouteEnabled = true
            )
        )
        assertFalse(
            CallAudioRouteCoordinator.shouldLabelSpeakerOffAsBluetooth(
                isSpeaker = true,
                supportedRouteMask = maskWithBt,
                autoRouteEnabled = false
            )
        )
        assertFalse(
            CallAudioRouteCoordinator.shouldLabelSpeakerOffAsBluetooth(
                isSpeaker = true,
                supportedRouteMask = maskWithoutBt,
                autoRouteEnabled = true
            )
        )
        assertFalse(
            CallAudioRouteCoordinator.shouldLabelSpeakerOffAsBluetooth(
                isSpeaker = false,
                supportedRouteMask = maskWithBt,
                autoRouteEnabled = true
            )
        )
    }

    @Test
    fun updateBluetoothPresence_resetsOnlyAfterAvailableDropReconnectCycle() {
        val neverPresent = CallAudioRouteCoordinator.updateBluetoothPresence(
            wasAvailable = false,
            hasDropped = false,
            isNowAvailable = false
        )
        assertEquals(false, neverPresent.wasAvailable)
        assertEquals(false, neverPresent.hasDropped)
        assertEquals(false, neverPresent.shouldResetAutoRoute)

        val firstJoin = CallAudioRouteCoordinator.updateBluetoothPresence(
            wasAvailable = neverPresent.wasAvailable,
            hasDropped = neverPresent.hasDropped,
            isNowAvailable = true
        )
        assertEquals(true, firstJoin.wasAvailable)
        assertEquals(false, firstJoin.hasDropped)
        assertEquals(false, firstJoin.shouldResetAutoRoute)

        val dropped = CallAudioRouteCoordinator.updateBluetoothPresence(
            wasAvailable = firstJoin.wasAvailable,
            hasDropped = firstJoin.hasDropped,
            isNowAvailable = false
        )
        assertEquals(false, dropped.wasAvailable)
        assertEquals(true, dropped.hasDropped)
        assertEquals(false, dropped.shouldResetAutoRoute)

        val stillAbsent = CallAudioRouteCoordinator.updateBluetoothPresence(
            wasAvailable = dropped.wasAvailable,
            hasDropped = dropped.hasDropped,
            isNowAvailable = false
        )
        assertEquals(false, stillAbsent.wasAvailable)
        assertEquals(true, stillAbsent.hasDropped)
        assertEquals(false, stillAbsent.shouldResetAutoRoute)

        val reconnected = CallAudioRouteCoordinator.updateBluetoothPresence(
            wasAvailable = stillAbsent.wasAvailable,
            hasDropped = stillAbsent.hasDropped,
            isNowAvailable = true
        )
        assertEquals(true, reconnected.wasAvailable)
        assertEquals(false, reconnected.hasDropped)
        assertEquals(true, reconnected.shouldResetAutoRoute)

        val secondDrop = CallAudioRouteCoordinator.updateBluetoothPresence(
            wasAvailable = reconnected.wasAvailable,
            hasDropped = reconnected.hasDropped,
            isNowAvailable = false
        )
        val secondReconnect = CallAudioRouteCoordinator.updateBluetoothPresence(
            wasAvailable = secondDrop.wasAvailable,
            hasDropped = secondDrop.hasDropped,
            isNowAvailable = true
        )
        assertEquals(true, secondReconnect.shouldResetAutoRoute)
    }

    @Test
    fun canResetAutoBluetoothOnReconnect_blocksManualNonBluetoothChoices() {
        assertTrue(CallAudioRouteCoordinator.canResetAutoBluetoothOnReconnect(userRequestedRoute = null))
        assertTrue(
            CallAudioRouteCoordinator.canResetAutoBluetoothOnReconnect(
                userRequestedRoute = CallAudioState.ROUTE_BLUETOOTH
            )
        )
        assertFalse(
            CallAudioRouteCoordinator.canResetAutoBluetoothOnReconnect(
                userRequestedRoute = CallAudioState.ROUTE_SPEAKER
            )
        )
        assertFalse(
            CallAudioRouteCoordinator.canResetAutoBluetoothOnReconnect(
                userRequestedRoute = CallAudioState.ROUTE_EARPIECE
            )
        )
        assertFalse(
            CallAudioRouteCoordinator.canResetAutoBluetoothOnReconnect(
                userRequestedRoute = CallAudioState.ROUTE_WIRED_HEADSET
            )
        )
    }

    @Test
    fun resolveActiveBluetoothEndpointName_handlesActiveBlankNonBtAndFallbacks() {
        val earpiece = CallEndpoint("Earpiece", CallEndpoint.TYPE_EARPIECE, ParcelUuid(UUID.randomUUID()))
        val car = CallEndpoint("  Car Audio  ", CallEndpoint.TYPE_BLUETOOTH, ParcelUuid(UUID.randomUUID()))
        val watch = CallEndpoint("Smartwatch", CallEndpoint.TYPE_BLUETOOTH, ParcelUuid(UUID.randomUUID()))
        val blankBt = CallEndpoint("   ", CallEndpoint.TYPE_BLUETOOTH, ParcelUuid(UUID.randomUUID()))

        assertEquals(
            "Car Audio",
            CallAudioRouteCoordinator.resolveActiveBluetoothEndpointName(
                currentEndpointRaw = car,
                endpointsRaw = listOf(earpiece, car, watch)
            )
        )
        assertNull(
            CallAudioRouteCoordinator.resolveActiveBluetoothEndpointName(
                currentEndpointRaw = earpiece,
                endpointsRaw = listOf(earpiece, car)
            )
        )
        assertNull(
            CallAudioRouteCoordinator.resolveActiveBluetoothEndpointName(
                currentEndpointRaw = blankBt,
                endpointsRaw = listOf(earpiece, blankBt)
            )
        )
        assertEquals(
            "Smartwatch",
            CallAudioRouteCoordinator.resolveActiveBluetoothEndpointName(
                currentEndpointRaw = null,
                endpointsRaw = listOf(earpiece, watch)
            )
        )
        assertNull(
            CallAudioRouteCoordinator.resolveActiveBluetoothEndpointName(
                currentEndpointRaw = null,
                endpointsRaw = listOf(earpiece, car, watch)
            )
        )
    }
}
