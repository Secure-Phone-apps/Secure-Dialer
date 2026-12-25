/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.MotionTokens
import io.github.securephoneapps.securedialer.ui.theme.getCallGreenColor
import io.github.securephoneapps.securedialer.ui.theme.getOnCallGreenColor
import io.github.securephoneapps.securedialer.ui.theme.tactileScale
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.MultiSimManager
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import io.github.securephoneapps.securedialer.util.SimAccountInfo

private fun resolveSimDisplayLabel(sim: SimAccountInfo?, fallback: String): String =
    sim?.displayName?.takeIf { it.isNotBlank() && !it.startsWith("SIM", ignoreCase = true) }
        ?: sim?.carrierName?.takeIf {
            it.isNotBlank() &&
                !it.equals("Carrier", ignoreCase = true) &&
                !it.equals("Mobile Network", ignoreCase = true)
        }
        ?: fallback

@Composable
private fun DualSimCallButton(
    label: String,
    simSlotKey: String,
    buttonHeight: Dp,
    containerColor: Color,
    tagName: String,
    scaleLabel: String,
    vibrateEnabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    val scale by MotionTokens.rememberTactilePressScale(
        interactionSource = interactionSource,
        pressedScale = MotionTokens.KEY_PRESS_SCALE,
        label = scaleLabel
    )

    Surface(
        onClick = {
            if (vibrateEnabled) {
                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.DOUBLE_TICK)
            }
            onClick()
        },
        shape = AppShapes.Keypad,
        color = containerColor,
        contentColor = getOnCallGreenColor(),
        interactionSource = interactionSource,
        modifier = modifier
            .height(buttonHeight)
            .tactileScale(scale)
            .testTag(tagName)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(Icons.Default.Call, contentDescription = simSlotKey, modifier = Modifier.size(24.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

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
    val vibrateEnabled = viewModel?.vibrateOnClickEnabled?.value != false
    val callGreen = getCallGreenColor()

    if (isDualSim) {
        val sim1Label = resolveSimDisplayLabel(activeSims.getOrNull(0), "SIM 1")
        val sim2Label = resolveSimDisplayLabel(activeSims.getOrNull(1), "SIM 2")

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DualSimCallButton(
                label = sim1Label,
                simSlotKey = "SIM 1",
                buttonHeight = overlayCallButtonHeight,
                containerColor = callGreen,
                tagName = "dialpad_call_sim1_button",
                scaleLabel = "overlay_call_sim1_scale",
                vibrateEnabled = vibrateEnabled,
                onClick = { if (onCallWithSim != null) onCallWithSim(inputValue, "SIM 1") else onCallClick(inputValue) },
                modifier = Modifier.weight(1f)
            )

            DualSimCallButton(
                label = sim2Label,
                simSlotKey = "SIM 2",
                buttonHeight = overlayCallButtonHeight,
                containerColor = callGreen.copy(alpha = 0.88f),
                tagName = "dialpad_call_sim2_button",
                scaleLabel = "overlay_call_sim2_scale",
                vibrateEnabled = vibrateEnabled,
                onClick = { if (onCallWithSim != null) onCallWithSim(inputValue, "SIM 2") else onCallClick(inputValue) },
                modifier = Modifier.weight(1f)
            )
        }
    } else {
        val callInteractionSource = remember { MutableInteractionSource() }
        val callScale by MotionTokens.rememberTactilePressScale(
            interactionSource = callInteractionSource,
            pressedScale = MotionTokens.KEY_PRESS_SCALE,
            label = "overlay_call_button_scale"
        )

        Surface(
            onClick = {
                if (vibrateEnabled) {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                }
                onCallClick(inputValue)
            },
            shape = AppShapes.Keypad,
            color = callGreen,
            contentColor = getOnCallGreenColor(),
            interactionSource = callInteractionSource,
            modifier = Modifier
                .fillMaxWidth()
                .height(overlayCallButtonHeight)
                .tactileScale(callScale)
                .testTag("dialpad_call_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Call, contentDescription = stringResource(R.string.action_call), modifier = Modifier.size(28.dp))
            }
        }
    }
}
