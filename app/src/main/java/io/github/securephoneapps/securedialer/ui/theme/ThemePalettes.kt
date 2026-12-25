/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.core.graphics.toColorInt

fun parseHexColor(hex: String, fallback: Color = Color(0xFF68A500)): Color {
    return try {
        val clean = hex.removePrefix("#").trim()
        val colorInt = when (clean.length) {
            6 -> "#FF$clean".toColorInt()
            8 -> "#$clean".toColorInt()
            else -> return fallback
        }
        Color(colorInt)
    } catch (_: Exception) {
        fallback
    }
}

fun compositeOver(foreground: Color, background: Color): Color {
    val a = foreground.alpha
    return Color(
        red = foreground.red * a + background.red * (1f - a),
        green = foreground.green * a + background.green * (1f - a),
        blue = foreground.blue * a + background.blue * (1f - a),
        alpha = 1f
    )
}

fun contrastRatio(foreground: Color, background: Color): Float {
    val opaqueBg = if (background.alpha < 1f) compositeOver(background, Color.Black) else background
    val opaqueFg = if (foreground.alpha < 1f) compositeOver(foreground, opaqueBg) else foreground
    val l1 = maxOf(opaqueFg.luminance(), opaqueBg.luminance())
    val l2 = minOf(opaqueFg.luminance(), opaqueBg.luminance())
    return (l1 + 0.05f) / (l2 + 0.05f)
}

fun ensureWcagOnColor(background: Color, fallbackDark: Color = Color(0xFF090D16), fallbackLight: Color = Color.White): Color {
    val darkRatio = contrastRatio(fallbackDark, background)
    val lightRatio = contrastRatio(fallbackLight, background)
    return when {
        darkRatio >= lightRatio && darkRatio >= 4.5f -> fallbackDark
        lightRatio >= darkRatio && lightRatio >= 4.5f -> fallbackLight
        contrastRatio(Color.Black, background) >= lightRatio -> Color.Black
        else -> fallbackLight
    }
}

fun checkContrast(foreground: Color, background: Color): Color {
    return if (contrastRatio(foreground, background) >= 4.5f) foreground else ensureWcagOnColor(background)
}

fun getCustomSeedColorScheme(hex: String, darkTheme: Boolean): ColorScheme {
    val seed = parseHexColor(hex)
    val baseBg = if (darkTheme) Color(0xFF000000) else Color(0xFFFFFFFF)
    val onSeed = ensureWcagOnColor(seed)

    val pCont = if (darkTheme) seed.copy(alpha = 0.35f) else seed.copy(alpha = 0.20f)
    val sCont = if (darkTheme) seed.copy(alpha = 0.25f) else seed.copy(alpha = 0.15f)
    val tCont = if (darkTheme) seed.copy(alpha = 0.30f) else seed.copy(alpha = 0.18f)

    val onPCont = ensureWcagOnColor(compositeOver(pCont, baseBg))
    val onSCont = ensureWcagOnColor(compositeOver(sCont, baseBg))
    val onTCont = ensureWcagOnColor(compositeOver(tCont, baseBg))

    return if (darkTheme) {
        val bg = Color(0xFF000000)
        val surf = Color(0xFF0C0D0E)
        val surfVar = seed.copy(alpha = 0.18f)
        val onSurf = Color(0xFFF1F5F9)
        val onBg = checkContrast(onSurf, bg)
        val onSurfVar = checkContrast(Color(0xFFCBD5E1), compositeOver(surfVar, baseBg))
        darkColorScheme(
            primary = seed,
            onPrimary = onSeed,
            primaryContainer = pCont,
            onPrimaryContainer = onPCont,
            secondary = seed.copy(alpha = 0.85f),
            onSecondary = onSeed,
            secondaryContainer = sCont,
            onSecondaryContainer = onSCont,
            tertiary = seed.copy(alpha = 0.90f),
            onTertiary = onSeed,
            tertiaryContainer = tCont,
            onTertiaryContainer = onTCont,
            background = bg,
            onBackground = onBg,
            surface = surf,
            surfaceVariant = surfVar,
            onSurface = onSurf,
            onSurfaceVariant = onSurfVar,
            outline = seed.copy(alpha = 0.60f)
        )
    } else {
        val bg = Color(0xFFFFFFFF)
        val surf = Color(0xFFFAFAFA)
        val surfVar = seed.copy(alpha = 0.12f)
        val onSurf = Color(0xFF0F172A)
        val onBg = checkContrast(onSurf, bg)
        val onSurfVar = checkContrast(Color(0xFF475569), compositeOver(surfVar, baseBg))
        lightColorScheme(
            primary = seed,
            onPrimary = onSeed,
            primaryContainer = pCont,
            onPrimaryContainer = onPCont,
            secondary = seed,
            onSecondary = onSeed,
            secondaryContainer = sCont,
            onSecondaryContainer = onSCont,
            tertiary = seed,
            onTertiary = onSeed,
            tertiaryContainer = tCont,
            onTertiaryContainer = onTCont,
            background = bg,
            onBackground = onBg,
            surface = surf,
            surfaceVariant = surfVar,
            onSurface = onSurf,
            onSurfaceVariant = onSurfVar,
            outline = seed.copy(alpha = 0.50f)
        )
    }
}

