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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.securephoneapps.securedialer.CallManager
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.DynamicIslandActionSurface
import io.github.securephoneapps.securedialer.ui.theme.DynamicIslandCyan
import io.github.securephoneapps.securedialer.ui.theme.DynamicIslandDeclineRed
import io.github.securephoneapps.securedialer.ui.theme.DynamicIslandGreen
import io.github.securephoneapps.securedialer.ui.theme.DynamicIslandSurface
import io.github.securephoneapps.securedialer.ui.theme.MotionTokens
import io.github.securephoneapps.securedialer.ui.theme.tactileScale
import io.github.securephoneapps.securedialer.util.RichHapticEngine

@Composable
fun EqualizerBars(isSpeakerOn: Boolean) {
    val infiniteTransition = rememberInfiniteTransition(label = "DynamicIslandEqualizer")
    val bar1Scale = infiniteTransition.animateFloat(
        initialValue = 4f / 14f,
        targetValue = 13f / 14f,
        animationSpec = infiniteRepeatable(animation = tween(400, easing = LinearEasing), repeatMode = RepeatMode.Reverse),
        label = "bar1"
    )
    val bar2Scale = infiniteTransition.animateFloat(
        initialValue = 11f / 14f,
        targetValue = 5f / 14f,
        animationSpec = infiniteRepeatable(animation = tween(350, easing = LinearEasing), repeatMode = RepeatMode.Reverse),
        label = "bar2"
    )
    val bar3Scale = infiniteTransition.animateFloat(
        initialValue = 5f / 14f,
        targetValue = 14f / 14f,
        animationSpec = infiniteRepeatable(animation = tween(480, easing = LinearEasing), repeatMode = RepeatMode.Reverse),
        label = "bar3"
    )

    val barColor = if (isSpeakerOn) DynamicIslandCyan else DynamicIslandGreen
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.height(14.dp)
    ) {
        Box(
            modifier = Modifier
                .width(2.5.dp)
                .height(14.dp)
                .graphicsLayer { scaleY = bar1Scale.value }
                .background(barColor, AppShapes.Small)
        )
        Box(
            modifier = Modifier
                .width(2.5.dp)
                .height(14.dp)
                .graphicsLayer { scaleY = bar2Scale.value }
                .background(barColor, AppShapes.Small)
        )
        Box(
            modifier = Modifier
                .width(2.5.dp)
                .height(14.dp)
                .graphicsLayer { scaleY = bar3Scale.value }
                .background(barColor, AppShapes.Small)
        )
    }
}

