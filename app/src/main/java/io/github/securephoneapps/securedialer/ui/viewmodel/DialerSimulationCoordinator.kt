/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.viewmodel

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import io.github.securephoneapps.securedialer.util.PhoneFormatHelper
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class DialerSimulationCoordinator(
    private val scope: CoroutineScope,
    private val callingContactName: MutableState<String>,
    private val callingContactNumber: MutableState<String>
) {
    val isFakeCallActive = mutableStateOf(false)
    val fakeCallerName = mutableStateOf("Unknown")
    val fakeCallerNumber = mutableStateOf("Unknown")
    val fakeCallAudioUri = mutableStateOf<String?>(null)
    val fakeCallVoiceType = mutableStateOf("NONE")
    val fakeCallState = mutableStateOf("RINGING")
    var fakeCallStartTimestamp: Long = 0L

    val simulatedWaitingCallName = mutableStateOf<String?>(null)
    val simulatedWaitingCallNumber = mutableStateOf<String?>(null)
    val simulatedHeldCallName = mutableStateOf<String?>(null)
    val simulatedHeldCallNumber = mutableStateOf<String?>(null)
    private var simulatedWaitingCallJob: Job? = null

    fun triggerSimulatedCallWaiting(
        name: String = "Alice Cooper",
        number: String = "+1 (555) 987-6543",
        delayMillis: Long = 3000L,
        context: Context
    ) {
        simulatedWaitingCallJob?.cancel()
        val activeNum = if (isFakeCallActive.value) fakeCallerNumber.value else callingContactNumber.value
        val activeName = if (isFakeCallActive.value) fakeCallerName.value else callingContactName.value

        val isSameCaller = PhoneFormatHelper.isSameCaller(number, activeNum, context) ||
            (activeName.isNotBlank() && name.equals(activeName, ignoreCase = true))

        simulatedWaitingCallJob = scope.launch {
            if (delayMillis > 0L) {
                delay(delayMillis)
            }
            if (isSameCaller) {
                simulatedWaitingCallName.value = null
                simulatedWaitingCallNumber.value = null
                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
                Toast.makeText(
                    context,
                    "🛡️ Call Waiting suppressed: $number matches active caller line",
                    Toast.LENGTH_LONG
                ).show()
            } else {
                simulatedWaitingCallName.value = name
                simulatedWaitingCallNumber.value = number
                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.DOUBLE_TICK)
            }
        }
    }

    fun answerSimulatedWaitingCall(holdCurrent: Boolean) {
        val waitingName = simulatedWaitingCallName.value ?: return
        val waitingNumber = simulatedWaitingCallNumber.value ?: return

        if (holdCurrent) {
            val currName = if (isFakeCallActive.value) fakeCallerName.value else callingContactName.value
            val currNumber = if (isFakeCallActive.value) fakeCallerNumber.value else callingContactNumber.value
            simulatedHeldCallName.value = currName
            simulatedHeldCallNumber.value = currNumber
        } else {
            simulatedHeldCallName.value = null
            simulatedHeldCallNumber.value = null
        }

        if (isFakeCallActive.value) {
            fakeCallerName.value = waitingName
            fakeCallerNumber.value = waitingNumber
            fakeCallState.value = "ACTIVE"
            fakeCallStartTimestamp = System.currentTimeMillis()
        } else {
            callingContactName.value = waitingName
            callingContactNumber.value = waitingNumber
        }
        simulatedWaitingCallName.value = null
        simulatedWaitingCallNumber.value = null
    }

    fun rejectSimulatedWaitingCall() {
        simulatedWaitingCallName.value = null
        simulatedWaitingCallNumber.value = null
    }

    fun swapSimulatedCalls() {
        val heldName = simulatedHeldCallName.value ?: return
        val heldNumber = simulatedHeldCallNumber.value ?: return
        val currName = if (isFakeCallActive.value) fakeCallerName.value else callingContactName.value
        val currNumber = if (isFakeCallActive.value) fakeCallerNumber.value else callingContactNumber.value

        simulatedHeldCallName.value = currName
        simulatedHeldCallNumber.value = currNumber

        if (isFakeCallActive.value) {
            fakeCallerName.value = heldName
            fakeCallerNumber.value = heldNumber
        } else {
            callingContactName.value = heldName
            callingContactNumber.value = heldNumber
        }
    }

    fun mergeSimulatedCalls() {
        simulatedHeldCallName.value = null
        simulatedHeldCallNumber.value = null
    }

    fun clearSimulatedMultiCallState() {
        simulatedWaitingCallJob?.cancel()
        simulatedWaitingCallName.value = null
        simulatedWaitingCallNumber.value = null
        simulatedHeldCallName.value = null
        simulatedHeldCallNumber.value = null
    }
}