fun getExpressiveColorScheme(colorScheme: ColorScheme, darkTheme: Boolean): ColorScheme {
    val baseBg = if (darkTheme) Color(0xFF000000) else Color(0xFFFFFFFF)
    val pCont = if (darkTheme) colorScheme.primary.copy(alpha = 0.35f) else colorScheme.primary.copy(alpha = 0.22f)
    val sCont = if (darkTheme) colorScheme.secondary.copy(alpha = 0.30f) else colorScheme.secondary.copy(alpha = 0.22f)
    val tCont = if (darkTheme) colorScheme.tertiary.copy(alpha = 0.30f) else colorScheme.tertiary.copy(alpha = 0.20f)
    val expSurfVar = if (darkTheme) colorScheme.primary.copy(alpha = 0.18f) else colorScheme.primary.copy(alpha = 0.12f)

    val onPCont = ensureWcagOnColor(compositeOver(pCont, baseBg))
    val onSCont = ensureWcagOnColor(compositeOver(sCont, baseBg))
    val onTCont = ensureWcagOnColor(compositeOver(tCont, baseBg))
    val onBg = checkContrast(colorScheme.onBackground, colorScheme.background)
    val onSurfVar = checkContrast(colorScheme.onSurfaceVariant, compositeOver(expSurfVar, baseBg))

    return colorScheme.copy(
        primaryContainer = pCont,
        onPrimaryContainer = onPCont,
        secondaryContainer = sCont,
        onSecondaryContainer = onSCont,
        surfaceVariant = expSurfVar,
        onSurfaceVariant = onSurfVar,
        onBackground = onBg,
        tertiaryContainer = tCont,
        onTertiaryContainer = onTCont
    )
}

