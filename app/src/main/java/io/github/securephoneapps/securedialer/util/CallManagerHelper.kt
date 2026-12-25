/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.util

import android.content.Context
import android.os.Build
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import io.github.securephoneapps.securedialer.CallerIdentitySource
import io.github.securephoneapps.securedialer.ContactCache
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.getContactNameFromNumber
import io.github.securephoneapps.securedialer.getSavedCnapName
import io.github.securephoneapps.securedialer.model.PostCallData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.IdentityHashMap

internal data class ImmediateCallerSnapshot(
    val number: String,
    val name: String,
    val photoUri: String,
    val label: String,
    val resolvedSimSlot: Int?,
    val identitySource: CallerIdentitySource = CallerIdentitySource.UNKNOWN_UNSAVED
)

/**
 * Reads call state via [Call.Details.getState] on Android 12+ (API 31+) where [Call.getState]
 * is deprecated, falling back cleanly when [Call.getDetails] is null or on Android 9–11.
 */
internal fun Call.compatState(): Int {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        try {
            val detailsState = details?.state
            if (detailsState != null && detailsState != Call.STATE_NEW) {
                return detailsState
            }
        } catch (_: Exception) {}
    }
    @Suppress("DEPRECATION")
    return state
}

internal data class CallsUiSnapshot(
    val heldCall: Call?,
    val canMergeCalls: Boolean,
    val isConferenceActive: Boolean
)

internal object CallManagerHelper {

    private val LIVE_CALL_STATES = setOf(
        Call.STATE_ACTIVE,
        Call.STATE_HOLDING,
        Call.STATE_DIALING,
        Call.STATE_CONNECTING,
        Call.STATE_NEW,
        Call.STATE_SELECT_PHONE_ACCOUNT
    )

    private val OUTGOING_OR_RINGING_STATES = setOf(
        Call.STATE_DIALING,
        Call.STATE_CONNECTING,
        Call.STATE_NEW,
        Call.STATE_SELECT_PHONE_ACCOUNT,
        Call.STATE_RINGING
    )

    private val ACTIVE_WAITING_HOST_STATES = setOf(
        Call.STATE_ACTIVE,
        Call.STATE_HOLDING,
        Call.STATE_DIALING,
        Call.STATE_CONNECTING
    )

    fun evaluateCallsSnapshot(liveCalls: List<Call>, currentCall: Call?): CallsUiSnapshot {
        val held = liveCalls.find { it.compatState() == Call.STATE_HOLDING }
        val hasActive = liveCalls.any { it.compatState() == Call.STATE_ACTIVE }
        val hasMergeCapability = liveCalls.any {
            val details = it.details
            details != null && (details.callCapabilities and Call.Details.CAPABILITY_MERGE_CONFERENCE != 0)
        }
        val hasConferenceable = liveCalls.any {
            try { it.conferenceableCalls?.isNotEmpty() == true } catch (_: Throwable) { false }
        }
        val canMerge = (hasActive && held != null) || (liveCalls.size >= 2 && (hasMergeCapability || hasConferenceable))
        val isConf = liveCalls.any { isConferenceCall(it) } || isConferenceCall(currentCall)
        return CallsUiSnapshot(heldCall = held, canMergeCalls = canMerge, isConferenceActive = isConf)
    }

