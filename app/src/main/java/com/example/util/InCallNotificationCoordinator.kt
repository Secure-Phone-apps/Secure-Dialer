/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example.util

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telecom.Call
import android.telecom.CallAudioState
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import com.example.CallManager
import com.example.ContactCache
import com.example.InCallActivity
import com.example.MyInCallService
import com.example.R
import com.example.data.AppDatabase
import com.example.data.DialerDao
import com.example.getContactNameFromNumber
import com.example.getSavedCnapNameSync
import com.example.model.CallRecording
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File

internal object InCallNotificationCoordinator {

    fun initNotificationChannels(context: Context, nm: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try { nm.deleteNotificationChannel("incoming_call_channel_v2") } catch (_: Exception) {}
            try { nm.deleteNotificationChannel("incoming_call_channel_v3") } catch (_: Exception) {}
            try { nm.deleteNotificationChannel("incoming_call_shade_channel_v1") } catch (_: Exception) {}

            try {
                val incomingChannel = NotificationChannel(
                    MyInCallService.CHANNEL_INCOMING,
                    context.getString(R.string.notif_channel_incoming_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = context.getString(R.string.notif_channel_incoming_desc)
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setBypassDnd(true)
                }

                // Android 10-16 silently drops fullScreenIntent on channels below IMPORTANCE_HIGH.
                val incomingShadeChannel = NotificationChannel(
                    MyInCallService.CHANNEL_INCOMING_SHADE,
                    context.getString(R.string.notif_channel_incoming_shade_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = context.getString(R.string.notif_channel_incoming_shade_desc)
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setBypassDnd(true)
                    setShowBadge(false)
                }

                nm.createNotificationChannels(listOf(
                    incomingChannel,
                    incomingShadeChannel,
                    NotificationChannel(
                        MyInCallService.CHANNEL_ACTIVE,
                        context.getString(R.string.notif_channel_active_name),
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = context.getString(R.string.notif_channel_active_desc)
                        setShowBadge(false)
                    },
                    NotificationChannel(
                        MyInCallService.CHANNEL_MISSED,
                        context.getString(R.string.notif_channel_missed_name),
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description = context.getString(R.string.notif_channel_missed_desc)
                    }
                ))
            } catch (_: Exception) {}
        }
    }

    fun buildIncomingCallNotification(
        service: MyInCallService,
        call: Call,
        isCallWaiting: Boolean = false,
        decision: IncomingCallPresentationDecision = IncomingCallPresentationDecision(
            launchFullScreenUi = false,
            wakeScreen = false,
            attachFullScreenIntent = false,
            useSilentShadeNotification = false
        )
    ): Notification {
        val number = call.details?.handle?.schemeSpecificPart?.trim().orEmpty()
        val displayName = resolveCallerDisplayName(service, call, number)
            .ifBlank { service.getString(R.string.unknown) }
        val safeKey = number.ifBlank { displayName }

        val contentIntent = PendingIntent.getActivity(
            service, 101,
            Intent(service, InCallActivity::class.java).apply {
                action = MyInCallService.ACTION_INCOMING_CALL
                setPackage(service.packageName)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_USER_ACTION
                putExtra(MyInCallService.EXTRA_SHOW_CALL, true)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val declinePendingIntent = if (isCallWaiting) {
            PendingIntent.getService(
                service, 104,
                Intent(service, MyInCallService::class.java).apply {
                    setPackage(service.packageName)
                    action = MyInCallService.ACTION_DECLINE_WAITING
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        } else {
            PendingIntent.getService(
                service, 102,
                Intent(service, MyInCallService::class.java).apply {
                    setPackage(service.packageName)
                    action = MyInCallService.ACTION_DECLINE
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }

        val answerPendingIntent = if (isCallWaiting) {
            PendingIntent.getActivity(
                service, 105,
                Intent(service, InCallActivity::class.java).apply {
                    action = MyInCallService.ACTION_ANSWER_WAITING
                    setPackage(service.packageName)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(MyInCallService.EXTRA_SHOW_CALL, true)
                    putExtra(MyInCallService.EXTRA_ANSWER_WAITING, true)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        } else {
            PendingIntent.getActivity(
                service, 103,
                Intent(service, InCallActivity::class.java).apply {
                    action = MyInCallService.ACTION_ANSWER
                    setPackage(service.packageName)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(MyInCallService.EXTRA_SHOW_CALL, true)
                    putExtra(MyInCallService.EXTRA_ANSWER, true)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }

        if (isCallWaiting) {
            val title = service.getString(R.string.call_waiting_title)
            val text = "$displayName\n${service.getString(R.string.call_waiting_notice)}"
            return NotificationCompat.Builder(service, MyInCallService.CHANNEL_INCOMING)
                .setSmallIcon(android.R.drawable.sym_call_incoming)
                .setContentTitle(title)
                .setContentText(service.getString(R.string.notif_incoming_call_from, displayName))
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(contentIntent)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, service.getString(R.string.btn_decline), declinePendingIntent)
                .addAction(android.R.drawable.sym_action_call, service.getString(R.string.btn_answer), answerPendingIntent)
                .build()
        }

        val channelId = if (decision.useSilentShadeNotification) {
            MyInCallService.CHANNEL_INCOMING_SHADE
        } else {
            MyInCallService.CHANNEL_INCOMING
        }
        val priority = NotificationCompat.PRIORITY_MAX

        return try {
            val caller = Person.Builder().setName(displayName).setKey(safeKey).build()
            val style = NotificationCompat.CallStyle.forIncomingCall(caller, declinePendingIntent, answerPendingIntent)
            NotificationCompat.Builder(service, channelId)
                .setSmallIcon(android.R.drawable.sym_call_incoming)
                .setContentTitle(displayName)
                .setContentText(service.getString(R.string.call_status_ringing))
                .addPerson(caller)
                .setStyle(style)
                .setPriority(priority)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(contentIntent)
                .also {
                    if (decision.attachFullScreenIntent) {
                        it.setFullScreenIntent(contentIntent, true)
                    }
                }
                .build()
        } catch (_: Throwable) {
            // Fallback for OEM ROMs that reject CallStyle due to strict Person/channel constraints
            NotificationCompat.Builder(service, channelId)
                .setSmallIcon(android.R.drawable.sym_call_incoming)
                .setContentTitle(service.getString(R.string.notification_incoming_call_title))
                .setContentText(service.getString(R.string.notif_incoming_call_from, displayName))
                .setStyle(NotificationCompat.BigTextStyle().bigText(displayName))
                .setPriority(priority)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(contentIntent)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, service.getString(R.string.btn_decline), declinePendingIntent)
                .addAction(android.R.drawable.sym_action_call, service.getString(R.string.btn_answer), answerPendingIntent)
                .also {
                    if (decision.attachFullScreenIntent) {
                        it.setFullScreenIntent(contentIntent, true)
                    }
                }
                .build()
        }
    }

    fun showIncomingCallNotification(
        service: MyInCallService,
        nm: NotificationManager,
        call: Call,
        isCallWaiting: Boolean = false,
        decision: IncomingCallPresentationDecision = IncomingCallPresentationDecision(
            launchFullScreenUi = false,
            wakeScreen = false,
            attachFullScreenIntent = false,
            useSilentShadeNotification = false
        )
    ): Boolean {
        return try {
            val notification = buildIncomingCallNotification(service, call, isCallWaiting, decision)
            nm.notify(MyInCallService.NOTIFICATION_ID_INCOMING, notification)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun buildActiveCallNotification(
        service: MyInCallService,
        call: Call,
        recordingOverride: Boolean? = null
    ): Notification {
        val number = call.details?.handle?.schemeSpecificPart?.trim().orEmpty()
        val displayName = resolveCallerDisplayName(service, call, number)
            .ifBlank { service.getString(R.string.unknown) }

        val contentPendingIntent = PendingIntent.getActivity(
            service, 200,
            Intent(service, InCallActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(MyInCallService.EXTRA_SHOW_CALL, true)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val hangUpPendingIntent = PendingIntent.getService(
            service, 201,
            Intent(service, MyInCallService::class.java).apply { action = MyInCallService.ACTION_HANG_UP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val recordPendingIntent = PendingIntent.getService(
            service, 202,
            Intent(service, MyInCallService::class.java).apply { action = MyInCallService.ACTION_TOGGLE_RECORD },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val speakerPendingIntent = PendingIntent.getService(
            service, 203,
            Intent(service, MyInCallService::class.java).apply { action = MyInCallService.ACTION_TOGGLE_SPEAKER },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val mutePendingIntent = PendingIntent.getService(
            service, 204,
            Intent(service, MyInCallService::class.java).apply { action = MyInCallService.ACTION_TOGGLE_MUTE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val isMuted = CallManager.audioState.value?.isMuted ?: false
        val isSpeaker = (CallManager.audioState.value?.route ?: CallAudioState.ROUTE_EARPIECE) == CallAudioState.ROUTE_SPEAKER
        val isRecording = recordingOverride ?: CallAudioRecorder.isRecording.value
        val isConference = CallManager.isConference(call) || CallManager.isConferenceActive.value

        val recordTitle = if (isRecording) service.getString(R.string.notif_action_stop_rec) else service.getString(R.string.notif_action_record)
        val speakerTitle = if (isSpeaker) service.getString(R.string.notif_action_earpiece) else service.getString(R.string.speaker)
        val muteTitle = if (isMuted) service.getString(R.string.notif_action_unmute) else service.getString(R.string.mute)

        val titlePrefix = if (isConference) service.getString(R.string.call_status_conference) else service.getString(R.string.call_status_ongoing)
        val contentTitle = if (isRecording) service.getString(R.string.notif_title_recording_suffix, titlePrefix) else titlePrefix
        val baseContentText = if (isConference) {
            service.getString(R.string.notif_conference_active_text, displayName)
        } else {
            service.getString(R.string.notif_call_active_text, displayName)
        }
        val contentText = if (isRecording) {
            service.getString(R.string.notif_title_recording_suffix, baseContentText)
        } else {
            baseContentText
        }

        val builder = NotificationCompat.Builder(service, MyInCallService.CHANNEL_ACTIVE)
            .setSmallIcon(android.R.drawable.sym_action_call)
            .setContentTitle(contentTitle)
            .setContentText(contentText)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentPendingIntent)

        val activeStart = CallManager.activeStartTimestamp.value
        if (call.compatState() == Call.STATE_ACTIVE && activeStart > 0L) {
            builder.setWhen(activeStart)
                .setShowWhen(true)
                .setUsesChronometer(true)
        } else {
            builder.setShowWhen(false)
        }

        return try {
            val callerPerson = Person.Builder()
                .setName(displayName)
                .setKey(number.ifBlank { displayName })
                .build()
            val ongoingStyle = NotificationCompat.CallStyle.forOngoingCall(callerPerson, hangUpPendingIntent)
            builder
                .addPerson(callerPerson)
                .setStyle(ongoingStyle)
                .addAction(android.R.drawable.ic_btn_speak_now, recordTitle, recordPendingIntent)
                .addAction(android.R.drawable.stat_notify_call_mute, muteTitle, mutePendingIntent)
                .addAction(android.R.drawable.stat_sys_speakerphone, speakerTitle, speakerPendingIntent)
                .build()
        } catch (_: Throwable) {
            builder
                .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, service.getString(R.string.btn_hangup), hangUpPendingIntent)
                .addAction(android.R.drawable.stat_notify_call_mute, muteTitle, mutePendingIntent)
                .addAction(android.R.drawable.stat_sys_speakerphone, speakerTitle, speakerPendingIntent)
                .build()
        }
    }

    fun toggleCallRecordingFromNotification(
        service: MyInCallService,
        serviceScope: CoroutineScope,
        refreshActiveNotification: (Call) -> Unit
    ) {
        val isRec = CallAudioRecorder.isRecording.value
        val prefs = DirectBootPrefs.getPrefs(service, "dialer_prefs")
        val chimeEnabled = prefs.getBoolean("recording_chime_enabled", false)
        val autoTune = prefs.getBoolean("auto_tune_recording_volume", true)

        if (isRec) {
            RecordingFeedbackHelper.triggerRecordingStopFeedback(service, chimeEnabled)
            val result = CallAudioRecorder.stopRecording(service)
            if (autoTune) {
                CallAudioHelper.restoreAudioState(service, service)
            }
            val file = result.file
            if (file != null && file.exists() && file.length() > 128L) {
                val durationSec = result.durationSeconds.coerceAtLeast(1L)
                val number = CallManager.callerNumber.value.ifEmpty {
                    file.name.removeSuffix(".enc").substringBeforeLast('.').removePrefix("REC_").split("_").firstOrNull()
                        ?.filter { it.isDigit() }?.ifEmpty { "Unknown" } ?: "Unknown"
                }
                val name = CallManager.callerName.value.ifEmpty { number }
                val timestamp = CallAudioRecorder.formatRecordingTimestamp(service)

                val recording = CallRecording(
                    number = number,
                    name = name,
                    timestamp = timestamp,
                    duration = durationSec,
                    filePath = file.absolutePath
                )

                val autoExportPref = prefs.getBoolean("is_auto_export_recordings_enabled", false)
                serviceScope.launch {
                    try {
                        val dao = AppDatabase.getDatabase(service).dialerDao()
                        persistNotificationRecording(
                            context = service.applicationContext,
                            dao = dao,
                            recording = recording,
                            file = file,
                            autoExportFallback = autoExportPref
                        )
                    } catch (_: Exception) {}
                }
            }
        } else {
            // Elevate foreground service to include MICROPHONE type BEFORE opening AudioRecord/MediaRecorder (Android 14+ requirement)
            service.elevateForegroundForMicrophone()
            RecordingFeedbackHelper.triggerRecordingStartFeedback(service, chimeEnabled)
            if (autoTune) {
                CallAudioHelper.prepareSpeakerForRecording(service, service, CallManager.audioState.value)
            }
            val number = CallManager.callerNumber.value.ifEmpty { "Unknown" }
            CallAudioRecorder.startRecording(service, number)
        }
        CallManager.currentCall.value?.let(refreshActiveNotification)
    }

    fun resolveCallerDisplayName(context: Context, call: Call, number: String): String {
        val cnapName = call.details?.callerDisplayName
        if (number.isBlank()) {
            return cnapName?.takeIf { it.isNotBlank() } ?: context.getString(R.string.unknown)
        }
        val contactName = getContactNameFromNumber(context, number)
        val savedCnap = if (contactName == null && cnapName.isNullOrBlank()) {
            getSavedCnapNameSync(context, number)
        } else null

        return when {
            !contactName.isNullOrBlank() -> contactName
            !cnapName.isNullOrBlank() -> cnapName
            !savedCnap.isNullOrBlank() -> savedCnap
            else -> number.trim()
        }
    }

    fun persistCnapIfPresent(context: Context, serviceScope: CoroutineScope, call: Call) {
        val number = call.details?.handle?.schemeSpecificPart ?: return
        val cnapName = call.details?.callerDisplayName ?: return
        val digits = number.filter { it.isDigit() }
        if (cnapName.isNotBlank() && digits.isNotEmpty()) {
            ContactCache.putCnapName(number, cnapName)
            serviceScope.launch {
                try {
                    AppDatabase.getDatabase(context)
                        .dialerDao()
                        .upsertCnapSettingCapped("cnap_$digits", cnapName)
                } catch (_: Exception) {}
            }
        }
    }

    suspend fun persistNotificationRecording(
        context: Context,
        dao: DialerDao,
        recording: CallRecording,
        file: File,
        autoExportFallback: Boolean = false
    ) {
        if (dao.getCallRecordingByPath(file.absolutePath) == null) {
            dao.insertCallRecording(recording)
        }
        val autoExport = dao.getSetting("is_auto_export_recordings_enabled")
            ?.toBooleanStrictOrNull() ?: autoExportFallback
        if (autoExport) {
            CallAudioRecorder.exportRecordingToPublicDownloads(context, file)
        }
    }
}
