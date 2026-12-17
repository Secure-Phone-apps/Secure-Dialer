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

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.ui.theme.AmoledCardBorderSubtle
import io.github.securephoneapps.securedialer.ui.theme.AmoledDragHandle
import io.github.securephoneapps.securedialer.ui.theme.AmoledOutlineVariant
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.LocalAmoledMode
import io.github.securephoneapps.securedialer.ui.theme.MotionTokens
import io.github.securephoneapps.securedialer.ui.theme.tactileScale
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.MultiSimManager
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import io.github.securephoneapps.securedialer.util.SimAccountInfo

@Composable
fun SimSelectDialog(
    context: Context,
    viewModel: DialerViewModel? = null,
    pendingCallNumber: String,
    onDismiss: () -> Unit,
    onSimSelected: (simLabel: String) -> Unit
) {
    val isAmoled = LocalAmoledMode.current
    val realSimList = remember(context) { MultiSimManager.getActiveSimAccounts(context) }

    // DUAL SIM FIX: Always provide slots for SIM 1 and SIM 2 so the user is never locked out
    val displaySimList = remember(realSimList) {
        if (realSimList.size >= 2) {
            realSimList.take(2)
        } else {
            val sim1 = realSimList.getOrNull(0) ?: SimAccountInfo(
                slotIndex = 0,
                subscriptionId = 1,
                displayName = "SIM 1",
                carrierName = "SIM 1",
                number = "",
                accountHandle = null
            )
            val sim2 = realSimList.getOrNull(1) ?: SimAccountInfo(
                slotIndex = 1,
                subscriptionId = 2,
                displayName = "SIM 2",
                carrierName = "SIM 2",
                number = "",
                accountHandle = null
            )
            listOf(sim1, sim2)
        }
    }

    val sheetVisibilityState = remember { MutableTransitionState(false) }.apply { targetState = true }
    val backdropAlpha by animateFloatAsState(
        targetValue = if (sheetVisibilityState.targetState) 0.5f else 0f,
        animationSpec = tween(durationMillis = MotionTokens.FADE_ENTER_MS),
        label = "sim_select_backdrop_alpha"
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = backdropAlpha))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    onDismiss()
                },
            contentAlignment = Alignment.BottomCenter
        ) {
            AnimatedVisibility(
                visibleState = sheetVisibilityState,
                enter = MotionTokens.sheetRevealEnter(),
                exit = MotionTokens.sheetRevealExit()
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 480.dp)
                        .navigationBarsPadding()
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                        .padding(16.dp)
                        .testTag("sim_select_sheet"),
                    shape = AppShapes.Dialog,
                    color = if (isAmoled) Color.Black else MaterialTheme.colorScheme.surface,
                    border = if (isAmoled) BorderStroke(1.dp, AmoledOutlineVariant) else null,
                    tonalElevation = if (isAmoled) 0.dp else 8.dp
                ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp, 4.dp)
                            .background(
                                color = if (isAmoled) AmoledDragHandle else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                shape = AppShapes.Small
                            )
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = stringResource(R.string.select_sim_card),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = stringResource(R.string.choose_sim_card, pendingCallNumber),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        displaySimList.forEachIndexed { index, sim ->
                            val customLabel = viewModel?.customSimLabels?.get(sim.subscriptionId)
                            val simPreferenceKey = customLabel?.takeIf { it.isNotBlank() } ?: "SIM ${sim.slotIndex + 1}"
                            val displaySimLabel = customLabel?.takeIf { it.isNotBlank() } ?: stringResource(R.string.label_sim_slot, sim.slotIndex + 1)
                            val cardInteractionSource = remember { MutableInteractionSource() }
                            val cardScale by MotionTokens.rememberTactilePressScale(
                                interactionSource = cardInteractionSource,
                                pressedScale = MotionTokens.ACTION_PRESS_SCALE,
                                label = "sim_card_${sim.slotIndex + 1}_scale"
                            )
                            Surface(
                                onClick = {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.DOUBLE_TICK)
                                    onSimSelected(simPreferenceKey)
                                },
                                interactionSource = cardInteractionSource,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 100.dp)
                                    .tactileScale(cardScale)
                                    .testTag("sim_card_${sim.slotIndex + 1}"),
                                color = if (index == 0) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.secondaryContainer
                                },
                                contentColor = if (index == 0) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                                shape = AppShapes.Keypad,
                                border = if (isAmoled) BorderStroke(1.dp, AmoledCardBorderSubtle) else null,
                                tonalElevation = if (isAmoled) 0.dp else 2.dp
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.SimCard,
                                        contentDescription = null,
                                        modifier = Modifier.size(24.dp),
                                        tint = if (index == 0) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.secondary
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = displaySimLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = sim.carrierName.ifEmpty { sim.displayName },
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    TextButton(
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            onDismiss()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        shape = AppShapes.Keypad
                    ) {
                        Text(
                            text = stringResource(R.string.btn_cancel),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            }
        }
    }
}