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

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import android.provider.CallLog
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhoneDisabled
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.CallType
import io.github.securephoneapps.securedialer.ui.theme.AmoledCardBorderSubtle
import io.github.securephoneapps.securedialer.ui.theme.AmoledSurfaceContainer
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.LocalAmoledMode
import io.github.securephoneapps.securedialer.ui.theme.checkContrast
import io.github.securephoneapps.securedialer.ui.theme.compositeOver
import io.github.securephoneapps.securedialer.ui.theme.getBlockedCallColor
import io.github.securephoneapps.securedialer.ui.theme.getDialedCallColor
import io.github.securephoneapps.securedialer.ui.theme.getMissedCallColor
import io.github.securephoneapps.securedialer.ui.theme.getReceivedCallColor
import io.github.securephoneapps.securedialer.util.MultiSimManager
import io.github.securephoneapps.securedialer.util.RichHapticEngine

@Composable
fun DetailHistoryItem(record: CallRecord, onDeleteClick: () -> Unit) {
    val context = LocalContext.current
    val (icon, color) = when (record.type) {
        CallType.MISSED -> Icons.AutoMirrored.Filled.CallMissed to getMissedCallColor()
        CallType.OUTGOING -> Icons.AutoMirrored.Filled.CallMade to getDialedCallColor()
        CallType.INCOMING -> Icons.AutoMirrored.Filled.CallReceived to getReceivedCallColor()
        CallType.REJECTED -> Icons.Default.PhoneDisabled to getBlockedCallColor()
        CallType.BLOCKED -> Icons.Default.Block to getBlockedCallColor()
    }

    val isAmoled = LocalAmoledMode.current
    val cardContainerColor = if (isAmoled) {
        AmoledSurfaceContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.15f)
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = cardContainerColor
        ),
        border = if (isAmoled) BorderStroke(1.dp, AmoledCardBorderSubtle) else null,
        shape = AppShapes.Card,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(52.dp)
                    .background(color)
            )

            Spacer(modifier = Modifier.width(12.dp))

            Surface(
                modifier = Modifier.size(32.dp),
                shape = AppShapes.Avatar,
                color = color.copy(alpha = 0.15f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = color
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 10.dp)
            ) {
                Text(
                    text = record.timestamp,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                val typeStr = when (record.type) {
                    CallType.MISSED -> stringResource(R.string.call_type_missed)
                    CallType.OUTGOING -> stringResource(R.string.call_type_outgoing)
                    CallType.INCOMING -> stringResource(R.string.call_type_incoming)
                    CallType.REJECTED -> stringResource(R.string.call_type_rejected)
                    CallType.BLOCKED -> stringResource(R.string.call_type_blocked)
                }

                val durationText = if (record.duration > 0) {
                    val mins = record.duration / 60
                    val secs = record.duration % 60
                    if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
                } else null

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    val physicalSimCount = remember(context) { MultiSimManager.getPhysicalSimCount(context) }
                    if (physicalSimCount > 1) {
                        val isSim1 = record.simSlot <= 1
                        Surface(
                            shape = AppShapes.Small,
                            color = if (isSim1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            border = if (!isSim1) BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)) else null
                        ) {
                            Text(
                                text = stringResource(if (isSim1) R.string.sim_1 else R.string.sim_2),
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (isSim1) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.5.dp, vertical = 0.5.dp)
                            )
                        }
                    }

                    if (record.isVerified) {
                        val carrierChipBg = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f)
                        val resolvedCardBg = if (isAmoled) cardContainerColor else compositeOver(cardContainerColor, MaterialTheme.colorScheme.surface)
                        val carrierInk = checkContrast(
                            MaterialTheme.colorScheme.onSecondaryContainer,
                            compositeOver(carrierChipBg, resolvedCardBg)
                        )
                        Surface(
                            shape = AppShapes.Small,
                            color = carrierChipBg,
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 0.5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CellTower,
                                    contentDescription = null,
                                    tint = carrierInk,
                                    modifier = Modifier.size(9.dp)
                                )
                                Text(
                                    text = stringResource(R.string.caller_source_carrier_id),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = carrierInk
                                )
                            }
                        }
                    } else {
                        val isUnsavedWithoutCnap = record.name == record.number || record.name == "Unknown" || record.name.isBlank() || record.name in listOf("-1", "-2", "-3")
                        if (isUnsavedWithoutCnap) {
                            val badgeLabel = if (record.numberPresentation == CallLog.Calls.PRESENTATION_RESTRICTED) {
                                stringResource(R.string.private_number)
                            } else {
                                stringResource(R.string.unknown)
                            }
                            Surface(
                                shape = AppShapes.Small,
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                            ) {
                                Text(
                                    text = badgeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 4.5.dp, vertical = 0.5.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = typeStr,
                        style = MaterialTheme.typography.bodySmall,
                        color = color,
                        fontWeight = FontWeight.Medium
                    )

                    if (record.callScreeningAppName.isNotBlank()) {
                        Text(
                            text = "• " + stringResource(R.string.screened_by_app, record.callScreeningAppName),
                            style = MaterialTheme.typography.bodySmall,
                            color = getBlockedCallColor()
                        )
                    } else if (durationText != null) {
                        Text(
                            text = "• $durationText",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (record.type != CallType.MISSED && record.type != CallType.REJECTED && record.type != CallType.BLOCKED) {
                        Text(
                            text = "• " + stringResource(R.string.no_answer),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            SquircleIconButton(
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
                    onDeleteClick()
                },
                modifier = Modifier.padding(end = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = stringResource(R.string.btn_delete),
                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}