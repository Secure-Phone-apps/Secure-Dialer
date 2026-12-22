/*
 * Copyright (C) 2026 MovStore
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
        prefs: SharedPreferences,
        customSimLabels: SnapshotStateMap<Int, String>,
        scope: CoroutineScope
    ) {
        scope.launch(DialerSettingsHydrator.settingsDbDispatcher) {
            val labels = DialerPreferenceActionHelper.readCustomSimLabels(prefs)
            if (labels.isNotEmpty()) {
                kotlinx.coroutines.withContext(Dispatchers.Main.immediate) {
                    customSimLabels.putAll(labels)
                }
            }
            vm.hydrateSettingsFromRoom()
            kotlinx.coroutines.delay(300L)
            DialerPreferenceActionHelper.ensureDefaultQuickResponses(repository)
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

    fun initialSelectedTabIndex(prefs: SharedPreferences): Int {
        val slots = listOf(
            prefs.getString("tab_slot_left", "RECENTS") ?: "RECENTS",
            prefs.getString("tab_slot_middle", "CONTACTS") ?: "CONTACTS",
            prefs.getString("tab_slot_right", "DIALPAD") ?: "DIALPAD"
        )
        val startupKey = prefs.getString("default_startup_tab_key", "RECENTS") ?: "RECENTS"
        return slots.indexOf(startupKey).coerceAtLeast(0)
    }
}