private fun schemeFromPalette(
    darkTheme: Boolean,
    primary: Long,
    onPrimary: Long,
    primaryContainer: Long,
    onPrimaryContainer: Long,
    secondary: Long,
    onSecondary: Long,
    secondaryContainer: Long,
    onSecondaryContainer: Long,
    tertiary: Long,
    onTertiary: Long,
    tertiaryContainer: Long,
    onTertiaryContainer: Long,
    background: Long,
    surface: Long,
    surfaceVariant: Long,
    onSurface: Long,
    outline: Long
): ColorScheme {
    val pCol = Color(primary)
    val onPCol = checkContrast(Color(onPrimary), pCol)
    val pContCol = Color(primaryContainer)
    val onPContCol = checkContrast(Color(onPrimaryContainer), pContCol)

    val sCol = Color(secondary)
    val onSCol = checkContrast(Color(onSecondary), sCol)
    val sContCol = Color(secondaryContainer)
    val onSContCol = checkContrast(Color(onSecondaryContainer), sContCol)

    val tCol = Color(tertiary)
    val onTCol = checkContrast(Color(onTertiary), tCol)
    val tContCol = Color(tertiaryContainer)
    val onTContCol = checkContrast(Color(onTertiaryContainer), tContCol)

    val bgCol = Color(background)
    val surfCol = Color(surface)
    val surfVarCol = Color(surfaceVariant)
    val onSurfCol = checkContrast(Color(onSurface), surfCol)
    val onBgCol = checkContrast(onSurfCol, bgCol)
    val defaultOnSurfVar = Color(if (darkTheme) 0xFFCAC4D0 else 0xFF49454F)
    val onSurfVarCol = checkContrast(defaultOnSurfVar, surfVarCol)

    return if (darkTheme) {
        darkColorScheme(
            primary = pCol, onPrimary = onPCol,
            primaryContainer = pContCol, onPrimaryContainer = onPContCol,
            secondary = sCol, onSecondary = onSCol,
            secondaryContainer = sContCol, onSecondaryContainer = onSContCol,
            tertiary = tCol, onTertiary = onTCol,
            tertiaryContainer = tContCol, onTertiaryContainer = onTContCol,
            background = bgCol, onBackground = onBgCol,
            surface = surfCol,
            surfaceVariant = surfVarCol,
            onSurface = onSurfCol,
            onSurfaceVariant = onSurfVarCol,
            outline = Color(outline)
        )
    } else {
        lightColorScheme(
            primary = pCol, onPrimary = onPCol,
            primaryContainer = pContCol, onPrimaryContainer = onPContCol,
            secondary = sCol, onSecondary = onSCol,
            secondaryContainer = sContCol, onSecondaryContainer = onSContCol,
            tertiary = tCol, onTertiary = onTCol,
            tertiaryContainer = tContCol, onTertiaryContainer = onTContCol,
            background = bgCol, onBackground = onBgCol,
            surface = surfCol,
            surfaceVariant = surfVarCol,
            onSurface = onSurfCol,
            onSurfaceVariant = onSurfVarCol,
            outline = Color(outline)
        )
    }
}

