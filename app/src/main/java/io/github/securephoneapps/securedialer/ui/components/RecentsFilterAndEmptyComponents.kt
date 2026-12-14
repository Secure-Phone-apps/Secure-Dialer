/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.components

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
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PhoneDisabled
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.ui.theme.AmoledSurfaceVariant
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.LocalAmoledMode
import io.github.securephoneapps.securedialer.ui.theme.MotionTokens
import io.github.securephoneapps.securedialer.ui.theme.getBlockedCallColor
import io.github.securephoneapps.securedialer.ui.theme.getDialedCallColor
import io.github.securephoneapps.securedialer.ui.theme.getMissedCallColor
import io.github.securephoneapps.securedialer.ui.theme.getReceivedCallColor
import io.github.securephoneapps.securedialer.ui.theme.getRejectedCallColor
import io.github.securephoneapps.securedialer.ui.theme.tactileScale
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import java.util.Locale

private data class RecentsFilterItem(
    val label: String,
    val filter: RecentsFilter,
    val icon: ImageVector,
    val iconColor: Color
)

@Composable
internal fun RecentsDateSectionHeader(
    bucket: CallDateBucket,
    modifier: Modifier = Modifier
) {
    val label = when (bucket) {
        CallDateBucket.TODAY -> stringResource(R.string.date_bucket_today)
        CallDateBucket.YESTERDAY -> stringResource(R.string.date_bucket_yesterday)
        CallDateBucket.EARLIER -> stringResource(R.string.date_bucket_earlier)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    }
}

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
    onClearAllLogs: () -> Unit,
    hasRecords: Boolean = true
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

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .clip(AppShapes.Chip)
                .background(if (isAmoled) AmoledSurfaceVariant else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                .padding(3.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val filterOptions = listOf(
                    RecentsFilterItem(stringResource(R.string.filter_all), RecentsFilter.ALL, Icons.Default.History, MaterialTheme.colorScheme.primary),
                    RecentsFilterItem(stringResource(R.string.filter_missed), RecentsFilter.MISSED, Icons.AutoMirrored.Filled.CallMissed, getMissedCallColor()),
                    RecentsFilterItem(stringResource(R.string.filter_dialed), RecentsFilter.DIALED, Icons.AutoMirrored.Filled.CallMade, getDialedCallColor()),
                    RecentsFilterItem(stringResource(R.string.filter_received), RecentsFilter.RECEIVED, Icons.AutoMirrored.Filled.CallReceived, getReceivedCallColor()),
                    RecentsFilterItem(stringResource(R.string.filter_blocked), RecentsFilter.BLOCKED, Icons.Default.Block, getBlockedCallColor()),
                    RecentsFilterItem(stringResource(R.string.filter_rejected), RecentsFilter.REJECTED, Icons.Default.PhoneDisabled, getRejectedCallColor())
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
                            .minimumInteractiveComponentSize()
                            .heightIn(min = 42.dp)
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
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = contentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Clip
                            )
                        }
                    }
                }
            }
        }

        if (hasRecords) {
            SquircleIconButton(
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    showClearConfirmDialog = true
                },
                enabled = hasRecords,
                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = if (isAmoled) 0.35f else 0.25f),
                contentColor = MaterialTheme.colorScheme.error,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("clear_call_log_button")
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteSweep,
                    contentDescription = stringResource(R.string.btn_clear_all),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
