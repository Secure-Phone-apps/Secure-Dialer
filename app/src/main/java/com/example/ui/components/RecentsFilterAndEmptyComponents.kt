/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.AmoledOutline
import com.example.ui.theme.AmoledSurfaceVariant
import com.example.ui.theme.AppShapes
import com.example.ui.theme.LocalAmoledMode
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.getBlockedCallColor
import com.example.ui.theme.getDialedCallColor
import com.example.ui.theme.getMissedCallColor
import com.example.ui.theme.getReceivedCallColor
import com.example.ui.theme.tactileScale
import com.example.util.RichHapticEngine
import java.util.Locale

private data class RecentsFilterItem(
    val label: String,
    val filter: RecentsFilter,
    val icon: ImageVector,
    val iconColor: Color
)

@Composable
internal fun RecentsDetailsPlaceholder(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(56.dp)
            )
            Text(
                text = stringResource(R.string.history),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = stringResource(R.string.history_timeline),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
            )
        }
    }
}

@Composable
internal fun RecentsPermissionRequiredCard(onRequestPermission: () -> Unit) {
    val context = LocalContext.current
    val isAmoled = LocalAmoledMode.current
    val permInteraction = remember { MutableInteractionSource() }
    val permScale by MotionTokens.rememberTactilePressScale(
        interactionSource = permInteraction,
        pressedScale = MotionTokens.ACTION_PRESS_SCALE,
        label = "recentsPermBtnScale"
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isAmoled) AmoledSurfaceVariant else MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = if (isAmoled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onTertiaryContainer
        ),
        border = if (isAmoled) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)) else null,
        shape = AppShapes.Card
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.permissions_required),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.call_log_perm_desc),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                    onRequestPermission()
                },
                interactionSource = permInteraction,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .tactileScale(permScale),
                shape = AppShapes.Button
            ) {
                Text(stringResource(R.string.enable_call_log_perm))
            }
        }
    }
}

@Composable
internal fun RecentsFilterAndClearBar(
    currentFilter: RecentsFilter,
    onFilterSelected: (RecentsFilter) -> Unit,
    onClearAllLogs: () -> Unit
) {
    val context = LocalContext.current
    val isAmoled = LocalAmoledMode.current
    var showClearConfirmDialog by remember { mutableStateOf(false) }

    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            title = { Text(stringResource(R.string.clear_call_log_confirm_title)) },
            text = { Text(stringResource(R.string.clear_call_log_confirm_desc)) },
            confirmButton = {
                Button(
                    onClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
                        showClearConfirmDialog = false
                        onClearAllLogs()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    ),
                    shape = AppShapes.Button
                ) {
                    Text(stringResource(R.string.btn_clear_all))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        showClearConfirmDialog = false
                    },
                    shape = AppShapes.Button
                ) {
                    Text(stringResource(R.string.btn_cancel))
                }
            },
            shape = AppShapes.Dialog
        )
    }

    val filterFontScale = LocalDensity.current.fontScale
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        val useScrollChips = maxWidth < 480.dp || filterFontScale >= 1.15f
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(AppShapes.Chip)
                .background(if (isAmoled) AmoledSurfaceVariant else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                .padding(2.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (useScrollChips) Modifier.horizontalScroll(rememberScrollState()) else Modifier),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val filterOptions = listOf(
                    RecentsFilterItem(stringResource(R.string.filter_all), RecentsFilter.ALL, Icons.Default.History, MaterialTheme.colorScheme.primary),
                    RecentsFilterItem(stringResource(R.string.filter_missed), RecentsFilter.MISSED, Icons.AutoMirrored.Filled.CallMissed, getMissedCallColor()),
                    RecentsFilterItem(stringResource(R.string.filter_dialed), RecentsFilter.DIALED, Icons.AutoMirrored.Filled.CallMade, getDialedCallColor()),
                    RecentsFilterItem(stringResource(R.string.filter_received), RecentsFilter.RECEIVED, Icons.AutoMirrored.Filled.CallReceived, getReceivedCallColor()),
                    RecentsFilterItem(stringResource(R.string.filter_blocked), RecentsFilter.BLOCKED, Icons.Default.Block, getBlockedCallColor())
                )

                filterOptions.forEach { item ->
                    val isSelected = currentFilter == item.filter
                    val chipInteraction = remember(item.filter) { MutableInteractionSource() }

                    val containerColor by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                        animationSpec = MotionTokens.colorSpring(),
                        label = "filterTabBg"
                    )

                    val contentColor by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = MotionTokens.colorSpring(),
                        label = "filterTabText"
                    )

                    val iconTint by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimary else item.iconColor,
                        animationSpec = MotionTokens.colorSpring(),
                        label = "filterTabIcon"
                    )

                    Box(
                        modifier = Modifier
                            .testTag("recents_filter_${item.filter.name.lowercase(Locale.ROOT)}")
                            .then(if (useScrollChips) Modifier else Modifier.weight(1f))
                            .heightIn(min = 36.dp)
                            .clip(AppShapes.Small)
                            .background(containerColor)
                            .clickable(
                                interactionSource = chipInteraction,
                                indication = ripple()
                            ) {
                                if (!isSelected) {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                    onFilterSelected(item.filter)
                                }
                            }
                            .padding(horizontal = if (useScrollChips) 10.dp else 4.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = item.label,
                                tint = iconTint,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = contentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Delete Call Log Action embedded as final segment in the row
                Box(
                    modifier = Modifier
                        .testTag("clear_call_log_button")
                        .heightIn(min = 36.dp)
                        .clip(AppShapes.Small)
                        .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = if (isAmoled) 0.35f else 0.25f))
                        .clickable {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            showClearConfirmDialog = true
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.btn_clear_all),
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.btn_clear_all),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
