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

package io.github.securephoneapps.securedialer.ui.components

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.ui.theme.LocalAdaptiveLayout
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.launchWithReLockBypass
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ContactsTabContent(
    viewModel: DialerViewModel,
    contactsPaged: LazyPagingItems<Contact>,
    favoriteContacts: List<Contact>,
    onCallClick: (Contact) -> Unit,
    onAddContactClick: () -> Unit,
    onToggleFavorite: (Contact) -> Unit,
    hasPermission: Boolean = true,
    isLoading: Boolean = false,
    onRequestPermission: () -> Unit = {},
    onEditContact: (Contact) -> Unit = {},
    onDeleteContact: (Contact) -> Unit = {}
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()

    val allContacts by viewModel.allContactsFlow.collectAsStateWithLifecycle()
    val contactIndexEntries by viewModel.contactIndexEntriesFlow.collectAsStateWithLifecycle()
    val privateContactsCount by viewModel.privateContactsCountFlow.collectAsStateWithLifecycle()
    val selectedAccountFilter by viewModel.selectedAccountFilter
    val searchQuery by viewModel.searchQuery
    var showOnlyFavorites by remember { mutableStateOf(false) }
    val nameFormat by viewModel.contactNameFormat
    val sortedFavorites = remember(favoriteContacts, nameFormat) {
        favoriteContacts.sortedBy { io.github.securephoneapps.securedialer.getContactSortKey(it.name, nameFormat) }
    }

    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedContactIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var pendingDeleteContacts by remember { mutableStateOf<List<Contact>?>(null) }
    var pendingExportVcfData by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = isSelectionMode) {
        isSelectionMode = false
        selectedContactIds = emptySet()
    }

    val saveSelectedVcfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/x-vcard")
    ) { uri: Uri? ->
        val payload = pendingExportVcfData
        if (uri != null && payload != null) {
            viewModel.writeTextToUri(uri, payload) { success ->
                Toast.makeText(
                    context,
                    context.getString(if (success) R.string.file_saved_success else R.string.file_save_failed),
                    Toast.LENGTH_LONG
                ).show()
                pendingExportVcfData = null
                if (success) {
                    isSelectionMode = false
                    selectedContactIds = emptySet()
                }
            }
        } else {
            pendingExportVcfData = null
        }
    }

    val usePagedContacts = !showOnlyFavorites && contactsPaged.itemCount > 0
    val needsFullContactsList = !usePagedContacts || isSelectionMode || searchQuery.isNotBlank()

    // Skip in-memory full-list filtering & sorting during normal paged browsing; SQLite handles paging order cleanly
    val activeContactsList = remember(
        allContacts,
        showOnlyFavorites,
        sortedFavorites,
        selectedAccountFilter,
        searchQuery,
        nameFormat,
        needsFullContactsList
    ) {
        if (!needsFullContactsList && !showOnlyFavorites) {
            return@remember emptyList()
        }
        val baseList = if (showOnlyFavorites) {
            sortedFavorites
        } else if (selectedAccountFilter.isBlank()) {
            allContacts
        } else if (selectedAccountFilter.equals("Phone", ignoreCase = true)) {
            allContacts.filter {
                it.accountName.isBlank() || it.accountName.equals("Phone", ignoreCase = true) || it.accountType.contains("local", ignoreCase = true)
            }
        } else {
            allContacts.filter { it.accountName == selectedAccountFilter }
        }
        val queryTrimmed = searchQuery.trim()
        val queryFiltered = if (queryTrimmed.isEmpty()) {
            baseList
        } else {
            baseList.filter {
                it.name.contains(queryTrimmed, ignoreCase = true) ||
                    it.number.contains(queryTrimmed, ignoreCase = true) ||
                    it.t9Mapping.contains(queryTrimmed, ignoreCase = true) ||
                    it.note.contains(queryTrimmed, ignoreCase = true)
            }
        }
        if (showOnlyFavorites) {
            queryFiltered
        } else {
            queryFiltered.sortedBy { io.github.securephoneapps.securedialer.getContactSortKey(it.name, nameFormat) }
        }
    }

    val selectedContactsList = remember(isSelectionMode, selectedContactIds, activeContactsList, sortedFavorites) {
        if (!isSelectionMode || selectedContactIds.isEmpty()) {
            emptyList()
        } else {
            val pool = (activeContactsList + sortedFavorites).distinctBy { it.id }
            pool.filter { it.id in selectedContactIds }
        }
    }

    val pagedCountForIndex = contactsPaged.itemCount
    val (alphabet, letterToIndex) = remember(
        showOnlyFavorites,
        usePagedContacts,
        searchQuery,
        contactIndexEntries,
        activeContactsList,
        pagedCountForIndex,
        nameFormat
    ) {
        val indexNames: List<String> = when {
            showOnlyFavorites || (searchQuery.isNotBlank() && activeContactsList.isNotEmpty()) || !usePagedContacts -> {
                activeContactsList.map { it.name }
            }
            contactIndexEntries.isNotEmpty() -> {
                contactIndexEntries.map { it.name }
            }
            else -> {
                // Synthetic test PagingData fallback (e.g. PagingData.from(...) with empty Room DAO)
                (0 until pagedCountForIndex).mapNotNull { contactsPaged.peek(it)?.name }
            }
        }

        val uniqueLetters = HashSet<Char>()
        val indexMap = HashMap<Char, Int>()
        var hasNonLetter = false
        for (i in indexNames.indices) {
            val formatted = io.github.securephoneapps.securedialer.formatContactName(indexNames[i], nameFormat).trim()
            val firstChar = formatted.firstOrNull()?.uppercaseChar()
            if (firstChar != null) {
                if (firstChar.isLetter()) {
                    uniqueLetters.add(firstChar)
                } else {
                    hasNonLetter = true
                }
            }
            val mapKey = if (firstChar != null && firstChar.isLetter()) firstChar else '#'
            if (!indexMap.containsKey(mapKey)) {
                indexMap[mapKey] = i
            }
        }

        val letterChars = uniqueLetters.sorted()
        val result = ArrayList<Char>(letterChars.size + 1)
        result.addAll(letterChars)
        if (hasNonLetter || result.isEmpty()) {
            result.add('#')
        }

        val finalAlphabet = if (result.size <= 1) ('A'..'Z').toList() + '#' else result
        finalAlphabet to indexMap
    }

    val activeLetter = remember(listState, alphabet, showOnlyFavorites, usePagedContacts, sortedFavorites, activeContactsList, contactsPaged, nameFormat) {
        derivedStateOf {
            val firstVisibleIndex = listState.firstVisibleItemIndex
            val contact = if (showOnlyFavorites) {
                sortedFavorites.getOrNull(firstVisibleIndex)
            } else if (usePagedContacts) {
                if (firstVisibleIndex < contactsPaged.itemCount) contactsPaged.peek(firstVisibleIndex) else null
            } else {
                activeContactsList.getOrNull(firstVisibleIndex)
            }
            val formatted = if (contact != null) io.github.securephoneapps.securedialer.formatContactName(contact.name, nameFormat).trim() else ""
            val firstChar = formatted.firstOrNull()?.uppercaseChar() ?: '#'
            if (alphabet.contains(firstChar)) firstChar else if (!firstChar.isLetter() && alphabet.contains('#')) '#' else alphabet.firstOrNull() ?: '#'
        }
    }

    val adaptive = LocalAdaptiveLayout.current
    val horizontalPadding = if (adaptive.isVeryNarrowWidth) 8.dp else 12.dp
    val hasItems = if (showOnlyFavorites) sortedFavorites.isNotEmpty() else (usePagedContacts || activeContactsList.isNotEmpty())
    val scrollerGap = when {
        !hasItems -> 0.dp
        adaptive.isVeryNarrowWidth -> 32.dp
        else -> (48.dp - horizontalPadding).coerceAtLeast(36.dp)
    }

    fun toggleSelectionFor(contact: Contact) {
        selectedContactIds = if (contact.id in selectedContactIds) {
            val next = selectedContactIds - contact.id
            if (next.isEmpty()) {
                isSelectionMode = false
            }
            next
        } else {
            isSelectionMode = true
            selectedContactIds + contact.id
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = adaptive.contentMaxWidth)
                .fillMaxSize()
        ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPadding)
        ) {
            if (!hasPermission && !isLoading) {
                ContactsPermissionBanner(onRequestPermission = onRequestPermission)
            }

            if (!isLoading) {
                if (isSelectionMode) {
                    ContactsMultiSelectBar(
                        selectedCount = selectedContactIds.size,
                        selectedContactsList = selectedContactsList,
                        activeContactsList = activeContactsList,
                        selectedContactIds = selectedContactIds,
                        onCloseSelection = {
                            isSelectionMode = false
                            selectedContactIds = emptySet()
                        },
                        onUpdateSelection = { selectedContactIds = it },
                        onDeleteSelected = { pendingDeleteContacts = selectedContactsList },
                        onExportSelectedVcf = {
                            viewModel.exportContactsVcf(selectedContactsList) { vcfData ->
                                pendingExportVcfData = vcfData
                                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                                saveSelectedVcfLauncher.launchWithReLockBypass("selected_contacts_$stamp.vcf")
                            }
                        },
                        onMoveSelectedToVault = { toMove ->
                            viewModel.moveContactsToPrivateVault(toMove) { movedCount ->
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.toast_moved_to_private_vault, movedCount),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            isSelectionMode = false
                            selectedContactIds = emptySet()
                        }
                    )
                } else {
                    ContactsFilterActionBar(
                        showOnlyFavorites = showOnlyFavorites,
                        hasAnyContacts = activeContactsList.isNotEmpty() || contactsPaged.itemCount > 0,
                        isVeryNarrowWidth = adaptive.isVeryNarrowWidth,
                        onToggleFavorites = { showOnlyFavorites = !showOnlyFavorites },
                        onEnterSelectionMode = {
                            isSelectionMode = true
                            selectedContactIds = emptySet()
                        },
                        onAddContactClick = onAddContactClick
                    )
                }
            }

            val listItemsCount = if (showOnlyFavorites) sortedFavorites.size else maxOf(contactsPaged.itemCount, activeContactsList.size)
            val isRefreshNotLoading = contactsPaged.loadState.refresh is LoadState.NotLoading

            if (listItemsCount == 0 && (hasPermission || privateContactsCount > 0) && (showOnlyFavorites || (!showOnlyFavorites && isRefreshNotLoading))) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyStateIllustration(
                        title = if (showOnlyFavorites) stringResource(R.string.no_favorites_title) else stringResource(R.string.no_contacts_title),
                        subtitle = if (showOnlyFavorites) stringResource(R.string.no_favorites_subtitle) else stringResource(R.string.no_contacts_subtitle)
                    )
                }
            } else if (hasPermission || privateContactsCount > 0 || activeContactsList.isNotEmpty() || contactsPaged.itemCount > 0) {
                LazyColumn(
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(end = scrollerGap)
                        .testTag("contacts_lazy_column")
                ) {
                    val moveToVaultAction: (Contact) -> Unit = { c ->
                        viewModel.moveContactsToPrivateVault(listOf(c)) { count ->
                            Toast.makeText(
                                context,
                                context.getString(R.string.toast_moved_to_private_vault, count),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    val exportToSystemAction: (Contact) -> Unit = { c ->
                        viewModel.exportPrivateContactToSystem(c) {
                            Toast.makeText(
                                context,
                                context.getString(R.string.toast_copied_to_device, c.name),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }

                    if (showOnlyFavorites) {
                        // FIXED: itemsIndexed eliminates O(N^2) indexOf lookup on every scroll frame
                        itemsIndexed(
                            items = sortedFavorites,
                            key = { _, contact -> "${contact.id}_${contact.number}" },
                            contentType = { _, _ -> "contact" }
                        ) { index, contact ->
                            ContactListEntryWithHeader(
                                contact = contact,
                                prevContact = if (index > 0) sortedFavorites[index - 1] else null,
                                nameFormat = nameFormat,
                                viewModel = viewModel,
                                isSelectionMode = isSelectionMode,
                                isSelected = contact.id in selectedContactIds,
                                onCallClick = onCallClick,
                                onToggleFavorite = onToggleFavorite,
                                onEditContact = onEditContact,
                                onDeleteContact = { pendingDeleteContacts = listOf(it) },
                                onToggleSelect = { toggleSelectionFor(contact) },
                                onLongPress = {
                                    isSelectionMode = true
                                    selectedContactIds = selectedContactIds + contact.id
                                },
                                onMoveToPrivateVault = moveToVaultAction,
                                onExportPrivateToSystem = exportToSystemAction
                            )
                        }
                    } else if (usePagedContacts) {
                        items(
                            count = contactsPaged.itemCount,
                            key = contactsPaged.itemKey { "${it.id}_${it.number}" },
                            contentType = contactsPaged.itemContentType { "contact" }
                        ) { index ->
                            val contact = contactsPaged[index]
                            if (contact != null) {
                                ContactListEntryWithHeader(
                                    contact = contact,
                                    prevContact = if (index > 0) contactsPaged[index - 1] else null,
                                    nameFormat = nameFormat,
                                    viewModel = viewModel,
                                    isSelectionMode = isSelectionMode,
                                    isSelected = contact.id in selectedContactIds,
                                    onCallClick = onCallClick,
                                    onToggleFavorite = onToggleFavorite,
                                    onEditContact = onEditContact,
                                    onDeleteContact = { pendingDeleteContacts = listOf(it) },
                                    onToggleSelect = { toggleSelectionFor(contact) },
                                    onLongPress = {
                                        isSelectionMode = true
                                        selectedContactIds = selectedContactIds + contact.id
                                    },
                                    onMoveToPrivateVault = moveToVaultAction,
                                    onExportPrivateToSystem = exportToSystemAction
                                )
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = activeContactsList,
                            key = { _, contact -> "${contact.id}_${contact.number}" },
                            contentType = { _, _ -> "contact" }
                        ) { index, contact ->
                            ContactListEntryWithHeader(
                                contact = contact,
                                prevContact = if (index > 0) activeContactsList[index - 1] else null,
                                nameFormat = nameFormat,
                                viewModel = viewModel,
                                isSelectionMode = isSelectionMode,
                                isSelected = contact.id in selectedContactIds,
                                onCallClick = onCallClick,
                                onToggleFavorite = onToggleFavorite,
                                onEditContact = onEditContact,
                                onDeleteContact = { pendingDeleteContacts = listOf(it) },
                                onToggleSelect = { toggleSelectionFor(contact) },
                                onLongPress = {
                                    isSelectionMode = true
                                    selectedContactIds = selectedContactIds + contact.id
                                },
                                onMoveToPrivateVault = moveToVaultAction,
                                onExportPrivateToSystem = exportToSystemAction
                            )
                        }
                    }

                    if (!showOnlyFavorites && contactsPaged.loadState.append is LoadState.Loading) {
                        item {
                            Box(modifier = Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            }
                        }
                    }
                }
            }
        }

        if (hasItems) {
            val maxScrollTarget = (if (showOnlyFavorites) sortedFavorites.size else if (usePagedContacts) contactsPaged.itemCount else activeContactsList.size) - 1
            ContactsAlphabetScrollerRail(
                alphabet = alphabet,
                letterToIndex = letterToIndex,
                maxScrollTarget = maxScrollTarget,
                activeLetter = activeLetter,
                listState = listState,
                isTightVerticalSpace = adaptive.isTightVerticalSpace
            )
        }
        }
    }

    val targetsToDelete = pendingDeleteContacts
    if (targetsToDelete != null && targetsToDelete.isNotEmpty()) {
        ContactsDeleteConfirmDialog(
            targetsToDelete = targetsToDelete,
            onDismiss = { pendingDeleteContacts = null },
            onConfirmDelete = {
                val countToDelete = targetsToDelete.size
                pendingDeleteContacts = null
                if (countToDelete == 1) {
                    onDeleteContact(targetsToDelete.first())
                } else {
                    viewModel.deleteContacts(targetsToDelete) { deleted ->
                        Toast.makeText(
                            context,
                            context.getString(R.string.toast_deleted_contacts, deleted),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                isSelectionMode = false
                selectedContactIds = emptySet()
            }
        )
    }
}