/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.ui.draw.scale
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
import com.example.ui.theme.AppShapes
import com.example.ui.theme.LocalAmoledMode
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.getBlockedCallColor
import com.example.ui.theme.getDialedCallColor
import com.example.ui.theme.getMissedCallColor
import com.example.ui.theme.getReceivedCallColor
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
    val isPermPressed by permInteraction.collectIsPressedAsState()
    val permScale by animateFloatAsState(
        targetValue = if (isPermPressed) MotionTokens.ACTION_PRESS_SCALE else 1f,
        animationSpec = MotionTokens.tactileKeySpring(),
        label = "recentsPermBtnScale"
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isAmoled) Color(0xFF141416) else MaterialTheme.colorScheme.tertiaryContainer,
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
                    .scale(permScale),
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
        val useScrollChips = maxWidth < 460.dp || filterFontScale >= 1.15f
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .then(if (useScrollChips) Modifier.horizontalScroll(rememberScrollState()) else Modifier),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                    val isPressed by chipInteraction.collectIsPressedAsState()
                    val chipScale by animateFloatAsState(
                        targetValue = when {
                            isPressed -> MotionTokens.KEY_PRESS_SCALE
                            else -> 1f
                        },
                        animationSpec = MotionTokens.tactileKeySpring(),
                        label = "filterChipScale"
                    )

                    val containerColor by animateColorAsState(
                        targetValue = when {
                            isSelected -> MaterialTheme.colorScheme.primaryContainer
                            isAmoled -> Color(0xFF141416)
                            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        },
                        animationSpec = MotionTokens.colorSpring(),
                        label = "filterChipBg"
                    )

                    val contentColor by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        animationSpec = MotionTokens.colorSpring(),
                        label = "filterChipText"
                    )

                    val borderColor by animateColorAsState(
                        targetValue = when {
                            isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = if (isAmoled) 0.55f else 0.35f)
                            isAmoled -> Color(0xFF28282C)
                            else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        },
                        animationSpec = MotionTokens.colorSpring(),
                        label = "filterChipBorder"
                    )

                    val iconTint by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else item.iconColor,
                        animationSpec = MotionTokens.colorSpring(),
                        label = "filterChipIconTint"
                    )

                    Row(
                        modifier = Modifier
                            .testTag("recents_filter_${item.filter.name.lowercase(Locale.ROOT)}")
                            .then(if (useScrollChips) Modifier else Modifier.weight(1f))
                            .heightIn(min = 48.dp)
                            .scale(chipScale)
                            .clip(AppShapes.Chip)
                            .background(containerColor)
                            .border(1.dp, borderColor, AppShapes.Chip)
                            .clickable(
                                interactionSource = chipInteraction,
                                indication = ripple()
                            ) {
                                if (!isSelected) {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                    onFilterSelected(item.filter)
                                }
                            }
                            .padding(horizontal = if (useScrollChips) 12.dp else 6.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = iconTint,
                            modifier = Modifier.size(14.dp)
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

            SquircleIconButton(
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    showClearConfirmDialog = true
                },
                modifier = Modifier
                    .size(48.dp)
                    .then(
                        if (isAmoled) {
                            Modifier.border(
                                1.dp,
                                MaterialTheme.colorScheme.error.copy(alpha = 0.35f),
                                AppShapes.FullSquircle
                            )
                        } else {
                            Modifier
                        }
                    )
                    .testTag("clear_call_log_button"),
                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = if (isAmoled) 0.32f else 0.22f),
                contentColor = MaterialTheme.colorScheme.error
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = stringResource(R.string.btn_clear_all),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
