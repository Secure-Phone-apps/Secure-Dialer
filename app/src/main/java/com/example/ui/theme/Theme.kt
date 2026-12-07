/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext

val UnifiedSquircleMaterialShapes = Shapes(
    extraSmall = AppShapes.Small,
    small = AppShapes.Chip,
    medium = AppShapes.Card,
    large = AppShapes.Dialog,
    extraLarge = AppShapes.Dialog
)

val ExpressiveShapes = UnifiedSquircleMaterialShapes
val StandardShapes = UnifiedSquircleMaterialShapes

@Composable
fun getMissedCallColor(): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) MissedCallDark else MissedCallLight
}

@Composable
fun getCallGreenColor(): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) CallGreenDark else CallGreenLight
}

@Composable
fun getOnCallGreenColor(): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) OnCallGreenDark else White
}

@Composable
fun getWhatsAppAccentColor(): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) CallGreenDark else WhatsAppAccentLight
}

@Composable
fun getDeclineRedColor(): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) DeclineRedDark else DeclineRedLight
}

@Composable
fun getOnDeclineRedColor(): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) OnDeclineRedDark else White
}

@Composable
fun getDialedCallColor(): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) DialedCallDark else DialedCallLight
}

@Composable
fun getReceivedCallColor(): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) ReceivedCallDark else ReceivedCallLight
}

@Composable
fun getBlockedCallColor(): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) BlockedCallDark else BlockedCallLight
}

val LocalM3Expressive = staticCompositionLocalOf { true }
val LocalAmoledMode = staticCompositionLocalOf { false }

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    themeColor: String = "expressive_lime",
    customColorHex: String = "#68A500",
    isAmoledMode: Boolean = false,
    isM3Expressive: Boolean = true,
    content: @Composable () -> Unit,
) {
    var colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        else -> getColorSchemeForTheme(themeColor, darkTheme, customColorHex)
    }

    if (isM3Expressive) {
        colorScheme = getExpressiveColorScheme(colorScheme, darkTheme)
    }

    val effectiveAmoled = darkTheme && isAmoledMode
    if (effectiveAmoled) {
        colorScheme = colorScheme.copy(
            background = Black,
            surface = Black,
            surfaceVariant = AmoledSurfaceVariant,
            surfaceTint = Color.Transparent,
            outline = AmoledOutline,
            outlineVariant = AmoledOutlineVariant,
            surfaceContainerLowest = Black,
            surfaceContainerLow = Black,
            surfaceContainer = AmoledSurfaceContainer,
            surfaceContainerHigh = AmoledSurfaceContainerHigh,
            surfaceContainerHighest = AmoledSurfaceContainerHighest,
            onBackground = White,
            onSurface = White,
            onSurfaceVariant = AmoledOnSurfaceVariant
        )
    }

    CompositionLocalProvider(
        LocalM3Expressive provides isM3Expressive,
        LocalAmoledMode provides effectiveAmoled,
        LocalUnifiedShapes provides calculateUnifiedShapes(ShapeStyle.SQUIRCLE)
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            shapes = UnifiedSquircleMaterialShapes,
            typography = if (isM3Expressive) ExpressiveTypography else Typography,
            content = content
        )
    }
}