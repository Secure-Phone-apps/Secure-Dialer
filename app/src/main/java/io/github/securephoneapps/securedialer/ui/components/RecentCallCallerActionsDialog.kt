/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.formatContactName
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.LabeledNumber
import io.github.securephoneapps.securedialer.ui.theme.AmoledOutlineVariant
import io.github.securephoneapps.securedialer.ui.theme.AmoledSurfaceContainerHigh
import io.github.securephoneapps.securedialer.ui.theme.AmoledSurfaceContainerHighest
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.LocalAmoledMode
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.RichHapticEngine

@Composable
internal fun RecentCallCallerActionsDialog(
    context: Context,
    record: CallRecord,
    matchedContact: Contact?,
    availableNumbers: List<LabeledNumber>,
    viewModel: DialerViewModel,
    onCallClick: () -> Unit,
    onCallRecord: ((CallRecord) -> Unit)?,
    onDismiss: () -> Unit
) {
    val isSavedContact = (matchedContact != null) ||
        (record.name != record.number && record.name.isNotBlank() && record.name != "Unknown" && record.name !in listOf("-1", "-2", "-3"))
    val displayName = if (matchedContact != null && matchedContact.name.isNotBlank()) {
        matchedContact.name
    } else if (record.name.isNotBlank() && record.name != "Unknown" && record.name !in listOf("-1", "-2", "-3")) {
        formatContactName(record.name, viewModel.contactNameFormat.value)
    } else {
        record.number
    }

    val isAmoled = LocalAmoledMode.current
    val dialogContainerColor = if (isAmoled) AmoledSurfaceContainerHigh else AlertDialogDefaults.containerColor
    val dialogTonalElevation = if (isAmoled) 0.dp else AlertDialogDefaults.TonalElevation
    val neutralRowColor = if (isAmoled) AmoledSurfaceContainerHighest else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    val amoledRowBorder = if (isAmoled) BorderStroke(1.dp, AmoledOutlineVariant) else null

    if (availableNumbers.size > 1) {
        AlertDialog(
            onDismissRequest = onDismiss,
            shape = AppShapes.Dialog,
            containerColor = dialogContainerColor,
            tonalElevation = dialogTonalElevation,
            icon = {
                Icon(
                    imageVector = Icons.Default.Call,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.dialog_call_contact, displayName),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.select_number_to_call),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    availableNumbers.forEach { labeledNum ->
                        Surface(
                            shape = AppShapes.Card,
                            color = neutralRowColor,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = amoledRowBorder,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onDismiss()
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                                    val targetRecord = record.copy(number = labeledNum.number, label = labeledNum.label)
                                    if (onCallRecord != null) {
                                        onCallRecord(targetRecord)
                                    } else {
                                        onCallClick()
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    shape = AppShapes.Keypad,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Call,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = localizeContactLabel(labeledNum.label),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = labeledNum.number,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                SquircleIconButton(
                                    onClick = {
                                        onDismiss()
                                        openSmsComposer(context, labeledNum.number)
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Message,
                                        contentDescription = stringResource(R.string.send_sms),
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                SquircleIconButton(
                                    onClick = {
                                        onDismiss()
                                        copyNumberToClipboard(context, labeledNum.number)
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = stringResource(R.string.action_copy_number),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (isSavedContact) {
                    TextButton(
                        onClick = {
                            onDismiss()
                            viewModel.openEditContactForCallRecord(
                                number = record.number,
                                fallbackName = record.name,
                                matchedContactHint = matchedContact
                            )
                        },
                        shape = AppShapes.Button
                    ) {
                        Text(stringResource(R.string.btn_edit))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss, shape = AppShapes.Button) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            shape = AppShapes.Dialog,
            containerColor = dialogContainerColor,
            tonalElevation = dialogTonalElevation,
            icon = {
                Icon(
                    imageVector = Icons.Default.Phone,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (displayName != record.number) {
                        Text(
                            text = record.number,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Call Action
                    Surface(
                        shape = AppShapes.Card,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = amoledRowBorder,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onDismiss()
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                                if (onCallRecord != null) {
                                    onCallRecord(record)
                                } else {
                                    onCallClick()
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Default.Call, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = stringResource(R.string.action_call),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    // Send SMS Action
                    Surface(
                        shape = AppShapes.Card,
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = amoledRowBorder,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onDismiss()
                                openSmsComposer(context, record.number)
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Message, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            Text(
                                text = stringResource(R.string.send_sms),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    // Copy Number Action
                    Surface(
                        shape = AppShapes.Card,
                        color = neutralRowColor,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = amoledRowBorder,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onDismiss()
                                copyNumberToClipboard(context, record.number)
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = stringResource(R.string.action_copy_number),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    // Edit / Add Contact Action
                    Surface(
                        shape = AppShapes.Card,
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = amoledRowBorder,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onDismiss()
                                if (isSavedContact) {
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
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = if (isSavedContact) Icons.Default.Edit else Icons.Default.PersonAdd,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                            Text(
                                text = if (isSavedContact) stringResource(R.string.btn_edit) else stringResource(R.string.action_add_contact),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = onDismiss, shape = AppShapes.Button) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }
}

internal fun openSmsComposer(context: Context, number: String) {
    try {
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.fromParts("smsto", number, null)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        Toast.makeText(context, context.getString(R.string.error_open_messages), Toast.LENGTH_SHORT).show()
    }
}

private fun copyNumberToClipboard(context: Context, number: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    val clip = ClipData.newPlainText(context.getString(R.string.label_phone_number), number)
    clipboard?.setPrimaryClip(clip)
    Toast.makeText(context, context.getString(R.string.toast_number_copied), Toast.LENGTH_SHORT).show()
}
