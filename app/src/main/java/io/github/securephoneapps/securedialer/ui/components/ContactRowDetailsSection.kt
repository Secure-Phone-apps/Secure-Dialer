/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.LabeledAddress
import io.github.securephoneapps.securedialer.model.LabeledEmail
import io.github.securephoneapps.securedialer.model.LabeledNumber
import io.github.securephoneapps.securedialer.ui.icons.AppIcons
import io.github.securephoneapps.securedialer.ui.icons.AppSettingsIcons
import io.github.securephoneapps.securedialer.ui.icons.AppTelephonyIcons
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.WhatsAppBrandGreen
import io.github.securephoneapps.securedialer.ui.theme.getWhatsAppAccentColor
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import io.github.securephoneapps.securedialer.util.WhatsAppHelper

internal enum class NumberPickerAction { CALL, MESSAGE, WHATSAPP }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ContactRowExpandedDetails(
    contact: Contact,
    allNumbers: List<LabeledNumber>,
    allEmails: List<LabeledEmail>,
    allAddresses: List<LabeledAddress>,
    onCallClick: (Contact) -> Unit,
    onEditContact: (Contact) -> Unit,
    onDeleteContact: (Contact) -> Unit,
    onMoveToPrivateVault: (Contact) -> Unit,
    onExportPrivateToSystem: (Contact) -> Unit,
    onOpenNumberPicker: (NumberPickerAction) -> Unit,
    onUpdateContactNumbers: (Contact, List<LabeledNumber>) -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )

        val primaryLabeledNum = allNumbers.firstOrNull { it.isPrimary } ?: allNumbers.firstOrNull()
        val primaryNumber = primaryLabeledNum?.number ?: contact.number
        val primaryLabel = primaryLabeledNum?.label ?: contact.label

        // 1. Phone numbers section placed FIRST (Above action buttons)
        allNumbers.forEach { labeledNum ->
            val isDefault = labeledNum.isPrimary || (allNumbers.indexOf(labeledNum) == 0 && allNumbers.none { it.isPrimary })
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AppShapes.Chip)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                            onCallClick(contact.copy(number = labeledNum.number, label = labeledNum.label))
                        }
                ) {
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
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val dContainerColor = if (isDefault) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    }
                    val dContentColor = if (isDefault) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                    }

                    val defaultActionDesc = stringResource(R.string.cd_set_default_number)
                    SquircleIconButton(
                        onClick = {
                            if (!isDefault) {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                                val updatedNumbers = allNumbers.map { it.copy(isPrimary = it.number == labeledNum.number) }
                                onUpdateContactNumbers(contact, updatedNumbers)
                            } else {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            }
                        },
                        containerColor = Color.Transparent,
                        contentColor = dContentColor,
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = defaultActionDesc }
                            .testTag("contact_default_btn_${labeledNum.number}")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(AppShapes.FullSquircle)
                                .background(dContainerColor),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.badge_default_short),
                                style = MaterialTheme.typography.titleSmall,
                                color = dContentColor,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    SquircleIconButton(
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                            WhatsAppHelper.openWhatsAppChat(context, labeledNum.number)
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = AppIcons.Chat,
                            contentDescription = stringResource(R.string.label_whatsapp),
                            tint = getWhatsAppAccentColor(),
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    SquircleIconButton(
                        onClick = {
                            try {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                val clip = ClipData.newPlainText(context.getString(R.string.label_phone_number), labeledNum.number)
                                clipboard?.setPrimaryClip(clip)
                                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                                    Toast.makeText(context, context.getString(R.string.toast_number_copied), Toast.LENGTH_SHORT).show()
                                }
                            } catch (_: Exception) {}
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = AppTelephonyIcons.ContentCopy,
                            contentDescription = stringResource(R.string.dialpad_copy),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // 2. Emails section
        allEmails.forEach { emailItem ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AppShapes.Chip)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${localizeContactLabel(emailItem.label)} ${stringResource(R.string.label_email)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = emailItem.email,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Normal
                    )
                }

                SquircleIconButton(
                    onClick = {
                        try {
                            val intent = Intent(Intent.ACTION_SENDTO).apply {
                                data = "mailto:${emailItem.email}".toUri()
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                            }
                            context.startActivity(intent)
                        } catch (_: Exception) {
                            Toast.makeText(context, context.getString(R.string.error_open_messages), Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Email,
                        contentDescription = emailItem.email,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // 3. Physical Addresses section
        allAddresses.forEach { addrItem ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AppShapes.Chip)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${localizeContactLabel(addrItem.label)} ${stringResource(R.string.label_address)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = addrItem.address,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Normal
                    )
                }

                SquircleIconButton(
                    onClick = {
                        try {
                            val uri = "geo:0,0?q=${Uri.encode(addrItem.address)}".toUri()
                            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                            }
                            context.startActivity(intent)
                        } catch (_: Exception) {}
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = addrItem.address,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // 4. Notes section
        if (contact.note.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AppShapes.Chip)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = AppSettingsIcons.Description,
                        contentDescription = stringResource(R.string.label_notes),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp).padding(top = 2.dp)
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.label_notes),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = contact.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                SquircleIconButton(
                    onClick = {
                        try {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.label_notes), contact.note))
                        } catch (_: Exception) {}
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = AppTelephonyIcons.ContentCopy,
                        contentDescription = stringResource(R.string.dialpad_copy),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // 5. Hero Quick-Action Row (wraps on narrow <340dp screens or large font scales)
        val actionFontScale = LocalDensity.current.fontScale
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp, bottom = 4.dp)
        ) {
            val wrapActions = maxWidth < 340.dp || actionFontScale >= 1.3f
            val renderActions: @Composable (Modifier) -> Unit = { itemMod ->
                DetailActionItem(
                    icon = Icons.Default.Call,
                    label = stringResource(R.string.action_call),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = itemMod,
                    onClick = {
                        if (allNumbers.size > 1 && allNumbers.none { it.isPrimary }) {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            onOpenNumberPicker(NumberPickerAction.CALL)
                        } else {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                            onCallClick(contact.copy(number = primaryNumber, label = primaryLabel))
                        }
                    }
                )

                DetailActionItem(
                    icon = AppIcons.Chat,
                    label = stringResource(R.string.label_whatsapp),
                    containerColor = WhatsAppBrandGreen.copy(alpha = 0.20f),
                    contentColor = getWhatsAppAccentColor(),
                    modifier = itemMod,
                    onClick = {
                        if (allNumbers.size > 1) {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            onOpenNumberPicker(NumberPickerAction.WHATSAPP)
                        } else {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                            WhatsAppHelper.openWhatsAppChat(context, primaryNumber)
                        }
                    }
                )

                DetailActionItem(
                    icon = AppIcons.Message,
                    label = stringResource(R.string.action_message),
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = itemMod,
                    onClick = {
                        if (allNumbers.size > 1) {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            onOpenNumberPicker(NumberPickerAction.MESSAGE)
                        } else {
                            try {
                                val intent = Intent(Intent.ACTION_SENDTO).apply {
                                    data = Uri.fromParts("smsto", primaryNumber, null)
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                }
                                context.startActivity(intent)
                            } catch (_: Exception) {
                                Toast.makeText(context, context.getString(R.string.error_open_messages), Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                )

                DetailActionItem(
                    icon = Icons.Default.Edit,
                    label = stringResource(R.string.btn_edit),
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = itemMod,
                    onClick = { onEditContact(contact) }
                )

                DetailActionItem(
                    icon = Icons.Default.Delete,
                    label = stringResource(R.string.btn_delete),
                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                    contentColor = MaterialTheme.colorScheme.error,
                    modifier = itemMod,
                    onClick = { onDeleteContact(contact) }
                )
            }

            if (wrapActions) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    renderActions(Modifier)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    renderActions(Modifier.weight(1f))
                }
            }
        }

        // 6. Privacy Storage Migration Action
        OutlinedButton(
            onClick = {
                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                if (contact.isPrivateVault) {
                    onExportPrivateToSystem(contact)
                } else {
                    onMoveToPrivateVault(contact)
                }
            },
            shape = AppShapes.Chip,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("contact_privacy_action_${contact.id}"),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Icon(
                imageVector = if (contact.isPrivateVault) AppSettingsIcons.PhoneAndroid else Icons.Default.Lock,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(
                    if (contact.isPrivateVault) R.string.export_to_system_contacts else R.string.move_to_private_vault
                ),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
