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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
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
import io.github.securephoneapps.securedialer.model.ContactIndexEntry
import io.github.securephoneapps.securedialer.ui.theme.LocalAdaptiveLayout
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.LocaleHelper
import io.github.securephoneapps.securedialer.util.launchWithReLockBypass
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    onDeleteContact: (Contact) -> Unit = {},
    fallbackContacts: List<Contact> = emptyList(),
    isTabActive: Boolean = false,
    onMeaningfulContentReady: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val activeLocale = remember(context, configuration) { LocaleHelper.getActiveLocale(context) }
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val contactIndexEntries by viewModel.contactIndexEntriesFlow.collectAsStateWithLifecycle()
    val privateContactsCount by viewModel.privateContactsCountFlow.collectAsStateWithLifecycle()
    val selectedAccountFilter by viewModel.selectedAccountFilter
    val searchQuery by viewModel.searchQuery
    var showOnlyFavorites by remember { mutableStateOf(false) }
    val nameFormat by viewModel.contactNameFormat
    val sortedFavorites = remember(favoriteContacts, nameFormat) {
        favoriteContacts.sortedBy { io.github.securephoneapps.securedialer.getContactSortKey(it.name, nameFormat) }
    }
    val filteredFavorites = remember(sortedFavorites, searchQuery) {
        val queryTrimmed = searchQuery.trim()
        if (queryTrimmed.isEmpty()) {
            sortedFavorites
        } else {
            sortedFavorites.filter {
                it.name.contains(queryTrimmed, ignoreCase = true) ||
                    it.number.contains(queryTrimmed, ignoreCase = true) ||
                    it.t9Mapping.contains(queryTrimmed, ignoreCase = true) ||
                    it.note.contains(queryTrimmed, ignoreCase = true)
            }
        }
    }
    val isRefreshNotLoading = contactsPaged.loadState.refresh is LoadState.NotLoading
    val filteredFallbackContacts = remember(fallbackContacts, selectedAccountFilter, searchQuery, nameFormat) {
        if (fallbackContacts.isEmpty()) {
            emptyList()
        } else {
            val queryTrimmed = searchQuery.trim()
            val acctFilter = selectedAccountFilter
            fallbackContacts.filter { c ->
                val matchesAccount = when {
                    acctFilter.isEmpty() -> true
                    acctFilter == "Phone" -> (
                        c.accountName.isEmpty() ||
                            c.accountName.equals("Phone", ignoreCase = true) ||
                            c.accountType.contains("local", ignoreCase = true)
                        ) && c.accountType != io.github.securephoneapps.securedialer.model.PRIVATE_VAULT_ACCOUNT_TYPE
                    else -> c.accountName.equals(acctFilter, ignoreCase = true)
                }
                if (!matchesAccount) return@filter false
                if (queryTrimmed.isEmpty()) {
                    true
                } else {
                    c.name.contains(queryTrimmed, ignoreCase = true) ||
                        c.number.contains(queryTrimmed, ignoreCase = true) ||
                        c.t9Mapping.contains(queryTrimmed, ignoreCase = true) ||
                        c.note.contains(queryTrimmed, ignoreCase = true)
                }
            }.sortedBy { io.github.securephoneapps.securedialer.getContactSortKey(it.name, nameFormat) }
        }
    }
    val useSnapshotFallback = !showOnlyFavorites &&
        contactsPaged.itemCount == 0 &&
        !isRefreshNotLoading &&
        filteredFallbackContacts.isNotEmpty()

    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedContactIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var selectedContactsCache by remember { mutableStateOf<Map<Long, Contact>>(emptyMap()) }
    var pendingDeleteContacts by remember { mutableStateOf<List<Contact>?>(null) }
    var pendingExportVcfPath by rememberSaveable { mutableStateOf<String?>(null) }

    BackHandler(enabled = isSelectionMode) {
        isSelectionMode = false
        selectedContactIds = emptySet()
        selectedContactsCache = emptyMap()
    }

    val saveSelectedVcfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/x-vcard")
    ) { uri: Uri? ->
        val tempPath = pendingExportVcfPath
        pendingExportVcfPath = null
        if (uri != null && tempPath != null) {
            coroutineScope.launch {
                val success = withContext(Dispatchers.IO) {
                    val tempFile = File(tempPath)
                    try {
                        if (!tempFile.exists()) return@withContext false
                        val outStream = context.contentResolver.openOutputStream(uri)
                            ?: return@withContext false
                        outStream.use { os ->
                            tempFile.inputStream().use { input ->
                                input.copyTo(os)
                            }
                            os.flush()
                        }
                        true
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Exception) {
                        false
                    } finally {
                        runCatching { tempFile.delete() }
                    }
                }
                Toast.makeText(
                    context,
                    context.getString(if (success) R.string.file_saved_success else R.string.file_save_failed),
                    Toast.LENGTH_LONG
                ).show()
                if (success) {
                    isSelectionMode = false
                    selectedContactIds = emptySet()
                    selectedContactsCache = emptyMap()
                }
            }
        } else {
            if (tempPath != null) {
                coroutineScope.launch(Dispatchers.IO) {
                    runCatching { File(tempPath).delete() }
                }
            }
            if (uri != null) {
                Toast.makeText(
                    context,
                    context.getString(R.string.file_save_failed),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    LaunchedEffect(Unit) {
        val activePath = pendingExportVcfPath
        withContext(Dispatchers.IO) {
            cleanupStaleExportedVcfFiles(context.cacheDir, keepPath = activePath)
        }
    }

    var searchedIndexEntries by remember { mutableStateOf<List<ContactIndexEntry>>(emptyList()) }
    LaunchedEffect(searchQuery, selectedAccountFilter, nameFormat, showOnlyFavorites) {
        searchedIndexEntries = if (!showOnlyFavorites && searchQuery.isNotEmpty()) {
            viewModel.loadContactIndexEntriesForQuery(searchQuery)
        } else {
            emptyList()
        }
    }

    val loadedContactsSnapshot = contactsPaged.itemSnapshotList
    val loadedContactsById = remember(isSelectionMode, loadedContactsSnapshot, filteredFavorites, useSnapshotFallback, filteredFallbackContacts) {
        if (!isSelectionMode) {
            emptyMap()
        } else {
            buildMap(filteredFavorites.size + loadedContactsSnapshot.items.size + filteredFallbackContacts.size) {
                filteredFavorites.forEach { put(it.id, it) }
                if (useSnapshotFallback) {
                    filteredFallbackContacts.forEach { put(it.id, it) }
                } else {
                    loadedContactsSnapshot.items.forEach { put(it.id, it) }
                }
            }
        }
    }

    LaunchedEffect(isSelectionMode, selectedContactIds) {
        if (!isSelectionMode || selectedContactIds.isEmpty()) {
            if (!isSelectionMode && selectedContactsCache.isNotEmpty()) {
                selectedContactsCache = emptyMap()
            }
            return@LaunchedEffect
        }
        val missingIds = selectedContactIds.filter { id ->
            id !in selectedContactsCache && id !in loadedContactsById
        }
        if (missingIds.isNotEmpty()) {
            val fetched = viewModel.loadContactsByIds(missingIds)
            if (fetched.isNotEmpty()) {
                selectedContactsCache = selectedContactsCache + fetched.associateBy { it.id }
            }
        }
    }

    val selectedContactsList = remember(isSelectionMode, selectedContactIds, selectedContactsCache, loadedContactsById) {
        if (!isSelectionMode || selectedContactIds.isEmpty()) {
            emptyList()
        } else {
            selectedContactIds.mapNotNull { id -> loadedContactsById[id] ?: selectedContactsCache[id] }
        }
    }

    val activeIndexEntries = if (!showOnlyFavorites) {
        if (searchQuery.isEmpty()) contactIndexEntries else searchedIndexEntries
    } else {
        emptyList()
    }

    val allVisibleIds = remember(showOnlyFavorites, filteredFavorites, activeIndexEntries, loadedContactsSnapshot, useSnapshotFallback, filteredFallbackContacts) {
        if (showOnlyFavorites) {
            filteredFavorites.mapTo(LinkedHashSet()) { it.id }
        } else if (activeIndexEntries.isNotEmpty()) {
            activeIndexEntries.mapTo(LinkedHashSet()) { it.id }
        } else if (useSnapshotFallback) {
            filteredFallbackContacts.mapTo(LinkedHashSet()) { it.id }
        } else {
            loadedContactsSnapshot.items.mapTo(LinkedHashSet()) { it.id }
        }
    }

    val pagedCountForIndex = contactsPaged.itemCount
    val (alphabet, letterToIndex) = remember(
        showOnlyFavorites,
        filteredFavorites,
        activeIndexEntries,
        useSnapshotFallback,
        filteredFallbackContacts,
        pagedCountForIndex,
        nameFormat,
        activeLocale
    ) {
        val indexNames: List<String> = when {
            showOnlyFavorites -> {
                filteredFavorites.map { it.name }
            }
            activeIndexEntries.isNotEmpty() -> {
                activeIndexEntries.map { it.name }
            }
            useSnapshotFallback -> {
                filteredFallbackContacts.map { it.name }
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
            val firstChar = formatted.take(1).uppercase(activeLocale).firstOrNull()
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

    val activeLetter = remember(listState, alphabet, showOnlyFavorites, filteredFavorites, useSnapshotFallback, filteredFallbackContacts, contactsPaged, nameFormat, activeLocale) {
        derivedStateOf {
            val firstVisibleIndex = listState.firstVisibleItemIndex
            val contact = if (showOnlyFavorites) {
                filteredFavorites.getOrNull(firstVisibleIndex)
            } else if (useSnapshotFallback) {
                filteredFallbackContacts.getOrNull(firstVisibleIndex)
            } else {
                if (firstVisibleIndex < contactsPaged.itemCount) contactsPaged.peek(firstVisibleIndex) else null
            }
            val formatted = if (contact != null) io.github.securephoneapps.securedialer.formatContactName(contact.name, nameFormat).trim() else ""
            val firstChar = formatted.take(1).uppercase(activeLocale).firstOrNull() ?: '#'
            if (alphabet.contains(firstChar)) firstChar else if (!firstChar.isLetter() && alphabet.contains('#')) '#' else alphabet.firstOrNull() ?: '#'
        }
    }

    val adaptive = LocalAdaptiveLayout.current
    val horizontalPadding = if (adaptive.isVeryNarrowWidth) 8.dp else 12.dp
    val hasItems = if (showOnlyFavorites) {
        filteredFavorites.isNotEmpty()
    } else {
        contactsPaged.itemCount > 0 || useSnapshotFallback
    }
    val scrollerGap = when {
        !hasItems -> 0.dp
        adaptive.isVeryNarrowWidth -> 32.dp
        else -> (48.dp - horizontalPadding).coerceAtLeast(36.dp)
    }

    fun toggleSelectionFor(contact: Contact) {
        selectedContactIds = if (contact.id in selectedContactIds) {
            selectedContactsCache = selectedContactsCache - contact.id
            val next = selectedContactIds - contact.id
            if (next.isEmpty()) {
                isSelectionMode = false
            }
            next
        } else {
            isSelectionMode = true
            selectedContactsCache = selectedContactsCache + (contact.id to contact)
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
                        allVisibleIds = allVisibleIds,
                        selectedContactIds = selectedContactIds,
                        onCloseSelection = {
                            isSelectionMode = false
                            selectedContactIds = emptySet()
                            selectedContactsCache = emptyMap()
                        },
                        onUpdateSelection = { selectedContactIds = it },
                        onDeleteSelected = { pendingDeleteContacts = selectedContactsList },
                        onExportSelectedVcf = {
                            val contactsToExport = selectedContactsList
                            viewModel.exportContactsVcf(contactsToExport) { vcfData ->
                                coroutineScope.launch {
                                    val previousPath = pendingExportVcfPath
                                    val stagedPath = withContext(Dispatchers.IO) {
                                        if (previousPath != null) {
                                            runCatching { File(previousPath).delete() }
                                        }
                                        cleanupStaleExportedVcfFiles(context.cacheDir)
                                        var exportFile: File? = null
                                        var vcfBytes: ByteArray? = null
                                        try {
                                            val file = File.createTempFile("selected_contacts_", ".vcf", context.cacheDir)
                                            exportFile = file
                                            val bytes = vcfData.toByteArray(Charsets.UTF_8)
                                            vcfBytes = bytes
                                            file.outputStream().use { os ->
                                                os.write(bytes)
                                                os.flush()
                                            }
                                            file.absolutePath
                                        } catch (ce: CancellationException) {
                                            exportFile?.let { runCatching { it.delete() } }
                                            throw ce
                                        } catch (_: Exception) {
                                            exportFile?.let { runCatching { it.delete() } }
                                            null
                                        } finally {
                                            vcfBytes?.fill(0)
                                        }
                                    }
                                    if (stagedPath != null) {
                                        pendingExportVcfPath = stagedPath
                                        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                                        saveSelectedVcfLauncher.launchWithReLockBypass("selected_contacts_$stamp.vcf")
                                    } else {
                                        pendingExportVcfPath = null
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.file_save_failed),
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                }
                            }
                        },
                        onMoveSelectedToVault = { toMove ->
                            viewModel.moveContactsToPrivateVault(toMove) { movedCount ->
                                Toast.makeText(
                                    context,
                                    context.resources.getQuantityString(R.plurals.toast_moved_to_private_vault, movedCount, movedCount),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            isSelectionMode = false
                            selectedContactIds = emptySet()
                            selectedContactsCache = emptyMap()
                        }
                    )
                } else {
                    ContactsFilterActionBar(
                        showOnlyFavorites = showOnlyFavorites,
                        hasAnyContacts = hasItems || contactIndexEntries.isNotEmpty(),
                        isVeryNarrowWidth = adaptive.isVeryNarrowWidth,
                        onToggleFavorites = { showOnlyFavorites = !showOnlyFavorites },
                        onEnterSelectionMode = {
                            isSelectionMode = true
                            selectedContactIds = emptySet()
                            selectedContactsCache = emptyMap()
                        },
                        onAddContactClick = onAddContactClick
                    )
                }
            }

            val listItemsCount = when {
                showOnlyFavorites -> filteredFavorites.size
                useSnapshotFallback -> filteredFallbackContacts.size
                else -> contactsPaged.itemCount
            }

            val contactsReadyReason = when {
                !isTabActive || isLoading -> null
                listItemsCount > 0 && useSnapshotFallback -> "contacts_cache_snapshot"
                listItemsCount > 0 -> "contacts_paging_page1"
                !hasPermission && privateContactsCount == 0 -> "contacts_permission_prompt"
                isRefreshNotLoading || showOnlyFavorites -> "contacts_empty_state"
                else -> null
            }
            LaunchedEffect(contactsReadyReason) {
                if (contactsReadyReason != null) {
                    withFrameNanos { }
                    onMeaningfulContentReady(contactsReadyReason)
                }
            }

            if (listItemsCount == 0 && (hasPermission || privateContactsCount > 0) && (showOnlyFavorites || isRefreshNotLoading)) {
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
            } else if (listItemsCount == 0 && !showOnlyFavorites && !isRefreshNotLoading && (hasPermission || privateContactsCount > 0)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                }
            } else if (hasPermission || privateContactsCount > 0 || contactsPaged.itemCount > 0 || useSnapshotFallback) {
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
                                context.resources.getQuantityString(R.plurals.toast_moved_to_private_vault, count, count),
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
                            items = filteredFavorites,
                            key = { _, contact -> "${contact.id}_${contact.number}" },
                            contentType = { _, _ -> "contact" }
                        ) { index, contact ->
                            ContactListEntryWithHeader(
                                contact = contact,
                                prevContact = if (index > 0) filteredFavorites[index - 1] else null,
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
                                    selectedContactsCache = selectedContactsCache + (contact.id to contact)
                                    selectedContactIds = selectedContactIds + contact.id
                                },
                                onMoveToPrivateVault = moveToVaultAction,
                                onExportPrivateToSystem = exportToSystemAction
                            )
                        }
                    } else if (useSnapshotFallback) {
                        itemsIndexed(
                            items = filteredFallbackContacts,
                            key = { _, contact -> "snap_${contact.id}_${contact.number}" },
                            contentType = { _, _ -> "contact" }
                        ) { index, contact ->
                            ContactListEntryWithHeader(
                                contact = contact,
                                prevContact = if (index > 0) filteredFallbackContacts[index - 1] else null,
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
                                    selectedContactsCache = selectedContactsCache + (contact.id to contact)
                                    selectedContactIds = selectedContactIds + contact.id
                                },
                                onMoveToPrivateVault = moveToVaultAction,
                                onExportPrivateToSystem = exportToSystemAction
                            )
                        }
                    } else {
                        items(
                            count = contactsPaged.itemCount,
                            key = contactsPaged.itemKey { "${it.id}_${it.number}" },
                            contentType = contactsPaged.itemContentType { "contact" }
                        ) { index ->
                            val contact = contactsPaged[index]
                            if (contact != null) {
                                ContactListEntryWithHeader(
                                    contact = contact,
                                    prevContact = if (index > 0) contactsPaged.peek(index - 1) else null,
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
                                        selectedContactsCache = selectedContactsCache + (contact.id to contact)
                                        selectedContactIds = selectedContactIds + contact.id
                                    },
                                    onMoveToPrivateVault = moveToVaultAction,
                                    onExportPrivateToSystem = exportToSystemAction
                                )
                            }
                        }
                    }

                    if (!showOnlyFavorites && !useSnapshotFallback && contactsPaged.loadState.append is LoadState.Loading) {
                        item(
                            key = "append_loading_footer",
                            contentType = "loading_footer"
                        ) {
                            Box(modifier = Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            }
                        }
                    }
                }
            }
        }

        if (hasItems) {
            val maxScrollTarget = (when {
                showOnlyFavorites -> filteredFavorites.size
                useSnapshotFallback -> filteredFallbackContacts.size
                else -> contactsPaged.itemCount
            }) - 1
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
                            context.resources.getQuantityString(R.plurals.toast_deleted_contacts, deleted, deleted),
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

private fun cleanupStaleExportedVcfFiles(cacheDir: File, keepPath: String? = null) {
    val files = runCatching {
        cacheDir.listFiles { file ->
            file.isFile && file.name.startsWith("selected_contacts_") && file.name.endsWith(".vcf")
        }
    }.getOrNull() ?: return
    for (file in files) {
        if (keepPath != null && file.absolutePath == keepPath) continue
        runCatching { file.delete() }
    }
}