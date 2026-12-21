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

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import io.github.securephoneapps.securedialer.util.VaultBiometricAuthHelper

@Composable
fun PrivacySecurityAboutSettings(
    viewModel: DialerViewModel,
    cardBgColor: Color,
    onShowAbout: () -> Unit,
    onShowPrivacy: () -> Unit,
    highlightedTitle: String? = null
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val isBiometricLockEnabled by viewModel.isBiometricLockEnabled
    val isRequireUnlockToAnswerEnabled by viewModel.isRequireUnlockToAnswerEnabled
    val isPocketProtectionEnabled by viewModel.isPocketProtectionEnabled

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        // [Header] PRIVACY PROTECTION
        item {
            PreferenceHeader(stringResource(R.string.header_privacy_protection))
        }

        // Biometric Lock Card (FIXED: Authenticates before enabling to prevent permanent lockouts)
        item {
            val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            val isDeviceSecure = keyguardManager?.isDeviceSecure == true
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle(stringResource(R.string.search_item_biometric_app_lock), highlightedTitle) ||
                        isMatchTitle(stringResource(R.string.search_item_privacy_security), highlightedTitle) ||
                        isMatchTitle(stringResource(R.string.settings_biometric_lock), highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingsRowToggle(
                        title = stringResource(R.string.settings_biometric_lock),
                        subtitle = stringResource(R.string.settings_biometric_lock_sub),
                        checked = isBiometricLockEnabled,
                        onCheckedChange = { enabled ->
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            if (activity != null) {
                                if (enabled) {
                                    if (!isDeviceSecure) {
                                        Toast.makeText(context, context.getString(R.string.biometric_requires_screen_lock), Toast.LENGTH_LONG).show()
                                    } else {
                                        VaultBiometricAuthHelper.authenticate(
                                            activity = activity,
                                            title = context.getString(R.string.biometric_enable_title),
                                            subtitle = context.getString(R.string.biometric_enable_subtitle),
                                            onSuccess = {
                                                viewModel.updateBiometricLockEnabled(true)
                                            },
                                            onError = { err ->
                                                viewModel.updateBiometricLockEnabled(false)
                                                Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                                            }
                                        )
                                    }
                                } else {
                                    if (!isDeviceSecure) {
                                        viewModel.updateBiometricLockEnabled(false)
                                    } else {
                                        VaultBiometricAuthHelper.authenticate(
                                            activity = activity,
                                            title = context.getString(R.string.biometric_disable_title),
                                            subtitle = context.getString(R.string.biometric_disable_subtitle),
                                            onSuccess = {
                                                viewModel.updateBiometricLockEnabled(false)
                                            },
                                            onError = { err ->
                                                viewModel.updateBiometricLockEnabled(true)
                                                Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                                            }
                                        )
                                    }
                                }
                            } else {
                                viewModel.updateBiometricLockEnabled(enabled)
                            }
                        },
                        icon = Icons.Default.Lock,
                        iconBgColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        iconTint = MaterialTheme.colorScheme.primary
                    )
                    if (!isDeviceSecure && isBiometricLockEnabled) {
                        androidx.compose.material3.Text(
                            text = stringResource(R.string.biometric_requires_screen_lock),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 56.dp, end = 16.dp, bottom = 12.dp)
                        )
                    }
                }
            }
        }

        // Require Unlock to Answer Calls Card (Default: OFF to match Google/Samsung Phone)
        item {
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle(stringResource(R.string.search_item_require_unlock_answer), highlightedTitle) ||
                        isMatchTitle(stringResource(R.string.settings_require_unlock_answer), highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                SettingsRowToggle(
                    title = stringResource(R.string.settings_require_unlock_answer),
                    subtitle = stringResource(R.string.settings_require_unlock_answer_sub),
                    checked = isRequireUnlockToAnswerEnabled,
                    onCheckedChange = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        viewModel.updateRequireUnlockToAnswerEnabled(it)
                    },
                    icon = Icons.Default.ScreenLockPortrait,
                    iconBgColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    iconTint = MaterialTheme.colorScheme.secondary
                )
            }
        }

        // Pocket Protection Card
        item {
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle(stringResource(R.string.search_item_pocket_protection), highlightedTitle) ||
                        isMatchTitle(stringResource(R.string.settings_pocket_protection), highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                SettingsRowToggle(
                    title = stringResource(R.string.settings_pocket_protection),
                    subtitle = stringResource(R.string.settings_pocket_protection_sub),
                    checked = isPocketProtectionEnabled,
                    onCheckedChange = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        viewModel.updatePocketProtectionEnabled(it)
                    },
                    icon = Icons.Default.ScreenLockPortrait,
                    iconBgColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    iconTint = MaterialTheme.colorScheme.secondary
                )
            }
        }

        // [Header] APP SPECIFICATIONS
        item {
            Spacer(modifier = Modifier.height(12.dp))
            PreferenceHeader(stringResource(R.string.header_app_specs))
        }

        // About Secure Dialer Card
        item {
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle(stringResource(R.string.search_item_app_version_specs), highlightedTitle) ||
                        isMatchTitle(stringResource(R.string.settings_about), highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                SettingsRowNav(
                    title = stringResource(R.string.settings_about),
                    subtitle = stringResource(R.string.settings_about_sub),
                    onClick = onShowAbout,
                    icon = Icons.Default.Info,
                    iconBgColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    iconTint = MaterialTheme.colorScheme.primary
                )
            }
        }

        // Privacy Policy Card
        item {
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle(stringResource(R.string.settings_privacy), highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                SettingsRowNav(
                    title = stringResource(R.string.settings_privacy),
                    subtitle = stringResource(R.string.settings_privacy_sub),
                    onClick = onShowPrivacy,
                    icon = Icons.Default.PrivacyTip,
                    iconBgColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    iconTint = MaterialTheme.colorScheme.secondary
                )
            }
        }

        // [Header] COMMUNITY & SUPPORT
        item {
            Spacer(modifier = Modifier.height(12.dp))
            PreferenceHeader(stringResource(R.string.header_community))
        }

        // Support Open Source Card
        item {
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle(stringResource(R.string.search_item_help_support), highlightedTitle) ||
                        isMatchTitle(stringResource(R.string.settings_contribute_github), highlightedTitle) ||
                        isMatchTitle(stringResource(R.string.settings_support_title), highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                SettingsRowNav(
                    title = stringResource(R.string.settings_contribute_github),
                    subtitle = stringResource(R.string.settings_support_desc),
                    onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, "https://github.com/Secure-Phone-apps/Secure-Dialer".toUri()).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        try {
                            io.github.securephoneapps.securedialer.util.BiometricReLockGuard.beginExternalFlow()
                            context.startActivity(intent)
                        } catch (_: Exception) {}
                    },
                    icon = Icons.Default.Code,
                    iconBgColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
                    iconTint = MaterialTheme.colorScheme.tertiary
                )
            }
        }
    }
}