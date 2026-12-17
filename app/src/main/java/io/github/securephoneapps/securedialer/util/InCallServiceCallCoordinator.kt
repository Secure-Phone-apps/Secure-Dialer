/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.util

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import android.telecom.Call
import android.telecom.CallAudioState
import io.github.securephoneapps.securedialer.CallManager
import io.github.securephoneapps.securedialer.InCallActivity
import io.github.securephoneapps.securedialer.MyInCallService
import io.github.securephoneapps.securedialer.data.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal class InCallServiceCallCoordinator(
    private val service: MyInCallService,
    private val nm: NotificationManager,
    private val serviceScope: CoroutineScope,
    private val audioCoordinator: InCallServiceAudioCoordinator
) {
    private var isForegroundServiceRunning = false
    private var activeForegroundNotificationId: Int? = null

    @Synchronized
    private fun startForegroundInternal(
        notificationId: Int,
        notification: Notification
    ): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                service.startForeground(
                    notificationId,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
                )
            } else {
                service.startForeground(notificationId, notification)
            }
            isForegroundServiceRunning = true
            activeForegroundNotificationId = notificationId
            true
        } catch (_: Exception) {
            try {
                nm.notify(notificationId, notification)
            } catch (_: Throwable) {}
            false
        }
    }

    @Synchronized
    fun startIncomingForeground(notification: Notification): Boolean {
        if (activeForegroundNotificationId == MyInCallService.NOTIFICATION_ID_ACTIVE) {
            try { nm.cancel(MyInCallService.NOTIFICATION_ID_ACTIVE) } catch (_: Exception) {}
        }
        return startForegroundInternal(
            notificationId = MyInCallService.NOTIFICATION_ID_INCOMING,
            notification = notification
        )
    }

    @Synchronized
    fun startInCallForeground(notification: Notification) {
        if (activeForegroundNotificationId == MyInCallService.NOTIFICATION_ID_INCOMING) {
            try { nm.cancel(MyInCallService.NOTIFICATION_ID_INCOMING) } catch (_: Exception) {}
        }
        startForegroundInternal(
            notificationId = MyInCallService.NOTIFICATION_ID_ACTIVE,
            notification = notification
        )
    }

    @Synchronized
    fun stopInCallForeground() {
        try {
            if (isForegroundServiceRunning) {
                service.stopForeground(Service.STOP_FOREGROUND_REMOVE)
                isForegroundServiceRunning = false
                activeForegroundNotificationId = null
            }
        } catch (_: Exception) {}
    }

    fun launchCallScreen(
        answerOnLaunch: Boolean,
        answerWaitingOnLaunch: Boolean = false
    ): Boolean {
        return try {
            val intent = Intent(service, InCallActivity::class.java).apply {
                action = when {
                    answerWaitingOnLaunch -> MyInCallService.ACTION_ANSWER_WAITING
                    answerOnLaunch -> MyInCallService.ACTION_ANSWER
                    else -> MyInCallService.ACTION_INCOMING_CALL
                }
                setPackage(service.packageName)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_USER_ACTION
                putExtra(MyInCallService.EXTRA_SHOW_CALL, true)
                if (answerOnLaunch) putExtra(MyInCallService.EXTRA_ANSWER, true)
                if (answerWaitingOnLaunch) putExtra(MyInCallService.EXTRA_ANSWER_WAITING, true)
            }
            service.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun handleStartAction(
        action: String?,
        showActiveNotification: (Call) -> Unit
    ) {
        when (action) {
            MyInCallService.ACTION_HANG_UP, MyInCallService.ACTION_DECLINE -> {
                audioCoordinator.stopRinging()
                FlashLightManager.stopFlashing(service)
                nm.cancel(MyInCallService.NOTIFICATION_ID_INCOMING)
                CallManager.disconnect()

                val hasPendingTelecomCalls = try {
                    service.calls.any { it.compatState() != Call.STATE_DISCONNECTED } ||
                        CallManager.calls.value.any { it.compatState() != Call.STATE_DISCONNECTED }
                } catch (_: Exception) {
                    CallManager.calls.value.any { it.compatState() != Call.STATE_DISCONNECTED }
                }

                if (!hasPendingTelecomCalls) {
                    audioCoordinator.releaseAllWakeLocks()
                    stopInCallForeground()
                    nm.cancel(MyInCallService.NOTIFICATION_ID_ACTIVE)
                } else {
                    serviceScope.launch {
                        delay(6000)
                        val stillAlive = try {
                            service.calls.any { it.compatState() != Call.STATE_DISCONNECTED }
                        } catch (_: Exception) {
                            false
                        }
                        if (!stillAlive) {
                            audioCoordinator.releaseAllWakeLocks()
                            stopInCallForeground()
                            nm.cancel(MyInCallService.NOTIFICATION_ID_ACTIVE)
                        }
                    }
                }
            }
            MyInCallService.ACTION_DECLINE_WAITING -> {
                audioCoordinator.stopCallWaitingTone()
                CallManager.rejectWaitingCall()
                nm.cancel(MyInCallService.NOTIFICATION_ID_INCOMING)
            }
            MyInCallService.ACTION_ANSWER_WAITING -> {
                audioCoordinator.stopCallWaitingTone()
                nm.cancel(MyInCallService.NOTIFICATION_ID_INCOMING)
                if (LockScreenCallPolicy.shouldPromptUnlockBeforeAnswering(service)) {
                    launchCallScreen(answerOnLaunch = false, answerWaitingOnLaunch = true)
                } else {
                    CallManager.answerWaitingCall(holdCurrent = true)
                    launchCallScreen(answerOnLaunch = false)
                }
            }
            MyInCallService.ACTION_ANSWER -> {
                audioCoordinator.stopRinging()
                if (LockScreenCallPolicy.shouldPromptUnlockBeforeAnswering(service)) {
                    launchCallScreen(answerOnLaunch = true)
                } else {
                    CallManager.answer()
                    launchCallScreen(answerOnLaunch = false)
                }
            }
            MyInCallService.ACTION_TOGGLE_MUTE -> {
                val isMuted = CallManager.audioState.value?.isMuted ?: false
                CallManager.setMuted(!isMuted)
                refreshIfActive(showActiveNotification)
            }
            MyInCallService.ACTION_TOGGLE_SPEAKER -> {
                val isSpeaker = (CallManager.audioState.value?.route ?: CallAudioState.ROUTE_EARPIECE) == CallAudioState.ROUTE_SPEAKER
                CallManager.setSpeaker(!isSpeaker)
                refreshIfActive(showActiveNotification)
            }
        }
    }

    private fun refreshIfActive(showActiveNotification: (Call) -> Unit) {
        val activeCall = CallManager.currentCall.value
        val activeStates = listOf(Call.STATE_ACTIVE, Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_HOLDING)
        if (activeCall != null && activeCall.compatState() in activeStates) {
            showActiveNotification(activeCall)
        } else {
            nm.cancel(MyInCallService.NOTIFICATION_ID_ACTIVE)
        }
    }

    fun scheduleMissedCallFallbackIfNeeded(call: Call, callerNum: String, resolvedName: String) {
        val disconnectedAtMs = System.currentTimeMillis()
        serviceScope.launch {
            delay(450L)
            val prefs = DirectBootPrefs.getPrefs(service.applicationContext, "dialer_prefs")
            val lastTelecomBroadcastMs = prefs.getLong(
                MissedCallNotificationReceiver.PREF_LAST_TELECOM_MISSED_BROADCAST_MS,
                0L
            )
            if (lastTelecomBroadcastMs < disconnectedAtMs - 500L) {
                MissedCallNotificationReceiver.postMissedCallNotification(
                    context = service.applicationContext,
                    nm = nm,
                    count = 1,
                    rawNumber = callerNum,
                    displayName = resolvedName
                )
            }
        }
    }

    fun screenIncomingCallAndPresent(
        call: Call,
        num: String,
        presentation: Int,
        blockedRejectedCalls: MutableSet<Call>,
        onPresentAllowed: (Call, String) -> Unit
    ) {
        serviceScope.launch {
            val shouldBlock = try {
                withTimeoutOrNull(250L) {
                    AppDatabase.retryOpenOnTransientRecoveryIfUnlocked(service.applicationContext)
                    val dao = AppDatabase.getDatabase(service.applicationContext).dialerDao()
                    BlockedNumberContractManager.shouldBlockIncomingCall(
                        context = service.applicationContext,
                        number = num,
                        dao = dao,
                        presentation = presentation
                    )
                } ?: false
            } catch (_: Exception) {
                try {
                    BlockedNumberContractManager.shouldBlockIncomingCall(
                        context = service.applicationContext,
                        number = num,
                        dao = null,
                        presentation = presentation
                    )
                } catch (_: Exception) {
                    false
                }
            }

            withContext(Dispatchers.Main) {
                if (call.compatState() == Call.STATE_DISCONNECTED || CallManager.isPreCancelledCall(call)) {
                    return@withContext
                }
                if (shouldBlock) {
                    blockedRejectedCalls.add(call)
                    audioCoordinator.stopRinging()
                    FlashLightManager.stopFlashing(service)
                    nm.cancel(MyInCallService.NOTIFICATION_ID_INCOMING)
                    try {
                        call.reject(false, null)
                    } catch (_: Exception) {
                        try { call.disconnect() } catch (_: Exception) {}
                    }
                    return@withContext
                }
                onPresentAllowed(call, num)
            }
        }
    }

    fun handleRingingState(
        call: Call,
        blockedRejectedCalls: MutableSet<Call>,
        registerScreenOff: () -> Unit,
        unregisterScreenOff: () -> Unit,
        onRingingStarted: (Long) -> Unit,
        onPresentationDecisionResolved: (IncomingCallPresentationDecision) -> Unit = {},
        showIncomingNotification: (Call, Boolean, IncomingCallPresentationDecision) -> Boolean
    ) {
        registerScreenOff()
        val liveStates = listOf(Call.STATE_ACTIVE, Call.STATE_HOLDING, Call.STATE_DIALING, Call.STATE_CONNECTING)
        val activeCalls = CallManager.calls.value.filter { it != call && it.compatState() in liveStates }
        val current = CallManager.currentCall.value
        val isCurrentlyOnCall = activeCalls.isNotEmpty() || (current != null && current != call && current.compatState() in liveStates)

        val isSameCallerAsActive = activeCalls.any {
            PhoneFormatHelper.isSameCallOrCaller(call, it, CallManager.callerNumber.value, CallManager.callerName.value, service)
        } || (current != null && current != call && PhoneFormatHelper.isSameCallOrCaller(call, current, CallManager.callerNumber.value, CallManager.callerName.value, service))

        if (isCurrentlyOnCall) {
            val incomingNum = call.details?.handle?.schemeSpecificPart ?: ""
            val isEmergency = incomingNum.isNotEmpty() && CallManager.isEmergencyNumber(incomingNum, service)
            val isCallWaitingEnabled = CallManagerHelper.isCallWaitingEnabled(service)
            if (isSameCallerAsActive || (!isCallWaitingEnabled && !isEmergency)) {
                CallManager.updateWaitingCall(null)
                audioCoordinator.stopCallWaitingTone()
                unregisterScreenOff()
                if (!isCallWaitingEnabled && !isEmergency) {
                    blockedRejectedCalls.add(call)
                    try {
                        call.reject(false, null)
                    } catch (_: Exception) {
                        try { call.disconnect() } catch (_: Exception) {}
                    }
                }
            } else {
                CallManager.updateWaitingCall(call)
                audioCoordinator.playCallWaitingTone()
                showIncomingNotification(
                    call,
                    true,
                    IncomingCallPresentationDecision(false, false, false, false)
                )
            }
            return
        }

        val pm = service.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val km = service.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isScreenInteractive = pm?.isInteractive ?: false
        val isKeyguardLocked = km?.isKeyguardLocked ?: false
        val decision = LockScreenCallPolicy.resolveIncomingCallPresentation(
            context = service,
            isScreenInteractive = isScreenInteractive,
            isKeyguardLocked = isKeyguardLocked
        )
        onPresentationDecisionResolved(decision)

        onRingingStarted(android.os.SystemClock.elapsedRealtime())

        val incomingNotification = InCallNotificationCoordinator.buildIncomingCallNotification(
            service = service,
            call = call,
            isCallWaiting = false,
            decision = decision
        )
        val foregroundPromoted = startIncomingForeground(incomingNotification)
        val notificationPosted = if (foregroundPromoted) {
            true
        } else {
            showIncomingNotification(call, false, decision)
        }

        val notificationsEnabled = try {
            androidx.core.app.NotificationManagerCompat.from(service).areNotificationsEnabled()
        } catch (_: Throwable) {
            true
        }
        val canUseFsi = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            CallScreenPermissionHelper.canUseFullScreenIntent(service)
        val fsiDeniedOnAndroid14Plus = decision.attachFullScreenIntent && !canUseFsi

        val shouldLaunchActivity = decision.launchFullScreenUi ||
            !notificationPosted ||
            !notificationsEnabled ||
            fsiDeniedOnAndroid14Plus

        if (shouldLaunchActivity) {
            val launched = launchCallScreen(answerOnLaunch = false)
            if (!launched && !decision.attachFullScreenIntent) {
                showIncomingNotification(
                    call,
                    false,
                    decision.copy(
                        attachFullScreenIntent = canUseFsi,
                        useSilentShadeNotification = false
                    )
                )
            } else if (decision.launchFullScreenUi && !CallManager.isInCallUiVisible.value) {
                // Xiaomi HyperOS/MIUI, OPPO ColorOS, and Vivo FuntouchOS often drop background startActivity()
                // silently without throwing. Verify UI visibility shortly after launch and promote heads-up fallback.
                serviceScope.launch {
                    delay(350L)
                    withContext(Dispatchers.Main) {
                        val stillRinging = call.compatState() == Call.STATE_RINGING &&
                            !CallManager.isDisconnectRequested(call) &&
                            !blockedRejectedCalls.contains(call) &&
                            !CallManager.isPreCancelledCall(call)
                        if (stillRinging && !CallManager.isInCallUiVisible.value) {
                            showIncomingNotification(
                                call,
                                false,
                                IncomingCallPresentationDecision(
                                    launchFullScreenUi = true,
                                    wakeScreen = decision.wakeScreen,
                                    attachFullScreenIntent = canUseFsi,
                                    useSilentShadeNotification = false
                                )
                            )
                            launchCallScreen(answerOnLaunch = false)
                        }
                    }
                }
            }
        }
        if (decision.wakeScreen) {
            audioCoordinator.acquireScreenWakeLock()
        }

        audioCoordinator.startRinging(call)
        FlashLightManager.startFlashing(service)
    }
}
