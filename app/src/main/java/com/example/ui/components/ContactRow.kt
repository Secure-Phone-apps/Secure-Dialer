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

package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.model.Contact
import com.example.model.getInitials
import com.example.ui.theme.AppShapes
import com.example.ui.theme.LocalAmoledMode
import com.example.ui.theme.LocalM3Expressive
import com.example.ui.theme.MotionTokens
import com.example.ui.viewmodel.DialerViewModel
import com.example.util.RichHapticEngine

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContactRow(
    contact: Contact,
    onCallClick: (Contact) -> Unit,
    onToggleFavorite: (Contact) -> Unit,
    onEditContact: (Contact) -> Unit,
    onDeleteContact: (Contact) -> Unit,
    viewModel: DialerViewModel,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onToggleSelect: () -> Unit = {},
    onLongPress: () -> Unit = {},
    onMoveToPrivateVault: (Contact) -> Unit = {},
    onExportPrivateToSystem: (Contact) -> Unit = {}
) {
    val context = LocalContext.current
    val nameFormat by viewModel.contactNameFormat
    var isExpanded by remember { mutableStateOf(false) }
    var numberPickerAction by remember { mutableStateOf<NumberPickerAction?>(null) }

    LaunchedEffect(isSelectionMode) {
        if (isSelectionMode) isExpanded = false
    }

    val isExpressive = LocalM3Expressive.current
    val isAmoled = LocalAmoledMode.current
    val searchBarColor = if (isAmoled) {
        Color(0xFF0C0C0C)
    } else if (isExpressive) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
    } else {
        MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp)
    }
    val targetContainerColor = when {
        isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        isExpanded -> if (isAmoled) Color(0xFF141414) else searchBarColor.copy(alpha = minOf(1f, searchBarColor.alpha + 0.15f))
        else -> searchBarColor
    }
    val containerColor by animateColorAsState(
        targetValue = targetContainerColor,
        animationSpec = MotionTokens.colorSpring(),
        label = "contact_row_container_color"
    )

    val allNumbers = remember(contact) { contact.getAllNumbers() }
    val allEmails = remember(contact) { contact.getAllEmails() }
    val allAddresses = remember(contact) { contact.getAllAddresses() }

    val accountBadgeText = remember(contact.accountName, contact.accountType, contact.isPrivateVault) {
        when {
            contact.isPrivateVault -> ""
            contact.accountType.equals("com.google", ignoreCase = true) -> {
                if (contact.accountName.isNotBlank()) "Google • ${contact.accountName}" else "Google"
            }
            contact.accountType.contains("sim", ignoreCase = true) -> "SIM"
            contact.accountName.isNotBlank() && contact.accountName != "Phone" -> contact.accountName
            contact.accountType.isNotBlank() && !contact.accountType.contains("local") -> contact.accountType.substringAfterLast('.')
            else -> ""
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("contact_card_${contact.id}")
            .combinedClickable(
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    if (isSelectionMode) {
                        onToggleSelect()
                    } else {
                        isExpanded = !isExpanded
                    }
                },
                onLongClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.HEAVY_CLICK)
                    onLongPress()
                }
            ),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = when {
            isSelected -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
            isAmoled -> BorderStroke(1.dp, Color(0xFF1C1C1C))
            else -> null
        },
        shape = AppShapes.Card
    ) {
        Column {
            ListItem(
                modifier = Modifier.padding(vertical = 0.dp),
                headlineContent = {
                    Column(
                        modifier = Modifier.offset(x = (-8).dp),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Text(
                            text = com.example.formatContactName(contact.name, nameFormat),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 18.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${localizeContactLabel(contact.label)} • ${contact.number}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (allNumbers.size > 1) {
                                Box(
                                    modifier = Modifier
                                        .clip(AppShapes.Chip)
                                        .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f))
                                        .padding(horizontal = 6.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = "+${allNumbers.size - 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }

                        if (contact.isPrivateVault) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Surface(
                                shape = AppShapes.Chip,
                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = stringResource(R.string.private_vault_badge),
                                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.private_vault_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }
                            }
                        } else if (accountBadgeText.isNotBlank()) {
                            Text(
                                text = accountBadgeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                },
                supportingContent = null,
                leadingContent = {
                    Box(
                        modifier = Modifier
                            .offset(x = (-8).dp)
                            .size(42.dp)
                            .clip(AppShapes.Avatar)
                            .background(contact.avatarBg),
                        contentAlignment = Alignment.Center
                    ) {
                        if (contact.photoUri.isNotEmpty()) {
                            AsyncImage(
                                model = ImageRequest.Builder(LocalContext.current)
                                    .data(contact.photoUri)
                                    .size(128, 128)
                                    .crossfade(false)
                                    .build(),
                                contentDescription = contact.name,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            val isSaved = contact.name.isNotBlank() && contact.name != contact.number && contact.name != "Unknown"
                            if (isSaved) {
                                Text(
                                    text = contact.avatarText.ifEmpty { getInitials(contact.name) },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = contact.avatarTextColor,
                                    fontWeight = FontWeight.SemiBold
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Person,
                                    contentDescription = null,
                                    tint = contact.avatarTextColor,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                },
                trailingContent = {
                    if (isSelectionMode) {
                        SquircleCheckbox(
                            checked = isSelected,
                            onCheckedChange = {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                onToggleSelect()
                            },
                            modifier = Modifier.testTag("contact_checkbox_${contact.id}")
                        )
                    } else {
                        SquircleIconButton(onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            onToggleFavorite(contact)
                        }) {
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = stringResource(R.string.tab_favorites),
                                tint = if (contact.favorite) Color(0xFFEAB308) else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                            )
                        }
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent)
            )

            AnimatedVisibility(
                visible = isExpanded && !isSelectionMode,
                enter = MotionTokens.expandVerticalEnter(),
                exit = MotionTokens.shrinkVerticalExit()
            ) {
                ContactRowExpandedDetails(
                    contact = contact,
                    allNumbers = allNumbers,
                    allEmails = allEmails,
                    allAddresses = allAddresses,
                    onCallClick = onCallClick,
                    onEditContact = onEditContact,
                    onDeleteContact = onDeleteContact,
                    onMoveToPrivateVault = onMoveToPrivateVault,
                    onExportPrivateToSystem = onExportPrivateToSystem,
                    onOpenNumberPicker = { numberPickerAction = it }
                )
            }
        }
    }

    val currentAction = numberPickerAction
    if (currentAction != null) {
        ContactNumberPickerDialog(
            contact = contact,
            currentAction = currentAction,
            allNumbers = allNumbers,
            onDismiss = { numberPickerAction = null },
            onCallClick = onCallClick
        )
    }
}