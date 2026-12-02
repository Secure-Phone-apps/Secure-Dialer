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
    return if (isDark) Color(0xFFFF6B6B) else Color(0xFFD32F2F)
}

@Composable
fun getCallGreenColor(): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) Color(0xFF34D399) else Color(0xFF047857)
}

@Composable
fun getOnCallGreenColor(): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) Color(0xFF003822) else Color(0xFFFFFFFF)
}

@Composable
fun getWhatsAppAccentColor(): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) Color(0xFF34D399) else Color(0xFF067A37)
}

@Composable
fun getDeclineRedColor(): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) Color(0xFFF43F5E) else Color(0xFFBE123C)
}

@Composable
fun getOnDeclineRedColor(): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) Color(0xFF4C0519) else Color(0xFFFFFFFF)
}

@Composable
fun getDialedCallColor(): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) Color(0xFFB0BEC5) else Color(0xFF455A64)
}

@Composable
fun getReceivedCallColor(): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) Color(0xFF4CAF50) else Color(0xFF2E7D32)
}

@Composable
fun getBlockedCallColor(): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) Color(0xFFFFB74D) else Color(0xFFC2410C)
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
            background = Color(0xFF000000),
            surface = Color(0xFF000000),
            surfaceVariant = Color(0xFF141416),
            surfaceTint = Color.Transparent,
            outline = Color(0xFF2E2E2E),
            outlineVariant = Color(0xFF1C1C1C),
            surfaceContainerLowest = Color(0xFF000000),
            surfaceContainerLow = Color(0xFF000000),
            surfaceContainer = Color(0xFF08080A),
            surfaceContainerHigh = Color(0xFF101012),
            surfaceContainerHighest = Color(0xFF18181A),
            onBackground = Color(0xFFFFFFFF),
            onSurface = Color(0xFFFFFFFF),
            onSurfaceVariant = Color(0xFFD4D4D8)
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