/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DatabaseIntegrityStatus
import com.example.ui.theme.AppShapes
import com.example.ui.theme.LocalAmoledMode
import com.example.ui.theme.MotionTokens
import com.example.util.RichHapticEngine

@Composable
internal fun MainActivityIntegrityDialogs(
    integrityStatus: DatabaseIntegrityStatus,
    onRetryRecovery: () -> Unit,
    onDismissQuarantine: () -> Unit
) {
    val context = LocalContext.current

    when (integrityStatus) {
        is DatabaseIntegrityStatus.TransientKeystoreError -> {
            AlertDialog(
                onDismissRequest = {},
                title = { Text(stringResource(R.string.db_keystore_locked_title)) },
                text = { Text(stringResource(R.string.db_keystore_locked_desc)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            onRetryRecovery()
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("db_keystore_retry_button"),
                        shape = AppShapes.Button
                    ) {
                        Text(stringResource(R.string.btn_retry))
                    }
                },
                shape = AppShapes.Dialog
            )
        }

        is DatabaseIntegrityStatus.NativeCryptoLoadError -> {
            AlertDialog(
                onDismissRequest = {},
                title = { Text(stringResource(R.string.db_native_crypto_error_title)) },
                text = { Text(stringResource(R.string.db_native_crypto_error_desc)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            onRetryRecovery()
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("db_native_crypto_retry_button"),
                        shape = AppShapes.Button
                    ) {
                        Text(stringResource(R.string.btn_retry))
                    }
                },
                shape = AppShapes.Dialog
            )
        }

        is DatabaseIntegrityStatus.CorruptedQuarantined -> {
            AlertDialog(
                onDismissRequest = onDismissQuarantine,
                title = { Text(stringResource(R.string.db_quarantined_title)) },
                text = {
                    Text(
                        stringResource(
                            R.string.db_quarantined_desc,
                            integrityStatus.backupFileName
                        )
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            onDismissQuarantine()
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("db_quarantine_close_button"),
                        shape = AppShapes.Button
                    ) {
                        Text(stringResource(R.string.close))
                    }
                },
                shape = AppShapes.Dialog
            )
        }

        DatabaseIntegrityStatus.Healthy,
        is DatabaseIntegrityStatus.RobolectricTestFallback -> Unit
    }
}

@Composable
internal fun MainActivityBiometricLockScreen(
    onUnlockClick: () -> Unit
) {
    val context = LocalContext.current
    val isAmoled = LocalAmoledMode.current
    val badgePopScale = remember { Animatable(0.88f) }
    LaunchedEffect(Unit) {
        badgePopScale.animateTo(
            targetValue = 1.0f,
            animationSpec = MotionTokens.expressivePopSpring()
        )
    }

    val unlockInteraction = remember { MutableInteractionSource() }
    val isUnlockPressed by unlockInteraction.collectIsPressedAsState()
    val unlockScale by animateFloatAsState(
        targetValue = if (isUnlockPressed) MotionTokens.ACTION_PRESS_SCALE else 1.0f,
        animationSpec = MotionTokens.tactileKeySpring(),
        label = "biometricUnlockButtonScale"
    )

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        color = if (isAmoled) Color.Black else MaterialTheme.colorScheme.background
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(32.dp)
            ) {
                Surface(
                    shape = AppShapes.Avatar,
                    color = if (isAmoled) Color(0xFF141416) else MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(
                        1.dp,
                        if (isAmoled) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                        }
                    ),
                    tonalElevation = if (isAmoled) 0.dp else 4.dp,
                    modifier = Modifier
                        .size(96.dp)
                        .scale(badgePopScale.value)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = stringResource(R.string.app_locked_title),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.size(24.dp))

                Text(
                    text = stringResource(R.string.app_locked_title),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )

                Spacer(modifier = Modifier.size(12.dp))

                Text(
                    text = stringResource(R.string.app_locked_desc),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.size(36.dp))

                Button(
                    onClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                        onUnlockClick()
                    },
                    interactionSource = unlockInteraction,
                    modifier = Modifier
                        .fillMaxWidth(0.7f)
                        .heightIn(min = 48.dp)
                        .scale(unlockScale)
                        .testTag("unlock_dialer_button"),
                    shape = AppShapes.Button
                ) {
                    Text(
                        text = stringResource(R.string.btn_unlock_dialer),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }
}
