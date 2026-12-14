/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.components

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.LabeledNumber
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.WhatsAppBrandGreen
import io.github.securephoneapps.securedialer.ui.theme.getWhatsAppAccentColor
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import io.github.securephoneapps.securedialer.util.WhatsAppHelper

@Composable
internal fun ContactNumberPickerDialog(
    contact: Contact,
    currentAction: NumberPickerAction,
    allNumbers: List<LabeledNumber>,
    onDismiss: () -> Unit,
    onCallClick: (Contact) -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = AppShapes.Dialog,
        icon = {
            Icon(
                imageVector = when (currentAction) {
                    NumberPickerAction.CALL -> Icons.Default.Call
                    NumberPickerAction.MESSAGE -> Icons.AutoMirrored.Filled.Message
                    NumberPickerAction.WHATSAPP -> Icons.AutoMirrored.Filled.Chat
                },
                contentDescription = null,
                tint = when (currentAction) {
                    NumberPickerAction.CALL -> MaterialTheme.colorScheme.primary
                    NumberPickerAction.MESSAGE -> MaterialTheme.colorScheme.secondary
                    NumberPickerAction.WHATSAPP -> getWhatsAppAccentColor()
                }
            )
        },
        title = {
            Text(
                text = when (currentAction) {
                    NumberPickerAction.CALL -> stringResource(R.string.dialog_call_contact, contact.name)
                    NumberPickerAction.MESSAGE -> stringResource(R.string.dialog_message_contact, contact.name)
                    NumberPickerAction.WHATSAPP -> stringResource(R.string.dialog_whatsapp_contact, contact.name)
                },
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
                    text = when (currentAction) {
                        NumberPickerAction.CALL -> stringResource(R.string.select_number_to_call)
                        NumberPickerAction.MESSAGE -> stringResource(R.string.select_number_to_message)
                        NumberPickerAction.WHATSAPP -> stringResource(R.string.select_number_to_whatsapp)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                allNumbers.forEach { labeledNum ->
                    Surface(
                        shape = AppShapes.Card,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onDismiss()
                                when (currentAction) {
                                    NumberPickerAction.CALL -> {
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                                        onCallClick(contact.copy(number = labeledNum.number, label = labeledNum.label))
                                    }
                                    NumberPickerAction.MESSAGE -> {
                                        try {
                                            val intent = Intent(Intent.ACTION_SENDTO).apply {
                                                data = Uri.fromParts("smsto", labeledNum.number, null)
                                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                            }
                                            context.startActivity(intent)
                                        } catch (_: Exception) {
                                            Toast.makeText(context, context.getString(R.string.error_open_messages), Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                    NumberPickerAction.WHATSAPP -> {
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                                        WhatsAppHelper.openWhatsAppChat(context, labeledNum.number)
                                    }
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
                            Surface(
                                shape = AppShapes.Keypad,
                                color = when (currentAction) {
                                    NumberPickerAction.CALL -> MaterialTheme.colorScheme.primaryContainer
                                    NumberPickerAction.MESSAGE -> MaterialTheme.colorScheme.secondaryContainer
                                    NumberPickerAction.WHATSAPP -> WhatsAppBrandGreen.copy(alpha = 0.20f)
                                },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = when (currentAction) {
                                            NumberPickerAction.CALL -> Icons.Default.Call
                                            NumberPickerAction.MESSAGE -> Icons.AutoMirrored.Filled.Message
                                            NumberPickerAction.WHATSAPP -> Icons.AutoMirrored.Filled.Chat
                                        },
                                        contentDescription = null,
                                        tint = when (currentAction) {
                                            NumberPickerAction.CALL -> MaterialTheme.colorScheme.onPrimaryContainer
                                            NumberPickerAction.MESSAGE -> MaterialTheme.colorScheme.onSecondaryContainer
                                            NumberPickerAction.WHATSAPP -> getWhatsAppAccentColor()
                                        },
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
                        }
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

@Composable
fun ContactActionItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tint: Color
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(8.dp)
            .width(64.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint
        )
    }
}
