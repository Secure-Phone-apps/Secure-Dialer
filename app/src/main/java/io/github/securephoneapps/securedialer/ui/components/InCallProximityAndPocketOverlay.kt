/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.components

import android.content.Context
import android.os.PowerManager
import android.telecom.Call
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.CallManager
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.util.CallGestureSensorManager
import io.github.securephoneapps.securedialer.util.PhoneFormatHelper
import io.github.securephoneapps.securedialer.util.compatState

@Composable
internal fun InCallProximityAndGestureEffects(
    context: Context,
    shouldActivateProximity: Boolean,
    currentCallState: Int,
    isFlipToSilenceEnabled: Boolean = false,
    onNearChanged: (Boolean) -> Unit
) {
    val powerManager = remember(context) {
        context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    }
    val isProximitySupported = remember(powerManager) {
        powerManager?.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK) == true
    }

    DisposableEffect(shouldActivateProximity, powerManager) {
        var wakeLock: PowerManager.WakeLock? = null
        if (shouldActivateProximity && isProximitySupported && powerManager != null) {
            try {
                wakeLock = powerManager.newWakeLock(
                    PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
                    "SecureDialer:InCallProximityWakeLock"
                )
                wakeLock.acquire(12 * 60 * 60 * 1000L)
            } catch (_: Exception) {}
        }
        onDispose {
            try {
                if (wakeLock?.isHeld == true) wakeLock?.release()
            } catch (_: Exception) {}
        }
    }

    val latestCallState by rememberUpdatedState(currentCallState)
    val shouldListenFlip = isFlipToSilenceEnabled && currentCallState == Call.STATE_RINGING
    val shouldListenSensors = shouldActivateProximity || shouldListenFlip

    DisposableEffect(shouldActivateProximity, shouldListenFlip) {
        if (!shouldListenSensors) {
            onNearChanged(false)
            return@DisposableEffect onDispose {}
        }
        if (!shouldActivateProximity) {
            onNearChanged(false)
        }
        val gestureManager = CallGestureSensorManager(
            context = context,
            onProximityChanged = onNearChanged,
            onFlipFaceDown = {
                if (latestCallState == Call.STATE_RINGING) {
                    CallManager.silenceRinger(context)
                }
            }
        )
        gestureManager.startListening(
            enableProximity = shouldActivateProximity,
            enableFlipToSilence = shouldListenFlip,
            enableShake = false
        )
        onDispose {
            gestureManager.stopListening()
            onNearChanged(false)
        }
    }
}

@Composable
internal fun BoxScope.InCallPocketLockOverlay(
    isVisible: Boolean,
    isPocketProtectionEnabled: Boolean
) {
    if (!isVisible || !isPocketProtectionEnabled) return
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        event.changes.forEach { it.consume() }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (isPocketProtectionEnabled) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = stringResource(R.string.pocket_lock_active),
                    tint = Color.White.copy(alpha = 0.6f),
                    modifier = Modifier.size(64.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.pocket_lock_active),
                    color = Color.White.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.pocket_lock_desc),
                    color = Color.White.copy(alpha = 0.5f),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

internal fun computeInCallParticipants(
    isFake: Boolean,
    fakeParticipants: List<Pair<String, String>>,
    allCalls: List<Call>,
    currentCall: Call?,
    contactName: String,
    contactNumber: String,
    contacts: List<Contact>,
    context: Context
): List<Pair<String, String>> {
    if (isFake) return fakeParticipants
    val activeList = allCalls.filter { it.compatState() != Call.STATE_DISCONNECTED }
    val conferenceCall = activeList.find {
        it.children.isNotEmpty() || it.details?.hasProperty(Call.Details.PROPERTY_CONFERENCE) == true
    }
    return if (conferenceCall != null && conferenceCall.children.isNotEmpty()) {
        conferenceCall.children.map { child ->
            val num = child.details?.handle?.schemeSpecificPart ?: ""
            val name = contacts.find { PhoneFormatHelper.isSameCaller(it.number, num, context) }?.name ?: num
            Pair(name, num)
        }
    } else {
        val num = currentCall?.details?.handle?.schemeSpecificPart ?: contactNumber
        val name = contacts.find { PhoneFormatHelper.isSameCaller(it.number, num, context) }?.name
            ?: contactName.ifEmpty { num }
        listOf(Pair(name, num))
    }
}

internal fun isDistinctWaitingCall(
    waitingCall: Call?,
    currentCall: Call?,
    contactNumber: String,
    contactName: String,
    context: Context
): Boolean {
    return waitingCall != null &&
        waitingCall.compatState() == Call.STATE_RINGING &&
        waitingCall != currentCall &&
        !PhoneFormatHelper.isSameCaller(
            PhoneFormatHelper.extractPhoneNumber(waitingCall),
            contactNumber,
            context
        ) &&
        !PhoneFormatHelper.isSameCallOrCaller(
            waitingCall,
            currentCall,
            contactNumber,
            contactName,
            context
        )
}
