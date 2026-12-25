/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.viewmodel

import android.content.SharedPreferences
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.paging.PagingData
import androidx.paging.cachedIn
import io.github.securephoneapps.securedialer.*
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.ContactIndexEntry
import io.github.securephoneapps.securedialer.model.DialpadMatch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal object DialerViewModelHelpers {

    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    fun createContactsPagedFlow(
        repository: DialerRepository,
        scope: CoroutineScope,
        searchQueryFlow: StateFlow<String>,
        selectedAccountFilterFlow: StateFlow<String>,
        contactNameFormatFlow: StateFlow<ContactNameFormat>
    ): Flow<PagingData<Contact>> = combine(
        searchQueryFlow.debounce { if (it.isEmpty()) 0L else 100L },
        selectedAccountFilterFlow,
        contactNameFormatFlow
    ) { query, account, format ->
        Triple(query, account, format == ContactNameFormat.LAST_NAME_FIRST)
    }.flatMapLatest { (query, account, isLastNameFirst) ->
        repository.getContactsPaged(query, account, isLastNameFirst)
    }.cachedIn(scope)

    @OptIn(ExperimentalCoroutinesApi::class)
    fun createFavoriteContactsFlow(
        repository: DialerRepository,
        scope: CoroutineScope,
        contactNameFormatFlow: StateFlow<ContactNameFormat>
    ): StateFlow<List<Contact>> = contactNameFormatFlow.flatMapLatest { format ->
        repository.getFavoriteContacts(format == ContactNameFormat.LAST_NAME_FIRST)
    }.stateIn(scope, SharingStarted.WhileSubscribed(5000), repository.getInitialFavoriteContacts())

    @OptIn(ExperimentalCoroutinesApi::class)
    fun createAllContactsFlow(
        repository: DialerRepository,
        scope: CoroutineScope,
        contactNameFormatFlow: StateFlow<ContactNameFormat>
    ): StateFlow<List<Contact>> = contactNameFormatFlow.flatMapLatest { format ->
        repository.getAllContactsFlow(format == ContactNameFormat.LAST_NAME_FIRST)
    }.stateIn(scope, SharingStarted.WhileSubscribed(5000), repository.getInitialAllContacts())

    @OptIn(ExperimentalCoroutinesApi::class)
    fun createContactIndexEntriesFlow(
        repository: DialerRepository,
        scope: CoroutineScope,
        selectedAccountFilterFlow: StateFlow<String>,
        contactNameFormatFlow: StateFlow<ContactNameFormat>
    ): StateFlow<List<ContactIndexEntry>> = combine(
        selectedAccountFilterFlow,
        contactNameFormatFlow
    ) { account, format ->
        account to (format == ContactNameFormat.LAST_NAME_FIRST)
    }.flatMapLatest { (account, isLastNameFirst) ->
        repository.getContactIndexEntriesFlow(account, isLastNameFirst)
    }.stateIn(scope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    fun createCallHistoryPagedFlow(
        repository: DialerRepository,
        scope: CoroutineScope,
        searchQueryFlow: StateFlow<String>,
        recentsFilterFlow: StateFlow<io.github.securephoneapps.securedialer.ui.components.RecentsFilter>
    ): Flow<PagingData<CallRecord>> = combine(
        searchQueryFlow.debounce { if (it.isEmpty()) 0L else 100L },
        recentsFilterFlow
    ) { query, filter ->
        val filterType = when (filter) {
            io.github.securephoneapps.securedialer.ui.components.RecentsFilter.ALL -> ""
            io.github.securephoneapps.securedialer.ui.components.RecentsFilter.MISSED -> "MISSED"
            io.github.securephoneapps.securedialer.ui.components.RecentsFilter.DIALED -> "OUTGOING"
            io.github.securephoneapps.securedialer.ui.components.RecentsFilter.RECEIVED -> "INCOMING"
            io.github.securephoneapps.securedialer.ui.components.RecentsFilter.BLOCKED -> "BLOCKED"
            io.github.securephoneapps.securedialer.ui.components.RecentsFilter.REJECTED -> "REJECTED"
        }
        filterType to query
    }.flatMapLatest { (filterType, query) ->
        repository.getCallHistoryPaged(filterType, query)
    }.cachedIn(scope)

    @OptIn(FlowPreview::class)
    fun createDialpadMatchesFlow(
        scope: CoroutineScope,
        allContactsFlow: StateFlow<List<Contact>>,
        allCallHistoryFlow: StateFlow<List<CallRecord>>,
        dialpadInputFlow: MutableStateFlow<String>,
        contactNameFormatFlow: StateFlow<ContactNameFormat>
    ): StateFlow<List<DialpadMatch>> = combine(
        allContactsFlow,
        allCallHistoryFlow,
        dialpadInputFlow.debounce(35),
        contactNameFormatFlow
    ) { contacts, recents, query, nameFormat ->
        DialerDialpadMatchEngine.computeMatches(contacts, recents, query, nameFormat)
    }.flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun initializeViewModel(
        vm: DialerViewModel,
        repository: DialerRepository,
        readPrefs: SharedPreferences,
        customSimLabels: SnapshotStateMap<Int, String>,
        scope: CoroutineScope
    ) {
        if (io.github.securephoneapps.securedialer.data.AppDatabase.isRobolectricEnvironment()) {
            val labels = DialerPreferenceActionHelper.readCustomSimLabels(readPrefs)
            if (labels.isNotEmpty()) {
                customSimLabels.putAll(labels)
            }
            applySecondaryPrefsSnapshot(vm, readSecondaryPrefsSnapshot(readPrefs))
            scope.launch(DialerSettingsHydrator.settingsDbDispatcher) {
                vm.hydrateSettingsFromRoom()
                kotlinx.coroutines.delay(300L)
                DialerPreferenceActionHelper.ensureDefaultQuickResponses(repository)
            }
            return
        }
        scope.launch(DialerSettingsHydrator.settingsDbDispatcher) {
            val labels = DialerPreferenceActionHelper.readCustomSimLabels(readPrefs)
            val snapshot = readSecondaryPrefsSnapshot(readPrefs)
            kotlinx.coroutines.withContext(Dispatchers.Main.immediate) {
                if (labels.isNotEmpty()) {
                    customSimLabels.putAll(labels)
                }
                applySecondaryPrefsSnapshot(vm, snapshot)
            }
            vm.hydrateSettingsFromRoom()
            kotlinx.coroutines.delay(300L)
            DialerPreferenceActionHelper.ensureDefaultQuickResponses(repository)
        }
    }

    private data class SecondaryPrefsSnapshot(
        val selectedAccountFilter: String,
        val defaultContactAccountName: String,
        val defaultContactAccountType: String,
        val callWaitingEnabled: Boolean,
        val isDynamicIslandEnabled: Boolean,
        val isDynamicIslandSpeakerOnly: Boolean,
        val isRequireUnlockToAnswerEnabled: Boolean,
        val incomingCallScreenOnMode: String,
        val incomingCallScreenOffMode: String,
        val isPocketProtectionEnabled: Boolean,
        val flashAlertsEnabled: Boolean,
        val isCallbackRemindersEnabled: Boolean,
        val isCallNotesEnabled: Boolean,
        val isFakeCallSimulatorEnabled: Boolean,
        val isPostCallActionsEnabled: Boolean,
        val postCallDismissDurationSeconds: Int,
        val preferredWhatsAppPackage: String,
        val lastDialedNumber: String,
        val dialpadTonesEnabled: Boolean,
        val vibrateOnClickEnabled: Boolean,
        val flipToSilenceEnabled: Boolean,
        val autoRouteBluetoothEnabled: Boolean,
        val sim1RingtoneUri: String,
        val sim2RingtoneUri: String,
        val sim1RingtoneTitle: String,
        val sim2RingtoneTitle: String,
        val isHideCallerIdEnabled: Boolean,
        val isBlockUnknownPrivateEnabled: Boolean,
        val clirPrefix: String,
        val preferredSim: String
    )

    private fun readSecondaryPrefsSnapshot(prefs: SharedPreferences): SecondaryPrefsSnapshot {
        val screenOnRaw = prefs.getString(
            io.github.securephoneapps.securedialer.util.LockScreenCallPolicy.PREF_INCOMING_DISPLAY_SCREEN_ON,
            io.github.securephoneapps.securedialer.util.IncomingCallDisplayMode.NOTIFICATION.key
        )
        val screenOffRaw = prefs.getString(
            io.github.securephoneapps.securedialer.util.LockScreenCallPolicy.PREF_INCOMING_DISPLAY_SCREEN_OFF,
            io.github.securephoneapps.securedialer.util.IncomingCallDisplayMode.FULL_SCREEN.key
        )
        return SecondaryPrefsSnapshot(
            selectedAccountFilter = prefs.getString("selected_account_filter", "") ?: "",
            defaultContactAccountName = prefs.getString("default_contact_account_name", "") ?: "",
            defaultContactAccountType = prefs.getString("default_contact_account_type", "") ?: "",
            callWaitingEnabled = prefs.getBoolean("call_waiting_enabled", true),
            isDynamicIslandEnabled = prefs.getBoolean("is_dynamic_island_enabled", true),
            isDynamicIslandSpeakerOnly = prefs.getBoolean("is_dynamic_island_speaker_only", false),
            isRequireUnlockToAnswerEnabled = prefs.getBoolean(
                io.github.securephoneapps.securedialer.util.LockScreenCallPolicy.PREF_REQUIRE_UNLOCK_TO_ANSWER,
                false
            ),
            incomingCallScreenOnMode = io.github.securephoneapps.securedialer.util.IncomingCallDisplayMode.fromScreenOnKey(screenOnRaw).key,
            incomingCallScreenOffMode = io.github.securephoneapps.securedialer.util.IncomingCallDisplayMode.fromScreenOffKey(screenOffRaw).key,
            isPocketProtectionEnabled = prefs.getBoolean("is_pocket_protection_enabled", false),
            flashAlertsEnabled = prefs.getBoolean("flash_alerts_enabled", false),
            isCallbackRemindersEnabled = prefs.getBoolean("is_callback_reminders_enabled", true),
            isCallNotesEnabled = prefs.getBoolean("is_call_notes_enabled", true),
            isFakeCallSimulatorEnabled = prefs.getBoolean("is_fake_call_simulator_enabled", true),
            isPostCallActionsEnabled = prefs.getBoolean("is_post_call_actions_enabled", true),
            postCallDismissDurationSeconds = prefs.getInt("post_call_dismiss_duration_seconds", 5),
            preferredWhatsAppPackage = prefs.getString("preferred_whatsapp_package", "ASK") ?: "ASK",
            lastDialedNumber = prefs.getString("last_dialed_number", "") ?: "",
            dialpadTonesEnabled = prefs.getBoolean("dialpad_tones_enabled", true),
            vibrateOnClickEnabled = prefs.getBoolean("vibrate_on_click_enabled", true),
            flipToSilenceEnabled = prefs.getBoolean("flip_to_silence_enabled", false),
            autoRouteBluetoothEnabled = prefs.getBoolean(
                io.github.securephoneapps.securedialer.util.CallAudioRouteCoordinator.PREF_AUTO_ROUTE_BLUETOOTH,
                true
            ),
            sim1RingtoneUri = prefs.getString(io.github.securephoneapps.securedialer.util.RingtoneResolver.PREF_SIM1_RINGTONE_URI, "") ?: "",
            sim2RingtoneUri = prefs.getString(io.github.securephoneapps.securedialer.util.RingtoneResolver.PREF_SIM2_RINGTONE_URI, "") ?: "",
            sim1RingtoneTitle = prefs.getString(io.github.securephoneapps.securedialer.util.RingtoneResolver.PREF_SIM1_RINGTONE_TITLE, "") ?: "",
            sim2RingtoneTitle = prefs.getString(io.github.securephoneapps.securedialer.util.RingtoneResolver.PREF_SIM2_RINGTONE_TITLE, "") ?: "",
            isHideCallerIdEnabled = prefs.getBoolean("is_hide_caller_id_enabled", false),
            isBlockUnknownPrivateEnabled = prefs.getBoolean(
                io.github.securephoneapps.securedialer.util.BlockedNumberContractManager.PREF_BLOCK_UNKNOWN_PRIVATE,
                false
            ),
            clirPrefix = prefs.getString("clir_prefix", "#31#") ?: "#31#",
            preferredSim = prefs.getString("preferred_sim", "Ask") ?: "Ask"
        )
    }

    private fun applySecondaryPrefsSnapshot(vm: DialerViewModel, s: SecondaryPrefsSnapshot) {
        if (!vm.isSettingEditedByUser("selected_account_filter")) {
            vm.applyHydratedAccountFilter(s.selectedAccountFilter)
        }
        if (!vm.isSettingEditedByUser("default_contact_account_name")) {
            vm.defaultContactAccountName.value = s.defaultContactAccountName
        }
        if (!vm.isSettingEditedByUser("default_contact_account_type")) {
            vm.defaultContactAccountType.value = s.defaultContactAccountType
        }
        if (!vm.isSettingEditedByUser("call_waiting_enabled")) {
            vm.callWaitingEnabled.value = s.callWaitingEnabled
        }
        if (!vm.isSettingEditedByUser("is_dynamic_island_enabled")) {
            vm.isDynamicIslandEnabled.value = s.isDynamicIslandEnabled
        }
        if (!vm.isSettingEditedByUser("is_dynamic_island_speaker_only")) {
            vm.isDynamicIslandSpeakerOnly.value = s.isDynamicIslandSpeakerOnly
        }
        if (!vm.isSettingEditedByUser(io.github.securephoneapps.securedialer.util.LockScreenCallPolicy.PREF_REQUIRE_UNLOCK_TO_ANSWER)) {
            vm.isRequireUnlockToAnswerEnabled.value = s.isRequireUnlockToAnswerEnabled
        }
        if (!vm.isSettingEditedByUser(io.github.securephoneapps.securedialer.util.LockScreenCallPolicy.PREF_INCOMING_DISPLAY_SCREEN_ON)) {
            vm.incomingCallScreenOnMode.value = s.incomingCallScreenOnMode
        }
        if (!vm.isSettingEditedByUser(io.github.securephoneapps.securedialer.util.LockScreenCallPolicy.PREF_INCOMING_DISPLAY_SCREEN_OFF)) {
            vm.incomingCallScreenOffMode.value = s.incomingCallScreenOffMode
        }
        if (!vm.isSettingEditedByUser("is_pocket_protection_enabled")) {
            vm.isPocketProtectionEnabled.value = s.isPocketProtectionEnabled
        }
        if (!vm.isSettingEditedByUser("flash_alerts_enabled")) {
            vm.flashAlertsEnabled.value = s.flashAlertsEnabled
        }
        if (!vm.isSettingEditedByUser("is_callback_reminders_enabled")) {
            vm.isCallbackRemindersEnabled.value = s.isCallbackRemindersEnabled
        }
        if (!vm.isSettingEditedByUser("is_call_notes_enabled")) {
            vm.isCallNotesEnabled.value = s.isCallNotesEnabled
        }
        if (!vm.isSettingEditedByUser("is_fake_call_simulator_enabled")) {
            vm.isFakeCallSimulatorEnabled.value = s.isFakeCallSimulatorEnabled
        }
        if (!vm.isSettingEditedByUser("is_post_call_actions_enabled")) {
            vm.isPostCallActionsEnabled.value = s.isPostCallActionsEnabled
        }
        if (!vm.isSettingEditedByUser("post_call_dismiss_duration_seconds")) {
            vm.postCallDismissDurationSeconds.intValue = s.postCallDismissDurationSeconds
        }
        if (!vm.isSettingEditedByUser("preferred_whatsapp_package")) {
            vm.preferredWhatsAppPackage.value = s.preferredWhatsAppPackage
        }
        if (!vm.isSettingEditedByUser("last_dialed_number")) {
            vm.lastDialedNumber.value = s.lastDialedNumber
        }
        if (!vm.isSettingEditedByUser("dialpad_tones_enabled")) {
            vm.dialpadTonesEnabled.value = s.dialpadTonesEnabled
        }
        if (!vm.isSettingEditedByUser("vibrate_on_click_enabled")) {
            vm.vibrateOnClickEnabled.value = s.vibrateOnClickEnabled
            io.github.securephoneapps.securedialer.util.RichHapticEngine.setHapticsEnabled(s.vibrateOnClickEnabled)
        }
        if (!vm.isSettingEditedByUser("flip_to_silence_enabled")) {
            vm.flipToSilenceEnabled.value = s.flipToSilenceEnabled
        }
        if (!vm.isSettingEditedByUser(io.github.securephoneapps.securedialer.util.CallAudioRouteCoordinator.PREF_AUTO_ROUTE_BLUETOOTH)) {
            vm.autoRouteBluetoothEnabled.value = s.autoRouteBluetoothEnabled
        }
        if (!vm.isSettingEditedByUser(io.github.securephoneapps.securedialer.util.RingtoneResolver.PREF_SIM1_RINGTONE_URI)) {
            vm.sim1RingtoneUri.value = s.sim1RingtoneUri
        }
        if (!vm.isSettingEditedByUser(io.github.securephoneapps.securedialer.util.RingtoneResolver.PREF_SIM2_RINGTONE_URI)) {
            vm.sim2RingtoneUri.value = s.sim2RingtoneUri
        }
        if (!vm.isSettingEditedByUser(io.github.securephoneapps.securedialer.util.RingtoneResolver.PREF_SIM1_RINGTONE_TITLE)) {
            vm.sim1RingtoneTitle.value = s.sim1RingtoneTitle
        }
        if (!vm.isSettingEditedByUser(io.github.securephoneapps.securedialer.util.RingtoneResolver.PREF_SIM2_RINGTONE_TITLE)) {
            vm.sim2RingtoneTitle.value = s.sim2RingtoneTitle
        }
        if (!vm.isSettingEditedByUser("is_hide_caller_id_enabled")) {
            vm.isHideCallerIdEnabled.value = s.isHideCallerIdEnabled
        }
        if (!vm.isSettingEditedByUser(io.github.securephoneapps.securedialer.util.BlockedNumberContractManager.PREF_BLOCK_UNKNOWN_PRIVATE)) {
            vm.isBlockUnknownPrivateEnabled.value = s.isBlockUnknownPrivateEnabled
        }
        if (!vm.isSettingEditedByUser("clir_prefix")) {
            vm.clirPrefix.value = s.clirPrefix
        }
        if (!vm.isSettingEditedByUser("preferred_sim")) {
            vm.preferredSim.value = s.preferredSim
        }
    }

    fun initialContactNameFormat(prefs: SharedPreferences): ContactNameFormat = try {
        ContactNameFormat.valueOf(
            prefs.getString("contact_name_format", ContactNameFormat.FIRST_NAME_FIRST.name)
                ?: ContactNameFormat.FIRST_NAME_FIRST.name
        )
    } catch (_: Exception) {
        ContactNameFormat.FIRST_NAME_FIRST
    }

    fun initialSelectedTabIndex(
        tabLeft: String,
        tabMiddle: String,
        tabRight: String,
        startupKey: String
    ): Int {
        return listOf(tabLeft, tabMiddle, tabRight).indexOf(startupKey).coerceAtLeast(0)
    }
}
