/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.theme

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

val LocalM3Expressive = staticCompositionLocalOf { true }
val LocalAmoledMode = staticCompositionLocalOf { false }
val LocalIsDarkTheme = staticCompositionLocalOf { false }

@Composable
fun getMissedCallColor(): Color {
    val isDark = LocalIsDarkTheme.current
    return if (isDark) MissedCallDark else MissedCallLight
}

@Composable
fun getCallGreenColor(): Color {
    val isDark = LocalIsDarkTheme.current
    return if (isDark) CallGreenDark else CallGreenLight
}

@Composable
fun getOnCallGreenColor(): Color {
    val isDark = LocalIsDarkTheme.current
    return if (isDark) OnCallGreenDark else White
}

@Composable
fun getWhatsAppAccentColor(): Color {
    val isDark = LocalIsDarkTheme.current
    return if (isDark) CallGreenDark else WhatsAppAccentLight
}

@Composable
fun getDeclineRedColor(): Color {
    val isDark = LocalIsDarkTheme.current
    return if (isDark) DeclineRedDark else DeclineRedLight
}

@Composable
fun getOnDeclineRedColor(): Color {
    val isDark = LocalIsDarkTheme.current
    return if (isDark) OnDeclineRedDark else White
}

@Composable
fun getDialedCallColor(): Color {
    val isDark = LocalIsDarkTheme.current
    return if (isDark) DialedCallDark else DialedCallLight
}

@Composable
fun getReceivedCallColor(): Color {
    val isDark = LocalIsDarkTheme.current
    return if (isDark) ReceivedCallDark else ReceivedCallLight
}

@Composable
fun getBlockedCallColor(): Color {
    val isDark = LocalIsDarkTheme.current
    return if (isDark) BlockedCallDark else BlockedCallLight
}

@Composable
fun getRejectedCallColor(): Color {
    val isDark = LocalIsDarkTheme.current
    return if (isDark) RejectedCallDark else RejectedCallLight
}

@Composable
fun MyApplicationTheme(
    themeMode: io.github.securephoneapps.securedialer.model.ThemeMode = io.github.securephoneapps.securedialer.model.ThemeMode.SYSTEM,
    darkTheme: Boolean = when (themeMode) {
        io.github.securephoneapps.securedialer.model.ThemeMode.SYSTEM -> isSystemInDarkTheme()
        io.github.securephoneapps.securedialer.model.ThemeMode.LIGHT -> false
        io.github.securephoneapps.securedialer.model.ThemeMode.DARK -> true
    },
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

    val isDark = effectiveAmoled || darkTheme || colorScheme.background.luminance() < 0.5f

    CompositionLocalProvider(
        LocalM3Expressive provides isM3Expressive,
        LocalAmoledMode provides effectiveAmoled,
        LocalIsDarkTheme provides isDark,
        LocalUnifiedShapes provides DefaultUnifiedShapes
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            shapes = UnifiedSquircleMaterialShapes,
            typography = if (isM3Expressive) ExpressiveTypography else Typography,
            content = content
        )
    }
}