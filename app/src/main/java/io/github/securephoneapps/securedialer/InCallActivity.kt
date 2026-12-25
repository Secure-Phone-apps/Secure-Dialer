/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.telecom.Call
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.QuickResponse
import io.github.securephoneapps.securedialer.ui.components.ActiveCallScreen
import io.github.securephoneapps.securedialer.ui.theme.MyApplicationTheme
import io.github.securephoneapps.securedialer.util.DebugLog
import io.github.securephoneapps.securedialer.util.LockScreenCallPolicy
import io.github.securephoneapps.securedialer.util.PhoneFormatHelper
import io.github.securephoneapps.securedialer.util.compatState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

@Immutable
internal data class InCallPreferences(
    val themeMode: io.github.securephoneapps.securedialer.model.ThemeMode = io.github.securephoneapps.securedialer.model.ThemeMode.SYSTEM,
    val isDarkTheme: Boolean = true,
    val isAmoledMode: Boolean = false,
    val isM3Expressive: Boolean = true,
    val useDynamicColor: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
    val themeColor: String = "expressive_lime",
    val customColorHex: String = "#68A500",
    val preferredSim: String = "Ask",
    val avatarShapeType: String = "squircle",
    val callNotesEnabled: Boolean = true,
    val isPocketProtectionEnabled: Boolean = false,
    val isFlipToSilenceEnabled: Boolean = false,
    val isLastNameFirst: Boolean = false
)

/**
 * Dedicated lockscreen-isolated Activity hosting exclusively the active/incoming call UI.
 * Keeps MainActivity (Contacts, Recents, Settings) strictly behind the device lock
 * while allowing instant incoming-call answering without an automatic keyguard prompt.
 */
class InCallActivity : BaseDialerActivity() {

    private val isDeviceLockedState = mutableStateOf(false)
    private val uiPreferencesState = mutableStateOf(InCallPreferences())
    private val systemNightModeState = mutableStateOf<Boolean?>(null)
    private var sharedPrefs: SharedPreferences? = null
    private var keyguardReceiverRegistered = false
    private var prefsListenerRegistered = false

    private fun readIsNightMode(config: android.content.res.Configuration): Boolean? =
        when (config.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) {
            android.content.res.Configuration.UI_MODE_NIGHT_YES -> true
            android.content.res.Configuration.UI_MODE_NIGHT_NO -> false
            else -> null
        }

    private val prefsChangeListener = SharedPreferences.OnSharedPreferenceChangeListener { sp, _ ->
        uiPreferencesState.value = readPreferences(sp)
    }

    private val keyguardStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshLockState()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CallManager.appContext = applicationContext
        systemNightModeState.value = readIsNightMode(resources.configuration)

        enableEdgeToEdge()
        LockScreenCallPolicy.applyLockScreenWindowFlags(
            activity = this,
            showWhenLocked = true,
            keepScreenOn = true,
            turnScreenOn = shouldTurnScreenOnForCurrentCall()
        )
        refreshLockState()
        handleLaunchIntent(intent)

        val prefs = io.github.securephoneapps.securedialer.util.DirectBootPrefs.getPrefs(applicationContext, LockScreenCallPolicy.PREFS_NAME)
        sharedPrefs = prefs
        refreshPreferences()
        if (!prefsListenerRegistered) {
            prefs.registerOnSharedPreferenceChangeListener(prefsChangeListener)
            prefsListenerRegistered = true
        }

        val repository = DialerRepository.getInstance(applicationContext)