fun getColorSchemeForTheme(
    themeColor: String,
    darkTheme: Boolean,
    customColorHex: String = "#68A500"
): ColorScheme {
    if (themeColor == "custom") {
        return getCustomSeedColorScheme(customColorHex, darkTheme)
    }

    return when (themeColor) {
        "burgundy_plum" -> if (darkTheme) {
            schemeFromPalette(true, 0xFFFDA4AF, 0xFF5F0017, 0xFF800020, 0xFFFFD9E2, 0xFFE35D7A, 0xFF490011, 0xFF6E0D25, 0xFFFFD9E2, 0xFFF89BB0, 0xFF5F0017, 0xFF800020, 0xFFFFD9E2, 0xFF000000, 0xFF180509, 0xFF2E0911, 0xFFFFF0F1, 0xFF800020)
        } else {
            schemeFromPalette(false, 0xFF880D1E, 0xFFFFFFFF, 0xFFFFF1F2, 0xFF4C0519, 0xFF9F1239, 0xFFFFFFFF, 0xFFFFE4E6, 0xFF4C0519, 0xFF4C0519, 0xFFFFFFFF, 0xFFFFE4E6, 0xFF4C0519, 0xFFFFFFFF, 0xFFFAFAFA, 0xFFFFF1F2, 0xFF1C1917, 0xFFFB7185)
        }
        "oceanic_sapphire" -> if (darkTheme) {
            schemeFromPalette(true, 0xFF60A5FA, 0xFF172554, 0xFF1E3A8A, 0xFFDBEAFE, 0xFF3B82F6, 0xFF172554, 0xFF1E40AF, 0xFFDBEAFE, 0xFF93C5FD, 0xFF172554, 0xFF1E3A8A, 0xFFDBEAFE, 0xFF000000, 0xFF030D1B, 0xFF0B1931, 0xFFEFF6FF, 0xFF3B82F6)
        } else {
            schemeFromPalette(false, 0xFF1E3A8A, 0xFFFFFFFF, 0xFFEFF6FF, 0xFF172554, 0xFF1D4ED8, 0xFFFFFFFF, 0xFFDBEAFE, 0xFF1E3A8A, 0xFF1E40AF, 0xFFFFFFFF, 0xFFDBEAFE, 0xFF172554, 0xFFFFFFFF, 0xFFFAFAFA, 0xFFEFF6FF, 0xFF0F172A, 0xFF93C5FD)
        }
        "burnt_terracotta" -> if (darkTheme) {
            schemeFromPalette(true, 0xFFF97316, 0xFF431407, 0xFF7C2D12, 0xFFFFEDD5, 0xFFEA580C, 0xFF431407, 0xFF9A3412, 0xFFFFE4D6, 0xFFFDBA74, 0xFF431407, 0xFF7C2D12, 0xFFFFEDD5, 0xFF000000, 0xFF150A05, 0xFF2C140A, 0xFFFFF7ED, 0xFFEA580C)
        } else {
            schemeFromPalette(false, 0xFFC2410C, 0xFFFFFFFF, 0xFFFFF7ED, 0xFF431407, 0xFFB33B00, 0xFFFFFFFF, 0xFFFFEDD5, 0xFF431407, 0xFF9A3412, 0xFFFFFFFF, 0xFFFFEDD5, 0xFF431407, 0xFFFFFFFF, 0xFFFAFAFA, 0xFFFFF7ED, 0xFF1C1917, 0xFFFDBA74)
        }
        "sleek_slate" -> if (darkTheme) {
            schemeFromPalette(true, 0xFF94A3B8, 0xFF0F172A, 0xFF1E293B, 0xFFF1F5F9, 0xFF64748B, 0xFF0F172A, 0xFF334155, 0xFFE2E8F0, 0xFFCBD5E1, 0xFF0F172A, 0xFF1E293B, 0xFFF1F5F9, 0xFF000000, 0xFF0A0F1D, 0xFF192337, 0xFFF8FAFC, 0xFF475569)
        } else {
            schemeFromPalette(false, 0xFF475569, 0xFFFFFFFF, 0xFFF1F5F9, 0xFF0F172A, 0xFF64748B, 0xFFFFFFFF, 0xFFE2E8F0, 0xFF1E293B, 0xFF334155, 0xFFFFFFFF, 0xFFE2E8F0, 0xFF0F172A, 0xFFFFFFFF, 0xFFFAFAFA, 0xFFF1F5F9, 0xFF0F172A, 0xFFCBD5E1)
        }
        "emerald_green" -> if (darkTheme) {
            schemeFromPalette(true, 0xFF34D399, 0xFF003822, 0xFF065F46, 0xFFD1FAE5, 0xFF10B981, 0xFF002214, 0xFF047857, 0xFFA7F3D0, 0xFF6EE7B7, 0xFF003822, 0xFF065F46, 0xFFD1FAE5, 0xFF000000, 0xFF021B12, 0xFF0B3324, 0xFFECFDF5, 0xFF059669)
        } else {
            schemeFromPalette(false, 0xFF047857, 0xFFFFFFFF, 0xFFD1FAE5, 0xFF003822, 0xFF065F46, 0xFFFFFFFF, 0xFFECFDF5, 0xFF065F46, 0xFF064E3B, 0xFFFFFFFF, 0xFFD1FAE5, 0xFF003822, 0xFFFFFFFF, 0xFFFAFAFA, 0xFFECFDF5, 0xFF0F172A, 0xFF34D399)
        }
        "sky_cyan" -> if (darkTheme) {
            schemeFromPalette(true, 0xFF38BDF8, 0xFF00365A, 0xFF0369A1, 0xFFE0F2FE, 0xFF0284C7, 0xFF002540, 0xFF075985, 0xFFBAE6FD, 0xFF7DD3FC, 0xFF00365A, 0xFF0369A1, 0xFFE0F2FE, 0xFF000000, 0xFF031A28, 0xFF0A2E44, 0xFFF0F9FF, 0xFF0284C7)
        } else {
            schemeFromPalette(false, 0xFF0369A1, 0xFFFFFFFF, 0xFFE0F2FE, 0xFF00365A, 0xFF075985, 0xFFFFFFFF, 0xFFF0F9FF, 0xFF075985, 0xFF0C4A6E, 0xFFFFFFFF, 0xFFE0F2FE, 0xFF00365A, 0xFFFFFFFF, 0xFFFAFAFA, 0xFFF0F9FF, 0xFF0F172A, 0xFF38BDF8)
        }
        "violet_bloom" -> if (darkTheme) {
            schemeFromPalette(true, 0xFFA78BFA, 0xFF2E1065, 0xFF5B21B6, 0xFFEDE9FE, 0xFF7C3AED, 0xFF1E0059, 0xFF4C1D95, 0xFFDDD6FE, 0xFFC084FC, 0xFF2E1065, 0xFF5B21B6, 0xFFEDE9FE, 0xFF000000, 0xFF130924, 0xFF231240, 0xFFF5F3FF, 0xFF7C3AED)
        } else {
            schemeFromPalette(false, 0xFF7C3AED, 0xFFFFFFFF, 0xFFEDE9FE, 0xFF2E1065, 0xFF6D28D9, 0xFFFFFFFF, 0xFFF5F3FF, 0xFF4C1D95, 0xFF5B21B6, 0xFFFFFFFF, 0xFFEDE9FE, 0xFF2E1065, 0xFFFFFFFF, 0xFFFAFAFA, 0xFFF5F3FF, 0xFF0F172A, 0xFFA78BFA)
        }
        "teal_breeze" -> if (darkTheme) {
            schemeFromPalette(true, 0xFF2DD4BF, 0xFF003731, 0xFF115E59, 0xFFCCFBF1, 0xFF14B8A6, 0xFF00251A, 0xFF004D40, 0xFF99F6E4, 0xFF5EEAD4, 0xFF003731, 0xFF115E59, 0xFFCCFBF1, 0xFF000000, 0xFF041C19, 0xFF0D332F, 0xFFE6FFFA, 0xFF0F766E)
        } else {
            schemeFromPalette(false, 0xFF00695C, 0xFFFFFFFF, 0xFFCCFBF1, 0xFF003731, 0xFF0F766E, 0xFFFFFFFF, 0xFFE6FFFA, 0xFF004D40, 0xFF115E59, 0xFFFFFFFF, 0xFFCCFBF1, 0xFF003731, 0xFFFFFFFF, 0xFFFAFAFA, 0xFFF0FDFA, 0xFF0F172A, 0xFF2DD4BF)
        }
        "electric_indigo" -> if (darkTheme) {
            schemeFromPalette(true, 0xFF818CF8, 0xFF1A237E, 0xFF312E81, 0xFFE0E7FF, 0xFF6366F1, 0xFF0D1344, 0xFF1E1B4B, 0xFFC7D2FE, 0xFFA5B4FC, 0xFF1A237E, 0xFF312E81, 0xFFE0E7FF, 0xFF000000, 0xFF0B0D1B, 0xFF1E2139, 0xFFEEF2FF, 0xFF4F46E5)
        } else {
            schemeFromPalette(false, 0xFF3F51B5, 0xFFFFFFFF, 0xFFE0E7FF, 0xFF1A237E, 0xFF4F46E5, 0xFFFFFFFF, 0xFFEEF2FF, 0xFF312E81, 0xFF3730A3, 0xFFFFFFFF, 0xFFE0E7FF, 0xFF1A237E, 0xFFFFFFFF, 0xFFFAFAFA, 0xFFEEF2FF, 0xFF0F172A, 0xFF818CF8)
        }
        "sunset_gold" -> if (darkTheme) {
            schemeFromPalette(true, 0xFFFBBF24, 0xFF451A03, 0xFF7C2D12, 0xFFFFEDD5, 0xFFF59E0B, 0xFF3E1100, 0xFFBF360C, 0xFFFEF3C7, 0xFFFDBA74, 0xFF431407, 0xFF7C2D12, 0xFFFFEDD5, 0xFF000000, 0xFF1A0A03, 0xFF311508, 0xFFFFF7ED, 0xFFEA580C)
        } else {
            schemeFromPalette(false, 0xFFB33B00, 0xFFFFFFFF, 0xFFFFEDD5, 0xFF431407, 0xFF92400E, 0xFFFFFFFF, 0xFFFEF3C7, 0xFF7C2D12, 0xFF7C2D12, 0xFFFFFFFF, 0xFFFFEDD5, 0xFF431407, 0xFFFFFFFF, 0xFFFAFAFA, 0xFFFFF7ED, 0xFF1C1917, 0xFFF97316)
        }
        "rose_magenta" -> if (darkTheme) {
            schemeFromPalette(true, 0xFFFB7185, 0xFF4C0519, 0xFF881337, 0xFFFFE4E6, 0xFFF43F5E, 0xFF3B001F, 0xFF880E4F, 0xFFFECDD3, 0xFFFDA4AF, 0xFF4C0519, 0xFF881337, 0xFFFFE4E6, 0xFF000000, 0xFF1C030B, 0xFF330716, 0xFFFFF1F2, 0xFFE11D48)
        } else {
            schemeFromPalette(false, 0xFFC2185B, 0xFFFFFFFF, 0xFFFFE4E6, 0xFF4C0519, 0xFFE11D48, 0xFFFFFFFF, 0xFFFFF1F2, 0xFF881337, 0xFF9F1239, 0xFFFFFFFF, 0xFFFFE4E6, 0xFF4C0519, 0xFFFFFFFF, 0xFFFAFAFA, 0xFFFFF1F2, 0xFF1C1917, 0xFFF43F5E)
        }
        "amoled_black" -> if (darkTheme) {
            schemeFromPalette(true, 0xFFFAFAFA, 0xFF000000, 0xFF27272A, 0xFFFAFAFA, 0xFFA1A1AA, 0xFF000000, 0xFF18181B, 0xFFFAFAFA, 0xFFD4D4D8, 0xFF000000, 0xFF27272A, 0xFFFAFAFA, 0xFF000000, 0xFF000000, 0xFF18181B, 0xFFFAFAFA, 0xFF52525B)
        } else {
            schemeFromPalette(false, 0xFF18181B, 0xFFFFFFFF, 0xFFE4E4E7, 0xFF09090B, 0xFF3F3F46, 0xFFFFFFFF, 0xFFF4F4F5, 0xFF18181B, 0xFF27272A, 0xFFFFFFFF, 0xFFE4E4E7, 0xFF09090B, 0xFFFFFFFF, 0xFFFAFAFA, 0xFFF4F4F5, 0xFF09090B, 0xFFA1A1AA)
        }
        else -> if (darkTheme) {
            schemeFromPalette(true, 0xFFA3E635, 0xFF1A3300, 0xFF365314, 0xFFECFCCB, 0xFF84CC16, 0xFF112300, 0xFF2B5300, 0xFFF7FEE7, 0xFFBEF264, 0xFF1A3300, 0xFF365314, 0xFFECFCCB, 0xFF000000, 0xFF0D1204, 0xFF1A2E05, 0xFFECFCCB, 0xFF4D7C0F)
        } else {
            schemeFromPalette(false, 0xFF3F6B00, 0xFFFFFFFF, 0xFFECFCCB, 0xFF1A3300, 0xFF4D7C0F, 0xFFFFFFFF, 0xFFF7FEE7, 0xFF365314, 0xFF365314, 0xFFFFFFFF, 0xFFECFCCB, 0xFF1A3300, 0xFFFFFFFF, 0xFFFAFAFA, 0xFFF7FEE7, 0xFF1A2E05, 0xFFA3E635)
        }
    }
}