    fun isOutgoingCall(call: Call): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val direction = call.details?.callDirection
                if (direction == Call.Details.DIRECTION_OUTGOING) return true
                if (direction == Call.Details.DIRECTION_INCOMING) return false
            } catch (_: Exception) {}
        }
        return call.compatState() != Call.STATE_RINGING
    }

    fun resolveActiveStartTimestamp(call: Call, currentTimestamp: Long): Long {
        if (call.compatState() != Call.STATE_ACTIVE) return 0L
        if (currentTimestamp != 0L) return currentTimestamp
        return call.details?.connectTimeMillis?.takeIf { it > 0L } ?: System.currentTimeMillis()
    }

    private fun tryConferenceBidirectional(primary: Call, secondary: Call) {
        try {
            primary.conference(secondary)
        } catch (_: Throwable) {
            try { secondary.conference(primary) } catch (_: Throwable) {}
        }
    }

    fun capturePostCallData(
        call: Call,
        callerNumber: String,
        callerName: String,
        callerPhotoUri: String,
        activeStartTimestamp: Long,
        isEmergency: (String) -> Boolean
    ): PostCallData? {
        return try {
            val number = call.details?.handle?.schemeSpecificPart?.ifBlank { null }
                ?: callerNumber.ifBlank { null }
                ?: return null
            if (isEmergency(number)) return null

            val cached = ContactCache.getContact(number)
            val name = callerName.ifBlank { cached?.name ?: number }
            val photoUri = callerPhotoUri.ifBlank { cached?.photoUri ?: "" }
            val connectTime = call.details?.connectTimeMillis ?: activeStartTimestamp
            val durationSec = if (connectTime > 0L) {
                ((System.currentTimeMillis() - connectTime) / 1000L).coerceAtLeast(0L)
            } else 0L

            PostCallData(
                number = number,
                name = name,
                photoUri = photoUri,
                durationSeconds = durationSec,
                isUnsaved = cached == null
            )
        } catch (_: Exception) {
            null
        }
    }

    fun resolveImmediateCallerSnapshot(call: Call, ctx: Context?): ImmediateCallerSnapshot {
        val number = call.details?.handle?.schemeSpecificPart ?: ""
        val rawCnap = call.details?.callerDisplayName ?: ""
        val cnap = if (rawCnap.isNotBlank() && !PhoneFormatHelper.isSameCallerNumberText(rawCnap, number, ctx)) {
            rawCnap
        } else {
            ""
        }

        val cachedContact = if (number.isNotEmpty()) ContactCache.getContact(number) else null
        val cachedCnap = if (cachedContact == null && cnap.isBlank() && number.isNotEmpty()) {
            ContactCache.getCnapName(number)
        } else null
        val (name, photo, label, source) = when {
            cachedContact != null && cachedContact.name.isNotBlank() ->
                SnapshotIdentity(cachedContact.name, cachedContact.photoUri, cachedContact.label, CallerIdentitySource.SAVED_CONTACT)
            cnap.isNotBlank() ->
                SnapshotIdentity(cnap, "", "", CallerIdentitySource.CARRIER_ID)
            !cachedCnap.isNullOrBlank() ->
                SnapshotIdentity(cachedCnap, "", "", CallerIdentitySource.CARRIER_ID)
            else ->
                SnapshotIdentity("", "", "", CallerIdentitySource.UNKNOWN_UNSAVED)
        }

        val accountHandle = call.details?.accountHandle
        var resolvedSlot: Int? = null
        if (accountHandle != null && ctx != null) {
            try {
                val activeSims = MultiSimManager.getActiveSimAccounts(ctx)
                val slot = MultiSimManager.inferSlotFromPhoneAccountHandle(accountHandle, ctx, activeSims)
                if (slot != null && slot in 1..2) resolvedSlot = slot
            } catch (_: Exception) {}
        }

        return ImmediateCallerSnapshot(
            number = number,
            name = name,
            photoUri = photo,
            label = label,
            resolvedSimSlot = resolvedSlot,
            identitySource = source
        )
    }

    private data class SnapshotIdentity(
        val name: String,
        val photoUri: String,
        val label: String,
        val source: CallerIdentitySource
    )

    fun shouldAcceptCallAsWaiting(
        call: Call,
        currentCall: Call?,
        allCalls: List<Call>,
        callerNumber: String,
        callerName: String,
        appContext: Context?,
        isEmergencyFn: (String, Context?) -> Boolean
    ): Boolean {
        if (call.compatState() != Call.STATE_RINGING) return false
        val otherLiveCalls = allCalls.filter { it !== call && it.compatState() in LIVE_CALL_STATES }
        val hasActiveCall = otherLiveCalls.isNotEmpty() ||
            (currentCall != null && currentCall !== call && currentCall.compatState() in LIVE_CALL_STATES)
        if (!hasActiveCall) return false

        val isSameCallerAsActive = otherLiveCalls.any {
            PhoneFormatHelper.isSameCallOrCaller(call, it, callerNumber, callerName, appContext)
        } || (currentCall != null && currentCall !== call && PhoneFormatHelper.isSameCallOrCaller(call, currentCall, callerNumber, callerName, appContext))

        if (isSameCallerAsActive) return false
        val num = call.details?.handle?.schemeSpecificPart ?: ""
        val isEmergency = num.isNotEmpty() && isEmergencyFn(num, appContext)
        return isEmergency || isCallWaitingEnabled(appContext)
    }

    fun mergeActiveOrFallbackCalls(calls: List<Call>, currentCall: Call?) {
        val live = calls.filter { it.compatState() != Call.STATE_DISCONNECTED }
        val active = live.find { it.compatState() == Call.STATE_ACTIVE }
        val held = live.find { it.compatState() == Call.STATE_HOLDING }

        // If one call is already a conference, conference the other call into it
        val conferenceCall = live.find { isConferenceCall(it) }
        if (conferenceCall != null) {
            live.find { it !== conferenceCall }?.let { nonConference ->
                tryConferenceBidirectional(conferenceCall, nonConference)
                return
            }
        }

        // Active + Held pairing
        if (active != null && held != null) {
            val canActive = (active.details?.callCapabilities ?: 0) and Call.Details.CAPABILITY_MERGE_CONFERENCE != 0
            val canHeld = (held.details?.callCapabilities ?: 0) and Call.Details.CAPABILITY_MERGE_CONFERENCE != 0
            if (canHeld && !canActive) {
                tryConferenceBidirectional(held, active)
            } else {
                tryConferenceBidirectional(active, held)
            }
        } else {
            val callWithConferenceable = live.find {
                try { it.conferenceableCalls?.isNotEmpty() == true } catch (_: Throwable) { false }
            }
            val conferenceTarget = try {
                callWithConferenceable?.conferenceableCalls?.firstOrNull()
            } catch (_: Throwable) {
                null
            }
            if (callWithConferenceable != null && conferenceTarget != null) {
                try { callWithConferenceable.conference(conferenceTarget) } catch (_: Throwable) {}
                return
            }
            val other = live.firstOrNull { it !== currentCall }
            if (currentCall != null && other != null) {
                tryConferenceBidirectional(currentCall, other)
            }
        }
    }

    fun isConferenceCall(call: Call?): Boolean {
        if (call == null) return false
        val hasFamily = try {
            call.children?.isNotEmpty() == true || call.parent != null
        } catch (_: Throwable) {
            false
        }
        if (hasFamily) return true
        val details = call.details ?: return false
        val properties = details.callProperties
        val hasConferenceProperty = (properties and Call.Details.PROPERTY_CONFERENCE != 0) ||
            (properties and Call.Details.PROPERTY_GENERIC_CONFERENCE != 0) ||
            details.hasProperty(Call.Details.PROPERTY_CONFERENCE) ||
            details.hasProperty(Call.Details.PROPERTY_GENERIC_CONFERENCE)
        if (hasConferenceProperty) return true

        val capabilities = details.callCapabilities
        if (capabilities and Call.Details.CAPABILITY_MANAGE_CONFERENCE != 0) return true

        val extras = details.extras
        if (extras != null) {
            if (extras.getBoolean("android.telecom.extra.IS_CONFERENCE", false)) return true
            val participants = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                extras.getParcelableArrayList("android.telecom.extra.CONFERENCE_PARTICIPANTS", android.net.Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                extras.getParcelableArrayList<android.net.Uri>("android.telecom.extra.CONFERENCE_PARTICIPANTS")
            }
            if (participants != null && participants.size > 1) return true
        }
        return false
    }

    fun selectPreferredActiveCall(activeCalls: List<Call>): Call? {
        return activeCalls.find { it.children?.isNotEmpty() == true || isConferenceCall(it) }
            ?: activeCalls.find { it.compatState() == Call.STATE_ACTIVE }
            ?: activeCalls.find { it.compatState() in OUTGOING_OR_RINGING_STATES }
            ?: activeCalls.find { it.compatState() == Call.STATE_HOLDING }
            ?: activeCalls.find { it.compatState() == Call.STATE_DISCONNECTING }
            ?: activeCalls.firstOrNull()
    }

    fun shouldKeepWaitingCall(
        waiting: Call,
        current: Call?,
        allCalls: List<Call>,
        callerNumber: String,
        callerName: String,
        appContext: Context?
    ): Boolean {
        if (waiting.compatState() != Call.STATE_RINGING) return false
        if (current == null || current == waiting) return false
        if (current.compatState() !in ACTIVE_WAITING_HOST_STATES) return false
        if (PhoneFormatHelper.isSameCallOrCaller(waiting, current, callerNumber, callerName, appContext)) return false
        val isSameAsAnyActive = allCalls.any {
            it != waiting && it.compatState() in ACTIVE_WAITING_HOST_STATES &&
                PhoneFormatHelper.isSameCallOrCaller(waiting, it, callerNumber, callerName, appContext)
        }
        return !isSameAsAnyActive
    }

    fun isCallWaitingEnabled(context: Context?): Boolean {
        return context?.let { DirectBootPrefs.getPrefs(it, "dialer_prefs") }
            ?.getBoolean("call_waiting_enabled", true) ?: true
    }

    fun collectAllKnownCalls(trackedCalls: List<Call>, inCallService: InCallService?): List<Call> {
        return buildList {
            val seen = IdentityHashMap<Call, Boolean>()
            trackedCalls.forEach { if (seen.put(it, true) == null) add(it) }
            try {
                inCallService?.calls?.forEach { if (seen.put(it, true) == null) add(it) }
            } catch (_: Exception) {}
        }
    }

    fun resolveCallerDetailsAsync(
        scope: CoroutineScope,
        ctx: Context,
        number: String,
        cnap: String,
        onNameResolved: (String) -> Unit,
        onPhotoResolved: (String) -> Unit,
        onLabelResolved: (String) -> Unit,
        onIdentitySourceResolved: (CallerIdentitySource) -> Unit = {}
    ): Job = scope.launch {
        val resolvedName = getContactNameFromNumber(ctx, number)
        if (!resolvedName.isNullOrBlank()) {
            onNameResolved(resolvedName)
            onIdentitySourceResolved(CallerIdentitySource.SAVED_CONTACT)
            val contact = ContactCache.getContact(number)
            if (contact != null) {
                if (contact.photoUri.isNotBlank()) onPhotoResolved(contact.photoUri)
                if (contact.label.isNotBlank()) onLabelResolved(contact.label)
            }
            return@launch
        }
        if (cnap.isNotBlank()) {
            onNameResolved(cnap)
            onIdentitySourceResolved(CallerIdentitySource.CARRIER_ID)
            return@launch
        }
        val dbCnap = getSavedCnapName(ctx, number)
        if (!dbCnap.isNullOrBlank()) {
            onNameResolved(dbCnap)
            onIdentitySourceResolved(CallerIdentitySource.CARRIER_ID)
        }
    }

    fun persistCnap(scope: CoroutineScope, ctx: Context, number: String, cnap: String) {
        val digits = number.filter { it.isDigit() }
        if (digits.isEmpty() || cnap.isBlank()) return
        scope.launch {
            try {
                AppDatabase.getDatabase(ctx).dialerDao().upsertCnapSettingCapped("cnap_$digits", cnap)
            } catch (_: Exception) {}
        }
    }

    fun resolveCnapAsync(
        scope: CoroutineScope,
        ctx: Context,
        number: String,
        onCnapResolved: (String) -> Unit
    ): Job = scope.launch {
        val dbCnap = getSavedCnapName(ctx, number)
        if (!dbCnap.isNullOrBlank()) onCnapResolved(dbCnap)
    }
}
