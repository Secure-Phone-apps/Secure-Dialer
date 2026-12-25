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

package io.github.securephoneapps.securedialer.ui.theme

import androidx.compose.ui.graphics.Color

val White = Color(0xFFFFFFFF)
val Black = Color(0xFF000000)

// Modern Refined Material 3 Palette
val PrimaryLight = Color(0xFF2563EB)
val OnPrimaryLight = Color(0xFFFFFFFF)
val PrimaryContainerLight = Color(0xFFDBEAFE)
val OnPrimaryContainerLight = Color(0xFF1E3A8A)

val PrimaryDark = Color(0xFF60A5FA)
val OnPrimaryDark = Color(0xFF1E3A8A)
val PrimaryContainerDark = Color(0xFF1D4ED8)
val OnPrimaryContainerDark = Color(0xFFDBEAFE)

val SecondaryLight = Color(0xFF535F70)
val OnSecondaryLight = Color(0xFFFFFFFF)
val SecondaryContainerLight = Color(0xFFD7E3F7)
val OnSecondaryContainerLight = Color(0xFF101C2B)

val SecondaryDark = Color(0xFFBBC7DB)
val OnSecondaryDark = Color(0xFF253140)
val SecondaryContainerDark = Color(0xFF3B4858)
val OnSecondaryContainerDark = Color(0xFFD7E3F7)

val TertiaryLight = Color(0xFF6B5778)
val OnTertiaryLight = Color(0xFFFFFFFF)
val TertiaryContainerLight = Color(0xFFF2DAFF)
val OnTertiaryContainerLight = Color(0xFF251431)

val TertiaryDark = Color(0xFFD7BDE4)
val OnTertiaryDark = Color(0xFF3B2948)
val TertiaryContainerDark = Color(0xFF523F5F)
val OnTertiaryContainerDark = Color(0xFFF2DAFF)

val ErrorLight = Color(0xFFBA1A1A)
val OnErrorLight = Color(0xFFFFFFFF)
val ErrorContainerLight = Color(0xFFFFDAD6)
val OnErrorContainerLight = Color(0xFF410002)

val ErrorDark = Color(0xFFFFB4AB)
val OnErrorDark = Color(0xFF690005)
val ErrorContainerDark = Color(0xFF93000A)
val OnErrorContainerDark = Color(0xFFFFDAD6)

// Clean light background and surface (Pure White)
val BackgroundLight = Color(0xFFFFFFFF)
val OnBackgroundLight = Color(0xFF000000)
val SurfaceLight = Color(0xFFFFFFFF)
val OnSurfaceLight = Color(0xFF000000)
val SurfaceVariantLight = Color(0xFFF1F3F4)
val OnSurfaceVariantLight = Color(0xFF43474E)
val OutlineLight = Color(0xFF73777F)

// Deep dark background for OLED & battery efficiency (Pure Black)
val BackgroundDark = Color(0xFF000000)
val OnBackgroundDark = Color(0xFFFFFFFF)
val SurfaceDark = Color(0xFF000000)
val OnSurfaceDark = Color(0xFFFFFFFF)
val SurfaceVariantDark = Color(0xFF1E2022)
val OnSurfaceVariantDark = Color(0xFFC3C7CF)
val OutlineDark = Color(0xFF8D9199)

// High-contrast WCAG AAA compliant avatar color pairs
val AvatarOrange = Color(0xFFFFDBCB)
val AvatarOrangeText = Color(0xFF311300)
val AvatarBlue = Color(0xFFD1E4FF)
val AvatarBlueText = Color(0xFF001D36)
val AvatarGreen = Color(0xFFD9E7CB)
val AvatarGreenText = Color(0xFF141E0D)

object AvatarPalette {
    private val pairs = listOf(
        AvatarBlue to AvatarBlueText,
        AvatarOrange to AvatarOrangeText,
        AvatarGreen to AvatarGreenText
    )

    fun colorPairFor(name: String): Pair<Color, Color> {
        val hash = name.hashCode() and 0x7fffffff
        return pairs[hash % pairs.size]
    }
}

// AMOLED Surface & Border Tokens (Pure Black OLED hierarchy)
val AmoledSurfaceContainer = Color(0xFF08080A)
val AmoledSurfaceContainerHigh = Color(0xFF101012)
val AmoledSurfaceContainerHighest = Color(0xFF18181A)
val AmoledSurfaceElevated = Color(0xFF141414)
val AmoledSurfaceVariant = Color(0xFF141416)
val AmoledOutline = Color(0xFF2E2E2E)
val AmoledOutlineVariant = Color(0xFF1C1C1C)
val AmoledCardBorderSubtle = Color(0xFF1E1E1E)
val AmoledChipBorder = Color(0xFF222222)
val AmoledInputBorder = Color(0xFF262626)
val AmoledDragHandle = Color(0xFF444444)
val AmoledOnSurfaceVariant = Color(0xFFD4D4D8)

// Semantic Call Status & Brand Tokens (WCAG AA hardened across tinted cards & chips)
val MissedCallLight = Color(0xFF991B1B)
val MissedCallDark = Color(0xFFFF6B6B)
val CallGreenLight = Color(0xFF064E3B)
val CallGreenDark = Color(0xFF34D399)
val OnCallGreenDark = Color(0xFF003822)
val WhatsAppAccentLight = Color(0xFF045D28)
val WhatsAppBrandGreen = Color(0xFF25D366)
val DeclineRedLight = Color(0xFF9F1239)
val DeclineRedDark = Color(0xFFFB7185)
val OnDeclineRedDark = Color(0xFF4C0519)
val DialedCallLight = Color(0xFF455A64)
val DialedCallDark = Color(0xFFB0BEC5)
val ReceivedCallLight = Color(0xFF14532D)
val ReceivedCallDark = Color(0xFF4CAF50)
val BlockedCallLight = Color(0xFF7C2D12)
val BlockedCallDark = Color(0xFFFFB74D)
val RejectedCallLight = Color(0xFF9D174D)
val RejectedCallDark = Color(0xFFF472B6)

// Dynamic Island Pill Tokens (always dark-capsule high contrast)
val DynamicIslandSurface = Color(0xFF0F0F12)
val DynamicIslandExpandedSurface = Color(0xFF141418)
val DynamicIslandActionSurface = Color(0xFF222229)
val DynamicIslandAvatarSurface = Color(0xFF26262D)
val DynamicIslandGreen = Color(0xFF00E676)
val DynamicIslandOnGreen = Color(0xFF002910)
val DynamicIslandCyan = Color(0xFF00E5FF)
val DynamicIslandCoral = Color(0xFFFF5252)
val DynamicIslandDeclineRed = Color(0xFFFF1744)