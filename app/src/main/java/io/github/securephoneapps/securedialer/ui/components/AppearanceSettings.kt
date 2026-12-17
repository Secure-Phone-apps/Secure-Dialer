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
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import io.github.securephoneapps.securedialer.model.ThemeMode
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.LocalIsDarkTheme

fun openSystemAppLanguageSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        try {
            val intent = Intent(Settings.ACTION_APP_LOCALE_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
            }
            io.github.securephoneapps.securedialer.util.BiometricReLockGuard.beginExternalFlow()
            context.startActivity(intent)
            return
        } catch (_: Exception) {
            io.github.securephoneapps.securedialer.util.BiometricReLockGuard.clear()
        }
    }
    try {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
        }
        io.github.securephoneapps.securedialer.util.BiometricReLockGuard.beginExternalFlow()
        context.startActivity(intent)
    } catch (_: Exception) {
        io.github.securephoneapps.securedialer.util.BiometricReLockGuard.clear()
    }
}

@Composable
fun AppearanceSettings(
    viewModel: DialerViewModel,
    cardBgColor: Color,
    highlightedTitle: String? = null
) {
    val context = LocalContext.current
    val currentThemeMode by viewModel.themeMode
    val isSystemDarkNow = isSystemInDarkTheme()
    val isEffectiveDark = LocalIsDarkTheme.current
    val isAmoledMode by viewModel.isAmoledMode
    val useDynamicColor by viewModel.useDynamicColor
    val isM3Expressive by viewModel.isM3Expressive

    var showLanguageDialog by remember { mutableStateOf(false) }
    var currentLangTag by remember(context) {
        mutableStateOf(io.github.securephoneapps.securedialer.util.LocaleHelper.getPersistedLanguageTag(context))
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                currentLangTag = io.github.securephoneapps.securedialer.util.LocaleHelper.getPersistedLanguageTag(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val currentLangDesc = remember(currentLangTag) {
        val found = io.github.securephoneapps.securedialer.util.LocaleHelper.SUPPORTED_LANGUAGES.find { it.tag == currentLangTag }
        if (found == null || found.tag.isEmpty()) {
            context.getString(R.string.language_system_default)
        } else {
            "${found.nativeName} (${found.englishName})"
        }
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        val maxContainerWidth = maxWidth.coerceAtMost(720.dp)
        LazyColumn(
            modifier = Modifier
                .fillMaxHeight()
                .width(maxContainerWidth),
            contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)
        ) {
        // [Header] THEME & STYLING
        item {
            PreferenceHeader(stringResource(R.string.header_theme_styling))
        }

        // Theme Mode Card (System / Light / Dark)
        item {
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle("Dark Mode & Theme Mode", highlightedTitle) ||
                        isMatchTitle("Theme Mode", highlightedTitle) ||
                        isMatchTitle("Dark Theme", highlightedTitle) ||
                        isMatchTitle("Appearance Settings", highlightedTitle) ||
                        isMatchTitle("Appearance & Theme", highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .background(
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = when (currentThemeMode) {
                                    ThemeMode.SYSTEM -> Icons.Default.BrightnessAuto
                                    ThemeMode.LIGHT -> Icons.Default.LightMode
                                    ThemeMode.DARK -> Icons.Default.DarkMode
                                },
                                contentDescription = stringResource(R.string.settings_theme_mode),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_theme_mode),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            val modeSubtitle = when (currentThemeMode) {
                                ThemeMode.SYSTEM -> "${stringResource(R.string.settings_theme_mode_system)} — ${stringResource(R.string.settings_theme_mode_sub)}"
                                ThemeMode.LIGHT -> stringResource(R.string.settings_theme_mode_light)
                                ThemeMode.DARK -> stringResource(R.string.settings_theme_mode_dark)
                            }
                            Text(
                                text = modeSubtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // 3-Option Segmented Row (System, Light, Dark)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                shape = MaterialTheme.shapes.small
                            )
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val options = listOf(
                            Triple(ThemeMode.SYSTEM, stringResource(R.string.settings_theme_mode_system), Icons.Default.BrightnessAuto),
                            Triple(ThemeMode.LIGHT, stringResource(R.string.settings_theme_mode_light), Icons.Default.LightMode),
                            Triple(ThemeMode.DARK, stringResource(R.string.settings_theme_mode_dark), Icons.Default.DarkMode)
                        )

                        options.forEach { (mode, label, icon) ->
                            val isSelected = currentThemeMode == mode
                            Surface(
                                onClick = {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                                    viewModel.updateThemeMode(mode, isSystemDark = isSystemDarkNow)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("theme_mode_${mode.name.lowercase()}"),
                                shape = MaterialTheme.shapes.small,
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 6.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Pure Black AMOLED Card
        item {
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle("Pure Black", highlightedTitle) ||
                        isMatchTitle("True Black", highlightedTitle) ||
                        isMatchTitle("OLED", highlightedTitle) ||
                        isMatchTitle("AMOLED", highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                SettingsRowToggle(
                    title = stringResource(R.string.settings_pure_black),
                    subtitle = if (!isEffectiveDark) {
                        stringResource(R.string.settings_pure_black_sub_disabled_dark)
                    } else {
                        stringResource(R.string.settings_pure_black_sub)
                    },
                    checked = isAmoledMode && isEffectiveDark,
                    onCheckedChange = { checked -> viewModel.updateAmoledMode(checked, effectiveDark = isEffectiveDark) },
                    icon = Icons.Default.Contrast,
                    iconBgColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
                    iconTint = MaterialTheme.colorScheme.tertiary
                )
            }
        }

        // Dynamic Color Card (Monet)
        val isDynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        item {
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle("Dynamic Colors (Monet)", highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                SettingsRowToggle(
                    title = stringResource(R.string.settings_dynamic_color),
                    subtitle = if (isDynamicSupported) {
                        stringResource(R.string.settings_dynamic_color_sub)
                    } else {
                        stringResource(R.string.settings_dynamic_color_sub_fallback)
                    },
                    checked = useDynamicColor && isDynamicSupported,
                    onCheckedChange = { if (isDynamicSupported) viewModel.updateUseDynamicColor(it) },
                    icon = Icons.Default.Palette,
                    iconBgColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    iconTint = MaterialTheme.colorScheme.secondary,
                    enabled = isDynamicSupported
                )
            }
        }

        // Theme Color Picker Card
        if (!useDynamicColor || !isDynamicSupported) {
            item {
                HighlightableCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    cardBgColor = cardBgColor,
                    isHighlighted = isMatchTitle("Accent Color Palette", highlightedTitle),
                    shape = MaterialTheme.shapes.medium
                ) {
                    ThemeColorPicker(
                        currentSelected = viewModel.themeColor.value,
                        customColorHex = viewModel.customColorHex.value,
                        onColorSelected = { viewModel.updateThemeColor(it) },
                        onCustomColorChange = { viewModel.updateCustomColorHex(it) }
                    )
                }
            }
        }

        // M3 Expressive Card
        item {
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle("Expressive Material 3 Layout", highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                SettingsRowToggle(
                    title = stringResource(R.string.settings_m3_expressive),
                    subtitle = stringResource(R.string.settings_m3_expressive_sub),
                    checked = isM3Expressive,
                    onCheckedChange = { viewModel.updateM3Expressive(it) },
                    icon = Icons.Default.AutoAwesome,
                    iconBgColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
                    iconTint = MaterialTheme.colorScheme.tertiary
                )
            }
        }

        // App Language Card
        item {
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle("App Language", highlightedTitle) ||
                        isMatchTitle("Language", highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                SettingsRowNav(
                    title = stringResource(R.string.settings_app_language),
                    subtitle = currentLangDesc,
                    icon = Icons.Default.Language,
                    iconBgColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    iconTint = MaterialTheme.colorScheme.secondary,
                    onClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        showLanguageDialog = true
                    }
                )
            }
        }

        // [Header] DYNAMIC ISLAND & CALL CAPSULE
        item {
            PreferenceHeader(stringResource(R.string.settings_dynamic_island_title))
        }

        // Dynamic Island Master Card
        item {
            val isDynamicIslandEnabled by viewModel.isDynamicIslandEnabled
            val isDynamicIslandSpeakerOnly by viewModel.isDynamicIslandSpeakerOnly

            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle("Dynamic Island", highlightedTitle) ||
                        isMatchTitle("Dynamic Island Call Capsule", highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingsRowToggle(
                        title = stringResource(R.string.settings_dynamic_island_title),
                        subtitle = stringResource(R.string.settings_dynamic_island_sub),
                        checked = isDynamicIslandEnabled,
                        onCheckedChange = { viewModel.updateDynamicIslandEnabled(it) },
                        icon = Icons.Default.CropPortrait,
                        iconBgColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        iconTint = MaterialTheme.colorScheme.primary
                    )

                    if (isDynamicIslandEnabled) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        )

                        SettingsRowToggle(
                            title = stringResource(R.string.settings_dynamic_island_speaker_only),
                            subtitle = stringResource(R.string.settings_dynamic_island_speaker_only_sub),
                            checked = isDynamicIslandSpeakerOnly,
                            onCheckedChange = { viewModel.updateDynamicIslandSpeakerOnly(it) },
                            icon = Icons.AutoMirrored.Filled.VolumeUp,
                            iconBgColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                            iconTint = MaterialTheme.colorScheme.secondary
                        )

                        val canOverlay = io.github.securephoneapps.securedialer.util.CallScreenPermissionHelper.canDrawOverlays(context)
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        )
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                        ) {
                            val fontScale = LocalDensity.current.fontScale
                            val shouldStack = maxWidth < 320.dp || fontScale >= 1.3f

                            val permissionTextBlock: @Composable (Modifier) -> Unit = { textModifier ->
                                Column(
                                    modifier = textModifier.testTag("dynamic_island_overlay_permission_text")
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_dynamic_island_floating_permission),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_dynamic_island_floating_permission_sub),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            val permissionActionBlock: @Composable () -> Unit = {
                                if (!canOverlay) {
                                    FilledTonalButton(
                                        onClick = {
                                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                            io.github.securephoneapps.securedialer.util.CallScreenPermissionHelper.requestOverlayPermission(context)
                                        },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("dynamic_island_overlay_grant_button"),
                                        shape = AppShapes.Button
                                    ) {
                                        Text(
                                            text = stringResource(R.string.btn_grant),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                } else {
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                                        modifier = Modifier.testTag("dynamic_island_overlay_granted_badge")
                                    ) {
                                        Text(
                                            text = stringResource(R.string.status_granted),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }

                            if (shouldStack) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    permissionTextBlock(Modifier.fillMaxWidth())
                                    Box(
                                        modifier = Modifier.fillMaxWidth(),
                                        contentAlignment = Alignment.CenterEnd
                                    ) {
                                        permissionActionBlock()
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    permissionTextBlock(Modifier.weight(1f))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    permissionActionBlock()
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLanguageDialog) {
        val languages = io.github.securephoneapps.securedialer.util.LocaleHelper.SUPPORTED_LANGUAGES
        var selectedTag by remember { mutableStateOf(currentLangTag) }
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.settings_app_language),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    languages.forEach { lang ->
                        val isSelected = lang.tag == selectedTag
                        val label = if (lang.tag.isEmpty()) {
                            stringResource(R.string.language_system_default)
                        } else {
                            "${lang.nativeName} (${lang.englishName})"
                        }
                        Surface(
                            onClick = {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                selectedTag = lang.tag
                                io.github.securephoneapps.securedialer.util.LocaleHelper.setPersistedLanguageTag(context, lang.tag)
                                showLanguageDialog = false
                                (context as? android.app.Activity)?.recreate()
                            },
                            shape = MaterialTheme.shapes.small,
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else Color.Transparent,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SquircleRadioButton(
                                    selected = isSelected,
                                    onClick = null
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    TextButton(
                        onClick = {
                            showLanguageDialog = false
                            openSystemAppLanguageSettings(context)
                        },
                        shape = AppShapes.Button
                    ) {
                        Text(stringResource(R.string.btn_open_system_language_settings))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showLanguageDialog = false }, shape = AppShapes.Button) {
                    Text(stringResource(R.string.btn_cancel))
                }
            },
            shape = AppShapes.Dialog
        )
    }
}
}
