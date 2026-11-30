/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example.ui.components

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.CallRecord
import com.example.model.Contact
import com.example.ui.viewmodel.DialerViewModel
import com.example.util.RichHapticEngine
import com.example.util.WhatsAppHelper

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecentCallRowExpandedActions(
    context: Context,
    record: CallRecord,
    isBlocked: Boolean,
    hasMatchingRecordings: Boolean,
    matchedContact: Contact?,
    viewModel: DialerViewModel,
    onDeleteRecord: (Int) -> Unit,
    onHistoryClick: (String) -> Unit,
    onShowPlayback: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
    ) {
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )

        val rowFontScale = LocalDensity.current.fontScale
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
        ) {
            val wrapRowActions = maxWidth < 340.dp || rowFontScale >= 1.3f
            val hasValidNumber = record.number.isNotBlank()
            val isContact = hasValidNumber && record.name != record.number && record.name != "Unknown"

            val renderExpandedActions: @Composable () -> Unit = {
                if (hasValidNumber) {
                    DetailActionItem(
                        icon = Icons.Default.Chat,
                        label = stringResource(R.string.label_whatsapp),
                        containerColor = Color(0xFF25D366).copy(alpha = 0.20f),
                        contentColor = com.example.ui.theme.getWhatsAppAccentColor(),
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                            WhatsAppHelper.openWhatsAppChat(context, record.number)
                        }
                    )

                    DetailActionItem(
                        icon = Icons.Default.Message,
                        label = stringResource(R.string.send_sms),
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        onClick = { openSmsComposer(context, record.number) }
                    )

                    DetailActionItem(
                        icon = Icons.Default.Block,
                        label = if (isBlocked) stringResource(R.string.unblock) else stringResource(R.string.block),
                        containerColor = if (isBlocked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                        contentColor = if (isBlocked) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.error,
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            if (isBlocked) {
                                viewModel.removeBlockedNumber(record.number)
                            } else {
                                viewModel.addBlockedNumber(record.number)
                            }
                        }
                    )
                } else {
                    DetailActionItem(
                        icon = Icons.Default.Delete,
                        label = stringResource(R.string.btn_delete),
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                        contentColor = MaterialTheme.colorScheme.error,
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
                            onDeleteRecord(record.id)
                        }
                    )
                }

                DetailActionItem(
                    icon = Icons.Default.History,
                    label = stringResource(R.string.history),
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        onHistoryClick(if (hasValidNumber) record.number else "$RECORD_HISTORY_PREFIX${record.id}")
                    }
                )

                if (hasValidNumber) {
                    DetailActionItem(
                        icon = if (isContact) Icons.Default.Edit else Icons.Default.PersonAdd,
                        label = if (isContact) stringResource(R.string.btn_edit) else stringResource(R.string.action_add_contact),
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            if (isContact) {
                                viewModel.openEditContactForCallRecord(
                                    number = record.number,
                                    fallbackName = record.name,
                                    matchedContactHint = matchedContact
                                )
                            } else {
                                viewModel.newContactName.value = ""
                                viewModel.newContactNumber.value = record.number
                                viewModel.newContactLabel.value = "Mobile"
                                viewModel.isAddContactDialogVisible.value = true
                            }
                        }
                    )
                }

                if (hasMatchingRecordings) {
                    DetailActionItem(
                        icon = Icons.Default.Mic,
                        label = stringResource(R.string.recording),
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            onShowPlayback()
                        }
                    )
                }
            }

            if (wrapRowActions) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    renderExpandedActions()
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    renderExpandedActions()
                }
            }
        }
    }
}
