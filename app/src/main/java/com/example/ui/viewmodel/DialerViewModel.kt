/*
 * Copyright (C) 2026 MovStore
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.*
import androidx.paging.*
import com.example.*
import com.example.model.*
import com.example.util.RecordingCompressionProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class DialerViewModel(application: Application) : AndroidViewModel(application) {
    companion object {
        const val PREF_BATTERY_WARNING_MODE = "battery_warning_mode"
        const val PREF_BATTERY_WARNING_SNOOZE_UNTIL = "battery_warning_snooze_until_ms"
        const val BATTERY_WARNING_ENABLED = "ENABLED"
        const val BATTERY_WARNING_SNOOZED = "SNOOZED"
        const val BATTERY_WARNING_DISABLED = "DISABLED"
        const val ONE_DAY_MS = 24L * 60L * 60L * 1000L
        const val ONE_WEEK_MS = 7L * 24L * 60L * 60L * 1000L
    }

    private val repository = DialerRepository.getInstance(application)
    private val prefs = repository.context.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE)

    val customSimLabels = mutableStateMapOf<Int, String>()

    fun updateSimCustomLabel(subscriptionId: Int, label: String) =
        DialerPreferenceActionHelper.updateSimCustomLabel(prefs, customSimLabels, subscriptionId, label)

    var pendingSettingsTab = mutableIntStateOf(0)
    var pendingSettingsHighlight = mutableStateOf<String?>(null)

    var batteryWarningMode = mutableStateOf(
        prefs.getString(PREF_BATTERY_WARNING_MODE, BATTERY_WARNING_ENABLED) ?: BATTERY_WARNING_ENABLED
    )
    var batteryWarningSnoozeUntilMs = mutableLongStateOf(
        prefs.getLong(PREF_BATTERY_WARNING_SNOOZE_UNTIL, 0L)
    )

    fun openSettingsToTab(tab: Int, highlightTitle: String? = null) {
        pendingSettingsHighlight.value = highlightTitle
        pendingSettingsTab.intValue = tab
        isSettingsVisible.value = true
    }

    fun shouldShowBatteryWarning(nowMs: Long = System.currentTimeMillis()): Boolean {
        return when (batteryWarningMode.value) {
            BATTERY_WARNING_DISABLED -> false
            BATTERY_WARNING_SNOOZED -> nowMs >= batteryWarningSnoozeUntilMs.longValue
            else -> true
        }
    }

    fun setBatteryWarningEnabled(enabled: Boolean) {
        val nextMode = if (enabled) BATTERY_WARNING_ENABLED else BATTERY_WARNING_DISABLED
        setBatteryWarningPreference(nextMode, 0L)
    }

    fun snoozeBatteryWarning(durationMs: Long, nowMs: Long = System.currentTimeMillis()) {
        setBatteryWarningPreference(BATTERY_WARNING_SNOOZED, nowMs + durationMs)
    }

    @Volatile
    private var batteryWarningEditedByUser = false

    private fun setBatteryWarningPreference(mode: String, snoozeUntilMs: Long) {
        batteryWarningEditedByUser = true
        batteryWarningMode.value = mode
        batteryWarningSnoozeUntilMs.longValue = snoozeUntilMs
        DialerPreferenceActionHelper.persistBatteryWarningPreference(
            repository = repository,
            prefs = prefs,
            scope = viewModelScope,
            mode = mode,
            snoozeUntilMs = snoozeUntilMs
        )
    }

    private val recordingsCoordinator = DialerRecordingsCoordinator(
        repository = repository,
        prefs = prefs,
        scope = viewModelScope,
        onRecordingCreated = { recorded ->
            if (pendingPostCallRecordingNote.value?.filePath != recorded.filePath) {
                pendingPostCallRecordingNote.value = recorded
            }
        }
    )

    private val spamAndBackupCoordinator = DialerSpamAndBackupCoordinator(
        application = application,
        repository = repository,
        scope = viewModelScope,
        onDataChanged = { syncData() },
        onBackupRestored = {
            viewModelScope.launch {
                hydrateSettingsFromRoom()
            }
        }
    )

    private val settingsCoordinator = DialerSettingsCoordinator(
        repository = repository,
        prefs = prefs,
        scope = viewModelScope
    )

    // Search Query
    var searchQuery = mutableStateOf("")
    private val _searchQueryFlow = MutableStateFlow("")

    // Account Source Filter & Default Contact Account
    private val initialAccountFilter = prefs.getString("selected_account_filter", "") ?: ""
    var selectedAccountFilter = mutableStateOf(initialAccountFilter)
    private val _selectedAccountFilterFlow = MutableStateFlow(initialAccountFilter)
    var availableAccounts = mutableStateListOf<ContactAccount>()
    var defaultContactAccountName = mutableStateOf(prefs.getString("default_contact_account_name", "") ?: "")
    var defaultContactAccountType = mutableStateOf(prefs.getString("default_contact_account_type", "") ?: "")

    private val contactsCoordinator = DialerContactsCoordinator(
        repository = repository,
        scope = viewModelScope,
        availableAccounts = availableAccounts,
        defaultAccountName = { defaultContactAccountName.value },
        defaultAccountType = { defaultContactAccountType.value }
    )

    // Dialpad Input Flow
    private val _dialpadInputFlow = MutableStateFlow("")
    var dialpadTextFieldValue = mutableStateOf(TextFieldValue(""))

    // Details Screen state
    var isCallHistoryDetailsOpen = mutableStateOf(false)

    fun onSearchQueryChange(newQuery: String) {
        searchQuery.value = newQuery
        _searchQueryFlow.value = newQuery
    }

    fun onAccountFilterChange(accountName: String) {
        selectedAccountFilter.value = accountName
        _selectedAccountFilterFlow.value = accountName
        DialerPreferenceActionHelper.persistAccountFilter(repository, prefs, viewModelScope, accountName)
    }

    fun updateDefaultContactAccount(accountName: String, accountType: String) {
        defaultContactAccountName.value = accountName
        defaultContactAccountType.value = accountType
        DialerPreferenceActionHelper.persistDefaultContactAccount(
            repository = repository,
            prefs = prefs,
            scope = viewModelScope,
            accountName = accountName,
            accountType = accountType
        )
    }

    fun onDialpadTextFieldValueChange(newValue: TextFieldValue) {
        val sanitizedValue = DialerDialpadDialogCoordinator.sanitizeTextFieldValue(newValue)
        dialpadTextFieldValue.value = sanitizedValue
        dialpadInput.value = sanitizedValue.text
        _dialpadInputFlow.value = sanitizedValue.text
    }

    fun onDialpadInputChange(newInput: String) {
        val currentTfv = dialpadTextFieldValue.value
        if (currentTfv.text != newInput) {
            dialpadTextFieldValue.value = TextFieldValue(text = newInput, selection = TextRange(newInput.length))
        }
        dialpadInput.value = newInput
        _dialpadInputFlow.value = newInput
    }

    var pendingExternalNumber = mutableStateOf<String?>(null)

    fun handleExternalNumber(number: String) {
        if (number.isNotBlank()) {
            pendingExternalNumber.value = number
            onDialpadInputChange(number)
            selectTabBySlotKey("DIALPAD")
        }
    }

    fun flushPendingExternalNumber() {
        val pending = pendingExternalNumber.value
        if (!pending.isNullOrBlank()) {
            onDialpadInputChange(pending)
            selectTabBySlotKey("DIALPAD")
            pendingExternalNumber.value = null
        }
    }

    fun insertDialpadDigit(digit: String) =
        onDialpadTextFieldValueChange(DialerDialpadDialogCoordinator.computeInsertDigit(dialpadTextFieldValue.value, digit))

    fun backspaceDialpad() {
        DialerDialpadDialogCoordinator.computeBackspace(dialpadTextFieldValue.value)
            ?.let { onDialpadTextFieldValueChange(it) }
    }

    fun clearDialpad() {
        onDialpadTextFieldValueChange(TextFieldValue(""))
    }

    // PERF FIX: Replaces 100,000 nested iterations with instantaneous O(1) in-memory cache lookup
    fun isNumberUnsaved(number: String): Boolean {
        if (number.isBlank()) return false
        return ContactCache.getContact(number) == null
    }

    fun openAddContactWithNumber(number: String) =
        DialerDialpadDialogCoordinator.openAddContactWithNumber(this, number)

    fun openAddToExistingContactWithNumber(number: String, contact: Contact) =
        DialerDialpadDialogCoordinator.openAddToExistingContactWithNumber(this, number, contact)

    fun openEditContactForCallRecord(
        number: String,
        fallbackName: String = "",
        matchedContactHint: Contact? = null
    ) = DialerDialpadDialogCoordinator.openEditContactForCallRecord(
        vm = this,
        repository = repository,
        scope = viewModelScope,
        number = number,
        fallbackName = fallbackName,
        matchedContactHint = matchedContactHint
    )

    val contactNameFormat = mutableStateOf(
        try {
            ContactNameFormat.valueOf(prefs.getString("contact_name_format", ContactNameFormat.FIRST_NAME_FIRST.name) ?: ContactNameFormat.FIRST_NAME_FIRST.name)
        } catch (_: Exception) {
            ContactNameFormat.FIRST_NAME_FIRST
        }
    )
    private val _contactNameFormatFlow = MutableStateFlow(contactNameFormat.value)

    fun setContactNameFormat(format: ContactNameFormat) {
        contactNameFormat.value = format
        _contactNameFormatFlow.value = format
        DialerPreferenceActionHelper.persistContactNameFormat(repository, prefs, viewModelScope, format)
    }

    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    val contactsPaged: Flow<PagingData<Contact>> = combine(
        _searchQueryFlow.debounce(100), 
        _selectedAccountFilterFlow,
        _contactNameFormatFlow
    ) { query, account, format ->
        Triple(query, account, format == ContactNameFormat.LAST_NAME_FIRST)
    }.flatMapLatest { (query, account, isLastNameFirst) ->
        repository.getContactsPaged(query, account, isLastNameFirst)
    }.cachedIn(viewModelScope)

    val callHistoryPaged: Flow<PagingData<CallRecord>> = repository.getCallHistoryPaged().cachedIn(viewModelScope)

    @OptIn(ExperimentalCoroutinesApi::class)
    val favoriteContacts: StateFlow<List<Contact>> = _contactNameFormatFlow.flatMapLatest { format ->
        repository.getFavoriteContacts(format == ContactNameFormat.LAST_NAME_FIRST)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val allContactsFlow: StateFlow<List<Contact>> = _contactNameFormatFlow.flatMapLatest { format ->
        repository.getAllContactsFlow(format == ContactNameFormat.LAST_NAME_FIRST)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val privateContactsCountFlow: StateFlow<Int> = repository.dao.getPrivateContactsCountFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val allCallHistoryFlow: StateFlow<List<CallRecord>> = repository.getAllCallHistoryFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(FlowPreview::class)
    val dialpadMatches: StateFlow<List<DialpadMatch>> = combine(
        allContactsFlow,
        allCallHistoryFlow,
        _dialpadInputFlow.debounce(100),
        _contactNameFormatFlow
    ) { contacts, recents, query, nameFormat ->
        DialerDialpadMatchEngine.computeMatches(contacts, recents, query, nameFormat)
    }.flowOn(Dispatchers.Default)
     .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // UI State
    var isDialpadVisible = mutableStateOf(false)
    var dialpadInput = mutableStateOf("")
    var isSettingsVisible = mutableStateOf(false)
    var isDarkTheme = mutableStateOf(prefs.getBoolean("is_dark_theme", true))
    var isAmoledMode = mutableStateOf(prefs.getBoolean("is_amoled_mode", false))
    var customColorHex = mutableStateOf(prefs.getString("custom_color_hex", "#68A500") ?: "#68A500")
    var isM3Expressive = mutableStateOf(prefs.getBoolean("is_m3_expressive", true))
    var avatarShapeType = mutableStateOf(prefs.getString("avatar_shape_type", "squircle") ?: "squircle")
    var themeColor = mutableStateOf(prefs.getString("theme_color", "expressive_lime") ?: "expressive_lime")
    var useDynamicColor = mutableStateOf(prefs.getBoolean("use_dynamic_color", Build.VERSION.SDK_INT >= Build.VERSION_CODES.S))
    var defaultTab = mutableIntStateOf(prefs.getInt("default_tab", 0).coerceIn(0, 2))
    var callWaitingEnabled = mutableStateOf(prefs.getBoolean("call_waiting_enabled", true))
    var recordingEnabled = mutableStateOf(prefs.getBoolean("recording_enabled", false))
    var autoTuneRecordingVolume = mutableStateOf(prefs.getBoolean("auto_tune_recording_volume", true))
    var recordingChimeEnabled = mutableStateOf(prefs.getBoolean("recording_chime_enabled", false))
    var isAutoRecordCallsEnabled = mutableStateOf(prefs.getBoolean("is_auto_record_calls_enabled", false))
    var isDynamicIslandEnabled = mutableStateOf(prefs.getBoolean("is_dynamic_island_enabled", true))
    var isDynamicIslandSpeakerOnly = mutableStateOf(prefs.getBoolean("is_dynamic_island_speaker_only", false))
    var isBiometricLockEnabled = mutableStateOf(prefs.getBoolean("is_biometric_lock_enabled", false))
    var isRequireUnlockToAnswerEnabled = mutableStateOf(
        prefs.getBoolean(com.example.util.LockScreenCallPolicy.PREF_REQUIRE_UNLOCK_TO_ANSWER, false)
    )
    var incomingCallScreenOnMode = mutableStateOf(
        com.example.util.LockScreenCallPolicy.getIncomingDisplayModeScreenOn(getApplication()).key
    )
    var incomingCallScreenOffMode = mutableStateOf(
        com.example.util.LockScreenCallPolicy.getIncomingDisplayModeScreenOff(getApplication()).key
    )
    var isRecordingsBiometricLockEnabled = mutableStateOf(prefs.getBoolean("is_recordings_biometric_lock_enabled", false))
    var isAutoExportRecordingsEnabled = mutableStateOf(prefs.getBoolean("is_auto_export_recordings_enabled", true))
    var recordingCompressionProfile = mutableStateOf(
        RecordingCompressionProfile.fromKey(
            prefs.getString("recording_compression_profile", RecordingCompressionProfile.BALANCED.key)
        )
    )
    var isPocketProtectionEnabled = mutableStateOf(prefs.getBoolean("is_pocket_protection_enabled", false))
    var defaultStartupTabKey = mutableStateOf(prefs.getString("default_startup_tab_key", "RECENTS") ?: "RECENTS")
    var selectedTab = mutableIntStateOf(
        listOf(
            prefs.getString("tab_slot_left", "RECENTS") ?: "RECENTS",
            prefs.getString("tab_slot_middle", "CONTACTS") ?: "CONTACTS",
            prefs.getString("tab_slot_right", "DIALPAD") ?: "DIALPAD"
        ).indexOf(prefs.getString("default_startup_tab_key", "RECENTS") ?: "RECENTS").coerceAtLeast(0)
    )
    var flashAlertsEnabled = mutableStateOf(prefs.getBoolean("flash_alerts_enabled", false))
    var isCallbackRemindersEnabled = mutableStateOf(prefs.getBoolean("is_callback_reminders_enabled", true))
    var isCallNotesEnabled = mutableStateOf(prefs.getBoolean("is_call_notes_enabled", true))
    var isFakeCallSimulatorEnabled = mutableStateOf(prefs.getBoolean("is_fake_call_simulator_enabled", true))
    var isPostCallActionsEnabled = mutableStateOf(prefs.getBoolean("is_post_call_actions_enabled", true))
    var postCallDismissDurationSeconds = mutableIntStateOf(prefs.getInt("post_call_dismiss_duration_seconds", 5))
    var preferredWhatsAppPackage = mutableStateOf(prefs.getString("preferred_whatsapp_package", "ASK") ?: "ASK")
    var pendingPostCallRecordingNote = mutableStateOf<CallRecording?>(null)

    // Dashboard & Tab Layout & Swipe Preferences
    var dashboardMode = mutableStateOf(prefs.getString("dashboard_mode", "FULL") ?: "FULL")
    var isCallLogDashboardEnabled = mutableStateOf(prefs.getBoolean("is_call_log_dashboard_enabled", true))
    var isCallLogFiltersEnabled = mutableStateOf(prefs.getBoolean("is_call_log_filters_enabled", true))
    var tabSlotLeft = mutableStateOf(prefs.getString("tab_slot_left", "RECENTS") ?: "RECENTS")
    var tabSlotMiddle = mutableStateOf(prefs.getString("tab_slot_middle", "CONTACTS") ?: "CONTACTS")
    var tabSlotRight = mutableStateOf(prefs.getString("tab_slot_right", "DIALPAD") ?: "DIALPAD")
    var isRowSwipeEnabled = mutableStateOf(prefs.getBoolean("is_row_swipe_enabled", true))
    var lastDialedNumber = mutableStateOf(prefs.getString("last_dialed_number", "") ?: "")

    var isCallActive = mutableStateOf(false)
    var isCallMinimized = mutableStateOf(false)
    var isLaunchedForCall = mutableStateOf(false)
    var callingContactName = mutableStateOf("")
    var callingContactNumber = mutableStateOf("")
    var isDefaultDialer = mutableStateOf(false)

    private val simulationCoordinator = DialerSimulationCoordinator(
        scope = viewModelScope,
        callingContactName = callingContactName,
        callingContactNumber = callingContactNumber
    )

    // Fake Call Simulation State
    val isFakeCallActive get() = simulationCoordinator.isFakeCallActive
    val fakeCallerName get() = simulationCoordinator.fakeCallerName
    val fakeCallerNumber get() = simulationCoordinator.fakeCallerNumber
    val fakeCallAudioUri get() = simulationCoordinator.fakeCallAudioUri
    val fakeCallVoiceType get() = simulationCoordinator.fakeCallVoiceType
    val fakeCallState get() = simulationCoordinator.fakeCallState
    var fakeCallStartTimestamp: Long
        get() = simulationCoordinator.fakeCallStartTimestamp
        set(value) { simulationCoordinator.fakeCallStartTimestamp = value }

    // Simulated Multi-Call & Call Waiting State
    val simulatedWaitingCallName get() = simulationCoordinator.simulatedWaitingCallName
    val simulatedWaitingCallNumber get() = simulationCoordinator.simulatedWaitingCallNumber
    val simulatedHeldCallName get() = simulationCoordinator.simulatedHeldCallName
    val simulatedHeldCallNumber get() = simulationCoordinator.simulatedHeldCallNumber

    var dialpadTonesEnabled = mutableStateOf(prefs.getBoolean("dialpad_tones_enabled", true))
    var vibrateOnClickEnabled = mutableStateOf(prefs.getBoolean("vibrate_on_click_enabled", true))
    var flipToSilenceEnabled = mutableStateOf(prefs.getBoolean("flip_to_silence_enabled", false))
    var isHideCallerIdEnabled = mutableStateOf(prefs.getBoolean("is_hide_caller_id_enabled", false))
    var isBlockUnknownPrivateEnabled = mutableStateOf(
        prefs.getBoolean(com.example.util.BlockedNumberContractManager.PREF_BLOCK_UNKNOWN_PRIVATE, false)
    )
    var clirPrefix = mutableStateOf(prefs.getString("clir_prefix", "#31#") ?: "#31#")

    // DUAL SIM FIX: Default to "Ask" on first launch so user is never locked out of SIM 2
    var preferredSim = mutableStateOf(prefs.getString("preferred_sim", "Ask") ?: "Ask")
    var voicemailNumber = mutableStateOf("+1 (555) 011-9988")

    val blockedNumbers = mutableStateListOf<String>()
    val quickResponses = mutableStateListOf<String>()
    val speedDialMap = mutableStateMapOf<Int, String>()

    var hasContactsPermission = mutableStateOf(false)
    var hasCallLogPermission = mutableStateOf(false)
    var hasNotificationPermission = mutableStateOf(false)
    var hasRecordAudioPermission = mutableStateOf(false)
    var isLoadingPermissions = mutableStateOf(true)

    // Settings Flow observation
    val blockedNumbersFlow: StateFlow<List<BlockedNumber>> = repository.getBlockedNumbers()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val speedDialFlow: StateFlow<List<SpeedDial>> = repository.getSpeedDial()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val quickResponsesFlow: StateFlow<List<QuickResponse>> = repository.getQuickResponses()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val recordingsFlow: StateFlow<List<CallRecording>> = repository.getAllCallRecordings()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notesFlow: StateFlow<List<CallNote>> = repository.getAllCallNotes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val spamFlow: StateFlow<List<SpamNumber>> = repository.getAllSpamNumbers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val remindersFlow: StateFlow<List<CallReminder>> = repository.getAllReminders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        DialerPreferenceActionHelper.loadCustomSimLabels(prefs, customSimLabels)
        viewModelScope.launch {
            CallManager.completedRecordings.collect { recorded ->
                if (isCallNotesEnabled.value &&
                    pendingPostCallRecordingNote.value?.filePath != recorded.filePath
                ) {
                    pendingPostCallRecordingNote.value = recorded
                }
            }
        }
        viewModelScope.launch {
            hydrateSettingsFromRoom()
            DialerPreferenceActionHelper.ensureDefaultQuickResponses(repository)
            try {
                syncRecordingsFromDisk(repository.context)
            } catch (_: Exception) {}
        }
    }

    suspend fun hydrateSettingsFromRoom() {
        DialerSettingsHydrator.hydrateFromRoom(
            vm = this,
            repository = repository,
            prefs = prefs,
            batteryWarningEditedByUser = { batteryWarningEditedByUser },
            onContactNameFormatHydrated = { _contactNameFormatFlow.value = it },
            onAccountFilterHydrated = { _selectedAccountFilterFlow.value = it }
        )
    }

    private fun setBool(state: MutableState<Boolean>, key: String, value: Boolean) {
        state.value = value
        settingsCoordinator.updateSettingBoolean(key, value)
    }

    private fun setStr(state: MutableState<String>, key: String, value: String) {
        state.value = value
        settingsCoordinator.updateSettingString(key, value)
    }

    fun updatePreferredSim(sim: String) { preferredSim.value = sim; settingsCoordinator.updatePreferredSim(sim) }
    fun updateDarkTheme(dark: Boolean) { isDarkTheme.value = dark; settingsCoordinator.updateDarkTheme(dark) }
    fun updateAmoledMode(amoled: Boolean) { isAmoledMode.value = amoled; settingsCoordinator.updateAmoledMode(amoled, isDarkTheme.value) { isDarkTheme.value = true } }
    fun updateCustomColorHex(hex: String) { customColorHex.value = hex; settingsCoordinator.updateCustomColorHex(hex) }
    fun updateM3Expressive(expressive: Boolean) { isM3Expressive.value = expressive; settingsCoordinator.updateM3Expressive(expressive) }
    fun updateAvatarShapeType(shapeType: String) { avatarShapeType.value = shapeType; settingsCoordinator.updateAvatarShapeType(shapeType) }
    fun updateUseDynamicColor(dynamic: Boolean) { useDynamicColor.value = dynamic; settingsCoordinator.updateUseDynamicColor(dynamic) }
    fun updateThemeColor(color: String) { themeColor.value = color; settingsCoordinator.updateThemeColor(color) }

    fun updateDefaultTab(tab: Int) {
        updateDefaultStartupTabKey(listOf("RECENTS", "CONTACTS", "DIALPAD").getOrElse(tab) { "RECENTS" })
    }

    fun updateDefaultStartupTabKey(key: String) {
        setStr(defaultStartupTabKey, "default_startup_tab_key", key)
        val slots = listOf(tabSlotLeft.value, tabSlotMiddle.value, tabSlotRight.value)
        selectedTab.intValue = slots.indexOf(key).coerceAtLeast(0)
    }

    fun selectTabBySlotKey(key: String) {
        val index = listOf(tabSlotLeft.value, tabSlotMiddle.value, tabSlotRight.value).indexOf(key)
        if (index != -1) selectedTab.intValue = index
    }

    fun updateDialpadTonesEnabled(enabled: Boolean) = setBool(dialpadTonesEnabled, "dialpad_tones_enabled", enabled)
    fun updateVibrateOnClickEnabled(enabled: Boolean) { vibrateOnClickEnabled.value = enabled; settingsCoordinator.updateVibrateOnClickEnabled(enabled) }
    fun updateFlipToSilenceEnabled(enabled: Boolean) = setBool(flipToSilenceEnabled, "flip_to_silence_enabled", enabled)
    fun updateCallWaitingEnabled(enabled: Boolean) = setBool(callWaitingEnabled, "call_waiting_enabled", enabled)
    fun updateHideCallerIdEnabled(enabled: Boolean) = setBool(isHideCallerIdEnabled, "is_hide_caller_id_enabled", enabled)

    fun updateClirPrefix(prefix: String) {
        setStr(clirPrefix, "clir_prefix", prefix.trim().ifBlank { "#31#" })
    }

    fun updateRecordingEnabled(enabled: Boolean) = setBool(recordingEnabled, "recording_enabled", enabled)
    fun updateAutoTuneRecordingVolume(enabled: Boolean) = setBool(autoTuneRecordingVolume, "auto_tune_recording_volume", enabled)
    fun updateRecordingChimeEnabled(enabled: Boolean) = setBool(recordingChimeEnabled, "recording_chime_enabled", enabled)
    fun updateBiometricLockEnabled(enabled: Boolean) = setBool(isBiometricLockEnabled, "is_biometric_lock_enabled", enabled)

    fun updateRequireUnlockToAnswerEnabled(enabled: Boolean) =
        setBool(isRequireUnlockToAnswerEnabled, com.example.util.LockScreenCallPolicy.PREF_REQUIRE_UNLOCK_TO_ANSWER, enabled)

    fun updateIncomingCallScreenOnMode(mode: com.example.util.IncomingCallDisplayMode) =
        setStr(incomingCallScreenOnMode, com.example.util.LockScreenCallPolicy.PREF_INCOMING_DISPLAY_SCREEN_ON, mode.key)

    fun updateIncomingCallScreenOffMode(mode: com.example.util.IncomingCallDisplayMode) =
        setStr(incomingCallScreenOffMode, com.example.util.LockScreenCallPolicy.PREF_INCOMING_DISPLAY_SCREEN_OFF, mode.key)

    fun updateRecordingsBiometricLockEnabled(enabled: Boolean) = setBool(isRecordingsBiometricLockEnabled, "is_recordings_biometric_lock_enabled", enabled)
    fun updateAutoRecordCallsEnabled(enabled: Boolean) = setBool(isAutoRecordCallsEnabled, "is_auto_record_calls_enabled", enabled)
    fun updateDynamicIslandEnabled(enabled: Boolean) = setBool(isDynamicIslandEnabled, "is_dynamic_island_enabled", enabled)
    fun updateDynamicIslandSpeakerOnly(speakerOnly: Boolean) = setBool(isDynamicIslandSpeakerOnly, "is_dynamic_island_speaker_only", speakerOnly)
    fun updateAutoExportRecordingsEnabled(enabled: Boolean) = setBool(isAutoExportRecordingsEnabled, "is_auto_export_recordings_enabled", enabled)

    fun updateRecordingCompressionProfile(profile: RecordingCompressionProfile) {
        recordingCompressionProfile.value = profile
        settingsCoordinator.updateRecordingCompressionProfile(profile)
    }

    fun updatePocketProtectionEnabled(enabled: Boolean) = setBool(isPocketProtectionEnabled, "is_pocket_protection_enabled", enabled)
    fun updateCallbackRemindersEnabled(enabled: Boolean) = setBool(isCallbackRemindersEnabled, "is_callback_reminders_enabled", enabled)
    fun updateCallNotesEnabled(enabled: Boolean) = setBool(isCallNotesEnabled, "is_call_notes_enabled", enabled)
    fun updateFakeCallSimulatorEnabled(enabled: Boolean) = setBool(isFakeCallSimulatorEnabled, "is_fake_call_simulator_enabled", enabled)
    fun updatePostCallActionsEnabled(enabled: Boolean) = setBool(isPostCallActionsEnabled, "is_post_call_actions_enabled", enabled)

    fun updatePostCallDismissDurationSeconds(seconds: Int) {
        postCallDismissDurationSeconds.intValue = seconds
        settingsCoordinator.updateSettingInt("post_call_dismiss_duration_seconds", seconds)
    }

    fun updatePreferredWhatsAppPackage(pkgKey: String) {
        com.example.util.WhatsAppHelper.setPreferredPackageKey(getApplication<Application>(), pkgKey)
        setStr(preferredWhatsAppPackage, "preferred_whatsapp_package", pkgKey)
    }

    fun updateDashboardMode(mode: String) = setStr(dashboardMode, "dashboard_mode", mode)
    fun updateCallLogDashboardEnabled(enabled: Boolean) = setBool(isCallLogDashboardEnabled, "is_call_log_dashboard_enabled", enabled)
    fun updateCallLogFiltersEnabled(enabled: Boolean) = setBool(isCallLogFiltersEnabled, "is_call_log_filters_enabled", enabled)

    private fun swapTabSlot(slotIndex: Int, screen: String) =
        DialerPreferenceActionHelper.swapTabSlot(this, settingsCoordinator, slotIndex, screen)

    fun updateTabSlotLeft(screen: String) = swapTabSlot(0, screen)
    fun updateTabSlotMiddle(screen: String) = swapTabSlot(1, screen)
    fun updateTabSlotRight(screen: String) = swapTabSlot(2, screen)

    fun updateRowSwipeEnabled(enabled: Boolean) { isRowSwipeEnabled.value = enabled; settingsCoordinator.updateRowSwipeEnabled(enabled) }

    fun saveLastOutgoingNumber(number: String) {
        if (number.isNotBlank()) {
            lastDialedNumber.value = number
            prefs.edit().putString("last_dialed_number", number).apply()
        }
    }

    fun getLastOutgoingNumber(): String {
        if (lastDialedNumber.value.isNotBlank()) {
            return lastDialedNumber.value
        }
        val lastOutgoing = allCallHistoryFlow.value.firstOrNull { it.type == CallType.OUTGOING }
        return lastOutgoing?.number ?: ""
    }

    fun updateVoicemailNumber(num: String) {
        voicemailNumber.value = num
        settingsCoordinator.updateVoicemailNumber(num)
    }

    fun addBlockedNumber(num: String) = spamAndBackupCoordinator.addBlockedNumber(num)
    fun removeBlockedNumber(num: String) = spamAndBackupCoordinator.removeBlockedNumber(num)

    fun updateBlockUnknownPrivateEnabled(enabled: Boolean) {
        isBlockUnknownPrivateEnabled.value = enabled
        settingsCoordinator.updateSettingBoolean(
            com.example.util.BlockedNumberContractManager.PREF_BLOCK_UNKNOWN_PRIVATE,
            enabled
        )
    }

    fun writeTextToUri(uri: Uri, content: String, onResult: (Boolean) -> Unit) =
        spamAndBackupCoordinator.writeTextToUri(uri, content, onResult)

    fun readTextFromUri(uri: Uri, onResult: (String?) -> Unit) =
        spamAndBackupCoordinator.readTextFromUri(uri, onResult)

    fun exportBlockedNumbers(onResult: (String) -> Unit) =
        spamAndBackupCoordinator.exportBlockedNumbers(onResult)

    fun importBlockedNumbers(rawData: String, onResult: (Int) -> Unit) =
        spamAndBackupCoordinator.importBlockedNumbers(rawData, onResult)

    fun exportBackup(password: String = "", onResult: (String) -> Unit) =
        spamAndBackupCoordinator.exportBackup(password, onResult)

    fun exportBackup(passwordChars: CharArray, onResult: (String) -> Unit) =
        spamAndBackupCoordinator.exportBackup(passwordChars, onResult)

    fun importBackup(rawData: String, password: String = "", onResult: (Boolean) -> Unit) =
        spamAndBackupCoordinator.importBackup(rawData, password, onResult)

    fun importBackup(rawData: String, passwordChars: CharArray, onResult: (Boolean) -> Unit) =
        spamAndBackupCoordinator.importBackup(rawData, passwordChars, onResult)

    fun exportContactsVcf(
        contactsOverride: List<Contact>? = null,
        onResult: (String) -> Unit
    ) = spamAndBackupCoordinator.exportContactsVcf(contactsOverride, onResult)

    fun importContactsVcf(rawData: String, onResult: (Boolean) -> Unit) =
        spamAndBackupCoordinator.importContactsVcf(rawData, onResult)

    fun importContactsVcfDetailed(
        rawData: String,
        saveToPrivateVault: Boolean,
        accountName: String = "",
        accountType: String = "",
        onResult: (com.example.data.BackupRestoreManager.VcfImportResult) -> Unit
    ) = spamAndBackupCoordinator.importContactsVcfDetailed(
        rawData = rawData,
        saveToPrivateVault = saveToPrivateVault,
        accountName = accountName,
        accountType = accountType,
        onResult = onResult
    )

    fun saveSpeedDial(key: Int, num: String, name: String) =
        spamAndBackupCoordinator.saveSpeedDial(key, num, name)

    fun deleteSpeedDial(key: Int) =
        spamAndBackupCoordinator.deleteSpeedDial(key)

    fun addQuickResponse(msg: String) =
        spamAndBackupCoordinator.addQuickResponse(msg)

    fun deleteQuickResponse(resp: QuickResponse) =
        spamAndBackupCoordinator.deleteQuickResponse(resp)

    // Helper Dialog State
    var isAddContactDialogVisible = mutableStateOf(false)
    var isEditContactDialogVisible = mutableStateOf(false)
    var isAddToExistingSheetVisible = mutableStateOf(false)
    var addToExistingPendingNumber = mutableStateOf("")
    var newContactName = mutableStateOf("")
    var newContactNumber = mutableStateOf("")
    var newContactLabel = mutableStateOf("Mobile")
    var newContactEmail = mutableStateOf("")
    var oldContactToEdit = mutableStateOf<Contact?>(null)
    var editContactName = mutableStateOf("")
    var editContactNumber = mutableStateOf("")
    var editContactLabel = mutableStateOf("Mobile")
    var editContactEmail = mutableStateOf("")

    fun startDataSyncAndObservation() = contactsCoordinator.startDataSyncAndObservation()

    fun refreshAvailableAccounts() = contactsCoordinator.refreshAvailableAccounts()

    fun syncData(force: Boolean = true) = contactsCoordinator.syncData(force)

    fun addContact(
        name: String,
        number: String,
        label: String,
        email: String = "",
        accountName: String = "",
        accountType: String = ""
    ) = contactsCoordinator.addContact(name, number, label, email, accountName, accountType)

    fun addContactWithDetails(
        name: String,
        numbers: List<LabeledNumber>,
        emails: List<LabeledEmail> = emptyList(),
        addresses: List<LabeledAddress> = emptyList(),
        accountName: String = "",
        accountType: String = "",
        note: String = "",
        saveToPrivateVault: Boolean = false
    ) = contactsCoordinator.addContactWithDetails(
        name = name,
        numbers = numbers,
        emails = emails,
        addresses = addresses,
        accountName = accountName,
        accountType = accountType,
        note = note,
        saveToPrivateVault = saveToPrivateVault
    )

    fun updateContactWithDetails(
        oldContact: Contact,
        name: String,
        numbers: List<LabeledNumber>,
        emails: List<LabeledEmail> = emptyList(),
        addresses: List<LabeledAddress> = emptyList(),
        accountName: String = "",
        accountType: String = "",
        note: String? = null
    ) = contactsCoordinator.updateContactWithDetails(
        oldContact = oldContact,
        name = name,
        numbers = numbers,
        emails = emails,
        addresses = addresses,
        accountName = accountName,
        accountType = accountType,
        note = note
    )

    fun saveCallNote(number: String, note: String) = spamAndBackupCoordinator.saveCallNote(number, note)
    suspend fun getCallNote(number: String): CallNote? = spamAndBackupCoordinator.getCallNote(number)
    fun deleteCallNote(number: String) = spamAndBackupCoordinator.deleteCallNote(number)
    fun deleteCallNoteById(id: Long) = spamAndBackupCoordinator.deleteCallNoteById(id)
    fun getCallNotesForNumberFlow(number: String): Flow<List<CallNote>> = spamAndBackupCoordinator.getCallNotesForNumberFlow(number)

    fun toggleCallRecording(context: Context, phoneNumber: String, callerName: String = "Unknown") =
        recordingsCoordinator.toggleCallRecording(context, phoneNumber, callerName, isAutoExportRecordingsEnabled.value, isCallNotesEnabled.value)

    fun saveCallRecording(recording: CallRecording) =
        recordingsCoordinator.saveCallRecording(recording, isAutoExportRecordingsEnabled.value, isCallNotesEnabled.value)

    fun dismissPostCallRecordingNote() {
        pendingPostCallRecordingNote.value = null
    }

    fun savePostCallRecordingNote(id: Int, number: String, note: String) {
        viewModelScope.launch {
            if (id > 0) repository.updateCallRecordingNote(id, note)
            if (note.isNotBlank() && number.isNotBlank()) repository.saveCallNote(number, note)
            pendingPostCallRecordingNote.value = null
        }
    }

    fun deleteCallRecording(id: Int) = recordingsCoordinator.deleteCallRecording(id)
    fun updateCallRecordingNote(id: Int, note: String) = recordingsCoordinator.updateCallRecordingNote(id, note)

    fun syncRecordingsFromDisk(context: Context, onComplete: ((Int) -> Unit)? = null) =
        recordingsCoordinator.syncRecordingsFromDisk(context, onComplete)

    fun recoverRecordingsFromDisk(context: Context, onComplete: ((Int) -> Unit)? = null) =
        recordingsCoordinator.recoverRecordingsFromDisk(context, onComplete)

    fun exportRecordingToDownloads(context: Context, filePath: String): Boolean =
        recordingsCoordinator.exportRecordingToDownloads(context, filePath)

    fun exportAllRecordingsToDownloads(context: Context): Int =
        recordingsCoordinator.exportAllRecordingsToDownloads(context)

    fun exportAllRecordingsToDownloadsAsync(context: Context, onComplete: (Int) -> Unit) =
        recordingsCoordinator.exportAllRecordingsToDownloadsAsync(context, onComplete)

    fun cleanupCorruptOrEmptyRecordings(context: Context): Int =
        recordingsCoordinator.cleanupCorruptOrEmptyRecordings(context)

    fun cleanupCorruptOrEmptyRecordingsAsync(context: Context, onComplete: (Int) -> Unit) =
        recordingsCoordinator.cleanupCorruptOrEmptyRecordingsAsync(context, onComplete)

    fun deleteContact(contact: Contact, onComplete: (Int) -> Unit = {}) =
        contactsCoordinator.deleteContacts(listOf(contact), onComplete)

    fun deleteContacts(contacts: List<Contact>, onComplete: (Int) -> Unit = {}) =
        contactsCoordinator.deleteContacts(contacts, onComplete)

    fun moveContactsToPrivateVault(contacts: List<Contact>, onComplete: (Int) -> Unit = {}) =
        contactsCoordinator.moveContactsToPrivateVault(contacts, onComplete)

    fun exportPrivateContactToSystem(contact: Contact, onComplete: () -> Unit = {}) =
        contactsCoordinator.exportPrivateContactToSystem(contact, onComplete)

    fun deleteContact(number: String) = contactsCoordinator.deleteContact(number)

    fun deleteCallLog(id: Int) = contactsCoordinator.deleteCallLog(id)

    fun clearAllCallLogs() = contactsCoordinator.clearAllCallLogs()

    fun toggleFavorite(contact: Contact, isFavorite: Boolean) =
        contactsCoordinator.toggleFavorite(contact, isFavorite)

    fun toggleFavorite(number: String, isFavorite: Boolean) =
        contactsCoordinator.toggleFavorite(number, isFavorite)

    suspend fun getCallHistoryByNumber(number: String): List<CallRecord> =
        contactsCoordinator.getCallHistoryByNumber(number)

    fun updateFlashAlertsEnabled(enabled: Boolean) {
        flashAlertsEnabled.value = enabled
        settingsCoordinator.updateSettingBoolean("flash_alerts_enabled", enabled)
    }

    fun addSpamNumber(number: String, label: String = "Spam") =
        spamAndBackupCoordinator.addSpamNumber(number, label)

    fun deleteSpamNumber(spam: SpamNumber) =
        spamAndBackupCoordinator.deleteSpamNumber(spam)

    fun clearAllSpam() =
        spamAndBackupCoordinator.clearAllSpam()

    fun importSpamNumbersFromCsv(csvContent: String, onResult: (Int) -> Unit) =
        spamAndBackupCoordinator.importSpamNumbersFromCsv(csvContent, onResult)

    fun exportSpamNumbersToCsv(onResult: (String) -> Unit) =
        spamAndBackupCoordinator.exportSpamNumbersToCsv(onResult)

    fun addReminder(number: String, name: String, triggerTime: Long, note: String = "", onResult: (Long) -> Unit = {}) =
        spamAndBackupCoordinator.addReminder(number, name, triggerTime, note, onResult)

    fun updateReminder(reminder: CallReminder) =
        spamAndBackupCoordinator.updateReminder(reminder)

    fun deleteReminder(reminder: CallReminder) =
        spamAndBackupCoordinator.deleteReminder(reminder)

    fun deleteReminderById(id: Int) =
        spamAndBackupCoordinator.deleteReminderById(id)

    fun logCall(name: String, number: String, type: CallType, durationSeconds: Long, simSlot: Int = 1) {
        viewModelScope.launch {
            repository.insertManualCallRecord(name, number, type, durationSeconds, simSlot)
            syncData()
        }
    }

    fun logFakeCall(name: String, number: String, type: CallType, durationSeconds: Long, simSlot: Int = 1) {
        logCall(name, number, type, durationSeconds, simSlot)
    }

    fun triggerSimulatedCallWaiting(
        name: String = "Alice Cooper",
        number: String = "+1 (555) 987-6543",
        delayMillis: Long = 3000L,
        context: Context
    ) = simulationCoordinator.triggerSimulatedCallWaiting(name, number, delayMillis, context)

    fun answerSimulatedWaitingCall(holdCurrent: Boolean) =
        simulationCoordinator.answerSimulatedWaitingCall(holdCurrent)

    fun rejectSimulatedWaitingCall() = simulationCoordinator.rejectSimulatedWaitingCall()

    fun swapSimulatedCalls() = simulationCoordinator.swapSimulatedCalls()

    fun mergeSimulatedCalls() = simulationCoordinator.mergeSimulatedCalls()

    fun clearSimulatedMultiCallState() = simulationCoordinator.clearSimulatedMultiCallState()

    override fun onCleared() {
        super.onCleared()
        contactsCoordinator.stopObserving()
    }
}