        setContent {
            val uiPrefs by uiPreferencesState
            val isDarkTheme = uiPrefs.isDarkTheme
            val isAmoledMode = uiPrefs.isAmoledMode
            val isM3Expressive = uiPrefs.isM3Expressive
            val useDynamicColor = uiPrefs.useDynamicColor
            val themeColor = uiPrefs.themeColor
            val customColorHex = uiPrefs.customColorHex
            val preferredSim = uiPrefs.preferredSim
            val avatarShapeType = uiPrefs.avatarShapeType
            val callNotesEnabled = uiPrefs.callNotesEnabled
            val isPocketProtectionEnabled = uiPrefs.isPocketProtectionEnabled
            val isFlipToSilenceEnabled = uiPrefs.isFlipToSilenceEnabled

            val currentCall by CallManager.currentCall.collectAsStateWithLifecycle()
            val allCalls by CallManager.calls.collectAsStateWithLifecycle()
            val callState by CallManager.callState.collectAsStateWithLifecycle()
            val callerNumber by CallManager.callerNumber.collectAsStateWithLifecycle()
            val callerName by CallManager.callerName.collectAsStateWithLifecycle()
            val callerCnapName by CallManager.callerCnapName.collectAsStateWithLifecycle()
            val isDeviceLocked by isDeviceLockedState

            val quickResponseEntities by remember(repository) { repository.getQuickResponses() }
                .collectAsStateWithLifecycle(initialValue = emptyList<QuickResponse>())
            val quickResponses = remember(quickResponseEntities) { quickResponseEntities.map { it.message } }

            var shouldLoadAllContacts by remember { mutableStateOf(false) }
            val cachedContactsSnapshot = remember(isDeviceLocked) {
                if (isDeviceLocked) emptyList() else ContactCache.getSnapshotContacts()
            }

            // Only subscribe to full contact list for Add Call picker/conference once unlocked and requested
            val contactsFlow = remember(repository, uiPrefs.isLastNameFirst, isDeviceLocked, shouldLoadAllContacts) {
                if (isDeviceLocked || !shouldLoadAllContacts) {
                    flowOf(emptyList<Contact>())
                } else {
                    repository.getAllContactsFlow(uiPrefs.isLastNameFirst)
                }
            }
            val dbContacts by contactsFlow.collectAsStateWithLifecycle(initialValue = emptyList<Contact>())
            val visibleContacts = if (isDeviceLocked) {
                emptyList()
            } else if (shouldLoadAllContacts && dbContacts.isNotEmpty()) {
                dbContacts
            } else {
                cachedContactsSnapshot
            }

            var resolvedName by remember { mutableStateOf("") }
            LaunchedEffect(callerNumber, callerName, callerCnapName) {
                val trimmedNumber = callerNumber.trim()
                val isUnknownOrPrivateNumber = trimmedNumber.isEmpty() ||
                    trimmedNumber.equals("Private", ignoreCase = true) ||
                    trimmedNumber.equals("Unknown", ignoreCase = true) ||
                    trimmedNumber.equals("Private Number", ignoreCase = true) ||
                    trimmedNumber.equals("Anonymous", ignoreCase = true) ||
                    trimmedNumber.equals("Restricted", ignoreCase = true)
                val trimmedName = callerName.trim()
                val isUnknownOrPrivateName = trimmedName.isEmpty() ||
                    PhoneFormatHelper.isSameCallerNumberText(trimmedName, callerNumber, applicationContext) ||
                    trimmedName.equals("Unknown", ignoreCase = true) ||
                    trimmedName.equals("Private", ignoreCase = true) ||
                    trimmedName.equals("Private Number", ignoreCase = true) ||
                    trimmedName.equals("Anonymous", ignoreCase = true) ||
                    trimmedName.equals("Restricted", ignoreCase = true)

                if (isUnknownOrPrivateNumber) {
                    resolvedName = if (!isUnknownOrPrivateName) callerName else ""
                } else if (!isUnknownOrPrivateName) {
                    resolvedName = callerName
                } else {
                    resolvedName = ""
                    val contactMatch = getContactNameFromNumberAsync(applicationContext, callerNumber)
                    val usableLiveCnap = callerCnapName.takeIf {
                        it.isNotBlank() && !PhoneFormatHelper.isSameCallerNumberText(it, callerNumber, applicationContext)
                    }
                    val dbCnap = if (contactMatch.isNullOrBlank() && usableLiveCnap == null) {
                        getSavedCnapName(applicationContext, callerNumber)?.takeIf {
                            !PhoneFormatHelper.isSameCallerNumberText(it, callerNumber, applicationContext)
                        }
                    } else null
                    val resolvedSource = when {
                        !contactMatch.isNullOrBlank() -> CallerIdentitySource.SAVED_CONTACT
                        usableLiveCnap != null -> CallerIdentitySource.CARRIER_ID
                        !dbCnap.isNullOrBlank() -> CallerIdentitySource.CARRIER_ID
                        else -> CallerIdentitySource.UNKNOWN_UNSAVED
                    }
                    resolvedName = when {
                        !contactMatch.isNullOrBlank() -> contactMatch
                        usableLiveCnap != null -> usableLiveCnap
                        !dbCnap.isNullOrBlank() -> dbCnap
                        else -> callerNumber
                    }
                    CallManager.updateCallerIdentitySource(resolvedSource, allowDowngrade = false)
                    if (resolvedName.isNotBlank() && !PhoneFormatHelper.isSameCallerNumberText(resolvedName, callerNumber, applicationContext)) {
                        CallManager.setCallerName(resolvedName)
                    }
                }
            }

            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME || event == Lifecycle.Event.ON_START) {
                        refreshLockState()
                        refreshPreferences()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            // Close InCallActivity smoothly once all Telecom calls are disconnected
            LaunchedEffect(currentCall, allCalls, callState) {
                val hasActiveCalls = currentCall != null || allCalls.any { it.compatState() != Call.STATE_DISCONNECTED }
                if (!hasActiveCalls && !CallManager.isInPreAttachPlacementWindow()) {
                    if (CallManager.hasPendingOutgoingCancel()) {
                        finishCallScreen()
                    } else {
                        delay(100)
                        val stillEmpty = CallManager.currentCall.value == null &&
                            CallManager.calls.value.none { it.compatState() != Call.STATE_DISCONNECTED }
                        if (stillEmpty) {
                            finishCallScreen()
                        }
                    }
                }
            }

            // Never leak MainActivity from back press; send only InCallActivity to back
            BackHandler(enabled = true) {
                moveTaskToBack(true)
            }

            val systemNightOverride by systemNightModeState
            val effectiveDark = when (uiPrefs.themeMode) {
                io.github.securephoneapps.securedialer.model.ThemeMode.LIGHT -> false
                io.github.securephoneapps.securedialer.model.ThemeMode.DARK -> true
                io.github.securephoneapps.securedialer.model.ThemeMode.SYSTEM -> systemNightOverride ?: androidx.compose.foundation.isSystemInDarkTheme()
            }
            LaunchedEffect(effectiveDark) {
                val barStyle = if (effectiveDark) {
                    androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle
                )
            }

            MyApplicationTheme(
                themeMode = uiPrefs.themeMode,
                darkTheme = effectiveDark,
                dynamicColor = useDynamicColor,
                themeColor = themeColor,
                customColorHex = customColorHex,
                isAmoledMode = isAmoledMode,
                isM3Expressive = isM3Expressive
            ) {
                ActiveCallScreen(
                    contactName = resolvedName.ifBlank { callerName.ifBlank { callerNumber.ifBlank { getString(R.string.notification_incoming_call_title) } } },
                    contactNumber = callerNumber,
                    preferredSim = preferredSim,
                    quickResponses = quickResponses,
                    onHangUp = {
                        CallManager.disconnect()
                        if (CallManager.currentCall.value == null && CallManager.calls.value.isEmpty()) {
                            finishCallScreen()
                        }
                    },
                    onAnswer = {
                        answerWithLockPolicy()
                    },
                    onQuickDecline = {
                        CallManager.disconnect()
                        if (CallManager.currentCall.value == null && CallManager.calls.value.isEmpty()) {
                            finishCallScreen()
                        }
                    },
                    isIncoming = callState == Call.STATE_RINGING,
                    contacts = visibleContacts,
                    callState = if (CallManager.isInPreAttachPlacementWindow() && (callState == Call.STATE_DISCONNECTED || callState == Call.STATE_DISCONNECTING || callState == 0)) {
                        Call.STATE_DIALING
                    } else {
                        callState
                    },
                    callNotesEnabled = callNotesEnabled,
                    onSaveNote = { content ->
                        val number = CallManager.callerNumber.value.ifEmpty { callerNumber }
                        if (number.isNotBlank() && content.isNotBlank()) {
                            DialerApplication.applicationScope.launch {
                                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                                    try {
                                        repository.saveCallNote(number, content)
                                    } catch (e: Exception) {
                                        DebugLog.w("InCallActivity", "Failed to save call note", e)
                                        runOnUiThread {
                                            Toast.makeText(this@InCallActivity, getString(R.string.file_save_failed), Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }
                        }
                    },
                    onMinimize = if (isDeviceLocked) null else { { moveTaskToBack(true) } },
                    isDeviceLocked = isDeviceLocked,
                    onRequestUnlock = { actionAfterUnlock ->
                        LockScreenCallPolicy.requestUnlockThen(this@InCallActivity) {
                            refreshLockState()
                            actionAfterUnlock()
                        }
                    },
                    avatarShapeType = avatarShapeType,
                    isPocketProtectionEnabled = isPocketProtectionEnabled,
                    isFlipToSilenceEnabled = isFlipToSilenceEnabled,
                    onNeedAllContacts = { shouldLoadAllContacts = true }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        CallManager.setInCallUiVisible(true)
        (CallManager.inCallService as? MyInCallService)?.refreshIncomingNotificationIfRinging()
        LockScreenCallPolicy.applyLockScreenWindowFlags(
            activity = this,
            showWhenLocked = true,
            keepScreenOn = true,
            turnScreenOn = shouldTurnScreenOnForCurrentCall()
        )
        registerKeyguardReceiver()
        refreshLockState()
        refreshPreferences()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        systemNightModeState.value = readIsNightMode(newConfig)
        refreshPreferences()
    }

    override fun onResume() {
        super.onResume()
        systemNightModeState.value = readIsNightMode(resources.configuration)
        CallManager.setInCallUiVisible(true)
        (CallManager.inCallService as? MyInCallService)?.refreshIncomingNotificationIfRinging()
        refreshLockState()
        refreshPreferences()
    }

    override fun onPause() {
        super.onPause()
        CallManager.setInCallUiVisible(false)
    }

    override fun onStop() {
        super.onStop()
        CallManager.setInCallUiVisible(false)
        unregisterKeyguardReceiver()
    }

    override fun onDestroy() {
        CallManager.setInCallUiVisible(false)
        unregisterKeyguardReceiver()
        if (prefsListenerRegistered) {
            sharedPrefs?.unregisterOnSharedPreferenceChangeListener(prefsChangeListener)
            prefsListenerRegistered = false
        }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        LockScreenCallPolicy.applyLockScreenWindowFlags(
            activity = this,
            showWhenLocked = true,
            keepScreenOn = true,
            turnScreenOn = shouldTurnScreenOnForCurrentCall()
        )
        refreshLockState()
        refreshPreferences()
        handleLaunchIntent(intent)
    }

    private fun handleLaunchIntent(intent: Intent?) {
        if (intent == null) return
        val shouldAnswerWaiting = intent.getBooleanExtra(MyInCallService.EXTRA_ANSWER_WAITING, false) ||
            intent.action == MyInCallService.ACTION_ANSWER_WAITING
        if (shouldAnswerWaiting) {
            answerWaitingWithLockPolicy()
            return
        }
        val shouldAnswer = intent.getBooleanExtra(MyInCallService.EXTRA_ANSWER, false) ||
            intent.action == MyInCallService.ACTION_ANSWER
        if (shouldAnswer) {
            answerWithLockPolicy()
        }
    }

    private fun answerWithLockPolicy() {
        val completeAnswer = {
            (getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager)
                ?.cancel(MyInCallService.NOTIFICATION_ID_INCOMING)
            (CallManager.inCallService as? MyInCallService)?.silence()
            CallManager.answer()
        }
        if (LockScreenCallPolicy.shouldPromptUnlockBeforeAnswering(this)) {
            LockScreenCallPolicy.requestUnlockThen(this) {
                refreshLockState()
                completeAnswer()
            }
        } else {
            completeAnswer()
        }
    }

    private fun answerWaitingWithLockPolicy() {
        (getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager)
            ?.cancel(MyInCallService.NOTIFICATION_ID_INCOMING)
        (CallManager.inCallService as? MyInCallService)?.silenceWaitingToneOnly()
        if (LockScreenCallPolicy.shouldPromptUnlockBeforeAnswering(this)) {
            LockScreenCallPolicy.requestUnlockThen(this) {
                refreshLockState()
                CallManager.answerWaitingCall(holdCurrent = true)
            }
        } else {
            CallManager.answerWaitingCall(holdCurrent = true)
        }
    }

    private fun refreshLockState() {
        isDeviceLockedState.value = LockScreenCallPolicy.isDeviceLocked(this)
    }

    @VisibleForTesting
    internal fun currentPreferencesForTest(): InCallPreferences = uiPreferencesState.value

    private fun refreshPreferences() {
        val sp = sharedPrefs ?: io.github.securephoneapps.securedialer.util.DirectBootPrefs.getPrefs(
            applicationContext,
            LockScreenCallPolicy.PREFS_NAME
        ).also {
            sharedPrefs = it
        }
        uiPreferencesState.value = readPreferences(sp)
    }

    private fun readPreferences(sp: SharedPreferences, nightOverride: Boolean? = systemNightModeState.value): InCallPreferences {
        val themeModeStr = sp.getString("theme_mode", null)
        val themeMode = if (themeModeStr != null) {
            io.github.securephoneapps.securedialer.model.ThemeMode.fromString(themeModeStr)
        } else if (sp.contains("is_dark_theme")) {
            if (sp.getBoolean("is_dark_theme", true)) io.github.securephoneapps.securedialer.model.ThemeMode.DARK else io.github.securephoneapps.securedialer.model.ThemeMode.LIGHT
        } else {
            io.github.securephoneapps.securedialer.model.ThemeMode.SYSTEM
        }
        val isDark = when (themeMode) {
            io.github.securephoneapps.securedialer.model.ThemeMode.DARK -> true
            io.github.securephoneapps.securedialer.model.ThemeMode.LIGHT -> false
            io.github.securephoneapps.securedialer.model.ThemeMode.SYSTEM -> {
                nightOverride ?: run {
                    val uiMode = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
                    if (uiMode == android.content.res.Configuration.UI_MODE_NIGHT_UNDEFINED) {
                        sp.getBoolean("is_dark_theme", true)
                    } else {
                        uiMode == android.content.res.Configuration.UI_MODE_NIGHT_YES
                    }
                }
            }
        }
        return InCallPreferences(
            themeMode = themeMode,
            isDarkTheme = isDark,
            isAmoledMode = sp.getBoolean("is_amoled_mode", false),
            isM3Expressive = sp.getBoolean("is_m3_expressive", true),
            useDynamicColor = sp.getBoolean("use_dynamic_color", Build.VERSION.SDK_INT >= Build.VERSION_CODES.S),
            themeColor = sp.getString("theme_color", "expressive_lime") ?: "expressive_lime",
            customColorHex = sp.getString("custom_color_hex", "#68A500") ?: "#68A500",
            preferredSim = sp.getString("preferred_sim", "Ask") ?: "Ask",
            avatarShapeType = sp.getString("avatar_shape_type", "squircle") ?: "squircle",
            callNotesEnabled = sp.getBoolean("is_call_notes_enabled", true),
            isPocketProtectionEnabled = sp.getBoolean("is_pocket_protection_enabled", false),
            isFlipToSilenceEnabled = sp.getBoolean("flip_to_silence_enabled", false),
            isLastNameFirst = sp.getString("contact_name_format", "FIRST_NAME_FIRST") == "LAST_NAME_FIRST"
        )
    }

    private fun shouldTurnScreenOnForCurrentCall(): Boolean {
        val isRinging = CallManager.callState.value == Call.STATE_RINGING ||
            CallManager.calls.value.any { it.compatState() == Call.STATE_RINGING } ||
            intent?.action == MyInCallService.ACTION_INCOMING_CALL
        if (!isRinging) return false
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val isScreenInteractive = pm?.isInteractive ?: true
        val isKeyguardLocked = LockScreenCallPolicy.isDeviceLocked(this)
        return LockScreenCallPolicy.resolveIncomingCallPresentation(
            context = this,
            isScreenInteractive = isScreenInteractive,
            isKeyguardLocked = isKeyguardLocked
        ).wakeScreen
    }

    private fun finishCallScreen() {
        CallManager.setInCallUiVisible(false)
        LockScreenCallPolicy.applyLockScreenWindowFlags(this, showWhenLocked = false, keepScreenOn = false, turnScreenOn = false)
        if (!isFinishing && !isDestroyed) {
            finishAndRemoveTask()
        }
    }

    private fun registerKeyguardReceiver() {
        if (!keyguardReceiverRegistered) {
            try {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_USER_PRESENT)
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_SCREEN_OFF)
                }
                ContextCompat.registerReceiver(
                    this,
                    keyguardStateReceiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                keyguardReceiverRegistered = true
            } catch (e: Exception) {
                DebugLog.w("InCallActivity", "Failed to register keyguard state receiver", e)
            }
        }
    }

    private fun unregisterKeyguardReceiver() {
        if (keyguardReceiverRegistered) {
            try {
                unregisterReceiver(keyguardStateReceiver)
            } catch (e: Exception) {
                DebugLog.w("InCallActivity", "Failed to unregister keyguard state receiver", e)
            }
            keyguardReceiverRegistered = false
        }
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val isVolumeKey = event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
                event.keyCode == KeyEvent.KEYCODE_VOLUME_UP
            val isRinging = CallManager.currentCall.value?.compatState() == Call.STATE_RINGING ||
                CallManager.calls.value.any { it.compatState() == Call.STATE_RINGING } ||
                CallManager.waitingCall.value?.compatState() == Call.STATE_RINGING

            if (isVolumeKey && isRinging) {
                CallManager.silenceRinger(this)
                return true
            }

            val isActiveCall = CallManager.currentCall.value?.compatState() == Call.STATE_ACTIVE ||
                CallManager.calls.value.any { it.compatState() == Call.STATE_ACTIVE }
            if (isVolumeKey && isActiveCall) {
                val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                val direction = if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                    AudioManager.ADJUST_RAISE
                } else {
                    AudioManager.ADJUST_LOWER
                }
                audioManager?.adjustStreamVolume(AudioManager.STREAM_VOICE_CALL, direction, AudioManager.FLAG_SHOW_UI)
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }
}
