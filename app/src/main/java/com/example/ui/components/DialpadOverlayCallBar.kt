/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.AppShapes
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.getCallGreenColor
import com.example.ui.theme.getOnCallGreenColor
import com.example.ui.viewmodel.DialerViewModel
import com.example.util.MultiSimManager
import com.example.util.RichHapticEngine

@Composable
internal fun DialpadOverlayCallBar(
    inputValue: String,
    overlayCallButtonHeight: Dp,
    viewModel: DialerViewModel?,
    onCallClick: (String) -> Unit,
    onCallWithSim: ((String, String) -> Unit)?
) {
    val context = LocalContext.current
    val activeSims = remember(context) { MultiSimManager.getActiveSimAccounts(context) }
    val preferredSim = viewModel?.preferredSim?.value ?: "Ask"
    val isDualSim = (preferredSim == "Ask" || activeSims.size > 1) &&
        (activeSims.size >= 2 || MultiSimManager.getPhysicalSimCount(context) >= 2)

    val sim1 = activeSims.getOrNull(0)
    val sim2 = activeSims.getOrNull(1)
    val sim1Label = sim1?.displayName?.takeIf { it.isNotBlank() && !it.startsWith("SIM", ignoreCase = true) }
        ?: sim1?.carrierName?.takeIf { it.isNotBlank() && !it.equals("Carrier", ignoreCase = true) && !it.equals("Mobile Network", ignoreCase = true) }
        ?: "SIM 1"
    val sim2Label = sim2?.displayName?.takeIf { it.isNotBlank() && !it.startsWith("SIM", ignoreCase = true) }
        ?: sim2?.carrierName?.takeIf { it.isNotBlank() && !it.equals("Carrier", ignoreCase = true) && !it.equals("Mobile Network", ignoreCase = true) }
        ?: "SIM 2"

    if (isDualSim) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val call1InteractionSource = remember { MutableInteractionSource() }
            val isCall1Pressed by call1InteractionSource.collectIsPressedAsState()
            val call1Scale by animateFloatAsState(
                targetValue = if (isCall1Pressed) MotionTokens.KEY_PRESS_SCALE else 1.0f,
                animationSpec = MotionTokens.tactileKeySpring(),
                label = "overlay_call_sim1_scale"
            )

            Surface(
                onClick = {
                    if (viewModel?.vibrateOnClickEnabled?.value != false) {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.DOUBLE_TICK)
                    }
                    if (onCallWithSim != null) onCallWithSim(inputValue, "SIM 1") else onCallClick(inputValue)
                },
                shape = AppShapes.Keypad,
                color = getCallGreenColor(),
                contentColor = getOnCallGreenColor(),
                interactionSource = call1InteractionSource,
                modifier = Modifier
                    .weight(1f)
                    .height(overlayCallButtonHeight)
                    .scale(call1Scale)
                    .testTag("dialpad_call_sim1_button")
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(24.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = sim1Label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            val call2InteractionSource = remember { MutableInteractionSource() }
            val isCall2Pressed by call2InteractionSource.collectIsPressedAsState()
            val call2Scale by animateFloatAsState(
                targetValue = if (isCall2Pressed) MotionTokens.KEY_PRESS_SCALE else 1.0f,
                animationSpec = MotionTokens.tactileKeySpring(),
                label = "overlay_call_sim2_scale"
            )

            Surface(
                onClick = {
                    if (viewModel?.vibrateOnClickEnabled?.value != false) {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.DOUBLE_TICK)
                    }
                    if (onCallWithSim != null) onCallWithSim(inputValue, "SIM 2") else onCallClick(inputValue)
                },
                shape = AppShapes.Keypad,
                color = getCallGreenColor().copy(alpha = 0.88f),
                contentColor = getOnCallGreenColor(),
                interactionSource = call2InteractionSource,
                modifier = Modifier
                    .weight(1f)
                    .height(overlayCallButtonHeight)
                    .scale(call2Scale)
                    .testTag("dialpad_call_sim2_button")
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(24.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = sim2Label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    } else {
        val callInteractionSource = remember { MutableInteractionSource() }
        val isCallPressed by callInteractionSource.collectIsPressedAsState()
        val callScale by animateFloatAsState(
            targetValue = if (isCallPressed) MotionTokens.KEY_PRESS_SCALE else 1.0f,
            animationSpec = MotionTokens.tactileKeySpring(),
            label = "overlay_call_button_scale"
        )

        Surface(
            onClick = {
                if (viewModel?.vibrateOnClickEnabled?.value != false) {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                }
                onCallClick(inputValue)
            },
            shape = AppShapes.Keypad,
            color = getCallGreenColor(),
            contentColor = getOnCallGreenColor(),
            interactionSource = callInteractionSource,
            modifier = Modifier
                .fillMaxWidth()
                .height(overlayCallButtonHeight)
                .scale(callScale)
                .testTag("dialpad_call_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Call, contentDescription = stringResource(R.string.action_call), modifier = Modifier.size(28.dp))
            }
        }
    }
}
