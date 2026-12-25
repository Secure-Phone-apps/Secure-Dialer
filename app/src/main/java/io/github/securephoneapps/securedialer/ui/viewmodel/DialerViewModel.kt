/*
 * Copyright (C) 2026 Secure-Phone-apps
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

package io.github.securephoneapps.securedialer.ui.viewmodel

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import io.github.securephoneapps.securedialer.*
import io.github.securephoneapps.securedialer.data.BackupRestoreManager
import io.github.securephoneapps.securedialer.model.*
import io.github.securephoneapps.securedialer.ui.components.RecentsFilter
import io.github.securephoneapps.securedialer.util.BlockedNumberContractManager
import io.github.securephoneapps.securedialer.util.CallAudioRouteCoordinator
import io.github.securephoneapps.securedialer.util.DebugLog
import io.github.securephoneapps.securedialer.util.DirectBootPrefs
import io.github.securephoneapps.securedialer.util.IncomingCallDisplayMode
import io.github.securephoneapps.securedialer.util.LockScreenCallPolicy
import io.github.securephoneapps.securedialer.util.RingtoneResolver
import io.github.securephoneapps.securedialer.util.StartupTracer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DialerViewModel(application: Application) : AndroidViewModel(application) {
    companion object {
        private const val TAG = "DialerViewModel"
        const val PREF_BATTERY_WARNING_MODE = "battery_warning_mode"
        const val PREF_BATTERY_WARNING_SNOOZE_UNTIL = "battery_warning_snooze_until_ms"
        const val BATTERY_WARNING_ENABLED = "ENABLED"
        const val BATTERY_WARNING_SNOOZED = "SNOOZED"
        const val BATTERY_WARNING_DISABLED = "DISABLED"
        const val ONE_DAY_MS = 24L * 60L * 60L * 1000L
        const val ONE_WEEK_MS = 7L * 24L * 60L * 60L * 1000L
    }

    private val vmConstructStartMs: Long = StartupTracer.onViewModelCreateStart()

    private val repository = DialerRepository.getInstance(application)
    private val readPrefs = DirectBootPrefs.getReadOnlyPrefs(repository.context, "dialer_prefs")
    private val prefs: android.content.SharedPreferences by lazy(LazyThreadSafetyMode.PUBLICATION) {
        DirectBootPrefs.getPrefs(repository.context, "dialer_prefs")
    }

    private fun boolPref(key: String, default: Boolean) = mutableStateOf(readPrefs.getBoolean(key, default))
    private fun strPref(key: String, default: String) = mutableStateOf(readPrefs.getString(key, default) ?: default)

    val customSimLabels = mutableStateMapOf<Int, String>()
    fun updateSimCustomLabel(subscriptionId: Int, label: String) =
        DialerPreferenceActionHelper.updateSimCustomLabel(prefs, customSimLabels, subscriptionId, label)

    var pendingSettingsTab = mutableIntStateOf(0)
    var pendingSettingsHighlight = mutableStateOf<String?>(null)
    var batteryWarningMode = strPref(PREF_BATTERY_WARNING_MODE, BATTERY_WARNING_ENABLED)
    var batteryWarningSnoozeUntilMs = mutableLongStateOf(readPrefs.getLong(PREF_BATTERY_WARNING_SNOOZE_UNTIL, 0L))

    fun openSettingsToTab(tab: Int, highlightTitle: String? = null) {
        pendingSettingsHighlight.value = highlightTitle
        pendingSettingsTab.intValue = tab
        isSettingsVisible.value = true
    }

    fun shouldShowBatteryWarning(nowMs: Long = System.currentTimeMillis()): Boolean =
        DialerPreferenceActionHelper.shouldShowBatteryWarning(batteryWarningMode.value, batteryWarningSnoozeUntilMs.longValue, nowMs)

    fun setBatteryWarningEnabled(enabled: Boolean) =
        setBatteryWarningPreference(if (enabled) BATTERY_WARNING_ENABLED else BATTERY_WARNING_DISABLED, 0L)

    fun snoozeBatteryWarning(durationMs: Long, nowMs: Long = System.currentTimeMillis()) =
        setBatteryWarningPreference(BATTERY_WARNING_SNOOZED, nowMs + durationMs)

    @Volatile
    private var batteryWarningEditedByUser = false

    @Volatile
    private var themeEditedByUser = false

    private val userEditedSettings = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun isSettingEditedByUser(key: String): Boolean = userEditedSettings.contains(key)
    fun markSettingEditedByUser(key: String) { userEditedSettings.add(key) }

    private fun setBatteryWarningPreference(mode: String, snoozeUntilMs: Long) {
        batteryWarningEditedByUser = true
        userEditedSettings.add(PREF_BATTERY_WARNING_MODE)
        userEditedSettings.add(PREF_BATTERY_WARNING_SNOOZE_UNTIL)
        batteryWarningMode.value = mode
        batteryWarningSnoozeUntilMs.longValue = snoozeUntilMs
        DialerPreferenceActionHelper.persistBatteryWarningPreference(repository, prefs, viewModelScope, mode, snoozeUntilMs)
    }

    private val spamAndBackupCoordinator = DialerSpamAndBackupCoordinator(
        application = application,
        repository = repository,
        scope = viewModelScope,
        onDataChanged = { syncData() },
        onBackupRestored = {
            themeEditedByUser = false
            batteryWarningEditedByUser = false
            userEditedSettings.clear()
            viewModelScope.launch { hydrateSettingsFromRoom() }
        }
    )

    private val settingsCoordinator by lazy(LazyThreadSafetyMode.NONE) {
        DialerSettingsCoordinator(repository, prefs, viewModelScope)
    }

    var searchQuery = mutableStateOf("")
    private val _searchQueryFlow = MutableStateFlow("")
    var recentsFilter = mutableStateOf(RecentsFilter.ALL)
    private val _recentsFilterFlow = MutableStateFlow(RecentsFilter.ALL)
    var selectedAccountFilter = mutableStateOf("")
    private val _selectedAccountFilterFlow = MutableStateFlow("")
    var availableAccounts = mutableStateListOf<ContactAccount>()
    var defaultContactAccountName = mutableStateOf("")
    var defaultContactAccountType = mutableStateOf("")

    internal fun applyHydratedAccountFilter(accountFilter: String) {
        selectedAccountFilter.value = accountFilter
        _selectedAccountFilterFlow.value = accountFilter
    }

    private val contactsCoordinator = DialerContactsCoordinator(
        repository = repository,
        scope = viewModelScope,
        availableAccounts = availableAccounts,
        defaultAccountName = { defaultContactAccountName.value },
        defaultAccountType = { defaultContactAccountType.value }
    )

    private val _dialpadInputFlow = MutableStateFlow("")
    var dialpadTextFieldValue = mutableStateOf(TextFieldValue(""))
    var isCallHistoryDetailsOpen = mutableStateOf(false)

    fun onSearchQueryChange(newQuery: String) {
        searchQuery.value = newQuery
        _searchQueryFlow.value = newQuery
    }

    fun onRecentsFilterChange(filter: RecentsFilter) {
        recentsFilter.value = filter
        _recentsFilterFlow.value = filter
    }

    fun onAccountFilterChange(accountName: String) {
        userEditedSettings.add("selected_account_filter")
        selectedAccountFilter.value = accountName
        _selectedAccountFilterFlow.value = accountName
        DialerPreferenceActionHelper.persistAccountFilter(repository, prefs, viewModelScope, accountName)
    }

    fun updateDefaultContactAccount(accountName: String, accountType: String) {
        userEditedSettings.add("default_contact_account_name")
        userEditedSettings.add("default_contact_account_type")
        defaultContactAccountName.value = accountName
        defaultContactAccountType.value = accountType
        DialerPreferenceActionHelper.persistDefaultContactAccount(repository, prefs, viewModelScope, accountName, accountType)
    }

    fun onDialpadTextFieldValueChange(newValue: TextFieldValue) {
        val sanitizedValue = DialerDialpadDialogCoordinator.sanitizeTextFieldValue(newValue)
        dialpadTextFieldValue.value = sanitizedValue
        dialpadInput.value = sanitizedValue.text
        _dialpadInputFlow.value = sanitizedValue.text
    }

    fun onDialpadInputChange(newInput: String) =
        DialerPreferenceActionHelper.applyDialpadInputString(dialpadTextFieldValue, dialpadInput, newInput) {
            _dialpadInputFlow.value = it
        }

    var pendingExternalNumber = mutableStateOf<String?>(null)

    fun handleExternalNumber(number: String) = DialerPreferenceActionHelper.handleExternalNumber(this, number)
    fun flushPendingExternalNumber() = DialerPreferenceActionHelper.flushPendingExternalNumber(this)

    fun insertDialpadDigit(digit: String) =
        onDialpadTextFieldValueChange(DialerDialpadDialogCoordinator.computeInsertDigit(dialpadTextFieldValue.value, digit))

    fun backspaceDialpad() {
        DialerDialpadDialogCoordinator.computeBackspace(dialpadTextFieldValue.value)
            ?.let { onDialpadTextFieldValueChange(it) }
    }

    fun clearDialpad() = onDialpadTextFieldValueChange(TextFieldValue(""))

    fun isNumberUnsaved(number: String): Boolean = number.isNotBlank() && ContactCache.getContact(number) == null

    fun openAddContactWithNumber(number: String) = DialerDialpadDialogCoordinator.openAddContactWithNumber(this, number)
    fun openAddToExistingContactWithNumber(number: String, contact: Contact) =
        DialerDialpadDialogCoordinator.openAddToExistingContactWithNumber(this, number, contact)

    fun openEditContactForCallRecord(number: String, fallbackName: String = "", matchedContactHint: Contact? = null) =
        DialerDialpadDialogCoordinator.openEditContactForCallRecord(this, repository, viewModelScope, number, fallbackName, matchedContactHint)

    val contactNameFormat = mutableStateOf(DialerViewModelHelpers.initialContactNameFormat(readPrefs))
    private val _contactNameFormatFlow = MutableStateFlow(contactNameFormat.value)

    fun setContactNameFormat(format: ContactNameFormat) {
        userEditedSettings.add("contact_name_format")
        contactNameFormat.value = format
        _contactNameFormatFlow.value = format
        DialerPreferenceActionHelper.persistContactNameFormat(repository, prefs, viewModelScope, format)
    }

    val contactsPaged: Flow<PagingData<Contact>> by lazy {
        DialerViewModelHelpers.createContactsPagedFlow(
            repository, viewModelScope, _searchQueryFlow, _selectedAccountFilterFlow, _contactNameFormatFlow
        )
    }
    val callHistoryPaged: Flow<PagingData<CallRecord>> = DialerViewModelHelpers.createCallHistoryPagedFlow(
        repository, viewModelScope, _searchQueryFlow, _recentsFilterFlow
    )
    val favoriteContacts: StateFlow<List<Contact>> by lazy {
        DialerViewModelHelpers.createFavoriteContactsFlow(repository, viewModelScope, _contactNameFormatFlow)
    }
    val allContactsFlow: StateFlow<List<Contact>> by lazy {
        DialerViewModelHelpers.createAllContactsFlow(repository, viewModelScope, _contactNameFormatFlow)
    }
    val contactIndexEntriesFlow: StateFlow<List<ContactIndexEntry>> by lazy {
        DialerViewModelHelpers.createContactIndexEntriesFlow(repository, viewModelScope, _selectedAccountFilterFlow, _contactNameFormatFlow)
    }
    val privateContactsCountFlow: StateFlow<Int> by lazy {
        repository.getPrivateContactsCountFlow().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    }
    val allCallHistoryFlow: StateFlow<List<CallRecord>> =
        repository.getAllCallHistoryFlow().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), repository.getInitialCallRecords())
    val dialpadMatches: StateFlow<List<DialpadMatch>> by lazy {
        DialerViewModelHelpers.createDialpadMatchesFlow(
            viewModelScope, allContactsFlow, allCallHistoryFlow, _dialpadInputFlow, _contactNameFormatFlow
        )
    }

    suspend fun loadContactsByIds(ids: Collection<Long>): List<Contact> =
        repository.getContactsByIds(ids)

    suspend fun loadContactIndexEntriesForQuery(query: String): List<ContactIndexEntry> {
        if (query.isEmpty()) return emptyList()
        return repository.searchContactIndexEntries(
            query = query,
            accountName = selectedAccountFilter.value,
            isLastNameFirst = contactNameFormat.value == ContactNameFormat.LAST_NAME_FIRST
        )
    }

    // UI & Preference State
    var isDialpadVisible = mutableStateOf(false)
    var dialpadInput = mutableStateOf("")
    var isSettingsVisible = mutableStateOf(false)
    private fun isSystemNightActive(): Boolean {
        val uiMode = getApplication<Application>().resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
        return uiMode == android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    var themeMode: MutableState<ThemeMode> = run {
        val savedModeStr = readPrefs.getString("theme_mode", null)
        val initialMode = if (savedModeStr != null) {
            ThemeMode.fromString(savedModeStr)
        } else if (readPrefs.contains("is_dark_theme")) {
            if (readPrefs.getBoolean("is_dark_theme", true)) ThemeMode.DARK else ThemeMode.LIGHT
        } else {
            ThemeMode.SYSTEM
        }
        mutableStateOf(initialMode)
    }
    var isDarkTheme = mutableStateOf(
        when (themeMode.value) {
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
            ThemeMode.SYSTEM -> isSystemNightActive()
        }
    )
    var isAmoledMode = boolPref("is_amoled_mode", false)
    var customColorHex = strPref("custom_color_hex", "#68A500")
    var isM3Expressive = boolPref("is_m3_expressive", true)
    var avatarShapeType = strPref("avatar_shape_type", "squircle")
    var themeColor = strPref("theme_color", "expressive_lime")
    var useDynamicColor = boolPref("use_dynamic_color", Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
    var isBiometricLockEnabled = boolPref("is_biometric_lock_enabled", false)
    var defaultStartupTabKey = strPref("default_startup_tab_key", "RECENTS")
    var tabSlotLeft = strPref("tab_slot_left", "RECENTS")
    var tabSlotMiddle = strPref("tab_slot_middle", "CONTACTS")
    var tabSlotRight = strPref("tab_slot_right", "DIALPAD")
    var selectedTab = mutableIntStateOf(
        DialerViewModelHelpers.initialSelectedTabIndex(
            tabLeft = tabSlotLeft.value,
            tabMiddle = tabSlotMiddle.value,
            tabRight = tabSlotRight.value,
            startupKey = defaultStartupTabKey.value
        )
    )
    var dashboardMode = strPref("dashboard_mode", "FULL")
    var isCallLogDashboardEnabled = boolPref("is_call_log_dashboard_enabled", true)
    var isCallLogFiltersEnabled = boolPref("is_call_log_filters_enabled", true)
    var isRowSwipeEnabled = boolPref("is_row_swipe_enabled", true)

    // Secondary & settings-only preferences deferred off Main-thread Frame-1 construction
    var callWaitingEnabled = mutableStateOf(true)
    var isDynamicIslandEnabled = mutableStateOf(true)
    var isDynamicIslandSpeakerOnly = mutableStateOf(false)
    var isRequireUnlockToAnswerEnabled = mutableStateOf(false)
    var incomingCallScreenOnMode = mutableStateOf(IncomingCallDisplayMode.NOTIFICATION.key)
    var incomingCallScreenOffMode = mutableStateOf(IncomingCallDisplayMode.FULL_SCREEN.key)
    var isPocketProtectionEnabled = mutableStateOf(false)
    var flashAlertsEnabled = mutableStateOf(false)
    var isCallbackRemindersEnabled = mutableStateOf(true)
    var isCallNotesEnabled = mutableStateOf(true)
    var isFakeCallSimulatorEnabled = mutableStateOf(true)
    var isPostCallActionsEnabled = mutableStateOf(true)
    var postCallDismissDurationSeconds = mutableIntStateOf(5)
    var preferredWhatsAppPackage = mutableStateOf("ASK")
    var lastDialedNumber = mutableStateOf("")

    var isCallActive = mutableStateOf(false)
    var isCallMinimized = mutableStateOf(false)
    var isLaunchedForCall = mutableStateOf(false)
    var callingContactName = mutableStateOf("")
    var callingContactNumber = mutableStateOf("")
    var isDefaultDialer = mutableStateOf(false)
    var canUseFullScreenIntent = mutableStateOf(true)
    var canDrawOverlays = mutableStateOf(true)
    var isIgnoringBatteryOptimizations = mutableStateOf(true)
    var systemPermissionsEvaluated = mutableStateOf(false)

    fun refreshSystemPermissionStatuses(context: Context = getApplication()) {
        val appCtx = context.applicationContext ?: context
        if (io.github.securephoneapps.securedialer.data.AppDatabase.isRobolectricEnvironment()) {
            refreshSystemPermissionStatusesSync(appCtx)
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val defaultDialer = io.github.securephoneapps.securedialer.util.CallScreenPermissionHelper.isDefaultDialer(appCtx)
            val fullScreen = io.github.securephoneapps.securedialer.util.CallScreenPermissionHelper.canUseFullScreenIntent(appCtx)
            val overlay = io.github.securephoneapps.securedialer.util.CallScreenPermissionHelper.canDrawOverlays(appCtx)
            val batteryIgnored = io.github.securephoneapps.securedialer.util.CallScreenPermissionHelper.isIgnoringBatteryOptimizations(appCtx)
            withContext(Dispatchers.Main.immediate) {
                isDefaultDialer.value = defaultDialer
                canUseFullScreenIntent.value = fullScreen
                canDrawOverlays.value = overlay
                isIgnoringBatteryOptimizations.value = batteryIgnored
                systemPermissionsEvaluated.value = true
            }
        }
    }

    internal fun refreshSystemPermissionStatusesSync(context: Context) {
        isDefaultDialer.value = io.github.securephoneapps.securedialer.util.CallScreenPermissionHelper.isDefaultDialer(context)
        canUseFullScreenIntent.value = io.github.securephoneapps.securedialer.util.CallScreenPermissionHelper.canUseFullScreenIntent(context)
        canDrawOverlays.value = io.github.securephoneapps.securedialer.util.CallScreenPermissionHelper.canDrawOverlays(context)
        isIgnoringBatteryOptimizations.value = io.github.securephoneapps.securedialer.util.CallScreenPermissionHelper.isIgnoringBatteryOptimizations(context)
        systemPermissionsEvaluated.value = true
    }

    private val simulationCoordinator = DialerSimulationCoordinator(viewModelScope, callingContactName, callingContactNumber)
    val isFakeCallActive get() = simulationCoordinator.isFakeCallActive
    val fakeCallerName get() = simulationCoordinator.fakeCallerName
    val fakeCallerNumber get() = simulationCoordinator.fakeCallerNumber
    val fakeCallAudioUri get() = simulationCoordinator.fakeCallAudioUri
    val fakeCallVoiceType get() = simulationCoordinator.fakeCallVoiceType
    val fakeCallState get() = simulationCoordinator.fakeCallState
    var fakeCallStartTimestamp: Long
        get() = simulationCoordinator.fakeCallStartTimestamp
        set(value) { simulationCoordinator.fakeCallStartTimestamp = value }
    val simulatedWaitingCallName get() = simulationCoordinator.simulatedWaitingCallName
    val simulatedWaitingCallNumber get() = simulationCoordinator.simulatedWaitingCallNumber
    val simulatedHeldCallName get() = simulationCoordinator.simulatedHeldCallName
    val simulatedHeldCallNumber get() = simulationCoordinator.simulatedHeldCallNumber

    var dialpadTonesEnabled = mutableStateOf(true)
    var vibrateOnClickEnabled = mutableStateOf(true)
    var flipToSilenceEnabled = mutableStateOf(false)
    var autoRouteBluetoothEnabled = mutableStateOf(true)
    var sim1RingtoneUri = mutableStateOf("")
    var sim2RingtoneUri = mutableStateOf("")
    var sim1RingtoneTitle = mutableStateOf("")
    var sim2RingtoneTitle = mutableStateOf("")
    var isHideCallerIdEnabled = mutableStateOf(false)
    var isBlockUnknownPrivateEnabled = mutableStateOf(false)
    var clirPrefix = mutableStateOf("#31#")
    var preferredSim = mutableStateOf("Ask")
    var voicemailNumber = mutableStateOf("")

    private val initialCallLogPerm = ContextCompat.checkSelfPermission(
        getApplication(), Manifest.permission.READ_CALL_LOG
    ) == PackageManager.PERMISSION_GRANTED

    private val initialContactsPerm = ContextCompat.checkSelfPermission(
        getApplication(), Manifest.permission.READ_CONTACTS
    ) == PackageManager.PERMISSION_GRANTED

    private val initialNotifPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            getApplication(), Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else true

    var hasContactsPermission = mutableStateOf(initialContactsPerm)
    var hasCallLogPermission = mutableStateOf(initialCallLogPerm)
    var hasNotificationPermission = mutableStateOf(initialNotifPerm)
    var isLoadingPermissions = mutableStateOf(false)
    var isCallLogInitialLoadComplete = mutableStateOf(CallLogCache.getSnapshot().isNotEmpty())

    val blockedNumbersFlow: StateFlow<List<BlockedNumber>> = repository.getBlockedNumbers().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    // Kept Lazily because MainScreen.initiateCall reads speedDialFlow.value synchronously outside Dialpad composition.
    val speedDialFlow: StateFlow<List<SpeedDial>> by lazy {
        repository.getSpeedDial().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    }
    val quickResponsesFlow: StateFlow<List<QuickResponse>> by lazy {
        repository.getQuickResponses().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    }
    val notesFlow: StateFlow<List<CallNote>> by lazy {
        repository.getAllCallNotes().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    }
    val spamFlow: StateFlow<List<SpamNumber>> by lazy {
        repository.getAllSpamNumbers().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    }
    val remindersFlow: StateFlow<List<CallReminder>> by lazy {
        repository.getAllReminders().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    }

    init {
        try {
            DialerViewModelHelpers.initializeViewModel(this, repository, readPrefs, customSimLabels, viewModelScope)
            viewModelScope.launch {
                allCallHistoryFlow.collect { records ->
                    if (records.isNotEmpty() || CallLogCache.diskLoadFinishedFlow.value) {
                        isCallLogInitialLoadComplete.value = true
                    }
                }
            }
            if (CallLogCache.getSnapshot().isEmpty()) {
                viewModelScope.launch(Dispatchers.IO) {
                    try {
                        CallLogCache.awaitDiskLoad(getApplication())
                        if (CallLogCache.getSnapshot().isEmpty() && initialCallLogPerm) {
                            repository.fastFetchRecentCallLogs(limit = 50)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        DebugLog.w(TAG, "Initial call log preload failed", e)
                    } finally {
                        withContext(Dispatchers.Main.immediate) {
                            isCallLogInitialLoadComplete.value = true
                        }
                    }
                }
            }
        } finally {
            StartupTracer.onViewModelCreateEnd(vmConstructStartMs)
        }
    }

    suspend fun hydrateSettingsFromRoom() {
        DialerSettingsHydrator.hydrateFromRoom(
            vm = this, repository = repository, prefs = prefs,
            batteryWarningEditedByUser = { batteryWarningEditedByUser },
            themeEditedByUser = { themeEditedByUser },
            isSettingEditedByUser = { isSettingEditedByUser(it) },
            onContactNameFormatHydrated = { _contactNameFormatFlow.value = it },
            onAccountFilterHydrated = { _selectedAccountFilterFlow.value = it }
        )
    }

    private fun setBool(state: MutableState<Boolean>, key: String, value: Boolean) {
        userEditedSettings.add(key)
        state.value = value
        settingsCoordinator.updateSettingBoolean(key, value)
    }

    private fun setStr(state: MutableState<String>, key: String, value: String) {
        userEditedSettings.add(key)
        state.value = value
        settingsCoordinator.updateSettingString(key, value)
    }

    fun updatePreferredSim(sim: String) {
        userEditedSettings.add("preferred_sim")
        preferredSim.value = sim
        settingsCoordinator.updatePreferredSim(sim)
    }
    fun syncSystemNightMode(isSystemDark: Boolean) {
        if (themeMode.value == ThemeMode.SYSTEM && isDarkTheme.value != isSystemDark) {
            themeEditedByUser = true
            userEditedSettings.add("is_dark_theme")
            isDarkTheme.value = isSystemDark
            settingsCoordinator.updateSettingBoolean("is_dark_theme", isSystemDark)
        }
    }

    fun updateThemeMode(mode: ThemeMode, isSystemDark: Boolean? = null) {
        themeEditedByUser = true
        userEditedSettings.add("theme_mode")
        userEditedSettings.add("is_dark_theme")
        themeMode.value = mode
        val resolvedSystemDark = isSystemDark ?: isSystemNightActive()
        val isDark = when (mode) {
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
            ThemeMode.SYSTEM -> resolvedSystemDark
        }
        isDarkTheme.value = isDark
        settingsCoordinator.updateThemeMode(mode, resolvedSystemDark) { evaluatedDark ->
            isDarkTheme.value = evaluatedDark
        }
    }
    fun updateDarkTheme(dark: Boolean) {
        themeEditedByUser = true
        userEditedSettings.add("theme_mode")
        userEditedSettings.add("is_dark_theme")
        themeMode.value = if (dark) ThemeMode.DARK else ThemeMode.LIGHT
        isDarkTheme.value = dark
        settingsCoordinator.updateDarkTheme(dark)
    }
    fun updateAmoledMode(amoled: Boolean) {
        themeEditedByUser = true
        userEditedSettings.add("is_amoled_mode")
        isAmoledMode.value = amoled
        settingsCoordinator.updateAmoledMode(amoled)
    }
    fun updateCustomColorHex(hex: String) {
        userEditedSettings.add("custom_color_hex")
        customColorHex.value = hex
        settingsCoordinator.updateCustomColorHex(hex)
    }
    fun updateM3Expressive(expressive: Boolean) {
        userEditedSettings.add("is_m3_expressive")
        isM3Expressive.value = expressive
        settingsCoordinator.updateM3Expressive(expressive)
    }
    fun updateAvatarShapeType(shapeType: String) {
        userEditedSettings.add("avatar_shape_type")
        avatarShapeType.value = shapeType
        settingsCoordinator.updateAvatarShapeType(shapeType)
    }
    fun updateUseDynamicColor(dynamic: Boolean) {
        userEditedSettings.add("use_dynamic_color")
        useDynamicColor.value = dynamic
        settingsCoordinator.updateUseDynamicColor(dynamic)
    }
    fun updateThemeColor(color: String) {
        userEditedSettings.add("theme_color")
        themeColor.value = color
        settingsCoordinator.updateThemeColor(color)
    }

    fun updateDefaultStartupTabKey(key: String) {
        setStr(defaultStartupTabKey, "default_startup_tab_key", key)
        selectedTab.intValue = listOf(tabSlotLeft.value, tabSlotMiddle.value, tabSlotRight.value).indexOf(key).coerceAtLeast(0)
    }

    fun selectTabBySlotKey(key: String) {
        val index = listOf(tabSlotLeft.value, tabSlotMiddle.value, tabSlotRight.value).indexOf(key)
        if (index != -1) selectedTab.intValue = index
    }

    fun updateDialpadTonesEnabled(enabled: Boolean) = setBool(dialpadTonesEnabled, "dialpad_tones_enabled", enabled)
    fun updateVibrateOnClickEnabled(enabled: Boolean) {
        userEditedSettings.add("vibrate_on_click_enabled")
        vibrateOnClickEnabled.value = enabled
        settingsCoordinator.updateVibrateOnClickEnabled(enabled)
    }
    fun updateFlipToSilenceEnabled(enabled: Boolean) = setBool(flipToSilenceEnabled, "flip_to_silence_enabled", enabled)
    fun updateAutoRouteBluetoothEnabled(enabled: Boolean) = setBool(autoRouteBluetoothEnabled, CallAudioRouteCoordinator.PREF_AUTO_ROUTE_BLUETOOTH, enabled)

    fun updateSimRingtone(simSlot: Int, uriValue: String, title: String) {
        if (simSlot == 2) {
            setStr(sim2RingtoneUri, RingtoneResolver.PREF_SIM2_RINGTONE_URI, uriValue)
            setStr(sim2RingtoneTitle, RingtoneResolver.PREF_SIM2_RINGTONE_TITLE, title)
        } else {
            setStr(sim1RingtoneUri, RingtoneResolver.PREF_SIM1_RINGTONE_URI, uriValue)
            setStr(sim1RingtoneTitle, RingtoneResolver.PREF_SIM1_RINGTONE_TITLE, title)
        }
        if (!uriValue.startsWith(RingtoneResolver.RINGTONE_LOCAL_FILE_PREFIX)) {
            viewModelScope.launch(Dispatchers.IO) {
                RingtoneResolver.deleteCustomRingtoneFileForSlot(getApplication(), simSlot)
            }
        }
    }

    fun setSimSystemRingtoneUri(simSlot: Int, pickedUri: Uri?) {
        if (pickedUri == null) {
            updateSimRingtone(simSlot, RingtoneResolver.RINGTONE_SILENT_SENTINEL, "")
            return
        }
        if (pickedUri == android.provider.Settings.System.DEFAULT_RINGTONE_URI) {
            clearSimRingtoneToSystemDefault(simSlot)
            return
        }
        val appCtx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val resolvedTitle = RingtoneResolver.resolveUriTitle(appCtx, pickedUri)
            val persisted = try {
                appCtx.contentResolver.takePersistableUriPermission(
                    pickedUri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                true
            } catch (t: Throwable) {
                DebugLog.w(TAG, "Could not persist URI permission for selected ringtone", t)
                false
            }
            val uriStr = pickedUri.toString()
            val isExternalMedia = uriStr.contains("/external/", ignoreCase = true) ||
                (!persisted &&
                    pickedUri.scheme.equals("content", ignoreCase = true) &&
                    !uriStr.contains("/internal/", ignoreCase = true) &&
                    pickedUri.authority != "settings")

            if (isExternalMedia) {
                val imported = RingtoneResolver.importCustomRingtoneAudio(appCtx, simSlot, pickedUri)
                if (imported != null) {
                    val finalTitle = resolvedTitle.ifBlank { imported.title }
                    withContext(Dispatchers.Main) {
                        updateSimRingtone(simSlot, imported.prefValue, finalTitle)
                    }
                    return@launch
                }
            }

            withContext(Dispatchers.Main) {
                updateSimRingtone(simSlot, uriStr, resolvedTitle)
            }
        }
    }

    fun clearSimRingtoneToSystemDefault(simSlot: Int) {
        updateSimRingtone(simSlot, "", "")
    }

    fun importCustomRingtoneForSim(simSlot: Int, sourceUri: Uri, onComplete: (Boolean) -> Unit = {}) {
        val appCtx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val imported = RingtoneResolver.importCustomRingtoneAudio(appCtx, simSlot, sourceUri)
            withContext(Dispatchers.Main) {
                if (imported != null) {
                    updateSimRingtone(simSlot, imported.prefValue, imported.title)
                    onComplete(true)
                } else {
                    onComplete(false)
                }
            }
        }
    }

    fun updateCallWaitingEnabled(enabled: Boolean) = setBool(callWaitingEnabled, "call_waiting_enabled", enabled)
    fun updateHideCallerIdEnabled(enabled: Boolean) = setBool(isHideCallerIdEnabled, "is_hide_caller_id_enabled", enabled)
    fun updateClirPrefix(prefix: String) = setStr(clirPrefix, "clir_prefix", prefix.trim().ifBlank { "#31#" })
    fun updateBiometricLockEnabled(enabled: Boolean) = setBool(isBiometricLockEnabled, "is_biometric_lock_enabled", enabled)
    fun updateRequireUnlockToAnswerEnabled(enabled: Boolean) = setBool(isRequireUnlockToAnswerEnabled, LockScreenCallPolicy.PREF_REQUIRE_UNLOCK_TO_ANSWER, enabled)
    fun updateIncomingCallScreenOnMode(mode: IncomingCallDisplayMode) = setStr(incomingCallScreenOnMode, LockScreenCallPolicy.PREF_INCOMING_DISPLAY_SCREEN_ON, mode.key)
    fun updateIncomingCallScreenOffMode(mode: IncomingCallDisplayMode) = setStr(incomingCallScreenOffMode, LockScreenCallPolicy.PREF_INCOMING_DISPLAY_SCREEN_OFF, mode.key)
    fun updateDynamicIslandEnabled(enabled: Boolean) = setBool(isDynamicIslandEnabled, "is_dynamic_island_enabled", enabled)
    fun updateDynamicIslandSpeakerOnly(speakerOnly: Boolean) = setBool(isDynamicIslandSpeakerOnly, "is_dynamic_island_speaker_only", speakerOnly)

    fun updatePocketProtectionEnabled(enabled: Boolean) = setBool(isPocketProtectionEnabled, "is_pocket_protection_enabled", enabled)
    fun updateCallbackRemindersEnabled(enabled: Boolean) = setBool(isCallbackRemindersEnabled, "is_callback_reminders_enabled", enabled)
    fun updateCallNotesEnabled(enabled: Boolean) = setBool(isCallNotesEnabled, "is_call_notes_enabled", enabled)
    fun updateFakeCallSimulatorEnabled(enabled: Boolean) = setBool(isFakeCallSimulatorEnabled, "is_fake_call_simulator_enabled", enabled)
    fun updatePostCallActionsEnabled(enabled: Boolean) = setBool(isPostCallActionsEnabled, "is_post_call_actions_enabled", enabled)

    fun updatePostCallDismissDurationSeconds(seconds: Int) {
        userEditedSettings.add("post_call_dismiss_duration_seconds")
        postCallDismissDurationSeconds.intValue = seconds
        settingsCoordinator.updateSettingInt("post_call_dismiss_duration_seconds", seconds)
    }

    fun updatePreferredWhatsAppPackage(pkgKey: String) {
        userEditedSettings.add("preferred_whatsapp_package")
        DialerPreferenceActionHelper.updatePreferredWhatsAppPackage(getApplication<Application>(), preferredWhatsAppPackage, settingsCoordinator, pkgKey)
    }

    fun updateDashboardMode(mode: String) = setStr(dashboardMode, "dashboard_mode", mode)
    fun updateCallLogDashboardEnabled(enabled: Boolean) = setBool(isCallLogDashboardEnabled, "is_call_log_dashboard_enabled", enabled)
    fun updateCallLogFiltersEnabled(enabled: Boolean) = setBool(isCallLogFiltersEnabled, "is_call_log_filters_enabled", enabled)

    private fun swapTabSlot(slotIndex: Int, screen: String) {
        userEditedSettings.add("tab_slot_left")
        userEditedSettings.add("tab_slot_middle")
        userEditedSettings.add("tab_slot_right")
        DialerPreferenceActionHelper.swapTabSlot(this, settingsCoordinator, slotIndex, screen)
    }
    fun updateTabSlotLeft(screen: String) = swapTabSlot(0, screen)
    fun updateTabSlotMiddle(screen: String) = swapTabSlot(1, screen)
    fun updateTabSlotRight(screen: String) = swapTabSlot(2, screen)
    fun updateRowSwipeEnabled(enabled: Boolean) {
        userEditedSettings.add("is_row_swipe_enabled")
        isRowSwipeEnabled.value = enabled
        settingsCoordinator.updateRowSwipeEnabled(enabled)
    }
    fun updateFlashAlertsEnabled(enabled: Boolean) = setBool(flashAlertsEnabled, "flash_alerts_enabled", enabled)
    fun updateBlockUnknownPrivateEnabled(enabled: Boolean) = setBool(isBlockUnknownPrivateEnabled, BlockedNumberContractManager.PREF_BLOCK_UNKNOWN_PRIVATE, enabled)

    fun saveLastOutgoingNumber(number: String) =
        DialerPreferenceActionHelper.saveLastOutgoingNumber(lastDialedNumber, prefs, number)

    fun getLastOutgoingNumber(): String =
        DialerPreferenceActionHelper.resolveLastOutgoingNumber(lastDialedNumber.value, allCallHistoryFlow.value)

    fun updateVoicemailNumber(num: String) {
        userEditedSettings.add("voicemail_number")
        voicemailNumber.value = num
        settingsCoordinator.updateVoicemailNumber(num)
    }
    fun addBlockedNumber(num: String) = spamAndBackupCoordinator.addBlockedNumber(num)
    fun removeBlockedNumber(num: String) = spamAndBackupCoordinator.removeBlockedNumber(num)
    fun writeTextToUri(uri: Uri, content: String, onResult: (Boolean) -> Unit) = spamAndBackupCoordinator.writeTextToUri(uri, content, onResult)
    fun readTextFromUri(uri: Uri, onResult: (String?) -> Unit) = spamAndBackupCoordinator.readTextFromUri(uri, onResult)
    fun exportBlockedNumbers(onResult: (String) -> Unit) = spamAndBackupCoordinator.exportBlockedNumbers(onResult)
    fun importBlockedNumbers(rawData: String, onResult: (Int) -> Unit) = spamAndBackupCoordinator.importBlockedNumbers(rawData, onResult)
    fun exportBackup(password: String = "", onResult: (String) -> Unit) = spamAndBackupCoordinator.exportBackup(password, onResult)
    fun exportBackup(passwordChars: CharArray, onResult: (String) -> Unit) = spamAndBackupCoordinator.exportBackup(passwordChars, onResult)
    fun importBackup(rawData: String, password: String = "", onResult: (Boolean) -> Unit) = spamAndBackupCoordinator.importBackup(rawData, password, onResult)
    fun importBackup(rawData: String, passwordChars: CharArray, onResult: (Boolean) -> Unit) = spamAndBackupCoordinator.importBackup(rawData, passwordChars, onResult)
    fun exportContactsVcf(contactsOverride: List<Contact>? = null, onResult: (String) -> Unit) = spamAndBackupCoordinator.exportContactsVcf(contactsOverride, onResult)
    fun importContactsVcf(rawData: String, onResult: (Boolean) -> Unit) = spamAndBackupCoordinator.importContactsVcf(rawData, onResult)
    fun importContactsVcfDetailed(
        rawData: String,
        saveToPrivateVault: Boolean,
        accountName: String = "",
        accountType: String = "",
        onResult: (BackupRestoreManager.VcfImportResult) -> Unit
    ) = spamAndBackupCoordinator.importContactsVcfDetailed(rawData, saveToPrivateVault, accountName, accountType, onResult)

    fun saveSpeedDial(key: Int, num: String, name: String) = spamAndBackupCoordinator.saveSpeedDial(key, num, name)
    fun deleteSpeedDial(key: Int) = spamAndBackupCoordinator.deleteSpeedDial(key)
    fun addQuickResponse(msg: String) = spamAndBackupCoordinator.addQuickResponse(msg)
    fun deleteQuickResponse(resp: QuickResponse) = spamAndBackupCoordinator.deleteQuickResponse(resp)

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
    fun syncContacts(force: Boolean = false) = contactsCoordinator.syncContacts(force)
    fun syncCallLogs(force: Boolean = true) = contactsCoordinator.syncCallLogs(force)

    fun addContact(name: String, number: String, label: String, email: String = "", accountName: String = "", accountType: String = "") =
        contactsCoordinator.addContact(name, number, label, email, accountName, accountType)

    fun addContactWithDetails(
        name: String, numbers: List<LabeledNumber>, emails: List<LabeledEmail> = emptyList(),
        addresses: List<LabeledAddress> = emptyList(), accountName: String = "", accountType: String = "",
        note: String = "", saveToPrivateVault: Boolean = false
    ) = contactsCoordinator.addContactWithDetails(name, numbers, emails, addresses, accountName, accountType, note, saveToPrivateVault)

    fun updateContactWithDetails(
        oldContact: Contact, name: String, numbers: List<LabeledNumber>, emails: List<LabeledEmail> = emptyList(),
        addresses: List<LabeledAddress> = emptyList(), accountName: String = "", accountType: String = "", note: String? = null
    ) = contactsCoordinator.updateContactWithDetails(oldContact, name, numbers, emails, addresses, accountName, accountType, note)

    fun updateContactNumbers(contact: Contact, numbers: List<LabeledNumber>) =
        contactsCoordinator.updateContactNumbers(contact, numbers)

    fun saveCallNote(number: String, note: String) = spamAndBackupCoordinator.saveCallNote(number, note)
    suspend fun getCallNote(number: String): CallNote? = spamAndBackupCoordinator.getCallNote(number)
    fun deleteCallNote(number: String) = spamAndBackupCoordinator.deleteCallNote(number)
    fun deleteCallNoteById(id: Long) = spamAndBackupCoordinator.deleteCallNoteById(id)
    fun getCallNotesForNumberFlow(number: String): Flow<List<CallNote>> = spamAndBackupCoordinator.getCallNotesForNumberFlow(number)

    fun deleteContact(contact: Contact, onComplete: (Int) -> Unit = {}) = contactsCoordinator.deleteContacts(listOf(contact), onComplete)
    fun deleteContacts(contacts: List<Contact>, onComplete: (Int) -> Unit = {}) = contactsCoordinator.deleteContacts(contacts, onComplete)
    fun moveContactsToPrivateVault(contacts: List<Contact>, onComplete: (Int) -> Unit = {}) = contactsCoordinator.moveContactsToPrivateVault(contacts, onComplete)
    fun exportPrivateContactToSystem(contact: Contact, onComplete: () -> Unit = {}) = contactsCoordinator.exportPrivateContactToSystem(contact, onComplete)
    fun deleteContact(number: String) = contactsCoordinator.deleteContact(number)
    fun deleteCallLog(id: Int) = contactsCoordinator.deleteCallLog(id)
    fun clearAllCallLogs() = contactsCoordinator.clearAllCallLogs()
    fun toggleFavorite(contact: Contact, isFavorite: Boolean) = contactsCoordinator.toggleFavorite(contact, isFavorite)
    fun toggleFavorite(number: String, isFavorite: Boolean) = contactsCoordinator.toggleFavorite(number, isFavorite)
    suspend fun getCallHistoryByNumber(number: String): List<CallRecord> = contactsCoordinator.getCallHistoryByNumber(number)
    suspend fun getCallRecordById(id: Int): CallRecord? = repository.getCallRecordById(id)
    suspend fun getCallDashboardStats(sinceMs: Long = 0L): CallDashboardStats = repository.getCallDashboardStats(sinceMs)
    fun getCallDashboardStatsFlow(sinceMs: Long = 0L): Flow<CallDashboardStats> = repository.getCallDashboardStatsFlow(sinceMs)

    fun addSpamNumber(number: String, label: String = "Spam") = spamAndBackupCoordinator.addSpamNumber(number, label)
    fun deleteSpamNumber(spam: SpamNumber) = spamAndBackupCoordinator.deleteSpamNumber(spam)
    fun clearAllSpam() = spamAndBackupCoordinator.clearAllSpam()
    fun importSpamNumbersFromCsv(csvContent: String, onResult: (Int) -> Unit) = spamAndBackupCoordinator.importSpamNumbersFromCsv(csvContent, onResult)
    fun exportSpamNumbersToCsv(onResult: (String) -> Unit) = spamAndBackupCoordinator.exportSpamNumbersToCsv(onResult)
    fun addReminder(number: String, name: String, triggerTime: Long, note: String = "", onResult: (Long) -> Unit = {}) =
        spamAndBackupCoordinator.addReminder(number, name, triggerTime, note, onResult)
    fun updateReminder(reminder: CallReminder) = spamAndBackupCoordinator.updateReminder(reminder)
    fun deleteReminder(reminder: CallReminder) = spamAndBackupCoordinator.deleteReminder(reminder)
    fun deleteReminderById(id: Int) = spamAndBackupCoordinator.deleteReminderById(id)

    fun logCall(name: String, number: String, type: CallType, durationSeconds: Long, simSlot: Int = 1) =
        DialerPreferenceActionHelper.logManualCallAndSync(repository, viewModelScope, name, number, type, durationSeconds, simSlot) { syncData() }

    fun logFakeCall(name: String, number: String, type: CallType, durationSeconds: Long, simSlot: Int = 1) =
        logCall(name, number, type, durationSeconds, simSlot)

    fun triggerSimulatedCallWaiting(
        name: String = "",
        number: String = "+1 (555) 987-6543",
        delayMillis: Long = 3000L,
        context: Context
    ) {
        val resolvedName = name.ifBlank { context.getString(R.string.fake_call_default_waiting_caller) }
        simulationCoordinator.triggerSimulatedCallWaiting(resolvedName, number, delayMillis, context)
    }

    fun answerSimulatedWaitingCall(holdCurrent: Boolean) = simulationCoordinator.answerSimulatedWaitingCall(holdCurrent)
    fun rejectSimulatedWaitingCall() = simulationCoordinator.rejectSimulatedWaitingCall()
    fun swapSimulatedCalls() = simulationCoordinator.swapSimulatedCalls()
    fun mergeSimulatedCalls() = simulationCoordinator.mergeSimulatedCalls()
    fun clearSimulatedMultiCallState() = simulationCoordinator.clearSimulatedMultiCallState()

    override fun onCleared() {
        super.onCleared()
        contactsCoordinator.stopObserving()
    }
}