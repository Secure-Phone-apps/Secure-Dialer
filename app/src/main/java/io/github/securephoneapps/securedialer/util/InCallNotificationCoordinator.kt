/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.util

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.telecom.Call
import android.telecom.CallAudioState
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import io.github.securephoneapps.securedialer.CallManager
import io.github.securephoneapps.securedialer.ContactCache
import io.github.securephoneapps.securedialer.InCallActivity
import io.github.securephoneapps.securedialer.MyInCallService
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.data.DialerDao
import io.github.securephoneapps.securedialer.getContactNameFromNumber
import io.github.securephoneapps.securedialer.getSavedCnapNameSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal object InCallNotificationCoordinator {

    fun initNotificationChannels(context: Context, nm: NotificationManager) {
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

        val inCallUiVisible = CallManager.isInCallUiVisible.value

        if (isCallWaiting) {
            val title = service.getString(R.string.call_waiting_title)
            val text = "$displayName\n${service.getString(R.string.call_waiting_notice)}"
            val waitingChannelId = if (inCallUiVisible) {
                MyInCallService.CHANNEL_INCOMING_SHADE
            } else {
                MyInCallService.CHANNEL_INCOMING
            }
            val waitingPriority = if (inCallUiVisible) {
                NotificationCompat.PRIORITY_LOW
            } else {
                NotificationCompat.PRIORITY_MAX
            }
            return NotificationCompat.Builder(service, waitingChannelId)
                .setSmallIcon(android.R.drawable.sym_call_incoming)
                .setContentTitle(title)
                .setContentText(service.getString(R.string.notif_incoming_call_from, displayName))
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(waitingPriority)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setSilent(inCallUiVisible)
                .setOnlyAlertOnce(inCallUiVisible)
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(contentIntent)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, service.getString(R.string.btn_decline), declinePendingIntent)
                .addAction(android.R.drawable.sym_action_call, service.getString(R.string.btn_answer), answerPendingIntent)
                .build()
        }

        val demoteHeadsUp = decision.useSilentShadeNotification || inCallUiVisible
        val channelId = if (demoteHeadsUp) {
            MyInCallService.CHANNEL_INCOMING_SHADE
        } else {
            MyInCallService.CHANNEL_INCOMING
        }
        val priority = when {
            inCallUiVisible -> NotificationCompat.PRIORITY_LOW
            decision.useSilentShadeNotification -> NotificationCompat.PRIORITY_DEFAULT
            else -> NotificationCompat.PRIORITY_MAX
        }
        val shouldAttachFullScreenIntent = decision.attachFullScreenIntent && !inCallUiVisible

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
                .setSilent(demoteHeadsUp)
                .setOnlyAlertOnce(inCallUiVisible)
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(contentIntent)
                .also {
                    if (shouldAttachFullScreenIntent) {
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
                .setSilent(demoteHeadsUp)
                .setOnlyAlertOnce(inCallUiVisible)
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(contentIntent)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, service.getString(R.string.btn_decline), declinePendingIntent)
                .addAction(android.R.drawable.sym_action_call, service.getString(R.string.btn_answer), answerPendingIntent)
                .also {
                    if (shouldAttachFullScreenIntent) {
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
        call: Call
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

        val audioState = CallManager.audioState.value
        val isMuted = audioState?.isMuted ?: false
        val currentRoute = audioState?.route ?: CallAudioState.ROUTE_EARPIECE
        val supportedMask = audioState?.supportedRouteMask ?: 0
        val isSpeaker = currentRoute == CallAudioState.ROUTE_SPEAKER
        val isBluetooth = currentRoute == CallAudioState.ROUTE_BLUETOOTH
        val isConference = CallManager.isConference(call) || CallManager.isConferenceActive.value

        val speakerTitle = when {
            !isSpeaker -> service.getString(R.string.speaker)
            CallAudioRouteCoordinator.shouldLabelSpeakerOffAsBluetooth(
                isSpeaker = true,
                supportedRouteMask = supportedMask,
                autoRouteEnabled = CallAudioRouteCoordinator.isAutoRouteBluetoothEnabled(service)
            ) -> service.getString(R.string.bluetooth)
            else -> service.getString(R.string.notif_action_earpiece)
        }
        val muteTitle = if (isMuted) service.getString(R.string.notif_action_unmute) else service.getString(R.string.mute)

        val contentTitle = if (isConference) service.getString(R.string.call_status_conference) else service.getString(R.string.call_status_ongoing)
        val baseContentText = if (isConference) {
            service.getString(R.string.notif_conference_active_text, displayName)
        } else {
            service.getString(R.string.notif_call_active_text, displayName)
        }
        val contentText = if (isBluetooth) {
            val activeBtName = CallAudioRouteCoordinator.resolveActiveBluetoothEndpointName(
                currentEndpointRaw = CallManager.currentCallEndpoint.value,
                endpointsRaw = CallManager.getAvailableEndpointsSnapshot()
            )
            val btRouteText = if (activeBtName != null) {
                service.getString(R.string.notif_on_bluetooth_device, activeBtName)
            } else {
                service.getString(R.string.notif_on_bluetooth)
            }
            "$baseContentText • $btRouteText"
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



    fun resolveCallerDisplayName(context: Context, call: Call, number: String): String {
        val rawCnap = call.details?.callerDisplayName
        if (number.isBlank()) {
            return rawCnap?.takeIf { it.isNotBlank() } ?: context.getString(R.string.unknown)
        }
        val cnapName = rawCnap?.takeIf {
            it.isNotBlank() && !PhoneFormatHelper.isSameCallerNumberText(it, number, context)
        }
        val contactName = getContactNameFromNumber(context, number)
        val savedCnap = if (contactName == null && cnapName.isNullOrBlank()) {
            getSavedCnapNameSync(number)?.takeIf {
                !PhoneFormatHelper.isSameCallerNumberText(it, number, context)
            }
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
        if (cnapName.isNotBlank() &&
            digits.isNotEmpty() &&
            !PhoneFormatHelper.isSameCallerNumberText(cnapName, number, context)
        ) {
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

}
