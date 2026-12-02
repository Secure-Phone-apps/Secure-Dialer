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

import android.app.Activity
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.AppShapes
import com.example.ui.theme.SquircleShape
import com.example.util.RichHapticEngine
import com.example.util.VaultBiometricAuthHelper

@Composable
internal fun CallRecordingsNoticeCard() {
    Surface(
        shape = SquircleShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp).padding(top = 2.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.recording_details),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.settings_call_recording_sub),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp
                )
                Text(
                    text = stringResource(R.string.recordings_oem_hardware_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    lineHeight = 16.sp
                )
            }
        }
    }
}

@Composable
internal fun CallRecordingsToggleCard(
    context: Context,
    title: String,
    subtitle: String,
    checked: Boolean,
    cardBgColor: Color,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    switchTestTag: String? = null
) {
    Surface(
        shape = SquircleShape(12.dp),
        color = cardBgColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp
                )
            }
            SquircleSwitch(
                checked = checked,
                modifier = if (switchTestTag != null) Modifier.testTag(switchTestTag) else Modifier,
                onCheckedChange = { enabled ->
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    onCheckedChange(enabled)
                }
            )
        }
    }
}

@Composable
internal fun CallRecordingsVaultBiometricCard(
    context: Context,
    activity: Activity?,
    isVaultLockEnabled: Boolean,
    cardBgColor: Color,
    onUpdateBiometricLock: (Boolean) -> Unit,
    onVaultUnlocked: () -> Unit
) {
    CallRecordingsToggleCard(
        context = context,
        title = stringResource(R.string.settings_recordings_biometric_lock),
        subtitle = stringResource(R.string.settings_recordings_biometric_lock_sub),
        checked = isVaultLockEnabled,
        cardBgColor = cardBgColor,
        switchTestTag = "recordings_vault_biometric_switch",
        modifier = Modifier.padding(bottom = 4.dp),
        onCheckedChange = { enabled ->
            val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
            val isDeviceSecure = keyguardManager?.isDeviceSecure == true
            if (enabled) {
                if (!isDeviceSecure) {
                    Toast.makeText(context, context.getString(R.string.vault_locked_desc), Toast.LENGTH_LONG).show()
                } else {
                    onUpdateBiometricLock(true)
                    onVaultUnlocked()
                }
            } else {
                if (!isDeviceSecure) {
                    onUpdateBiometricLock(false)
                    onVaultUnlocked()
                } else if (activity != null) {
                    VaultBiometricAuthHelper.authenticate(
                        activity = activity,
                        title = context.getString(R.string.biometric_disable_title),
                        subtitle = context.getString(R.string.vault_locked_desc),
                        onSuccess = {
                            onUpdateBiometricLock(false)
                            onVaultUnlocked()
                        },
                        onError = { err ->
                            Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                        }
                    )
                } else {
                    Toast.makeText(context, context.getString(R.string.vault_locked_desc), Toast.LENGTH_SHORT).show()
                }
            }
        }
    )
}

@Composable
internal fun CallRecordingsVaultLockedGuardCard(
    context: Context,
    activity: Activity?,
    onVaultUnlocked: () -> Unit
) {
    Surface(
        shape = SquircleShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = AppShapes.Avatar,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(56.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = stringResource(R.string.vault_locked_title),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
            Text(
                text = stringResource(R.string.vault_locked_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.vault_locked_desc),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    if (activity != null) {
                        VaultBiometricAuthHelper.authenticate(
                            activity = activity,
                            title = context.getString(R.string.vault_locked_title),
                            subtitle = context.getString(R.string.vault_locked_desc),
                            onSuccess = onVaultUnlocked
                        )
                    } else {
                        onVaultUnlocked()
                    }
                },
                shape = AppShapes.Keypad
            ) {
                Icon(
                    imageVector = Icons.Default.Fingerprint,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.btn_unlock_vault))
            }
        }
    }
}
