/*
 * Copyright (C) 2026 Secure-Phone-apps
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

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.securephoneapps.securedialer.ui.theme.AmoledOnSurfaceVariant
import io.github.securephoneapps.securedialer.ui.theme.AmoledSurfaceElevated
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.LocalAmoledMode
import io.github.securephoneapps.securedialer.ui.theme.LocalM3Expressive
import io.github.securephoneapps.securedialer.ui.theme.MotionTokens
import io.github.securephoneapps.securedialer.ui.theme.tactileScale
import io.github.securephoneapps.securedialer.util.RichHapticEngine

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun InCallButton(
    icon: ImageVector,
    label: String,
    isActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = AppShapes.Keypad,
    onLongClick: (() -> Unit)? = null,
    trailingIcon: ImageVector? = null,
    showBadgeDot: Boolean = false
) {
    val context = LocalContext.current
    val isExpressive = LocalM3Expressive.current
    val isAmoled = LocalAmoledMode.current

    val btnColor = when {
        isActive -> MaterialTheme.colorScheme.primaryContainer
        isAmoled -> AmoledSurfaceElevated
        isExpressive -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.15f)
        else -> MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp)
    }

    val contentColor = when {
        isActive -> MaterialTheme.colorScheme.onPrimaryContainer
        isAmoled -> AmoledOnSurfaceVariant
        isExpressive -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val interactionSource = remember { MutableInteractionSource() }
    val scale = MotionTokens.rememberTactilePressScale(
        interactionSource = interactionSource,
        pressedScale = MotionTokens.KEY_PRESS_SCALE,
        label = "incall_button_scale"
    )

    Surface(
        modifier = modifier
            .tactileScale(scale)
            .clip(shape)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = ripple(),
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    onClick()
                },
                onLongClick = onLongClick?.let { longAction ->
                    {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.HEAVY_CLICK)
                        longAction()
                    }
                }
            ),
        shape = shape,
        color = btnColor,
        contentColor = contentColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
        val iconSize = if (fontScale >= 1.35f) 20.dp else 24.dp
        val labelFontSize = if (fontScale >= 1.35f) 10.sp else 11.sp
        val labelLineHeight = if (fontScale >= 1.35f) 12.sp else 14.sp
        val spacing = if (fontScale >= 1.35f) 2.dp else 4.dp

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 2.dp, vertical = 2.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    modifier = Modifier.size(iconSize)
                )
                if (trailingIcon != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .offset(x = 10.dp, y = 4.dp)
                    ) {
                        Icon(
                            imageVector = trailingIcon,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = contentColor
                        )
                    }
                }
                if (showBadgeDot) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 8.dp, y = (-2).dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(
                                if (isActive) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.primary
                            )
                    )
                }
            }
            Spacer(modifier = Modifier.height(spacing))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = labelFontSize,
                        lineHeight = labelLineHeight
                    ),
                    textAlign = TextAlign.Center,
                    color = contentColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}