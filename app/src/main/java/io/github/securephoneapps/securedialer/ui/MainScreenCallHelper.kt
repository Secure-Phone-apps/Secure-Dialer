/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui

import android.content.Context
import android.media.ToneGenerator
import android.telephony.SubscriptionManager
import android.widget.Toast
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.SoftwareKeyboardController
import io.github.securephoneapps.securedialer.CallManager
import io.github.securephoneapps.securedialer.CallerIdentitySource
import io.github.securephoneapps.securedialer.ContactCache
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.getContactNameFromNumberAsync
import io.github.securephoneapps.securedialer.getSavedCnapName
import io.github.securephoneapps.securedialer.model.SpeedDial
import io.github.securephoneapps.securedialer.util.BlockedNumberContractManager
import io.github.securephoneapps.securedialer.util.CallScreenPermissionHelper
import io.github.securephoneapps.securedialer.util.MultiSimManager
import io.github.securephoneapps.securedialer.util.UssdManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal fun playMainDialpadDtmf(toneGenerator: ToneGenerator?, key: String) {
    toneGenerator?.let { tg ->
        try {
            val tone = when (key) {
                "1" -> ToneGenerator.TONE_DTMF_1
                "2" -> ToneGenerator.TONE_DTMF_2
                "3" -> ToneGenerator.TONE_DTMF_3
                "4" -> ToneGenerator.TONE_DTMF_4
                "5" -> ToneGenerator.TONE_DTMF_5
                "6" -> ToneGenerator.TONE_DTMF_6
                "7" -> ToneGenerator.TONE_DTMF_7
                "8" -> ToneGenerator.TONE_DTMF_8
                "9" -> ToneGenerator.TONE_DTMF_9
                "0" -> ToneGenerator.TONE_DTMF_0
                "*" -> ToneGenerator.TONE_DTMF_S
                "#" -> ToneGenerator.TONE_DTMF_P
                else -> -1
            }
            if (tone != -1) tg.startTone(tone, 120)
        } catch (_: Throwable) {}
    }
}

internal enum class OutgoingCallUiDecision {
    SECURE_DIALER_IN_APP,
    WARN_NOT_DEFAULT_DIALER,
    SYSTEM_DIALER_PASSTHROUGH
}

internal fun resolveOutgoingCallUiDecision(
    isDefaultDialer: Boolean,
    isEmergency: Boolean,
    bypassDefaultDialerWarning: Boolean
): OutgoingCallUiDecision {
    return when {
        isDefaultDialer -> OutgoingCallUiDecision.SECURE_DIALER_IN_APP
        !isEmergency && !bypassDefaultDialerWarning -> OutgoingCallUiDecision.WARN_NOT_DEFAULT_DIALER
        else -> OutgoingCallUiDecision.SYSTEM_DIALER_PASSTHROUGH
    }
}