@Composable
internal fun DynamicIslandMinimizedDot(
    dotTint: Color,
    isConference: Boolean,
    isSpeakerOn: Boolean,
    isMuted: Boolean,
    onRestore: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(AppShapes.FullSquircle)
            .clickable(onClick = onRestore)
            .testTag("dynamic_island_minimized_dot"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = AppShapes.FullSquircle,
            color = DynamicIslandSurface,
            contentColor = Color.White,
            border = BorderStroke(1.5.dp, dotTint),
            shadowElevation = 8.dp,
            modifier = Modifier.size(32.dp)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Icon(
                    imageVector = when {
                        isConference -> Icons.Default.Groups
                        isSpeakerOn -> Icons.AutoMirrored.Filled.VolumeUp
                        isMuted -> Icons.Default.MicOff
                        else -> Icons.Default.Call
                    },
                    contentDescription = stringResource(R.string.desc_restore_call_pill),
                    tint = dotTint,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
fun DynamicIslandActionButton(
    icon: ImageVector,
    label: String,
    isActive: Boolean,
    activeColor: Color,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val scale by MotionTokens.rememberTactilePressScale(
        interactionSource = interactionSource,
        pressedScale = MotionTokens.KEY_PRESS_SCALE,
        label = "dynamic_island_action_scale"
    )
    val containerColor by animateColorAsState(
        targetValue = if (isActive) activeColor else DynamicIslandActionSurface,
        animationSpec = MotionTokens.colorSpring(),
        label = "dynamic_island_action_bg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (isActive) Color.Black else Color.White,
        animationSpec = MotionTokens.colorSpring(),
        label = "dynamic_island_action_fg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isActive) activeColor.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.14f),
        animationSpec = MotionTokens.colorSpring(),
        label = "dynamic_island_action_border"
    )
    val labelColor by animateColorAsState(
        targetValue = if (isActive) activeColor else Color.White.copy(alpha = 0.78f),
        animationSpec = MotionTokens.colorSpring(),
        label = "dynamic_island_action_label"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Surface(
            shape = AppShapes.Keypad,
            color = containerColor,
            contentColor = contentColor,
            border = BorderStroke(1.dp, borderColor),
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(48.dp)
                .tactileScale(scale)
                .clip(AppShapes.Keypad)
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(color = contentColor)
                ) { onClick() }
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    modifier = Modifier.size(20.dp),
                    tint = contentColor
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            color = labelColor
        )
    }
}

@Composable
internal fun DynamicIslandRingingControlsRow(
    context: Context,
    onExpandToFullScreen: () -> Unit,
    onHangUp: () -> Unit,
    onAnswer: (() -> Unit)?
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        DynamicIslandRingingCircleButton(
            icon = Icons.Default.CallEnd,
            label = stringResource(R.string.btn_decline),
            containerColor = DynamicIslandDeclineRed,
            borderColor = Color.White.copy(alpha = 0.25f),
            iconSize = 26.dp,
            onClick = {
                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
                onHangUp()
            }
        )

        DynamicIslandRingingCircleButton(
            icon = Icons.Default.OpenInFull,
            label = stringResource(R.string.dynamic_island_full_screen),
            containerColor = Color.White.copy(alpha = 0.16f),
            borderColor = Color.White.copy(alpha = 0.24f),
            iconSize = 24.dp,
            onClick = {
                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                onExpandToFullScreen()
            }
        )

        DynamicIslandRingingCircleButton(
            icon = Icons.Default.Call,
            label = stringResource(R.string.btn_answer),
            containerColor = DynamicIslandGreen,
            borderColor = Color.White.copy(alpha = 0.28f),
            iconSize = 26.dp,
            onClick = {
                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                (onAnswer ?: { CallManager.answer() }).invoke()
            }
        )
    }
}

@Composable
private fun DynamicIslandRingingCircleButton(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    borderColor: Color,
    iconSize: Dp,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val scale by MotionTokens.rememberTactilePressScale(
        interactionSource = interactionSource,
        pressedScale = MotionTokens.ACTION_PRESS_SCALE,
        label = "dynamic_island_ringing_scale"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Surface(
            shape = AppShapes.FullSquircle,
            color = containerColor,
            contentColor = Color.White,
            border = BorderStroke(1.dp, borderColor),
            modifier = Modifier
                .size(56.dp)
                .tactileScale(scale)
                .clip(AppShapes.FullSquircle)
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(color = Color.White)
                ) { onClick() }
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = Color.White,
                    modifier = Modifier.size(iconSize)
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.85f)
        )
    }
}

@Composable
internal fun DynamicIslandPillQuickButton(
    icon: ImageVector,
    contentDescription: String,
    containerColor: Color,
    iconTint: Color,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val scale by MotionTokens.rememberTactilePressScale(
        interactionSource = interactionSource,
        pressedScale = MotionTokens.ACTION_PRESS_SCALE,
        label = "dynamic_island_pill_quick_scale"
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .tactileScale(scale)
            .clip(AppShapes.FullSquircle)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = iconTint),
                onClick = onClick
            )
    ) {
        Surface(
            shape = AppShapes.FullSquircle,
            color = containerColor,
            modifier = Modifier.size(34.dp)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = iconTint,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
