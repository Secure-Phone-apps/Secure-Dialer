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

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.LocalAmoledMode
import com.example.ui.theme.LocalM3Expressive
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.SquircleShape
import com.example.util.RichHapticEngine

@Composable
fun HeaderSearchBar(
    searchQuery: String,
    onQueryChange: (String) -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val searchShape = SquircleShape(18.dp)
    val isExpressive = LocalM3Expressive.current
    val isAmoled = LocalAmoledMode.current
    var isSearchFocused by remember { mutableStateOf(false) }
    val isSearchActive = isSearchFocused || searchQuery.isNotEmpty()

    val baseContainerColor = if (isAmoled) {
        Color(0xFF0D0D0D)
    } else if (isExpressive) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
    } else {
        MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp)
    }
    val activeContainerColor = if (isAmoled) {
        Color(0xFF141414)
    } else if (isExpressive) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
    } else {
        MaterialTheme.colorScheme.surfaceColorAtElevation(6.dp)
    }

    val animatedContainerColor by animateColorAsState(
        targetValue = if (isSearchActive) activeContainerColor else baseContainerColor,
        animationSpec = MotionTokens.colorSpring(),
        label = "search_bar_container_color"
    )
    val animatedTonalElevation by animateDpAsState(
        targetValue = when {
            isAmoled -> 0.dp
            isSearchActive -> if (isExpressive) 8.dp else 5.dp
            else -> if (isExpressive) 6.dp else 3.dp
        },
        animationSpec = MotionTokens.elevationSpring(),
        label = "search_bar_tonal_elevation"
    )
    val animatedBorderColor by animateColorAsState(
        targetValue = when {
            isSearchActive -> MaterialTheme.colorScheme.primary.copy(alpha = if (isAmoled) 0.55f else 0.38f)
            isAmoled -> Color(0xFF1E1E1E)
            else -> Color.Transparent
        },
        animationSpec = MotionTokens.colorSpring(),
        label = "search_bar_border_color"
    )
    val searchIconTint by animateColorAsState(
        targetValue = if (isSearchActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = MotionTokens.colorSpring(),
        label = "search_icon_tint"
    )
    val searchIconScale by animateFloatAsState(
        targetValue = if (isSearchFocused) 1.08f else 1.0f,
        animationSpec = MotionTokens.navIconSpring(),
        label = "search_icon_scale"
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 4.dp)
            .testTag("header_search_bar"),
        shape = searchShape,
        color = animatedContainerColor,
        border = if (animatedBorderColor.alpha > 0.01f) BorderStroke(1.dp, animatedBorderColor) else null,
        tonalElevation = animatedTonalElevation
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = stringResource(R.string.search_placeholder),
                tint = searchIconTint,
                modifier = Modifier.scale(searchIconScale)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Box(modifier = Modifier.weight(1.0f)) {
                val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
                val placeholderStyle = if (fontScale >= 1.3f) {
                    MaterialTheme.typography.bodyMedium
                } else {
                    MaterialTheme.typography.bodyLarge
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = searchQuery.isEmpty(),
                    enter = fadeIn(animationSpec = tween(MotionTokens.FADE_ENTER_MS)),
                    exit = fadeOut(animationSpec = tween(MotionTokens.FADE_EXIT_MS))
                ) {
                    Text(
                        text = stringResource(R.string.search_placeholder),
                        style = placeholderStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = searchQuery,
                    onValueChange = onQueryChange,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { isSearchFocused = it.isFocused }
                        .testTag("header_search_input")
                )
            }
            AnimatedVisibility(
                visible = searchQuery.isNotEmpty(),
                enter = scaleIn(
                    initialScale = 0.72f,
                    animationSpec = MotionTokens.tactileKeySpring()
                ) + fadeIn(animationSpec = tween(MotionTokens.FADE_ENTER_MS)),
                exit = scaleOut(
                    targetScale = 0.72f,
                    animationSpec = MotionTokens.modalScaleSpring()
                ) + fadeOut(animationSpec = tween(MotionTokens.FADE_EXIT_MS))
            ) {
                SquircleIconButton(
                    onClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        onQueryChange("")
                    },
                    modifier = Modifier.testTag("header_search_clear")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.search_clear),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            SquircleIconButton(onClick = onSettingsClick) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = stringResource(R.string.settings_title),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun BottomNavBar(
    selectedTab: Int,
    onTabSelected: (Int) -> Unit,
    tabSlots: List<String> = listOf("RECENTS", "CONTACTS", "DIALPAD")
) {
    val isAmoled = LocalAmoledMode.current
    val context = androidx.compose.ui.platform.LocalContext.current

    NavigationBar(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("bottom_nav_bar"),
        containerColor = if (isAmoled) Color.Black else MaterialTheme.colorScheme.surface,
        tonalElevation = if (isAmoled) 0.dp else 3.dp
    ) {
        val items = tabSlots.mapIndexed { index, slotKey ->
            val (labelRes, icon) = when (slotKey) {
                "CONTACTS" -> R.string.tab_contacts to Icons.Default.Person
                "DIALPAD" -> R.string.tab_dialpad to Icons.Default.Dialpad
                else -> R.string.tab_recents to Icons.Default.History
            }
            Triple(index, slotKey to stringResource(labelRes), icon)
        }

        items.forEach { (index, keyAndLabel, icon) ->
            val (slotKey, label) = keyAndLabel
            val isSelected = selectedTab == index
            val animatedScale by animateFloatAsState(
                targetValue = if (isSelected) MotionTokens.NAV_SELECTED_SCALE else 1.0f,
                animationSpec = MotionTokens.navIconSpring(),
                label = "nav_icon_scale"
            )

            SquircleNavigationBarItem(
                selected = isSelected,
                onClick = {
                    if (!isSelected) {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        onTabSelected(index)
                    }
                },
                icon = {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        modifier = Modifier
                            .size(24.dp)
                            .scale(animatedScale)
                    )
                },
                label = {
                    Text(
                        text = label,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 2,
                        softWrap = true,
                        textAlign = TextAlign.Center,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                modifier = Modifier.testTag("bottom_nav_item_$slotKey"),
                selectedIconColor = MaterialTheme.colorScheme.primary,
                selectedTextColor = MaterialTheme.colorScheme.primary,
                indicatorColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun AppNavigationRail(
    selectedTab: Int,
    onTabSelected: (Int) -> Unit,
    tabSlots: List<String> = listOf("RECENTS", "CONTACTS", "DIALPAD"),
    onSettingsClick: (() -> Unit)? = null
) {
    val isAmoled = LocalAmoledMode.current
    val context = LocalContext.current

    NavigationRail(
        modifier = Modifier
            .fillMaxHeight()
            .testTag("app_navigation_rail"),
        containerColor = if (isAmoled) Color.Black else MaterialTheme.colorScheme.surfaceColorAtElevation(2.dp)
    ) {
        Spacer(modifier = Modifier.weight(1f))

        tabSlots.forEachIndexed { index, slotKey ->
            val (labelRes, icon) = when (slotKey) {
                "CONTACTS" -> R.string.tab_contacts to Icons.Default.Person
                "DIALPAD" -> R.string.tab_dialpad to Icons.Default.Dialpad
                else -> R.string.tab_recents to Icons.Default.History
            }
            val label = stringResource(labelRes)
            val isSelected = selectedTab == index
            val animatedScale by animateFloatAsState(
                targetValue = if (isSelected) MotionTokens.NAV_SELECTED_SCALE else 1.0f,
                animationSpec = MotionTokens.navIconSpring(),
                label = "rail_icon_scale"
            )

            SquircleNavigationRailItem(
                selected = isSelected,
                onClick = {
                    if (!isSelected) {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        onTabSelected(index)
                    }
                },
                icon = {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        modifier = Modifier
                            .size(24.dp)
                            .scale(animatedScale)
                    )
                },
                label = {
                    Text(
                        text = label,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 2,
                        softWrap = true,
                        textAlign = TextAlign.Center,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                modifier = Modifier.testTag("nav_rail_item_$slotKey"),
                selectedIconColor = MaterialTheme.colorScheme.primary,
                selectedTextColor = MaterialTheme.colorScheme.primary,
                indicatorColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        if (onSettingsClick != null) {
            SquircleIconButton(
                onClick = onSettingsClick,
                modifier = Modifier
                    .padding(bottom = 12.dp)
                    .size(48.dp)
                    .testTag("nav_rail_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = stringResource(R.string.settings_title),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun EmptyStateIllustration(
    title: String,
    subtitle: String
) {
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    val titleStyle = if (fontScale >= 1.3f) {
        MaterialTheme.typography.titleMedium
    } else {
        MaterialTheme.typography.titleLarge
    }
    val subtitleStyle = if (fontScale >= 1.3f) {
        MaterialTheme.typography.bodyMedium
    } else {
        MaterialTheme.typography.bodyLarge
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = title,
            style = titleStyle,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = subtitleStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun localizeContactLabel(label: String): String {
    val cleanLabel = label.trim()
    return when {
        cleanLabel.startsWith("Recent • ", ignoreCase = true) -> {
            val subLabel = cleanLabel.substringAfter("Recent • ").trim()
            val localizedSub = when (subLabel.lowercase(java.util.Locale.ROOT)) {
                "mobile" -> stringResource(R.string.label_mobile)
                "work" -> stringResource(R.string.label_work)
                "home" -> stringResource(R.string.label_home)
                "other" -> stringResource(R.string.label_other)
                else -> subLabel
            }
            stringResource(R.string.recent_label_format, localizedSub)
        }
        else -> {
            when (cleanLabel.lowercase(java.util.Locale.ROOT)) {
                "mobile" -> stringResource(R.string.label_mobile)
                "work" -> stringResource(R.string.label_work)
                "home" -> stringResource(R.string.label_home)
                "other" -> stringResource(R.string.label_other)
                else -> label
            }
        }
    }
}

fun getCurrentLocale(context: Context): java.util.Locale {
    return context.resources.configuration.locales[0]
}