internal fun initiateMainScreenCall(
    context: Context,
    coroutineScope: CoroutineScope,
    focusManager: FocusManager,
    keyboardController: SoftwareKeyboardController?,
    name: String,
    number: String,
    preferredSim: String,
    simChoice: String?,
    blockedNumbers: List<String>,
    onHideDialpad: () -> Unit,
    onShowSimSelect: (resolvedName: String, number: String) -> Unit,
    onUpdatePendingCallName: (String) -> Unit,
    onActivateCallUi: (resolvedName: String, number: String) -> Unit,
    onUpdateActiveCallName: (String) -> Unit,
    isDefaultDialer: Boolean = CallScreenPermissionHelper.isDefaultDialer(context),
    bypassDefaultDialerWarning: Boolean = false,
    onWarnNotDefaultDialer: ((resolvedName: String, number: String, resolvedSimChoice: String?) -> Unit)? = null,
    speedDialList: List<SpeedDial> = emptyList()
) {
    focusManager.clearFocus()
    keyboardController?.hide()

    val targetSim = simChoice ?: preferredSim
    val isEmergency = CallManager.isEmergencyNumber(number, context)
    val isUssd = UssdManager.isMmiOrUssdCode(number)

    if (isUssd && !isEmergency) {
        val simAccounts = MultiSimManager.getActiveSimAccounts(context)
        if (targetSim == "Ask" && simAccounts.size > 1) {
            onShowSimSelect(name.ifEmpty { number }, number)
            return
        }
        val (resolvedAccount, resolvedSlot) = MultiSimManager.resolvePreferredSimTarget(targetSim, simAccounts)
        val subId = resolvedAccount?.subscriptionId?.takeIf { it != SubscriptionManager.INVALID_SUBSCRIPTION_ID }
        if (UssdManager.handleUssdOrMmi(
                context = context,
                code = number,
                subscriptionId = subId,
                accountHandle = resolvedAccount?.accountHandle,
                simSlot = resolvedSlot
            )
        ) {
            onHideDialpad()
            return
        }
    }

    if (!isEmergency && BlockedNumberContractManager.matchesAnyRule(number, blockedNumbers, context)) {
        Toast.makeText(context, context.getString(R.string.call_blocked_toast), Toast.LENGTH_LONG).show()
        return
    }

    val unknownLabel = context.getString(R.string.unknown)
    val speedDialLabel = context.getString(R.string.speed_dial)
    var resolvedName = name
    val memoryContact = ContactCache.getContact(number)?.name
    val memoryCnap = ContactCache.getCnapName(number)
    val isSpeedDialPlaceholder = resolvedName == "Speed Dial" || resolvedName == speedDialLabel
    val isUnknownPlaceholder = resolvedName == "Unknown" || resolvedName == unknownLabel ||
        resolvedName.isEmpty() || resolvedName == number

    if (isUnknownPlaceholder || isSpeedDialPlaceholder) {
        if (memoryContact != null) {
            resolvedName = memoryContact
        } else if (!memoryCnap.isNullOrBlank()) {
            resolvedName = memoryCnap
        } else if (isSpeedDialPlaceholder) {
            val speedDialName = speedDialList.firstOrNull { it.number == number }?.name
            resolvedName = if (!speedDialName.isNullOrBlank()) {
                speedDialName
            } else {
                number
            }
        }
    }

    val needsAsyncLookup = resolvedName == "Unknown" || resolvedName == unknownLabel ||
        resolvedName.isEmpty() || resolvedName == number

    val activeSims = MultiSimManager.getActiveSimAccounts(context)
    val requiresSimPrompt = targetSim.equals("Ask", ignoreCase = true) &&
        !isEmergency &&
        (activeSims.size > 1 || (activeSims.isEmpty() && MultiSimManager.getPhysicalSimCount(context) > 1))

    if (requiresSimPrompt) {
        onShowSimSelect(resolvedName, number)
        if (needsAsyncLookup) {
            coroutineScope.launch {
                val resolvedAsync = getContactNameFromNumberAsync(context, number)
                    ?: getSavedCnapName(context, number)
                if (!resolvedAsync.isNullOrBlank()) {
                    onUpdatePendingCallName(resolvedAsync)
                }
            }
        }
        return
    }

    when (resolveOutgoingCallUiDecision(isDefaultDialer, isEmergency, bypassDefaultDialerWarning)) {
        OutgoingCallUiDecision.WARN_NOT_DEFAULT_DIALER -> {
            if (onWarnNotDefaultDialer != null) {
                onWarnNotDefaultDialer(resolvedName, number, simChoice ?: targetSim)
                return
            }
            // If no warning handler was supplied, place honestly via system dialer without masking
            CallManager.setCallerName(resolvedName)
            CallManager.placeCall(context, number, targetSim, preResolvedActiveSims = activeSims)
        }
        OutgoingCallUiDecision.SYSTEM_DIALER_PASSTHROUGH -> {
            // Do NOT mask the call inside Secure Dialer's ActiveCallScreen when ROLE_DIALER is not held;
            // Telecom hands the active UI to the system default Phone app.
            onHideDialpad()
            CallManager.setCallerName(resolvedName)
            CallManager.placeCall(
                context = context,
                number = number,
                preferredSim = if (isEmergency) "Ask" else targetSim,
                preResolvedActiveSims = activeSims
            )
        }
        OutgoingCallUiDecision.SECURE_DIALER_IN_APP -> {
            CallManager.prepareOutgoingCall(resolvedName, number)
            onActivateCallUi(resolvedName, number)
            CallManager.placeCall(
                context = context,
                number = number,
                preferredSim = if (isEmergency) "Ask" else targetSim,
                preResolvedActiveSims = activeSims
            )

            if (needsAsyncLookup) {
                coroutineScope.launch {
                    val contactMatch = getContactNameFromNumberAsync(context, number)
                    val cnapMatch = if (contactMatch.isNullOrBlank()) {
                        getSavedCnapName(context, number)
                    } else null
                    val resolvedAsync = contactMatch?.takeIf { it.isNotBlank() } ?: cnapMatch
                    if (!resolvedAsync.isNullOrBlank()) {
                        onUpdateActiveCallName(resolvedAsync)
                        CallManager.setCallerName(resolvedAsync)
                        val source = if (!contactMatch.isNullOrBlank()) {
                            CallerIdentitySource.SAVED_CONTACT
                        } else {
                            CallerIdentitySource.CARRIER_ID
                        }
                        CallManager.updateCallerIdentitySource(source, allowDowngrade = false)
                    }
                }
            }
        }
    }
}
