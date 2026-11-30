/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example.util

import android.content.Context
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import com.example.ContactCache
import com.example.MyInCallService
import com.example.data.AppDatabase
import com.example.getContactNameFromNumber
import com.example.getSavedCnapName
import com.example.model.CallRecording
import com.example.model.PostCallData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import java.util.IdentityHashMap

internal object CallManagerHelper {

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

    fun isConferenceCall(call: Call?): Boolean {
        if (call == null) return false
        if (call.children?.isNotEmpty() == true || call.parent != null) return true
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
            val participants = extras.getParcelableArrayList<android.net.Uri>("android.telecom.extra.CONFERENCE_PARTICIPANTS")
            if (participants != null && participants.size > 1) return true
        }
        return false
    }

    fun selectPreferredActiveCall(activeCalls: List<Call>): Call? {
        return activeCalls.find { it.children?.isNotEmpty() == true || isConferenceCall(it) }
            ?: activeCalls.find { it.state == Call.STATE_ACTIVE }
            ?: activeCalls.find {
                it.state in listOf(
                    Call.STATE_DIALING,
                    Call.STATE_CONNECTING,
                    Call.STATE_NEW,
                    Call.STATE_SELECT_PHONE_ACCOUNT,
                    Call.STATE_RINGING
                )
            }
            ?: activeCalls.find { it.state == Call.STATE_HOLDING }
            ?: activeCalls.find { it.state == Call.STATE_DISCONNECTING }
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
        if (waiting.state != Call.STATE_RINGING) return false
        if (current == null || current == waiting) return false
        val liveStates = listOf(Call.STATE_ACTIVE, Call.STATE_HOLDING, Call.STATE_DIALING, Call.STATE_CONNECTING)
        if (current.state !in liveStates) return false
        if (PhoneFormatHelper.isSameCallOrCaller(waiting, current, callerNumber, callerName, appContext)) return false
        val isSameAsAnyActive = allCalls.any {
            it != waiting && it.state in liveStates &&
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
        onLabelResolved: (String) -> Unit
    ): Job = scope.launch {
        val resolvedName = getContactNameFromNumber(ctx, number)
        if (!resolvedName.isNullOrBlank()) {
            onNameResolved(resolvedName)
            val contact = ContactCache.getContact(number)
            if (contact != null) {
                if (contact.photoUri.isNotBlank()) onPhotoResolved(contact.photoUri)
                if (contact.label.isNotBlank()) onLabelResolved(contact.label)
            }
            return@launch
        }
        if (cnap.isNotBlank()) {
            onNameResolved(cnap)
            return@launch
        }
        val dbCnap = getSavedCnapName(ctx, number)
        if (!dbCnap.isNullOrBlank()) {
            onNameResolved(dbCnap)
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

    fun autoStartRecordingIfNeeded(
        ctx: Context,
        inCallService: InCallService?,
        audioState: CallAudioState?,
        callerNumber: String
    ) {
        if (CallAudioRecorder.isRecording.value) return
        val prefs = DirectBootPrefs.getPrefs(ctx, "dialer_prefs")
        if (prefs.getBoolean("is_auto_record_calls_enabled", false)) {
            val service = inCallService as? MyInCallService
            service?.elevateForegroundForMicrophone()
            val chime = prefs.getBoolean("recording_chime_enabled", false)
            val autoTune = prefs.getBoolean("auto_tune_recording_volume", true)
            RecordingFeedbackHelper.triggerRecordingStartFeedback(ctx, chime)
            if (autoTune) CallAudioHelper.prepareSpeakerForRecording(ctx, inCallService, audioState)
            CallAudioRecorder.startRecording(ctx, callerNumber.ifEmpty { "Unknown" })
            service?.refreshActiveCallNotificationIfLive()
        }
    }

    fun autoStopRecordingIfNeeded(
        scope: CoroutineScope,
        ctx: Context,
        inCallService: InCallService?,
        callerNumber: String,
        callerName: String,
        completedRecordings: MutableSharedFlow<CallRecording>
    ): Job? {
        val result = CallAudioRecorder.stopRecording(ctx)
        CallAudioHelper.restoreAudioState(ctx, inCallService)

        val file = result.file ?: return null
        if (!file.exists() || file.length() <= 128L) return null

        val durationSec = result.durationSeconds.coerceAtLeast(1L)
        val number = callerNumber.ifEmpty {
            file.name.removeSuffix(".enc").substringBeforeLast('.').removePrefix("REC_").split("_").firstOrNull()
                ?.filter { it.isDigit() }?.ifEmpty { "Unknown" } ?: "Unknown"
        }
        val name = callerName.ifEmpty { number }
        val timestamp = CallAudioRecorder.formatRecordingTimestamp(ctx)

        val recording = CallRecording(
            number = number,
            name = name,
            timestamp = timestamp,
            duration = durationSec,
            filePath = file.absolutePath
        )

        return scope.launch {
            try {
                val db = AppDatabase.getDatabase(ctx)
                val existing = db.dialerDao().getCallRecordingByPath(file.absolutePath)
                val savedId = existing?.id ?: db.dialerDao().insertCallRecording(recording).toInt()
                val autoExport = db.dialerDao().getSetting("is_auto_export_recordings_enabled")?.toBooleanStrictOrNull() ?: false
                if (autoExport) CallAudioRecorder.exportRecordingToPublicDownloads(ctx, file)
                completedRecordings.tryEmit(recording.copy(id = savedId))
            } catch (_: Exception) {}
        }
    }
}
