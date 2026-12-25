/*
 * Copyright (C) 2026 Secure-Phone-apps
 * Pure Squircle Interactive Controls — Toggles, Radio Options, Checkboxes,
 * Icon Buttons, and Navigation Highlights.
 */

package io.github.securephoneapps.securedialer.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.MotionTokens
import io.github.securephoneapps.securedialer.ui.theme.SquircleShape

/**
 * Tactile Squircle Toggle Switch — replaces pill/circle M3 Switch while preserving
 * full Role.Switch semantics and 48dp minimum touch target accessibility.
 */
@Composable
fun SquircleSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    checkedThumbColor: Color = MaterialTheme.colorScheme.onPrimary,
    checkedTrackColor: Color = MaterialTheme.colorScheme.primary,
    uncheckedThumbColor: Color = MaterialTheme.colorScheme.outline,
    uncheckedTrackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    thumbContent: (@Composable () -> Unit)? = null
) {
    val trackShape = remember { SquircleShape(14.dp) }
    val thumbShape = AppShapes.FullSquircle

    val trackColor by animateColorAsState(
        targetValue = when {
            !enabled && checked -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
            !enabled -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f)
            checked -> checkedTrackColor
            else -> uncheckedTrackColor
        },
        animationSpec = MotionTokens.tactileColorSpring(),
        label = "squircle_switch_track"
    )
    val thumbColor by animateColorAsState(
        targetValue = when {
            !enabled && checked -> MaterialTheme.colorScheme.surface
            !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            checked -> checkedThumbColor
            else -> uncheckedThumbColor
        },
        animationSpec = MotionTokens.tactileColorSpring(),
        label = "squircle_switch_thumb"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
            checked -> Color.Transparent
            else -> MaterialTheme.colorScheme.outline
        },
        animationSpec = MotionTokens.tactileColorSpring(),
        label = "squircle_switch_border"
    )

    val thumbScale by animateFloatAsState(
        targetValue = if (checked) 1f else 0.75f,
        animationSpec = MotionTokens.tactileKeySpring(),
        label = "squircle_switch_thumb_scale"
    )
    val thumbOffsetX by animateDpAsState(
        targetValue = if (checked) 24.dp else 6.dp,
        animationSpec = MotionTokens.tactileDpSpring(),
        label = "squircle_switch_thumb_offset"
    )

    val interactionSource = remember { MutableInteractionSource() }
    val toggleModifier = if (onCheckedChange != null) {
        Modifier
            .clip(trackShape)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                onValueChange = onCheckedChange
            )
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .then(toggleModifier),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(52.dp)
                .height(32.dp)
                .clip(trackShape)
                .background(trackColor)
                .then(
                    if (!checked) {
                        Modifier.border(1.5.dp, borderColor, trackShape)
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(thumbOffsetX.roundToPx(), 0) }
                    .size(24.dp)
                    .graphicsLayer {
                        scaleX = thumbScale
                        scaleY = thumbScale
                    }
                    .clip(thumbShape)
                    .background(thumbColor),
                contentAlignment = Alignment.Center
            ) {
                if (thumbContent != null) {
                    CompositionLocalProvider(LocalContentColor provides trackColor) {
                        thumbContent()
                    }
                }
            }
        }
    }
}

/**
 * Pure Squircle Radio Option — replaces circular M3 RadioButton while keeping Role.RadioButton.
 */
@Composable
fun SquircleRadioButton(
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selectedColor: Color = MaterialTheme.colorScheme.primary,
    unselectedColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    val ringColor by animateColorAsState(
        targetValue = when {
            !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            selected -> selectedColor
            else -> unselectedColor
        },
        animationSpec = MotionTokens.tactileColorSpring(),
        label = "squircle_radio_ring"
    )
    val dotScale by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = MotionTokens.expressivePopSpring(),
        label = "squircle_radio_dot"
    )

    val interactionSource = remember { MutableInteractionSource() }
    val selectModifier = if (onClick != null) {
        Modifier.selectable(
            selected = selected,
            enabled = enabled,
            role = Role.RadioButton,
            interactionSource = interactionSource,
            indication = ripple(bounded = true),
            onClick = onClick
        )
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(48.dp)
            .clip(AppShapes.FullSquircle)
            .then(selectModifier),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(AppShapes.FullSquircle)
                .border(2.dp, ringColor, AppShapes.FullSquircle),
            contentAlignment = Alignment.Center
        ) {
            if (dotScale > 0.01f) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .graphicsLayer {
                            scaleX = dotScale
                            scaleY = dotScale
                        }
                        .clip(AppShapes.FullSquircle)
                        .background(ringColor)
                )
            }
        }
    }
}

/**
 * Pure Squircle Checkbox — replaces sharp 2dp M3 Checkbox while keeping Role.Checkbox.
 */
