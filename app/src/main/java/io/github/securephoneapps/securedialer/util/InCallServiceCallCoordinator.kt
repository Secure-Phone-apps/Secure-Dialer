/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.util

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import android.provider.CallLog
import android.telecom.Call
import android.telecom.CallAudioState
import androidx.core.content.ContextCompat
import io.github.securephoneapps.securedialer.CallManager
import io.github.securephoneapps.securedialer.InCallActivity
import io.github.securephoneapps.securedialer.MyInCallService
import io.github.securephoneapps.securedialer.data.AppDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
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
    @Volatile
    private var missedCallFallbackJob: Job? = null
    @Volatile
    private var incomingUiFallbackJob: Job? = null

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
        } catch (e: Exception) {
            DebugLog.w(TAG, "startForeground failed for notificationId=$notificationId", e)
            try {
                nm.notify(notificationId, notification)
            } catch (notifyEx: Exception) {
                DebugLog.w(TAG, "Fallback nm.notify failed for notificationId=$notificationId", notifyEx)
            }
            false
        }
    }

    @Synchronized
    fun startIncomingForeground(notification: Notification): Boolean {
        if (activeForegroundNotificationId == MyInCallService.NOTIFICATION_ID_ACTIVE) {
            try {
                nm.cancel(MyInCallService.NOTIFICATION_ID_ACTIVE)
            } catch (e: Exception) {
                DebugLog.d(TAG, "Failed canceling active notification", e)
            }
        }
        return startForegroundInternal(
            notificationId = MyInCallService.NOTIFICATION_ID_INCOMING,
            notification = notification
        )
    }

    @Synchronized
    fun startInCallForeground(notification: Notification) {
        if (activeForegroundNotificationId == MyInCallService.NOTIFICATION_ID_INCOMING) {
            try {
                nm.cancel(MyInCallService.NOTIFICATION_ID_INCOMING)
            } catch (e: Exception) {
                DebugLog.d(TAG, "Failed canceling incoming notification", e)
            }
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
        } catch (e: Exception) {
            DebugLog.w(TAG, "stopForeground failed", e)
        }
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
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed launching InCallActivity", e)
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
                } catch (e: Exception) {
                    DebugLog.d(TAG, "Failed inspecting service.calls on hangup", e)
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
                        } catch (e: Exception) {
                            DebugLog.d(TAG, "Delayed hangup call inspection failed", e)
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
        val appContext = service.applicationContext
        val numberPresentation = try {
            call.details?.handlePresentation ?: CallLog.Calls.PRESENTATION_ALLOWED
        } catch (_: Exception) {
            CallLog.Calls.PRESENTATION_ALLOWED
        }
        missedCallFallbackJob?.cancel()
        missedCallFallbackJob = serviceScope.launch {
            try {
                delay(MISSED_CALL_FALLBACK_DELAY_MS)
                val prefs = DirectBootPrefs.getPrefs(appContext, "dialer_prefs")
                val lastTelecomBroadcastMs = prefs.getLong(
                    MissedCallNotificationReceiver.PREF_LAST_TELECOM_MISSED_BROADCAST_MS,
                    0L
                )
                if (lastTelecomBroadcastMs < disconnectedAtMs - 500L) {
                    val canPostNotifications = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                        ContextCompat.checkSelfPermission(
                            appContext,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED
                    if (canPostNotifications) {
                        val verifiedSnapshot = withContext(Dispatchers.IO) {
                            MissedCallNotificationReceiver.queryUnreadMissedCalls(appContext)
                        }
                        val fallbackCount = (verifiedSnapshot?.count ?: 1).coerceAtLeast(1)
                        MissedCallNotificationReceiver.postMissedCallNotification(
                            context = appContext,
                            nm = nm,
                            count = fallbackCount,
                            rawNumber = callerNum,
                            displayName = resolvedName,
                            numberPresentation = numberPresentation
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                DebugLog.w(TAG, "Missed-call fallback notification failed", e)
            }
        }
    }

    private suspend fun evaluateIncomingCallBlock(num: String, presentation: Int): Boolean {
        val appContext = service.applicationContext
        var checkedWithoutDao = false

        // On cold start, check system BlockedNumberContract & private/unknown prefs immediately
        // before waiting for SQLCipher key unwrap and Room initialization.
        if (AppDatabase.peekDatabaseOrNull() == null) {
            checkedWithoutDao = true
            val blockedBySystemOrPref = try {
                BlockedNumberContractManager.shouldBlockIncomingCall(
                    context = appContext,
                    number = num,
                    dao = null,
                    presentation = presentation
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                DebugLog.w(TAG, "Pre-DB call screening check failed", e)
                false
            }
            if (blockedBySystemOrPref) return true
        }

        val dbScreeningResult = try {
            withTimeoutOrNull(BLOCKLIST_LOOKUP_TIMEOUT_MS) {
                AppDatabase.awaitWarmUp()
                AppDatabase.retryOpenOnTransientRecoveryIfUnlocked(appContext)
                val dao = AppDatabase.getDatabase(appContext).dialerDao()
                BlockedNumberContractManager.shouldBlockIncomingCall(
                    context = appContext,
                    number = num,
                    dao = dao,
                    presentation = presentation
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            DebugLog.w(TAG, "Cold-start DB blocklist screening failed", e)
            null
        }

        if (dbScreeningResult != null) return dbScreeningResult

        DebugLog.w(TAG, "Blocklist screening timed out or fell back without DB")
        if (checkedWithoutDao) return false

        return try {
            BlockedNumberContractManager.shouldBlockIncomingCall(
                context = appContext,
                number = num,
                dao = null,
                presentation = presentation
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            DebugLog.w(TAG, "Fallback non-DB blocklist screening failed", e)
            false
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
                evaluateIncomingCallBlock(num = num, presentation = presentation)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                DebugLog.w(TAG, "Incoming call screening crashed unexpectedly", e)
                false
            }

            withContext(Dispatchers.Main) {
                if (call.compatState() == Call.STATE_DISCONNECTED ||
                    CallManager.isPreCancelledCall(call) ||
                    CallManager.isDisconnectRequested(call)
                ) {
                    return@withContext
                }
                if (shouldBlock) {
                    blockedRejectedCalls.add(call)
                    audioCoordinator.stopRinging()
                    FlashLightManager.stopFlashing(service)
                    nm.cancel(MyInCallService.NOTIFICATION_ID_INCOMING)
                    try {
                        call.reject(false, null)
                    } catch (rejectEx: Exception) {
                        DebugLog.w(TAG, "call.reject failed for blocked call; disconnecting", rejectEx)
                        try {
                            call.disconnect()
                        } catch (discEx: Exception) {
                            DebugLog.w(TAG, "call.disconnect fallback failed for blocked call", discEx)
                        }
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
                    } catch (rejectEx: Exception) {
                        DebugLog.w(TAG, "Waiting-disabled call.reject failed; disconnecting", rejectEx)
                        try {
                            call.disconnect()
                        } catch (discEx: Exception) {
                            DebugLog.w(TAG, "Waiting-disabled call.disconnect failed", discEx)
                        }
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
        } catch (e: Exception) {
            DebugLog.d(TAG, "Failed querying areNotificationsEnabled", e)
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
                // silently without throwing. Wait briefly for InCallActivity visibility before promoting fallback.
                incomingUiFallbackJob?.cancel()
                incomingUiFallbackJob = serviceScope.launch {
                    try {
                        val becameVisible = withTimeoutOrNull(INCOMING_UI_VISIBILITY_TIMEOUT_MS) {
                            CallManager.isInCallUiVisible.first { it }
                        }
                        if (becameVisible == true) return@launch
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
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        DebugLog.w(TAG, "Incoming UI visibility fallback check failed", e)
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

    companion object {
        private const val TAG = "InCallServiceCallCoordinator"
        private const val BLOCKLIST_LOOKUP_TIMEOUT_MS = 1_500L
        private const val MISSED_CALL_FALLBACK_DELAY_MS = 1_200L
        private const val INCOMING_UI_VISIBILITY_TIMEOUT_MS = 750L
    }
}
