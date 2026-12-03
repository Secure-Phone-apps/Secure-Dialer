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

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.getAvatarShape
import com.example.ui.theme.*
import com.example.util.RichHapticEngine
import com.example.ui.theme.AppShapes

@Composable
fun InCallBottomBar(
    isIncoming: Boolean,
    onAnswer: () -> Unit,
    onHangUp: () -> Unit,
    onToggleQuickDeclineMenu: () -> Unit,
    avatarShapeType: String = "squircle",
    isDisconnecting: Boolean = false
) {
    val context = LocalContext.current
    val adaptive = LocalAdaptiveLayout.current
    val buttonShape = AppShapes.Keypad

    AnimatedContent(
        targetState = isIncoming,
        transitionSpec = {
            (fadeIn(tween(MotionTokens.FADE_ENTER_MS)) +
                scaleIn(initialScale = 0.92f, animationSpec = MotionTokens.expressivePopSpring()))
                .togetherWith(
                    fadeOut(tween(MotionTokens.FADE_EXIT_MS)) +
                        scaleOut(targetScale = 0.92f, animationSpec = MotionTokens.modalScaleSpring())
                )
        },
        label = "incall_bottom_bar_state"
    ) { incomingMode ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 440.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (incomingMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = if (adaptive.isTightVerticalSpace) 0.dp else 4.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    TextButton(
                        onClick = onToggleQuickDeclineMenu,
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = AppShapes.Button
                    ) {
                        Text(
                            text = stringResource(R.string.send_quick_response),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = if (adaptive.isVeryNarrowWidth) 12.dp else 24.dp,
                        vertical = if (adaptive.isTightVerticalSpace) 8.dp else 16.dp
                    ),
                horizontalArrangement = if (incomingMode) Arrangement.SpaceBetween else Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (incomingMode) {
                    val answerInteractionSource = remember { MutableInteractionSource() }
                    val isAnswerPressed by answerInteractionSource.collectIsPressedAsState()
                    val answerScale by animateFloatAsState(
                        targetValue = if (isAnswerPressed) MotionTokens.KEY_PRESS_SCALE else 1.0f,
                        animationSpec = MotionTokens.tactileKeySpring(),
                        label = "answer_button_scale"
                    )

                    Surface(
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                            onAnswer()
                        },
                        interactionSource = answerInteractionSource,
                        color = getCallGreenColor(),
                        contentColor = getOnCallGreenColor(),
                        shape = buttonShape,
                        modifier = Modifier
                            .size(width = 84.dp, height = 64.dp)
                            .scale(answerScale)
                            .testTag("answer_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Call,
                                contentDescription = stringResource(R.string.btn_answer),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }

                    HangUpActionCallButton(
                        onHangUp = onHangUp,
                        buttonShape = buttonShape,
                        labelResId = R.string.btn_decline,
                        isDisconnecting = isDisconnecting,
                        modifier = Modifier.size(width = 84.dp, height = 64.dp)
                    )
                } else {
                    HangUpActionCallButton(
                        onHangUp = onHangUp,
                        buttonShape = buttonShape,
                        labelResId = R.string.call_status_ended,
                        isDisconnecting = isDisconnecting,
                        modifier = Modifier.size(width = 84.dp, height = 64.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun HangUpActionCallButton(
    onHangUp: () -> Unit,
    buttonShape: Shape,
    labelResId: Int,
    isDisconnecting: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val hangUpInteractionSource = remember { MutableInteractionSource() }
    val isHangUpPressed by hangUpInteractionSource.collectIsPressedAsState()
    val targetScale = when {
        isHangUpPressed -> 0.90f
        isDisconnecting -> 0.94f
        else -> 1.0f
    }
    val hangUpScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = MotionTokens.tactileSurfaceSpring(),
        label = "hangup_button_scale"
    )
    val baseContainerColor = getDeclineRedColor()
    val containerColor by animateColorAsState(
        targetValue = if (isDisconnecting) baseContainerColor.copy(alpha = 0.6f) else baseContainerColor,
        animationSpec = MotionTokens.colorSpring(),
        label = "hangup_button_color"
    )

    Surface(
        onClick = {
            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
            onHangUp()
        },
        interactionSource = hangUpInteractionSource,
        color = containerColor,
        contentColor = getOnDeclineRedColor(),
        shape = buttonShape,
        modifier = modifier
            .scale(hangUpScale)
            .testTag("hangup_button")
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Default.CallEnd,
                contentDescription = stringResource(labelResId),
                modifier = Modifier.size(28.dp)
            )
        }
    }
}