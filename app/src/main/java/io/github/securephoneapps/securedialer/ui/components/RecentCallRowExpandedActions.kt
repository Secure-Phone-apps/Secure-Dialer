/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.components

import android.content.Context
import android.provider.CallLog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.ui.icons.AppIcons
import io.github.securephoneapps.securedialer.ui.theme.AmoledOnSurfaceVariant
import io.github.securephoneapps.securedialer.ui.theme.AmoledSurfaceContainerHighest
import io.github.securephoneapps.securedialer.ui.theme.LocalAmoledMode
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.PhoneFormatHelper
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import io.github.securephoneapps.securedialer.util.WhatsAppHelper

internal fun isSavedCallLogEntry(
    record: CallRecord,
    context: Context? = null
): Boolean {
    if (record.number.isBlank() || record.isVerified) return false
    if (record.numberPresentation == CallLog.Calls.PRESENTATION_RESTRICTED ||
        record.numberPresentation == CallLog.Calls.PRESENTATION_UNKNOWN ||
        record.numberPresentation == CallLog.Calls.PRESENTATION_PAYPHONE
    ) {
        return false
    }
    val trimmedName = record.name.trim()
    if (trimmedName.isBlank() ||
        trimmedName.equals("Unknown", ignoreCase = true) ||
        trimmedName in listOf("-1", "-2", "-3")
    ) {
        return false
    }
    return !PhoneFormatHelper.isSameCallerNumberText(trimmedName, record.number, context)
}

internal fun isSavedCallRecordContact(
    number: String,
    record: CallRecord,
    matchedContact: Contact?,
    context: Context? = null
): Boolean {
    if (number.isBlank()) return false
    if (matchedContact != null) return true
    if (record.isVerified) return false
    return record.name.isNotBlank() &&
        record.name != "Unknown" &&
        record.name !in listOf("-1", "-2", "-3") &&
        !PhoneFormatHelper.isSameCallerNumberText(record.name, number, context) &&
        !PhoneFormatHelper.isSameCallerNumberText(record.name, record.number, context)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecentCallRowExpandedActions(
    context: Context,
    record: CallRecord,
    isBlocked: Boolean,
    matchedContact: Contact?,
    viewModel: DialerViewModel,
    onDeleteRecord: (Int) -> Unit,
    onHistoryClick: (String) -> Unit
) {
    val isAmoled = LocalAmoledMode.current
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
            val isContact = isSavedCallRecordContact(record.number, record, matchedContact)

            val renderExpandedActions: @Composable () -> Unit = {
                if (hasValidNumber) {
                    DetailActionItem(
                        icon = AppIcons.Chat,
                        label = stringResource(R.string.label_whatsapp),
                        containerColor = io.github.securephoneapps.securedialer.ui.theme.getWhatsAppAccentColor().copy(alpha = 0.20f),
                        contentColor = io.github.securephoneapps.securedialer.ui.theme.getWhatsAppAccentColor(),
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                            WhatsAppHelper.openWhatsAppChat(context, record.number)
                        }
                    )

                    DetailActionItem(
                        icon = AppIcons.Message,
                        label = stringResource(R.string.send_sms),
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        onClick = { openSmsComposer(context, record.number) }
                    )

                    DetailActionItem(
                        icon = AppIcons.Block,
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
                    icon = AppIcons.History,
                    label = stringResource(R.string.history),
                    containerColor = if (isAmoled) AmoledSurfaceContainerHighest else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    contentColor = if (isAmoled) AmoledOnSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        onHistoryClick(if (hasValidNumber) record.number else "$RECORD_HISTORY_PREFIX${record.id}")
                    }
                )

                if (hasValidNumber) {
                    DetailActionItem(
                        icon = if (isContact) Icons.Default.Edit else AppIcons.PersonAdd,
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
