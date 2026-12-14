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

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CallLog
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import io.github.securephoneapps.securedialer.ContactNameFormat
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.formatContactName
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.getAvatarShape
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.WhatsAppBrandGreen
import io.github.securephoneapps.securedialer.ui.theme.getWhatsAppAccentColor
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import io.github.securephoneapps.securedialer.util.WhatsAppHelper
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CallHistoryDetailsTopBar(
    context: Context,
    number: String,
    hasValidNumber: Boolean,
    isBlocked: Boolean,
    onBack: () -> Unit,
    onDeleteAll: () -> Unit,
    onToggleBlock: () -> Unit
) {
    TopAppBar(
        title = {
            Text(
                text = stringResource(R.string.call_details),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        },
        navigationIcon = {
            SquircleIconButton(onClick = {
                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                onBack()
            }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.btn_cancel)
                )
            }
        },
        actions = {
            if (hasValidNumber) {
                var showMenu by remember { mutableStateOf(false) }
                SquircleIconButton(onClick = { showMenu = true }) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = stringResource(R.string.desc_more_options)
                    )
                }
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_copy_number)) },
                        onClick = {
                            showMenu = false
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val clip = ClipData.newPlainText(context.getString(R.string.label_phone_number), number)
                            clipboard?.setPrimaryClip(clip)
                            Toast.makeText(context, context.getString(R.string.toast_number_copied), Toast.LENGTH_SHORT).show()
                        },
                        leadingIcon = {
                            Icon(imageVector = Icons.Default.ContentCopy, contentDescription = null)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.delete_all_history)) },
                        onClick = {
                            showMenu = false
                            onDeleteAll()
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (isBlocked) stringResource(R.string.unblock_number) else stringResource(R.string.block_number)) },
                        onClick = {
                            showMenu = false
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            onToggleBlock()
                        },
                        leadingIcon = {
                            Icon(imageVector = Icons.Default.Block, contentDescription = null)
                        }
                    )
                }
            }
        }
    )
}

@Composable
internal fun CallHistoryCallerProfileHeader(
    primaryRecord: CallRecord,
    avatarShapeType: String,
    nameFormat: ContactNameFormat
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val avatarShape = getAvatarShape(avatarShapeType)
        Surface(
            modifier = Modifier.size(72.dp),
            shape = avatarShape,
            color = primaryRecord.avatarBg.copy(alpha = 0.85f),
            tonalElevation = 2.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (primaryRecord.photoUri.isNotEmpty()) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(primaryRecord.photoUri)
                            .size(256, 256)
                            .crossfade(true)
                            .build(),
                        contentDescription = primaryRecord.name,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    val isSaved = primaryRecord.name != primaryRecord.number && primaryRecord.name != "Unknown" && primaryRecord.name.isNotBlank()
                    if (isSaved) {
                        Text(
                            text = primaryRecord.avatarText,
                            style = MaterialTheme.typography.headlineSmall,
                            color = primaryRecord.avatarTextColor,
                            fontWeight = FontWeight.Bold
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = null,
                            tint = primaryRecord.avatarTextColor,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        val headerTitle = when {
            primaryRecord.numberPresentation == CallLog.Calls.PRESENTATION_RESTRICTED &&
                (primaryRecord.name == "Unknown" || primaryRecord.name.isBlank()) -> stringResource(R.string.private_number)
            primaryRecord.name == "Unknown" || primaryRecord.name.isBlank() -> stringResource(R.string.unknown)
            else -> formatContactName(primaryRecord.name, nameFormat)
        }
        Text(
            text = headerTitle,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface
        )

        if (primaryRecord.number.isNotBlank()) {
            Text(
                text = primaryRecord.number,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 1.dp)
            )
        }

        if (primaryRecord.label.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),
                shape = AppShapes.Chip,
                modifier = Modifier.padding(top = 6.dp)
            ) {
                Text(
                    text = localizeContactLabel(primaryRecord.label).uppercase(Locale.ROOT),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                )
            }
        }
    }
}

@Composable
internal fun CallHistoryQuickActionsRow(
    context: Context,
    number: String,
    primaryRecord: CallRecord,
    isBlocked: Boolean,
    isContact: Boolean,
    viewModel: DialerViewModel,
    onCallClick: (CallRecord) -> Unit
) {
    val detailFontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val useScrollActions = maxWidth < 360.dp || detailFontScale >= 1.3f
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (useScrollActions) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
                .padding(vertical = 4.dp),
            horizontalArrangement = if (useScrollActions) Arrangement.spacedBy(12.dp) else Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            DetailActionItem(
                icon = Icons.Default.Call,
                label = stringResource(R.string.action_call),
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                    onCallClick(primaryRecord)
                }
            )

            DetailActionItem(
                icon = Icons.AutoMirrored.Filled.Chat,
                label = stringResource(R.string.label_whatsapp),
                containerColor = WhatsAppBrandGreen.copy(alpha = 0.20f),
                contentColor = getWhatsAppAccentColor(),
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                    WhatsAppHelper.openWhatsAppChat(context, number)
                }
            )

            DetailActionItem(
                icon = Icons.AutoMirrored.Filled.Message,
                label = stringResource(R.string.action_message),
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                onClick = {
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
            )

            DetailActionItem(
                icon = Icons.Default.Block,
                label = if (isBlocked) stringResource(R.string.unblock) else stringResource(R.string.block),
                containerColor = if (isBlocked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f),
                contentColor = if (isBlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    if (isBlocked) {
                        viewModel.removeBlockedNumber(number)
                    } else {
                        viewModel.addBlockedNumber(number)
                    }
                }
            )

            DetailActionItem(
                icon = if (isContact) Icons.Default.Person else Icons.Default.PersonAdd,
                label = if (isContact) stringResource(R.string.btn_edit) else stringResource(R.string.action_add_contact),
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    if (isContact) {
                        viewModel.openEditContactForCallRecord(
                            number = primaryRecord.number,
                            fallbackName = primaryRecord.name
                        )
                    } else {
                        viewModel.newContactName.value = ""
                        viewModel.newContactNumber.value = primaryRecord.number
                        viewModel.newContactLabel.value = "Mobile"
                        viewModel.isAddContactDialogVisible.value = true
                    }
                }
            )
        }
    }
}
