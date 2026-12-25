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

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.securephoneapps.securedialer.ContactCache
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.LocalAdaptiveLayout
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.BlockedNumberContractManager
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallHistoryDetailsScreen(
    number: String,
    logs: List<CallRecord>,
    viewModel: DialerViewModel,
    onCallClick: (CallRecord) -> Unit,
    enableBackHandler: Boolean = false,
    onBack: () -> Unit
) {
    BackHandler(enabled = enableBackHandler, onBack = onBack)

    val context = LocalContext.current
    val primaryRecord = logs.firstOrNull() ?: return
    val hasValidNumber = number.isNotBlank()

    val blockedNumbersEntities by viewModel.blockedNumbersFlow.collectAsStateWithLifecycle()
    val isBlocked = remember(blockedNumbersEntities, number, context) {
        hasValidNumber && BlockedNumberContractManager.matchesAnyRule(
            number,
            blockedNumbersEntities.map { it.number },
            context
        )
    }

    val allContacts by viewModel.allContactsFlow.collectAsStateWithLifecycle()
    val matchedContact = remember(number, allContacts) {
        if (!hasValidNumber) null else ContactCache.getContact(number)
    }
    val isContact = isSavedCallRecordContact(
        number = number,
        record = primaryRecord,
        matchedContact = matchedContact
    )

    fun deleteAllLogsWithNumber() {
        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
        val logIds = logs.map { it.id }
        viewModel.viewModelScope.launch(Dispatchers.IO) {
            logIds.forEach { id -> viewModel.deleteCallLog(id) }
        }
        onBack()
    }

    Scaffold(
        topBar = {
            CallHistoryDetailsTopBar(
                context = context,
                number = number,
                hasValidNumber = hasValidNumber,
                isBlocked = isBlocked,
                onBack = onBack,
                onDeleteAll = ::deleteAllLogsWithNumber,
                onToggleBlock = {
                    if (isBlocked) {
                        viewModel.removeBlockedNumber(number)
                    } else {
                        viewModel.addBlockedNumber(number)
                    }
                }
            )
        }
    ) { paddingValues ->
        val adaptive = LocalAdaptiveLayout.current
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .consumeWindowInsets(paddingValues),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = adaptive.contentMaxWidth)
                    .fillMaxSize()
                    .padding(horizontal = if (adaptive.isVeryNarrowWidth) 10.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
            item {
                CallHistoryCallerProfileHeader(
                    primaryRecord = primaryRecord,
                    avatarShapeType = viewModel.avatarShapeType.value,
                    nameFormat = viewModel.contactNameFormat.value,
                    matchedContact = matchedContact
                )
            }

            if (hasValidNumber) {
                item {
                    CallHistoryQuickActionsRow(
                        context = context,
                        number = number,
                        primaryRecord = primaryRecord,
                        isBlocked = isBlocked,
                        isContact = isContact,
                        viewModel = viewModel,
                        onCallClick = onCallClick,
                        matchedContact = matchedContact
                    )
                }
            }

            item {
                CallLogSummaryDashboard(callRecords = logs)
            }

            if (hasValidNumber && viewModel.isCallNotesEnabled.value) {
                item {
                    CallHistoryNotesSection(
                        context = context,
                        number = number,
                        viewModel = viewModel
                    )
                }
            }

            if (viewModel.isCallbackRemindersEnabled.value) {
                item {
                    CallHistoryReminderCardSection(
                        context = context,
                        primaryRecord = primaryRecord,
                        viewModel = viewModel
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.history_timeline),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Text(
                        text = pluralStringResource(R.plurals.calls_count, logs.size, logs.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            items(
                items = logs,
                key = { it.id }
            ) { logRecord ->
                DetailHistoryItem(
                    record = logRecord,
                    onDeleteClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
                        viewModel.deleteCallLog(logRecord.id)
                    }
                )
            }

            item {
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = { deleteAllLogsWithNumber() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.15f),
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    shape = AppShapes.Card,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 24.dp)
                        .heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.clear_history_with_number),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
        }
    }
}