@Composable
fun SquircleCheckbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    checkedColor: Color = MaterialTheme.colorScheme.primary,
    checkmarkColor: Color = MaterialTheme.colorScheme.onPrimary,
    uncheckedColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    val boxShape = remember { SquircleShape(percent = 40) }
    val fillColor by animateColorAsState(
        targetValue = when {
            !enabled && checked -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            !enabled -> Color.Transparent
            checked -> checkedColor
            else -> Color.Transparent
        },
        animationSpec = MotionTokens.tactileColorSpring(),
        label = "squircle_checkbox_fill"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            checked -> checkedColor
            else -> uncheckedColor
        },
        animationSpec = MotionTokens.tactileColorSpring(),
        label = "squircle_checkbox_border"
    )

    val interactionSource = remember { MutableInteractionSource() }
    val toggleModifier = if (onCheckedChange != null) {
        Modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Checkbox,
            interactionSource = interactionSource,
            indication = ripple(bounded = true),
            onValueChange = onCheckedChange
        )
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(48.dp)
            .clip(AppShapes.FullSquircle)
            .then(toggleModifier),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(boxShape)
                .background(fillColor)
                .border(2.dp, borderColor, boxShape),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = checkmarkColor,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

/**
 * Squircle-clipped IconButton — replaces default M3 circular ripple halo with a pure Squircle highlight.
 */
@Composable
fun SquircleIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = Color.Transparent,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(AppShapes.FullSquircle)
            .background(if (enabled) containerColor else containerColor.copy(alpha = 0.38f))
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                onClick = onClick
            )
            .alpha(if (enabled) 1f else 0.38f),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            content()
        }
    }
}

/**
 * Bottom Navigation Item with Squircle active indicator highlight (no pill/circle indicator).
 */
@Composable
fun RowScope.SquircleNavigationBarItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    selectedIconColor: Color = MaterialTheme.colorScheme.primary,
    selectedTextColor: Color = MaterialTheme.colorScheme.primary,
    indicatorColor: Color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
    unselectedIconColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    unselectedTextColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    SquircleNavItemContent(
        selected = selected,
        onClick = onClick,
        icon = icon,
        label = label,
        indicatorMaxWidth = 64.dp,
        outerModifier = modifier.weight(1f).padding(horizontal = 4.dp, vertical = 6.dp),
        innerVerticalPadding = 4.dp,
        innerHorizontalPadding = 0.dp,
        selectedIconColor = selectedIconColor,
        selectedTextColor = selectedTextColor,
        indicatorColor = indicatorColor,
        unselectedIconColor = unselectedIconColor,
        unselectedTextColor = unselectedTextColor,
        animationLabel = "nav_bar_squircle_indicator"
    )
}

/**
 * Tablet/Foldable Navigation Rail Item with Squircle active indicator highlight.
 */
@Composable
fun SquircleNavigationRailItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    selectedIconColor: Color = MaterialTheme.colorScheme.primary,
    selectedTextColor: Color = MaterialTheme.colorScheme.primary,
    indicatorColor: Color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
    unselectedIconColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    unselectedTextColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    SquircleNavItemContent(
        selected = selected,
        onClick = onClick,
        icon = icon,
        label = label,
        indicatorMaxWidth = 56.dp,
        outerModifier = modifier.padding(horizontal = 6.dp, vertical = 4.dp),
        innerVerticalPadding = 6.dp,
        innerHorizontalPadding = 6.dp,
        selectedIconColor = selectedIconColor,
        selectedTextColor = selectedTextColor,
        indicatorColor = indicatorColor,
        unselectedIconColor = unselectedIconColor,
        unselectedTextColor = unselectedTextColor,
        animationLabel = "nav_rail_squircle_indicator"
    )
}

@Composable
private fun SquircleNavItemContent(
    selected: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    label: @Composable () -> Unit,
    indicatorMaxWidth: Dp,
    outerModifier: Modifier,
    innerVerticalPadding: Dp,
    innerHorizontalPadding: Dp,
    selectedIconColor: Color,
    selectedTextColor: Color,
    indicatorColor: Color,
    unselectedIconColor: Color,
    unselectedTextColor: Color,
    animationLabel: String
) {
    val indicatorScale by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = MotionTokens.tactileKeySpring(),
        label = animationLabel
    )
    val interactionSource = remember { MutableInteractionSource() }

    Column(
        modifier = outerModifier
            .minimumInteractiveComponentSize()
            .clip(AppShapes.Button)
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.Tab,
                interactionSource = interactionSource,
                indication = ripple(bounded = true)
            )
            .padding(horizontal = innerHorizontalPadding, vertical = innerVerticalPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .width(indicatorMaxWidth)
                .height(32.dp),
            contentAlignment = Alignment.Center
        ) {
            if (indicatorScale > 0.01f) {
                Box(
                    modifier = Modifier
                        .width(indicatorMaxWidth)
                        .height(32.dp)
                        .graphicsLayer {
                            scaleX = indicatorScale
                            scaleY = 0.85f + (0.15f * indicatorScale)
                            alpha = indicatorScale.coerceIn(0f, 1f)
                        }
                        .clip(AppShapes.Chip)
                        .background(indicatorColor)
                )
            }
            CompositionLocalProvider(
                LocalContentColor provides if (selected) selectedIconColor else unselectedIconColor
            ) {
                icon()
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        CompositionLocalProvider(
            LocalContentColor provides if (selected) selectedTextColor else unselectedTextColor
        ) {
            label()
        }
    }
}
