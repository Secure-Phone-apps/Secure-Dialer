/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.data.DatabaseIntegrityStatus
import io.github.securephoneapps.securedialer.ui.theme.AmoledSurfaceVariant
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.LocalAmoledMode
import io.github.securephoneapps.securedialer.ui.theme.MotionTokens
import io.github.securephoneapps.securedialer.ui.theme.tactileScale
import io.github.securephoneapps.securedialer.util.RichHapticEngine

@Composable
private fun IntegrityAlertDialog(
    title: String,
    description: String,
    confirmLabel: String,
    buttonTestTag: String,
    onDismissRequest: () -> Unit,
    onConfirm: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(title) },
        text = { Text(description) },
        confirmButton = {
            TextButton(
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    onConfirm()
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(buttonTestTag),
                shape = AppShapes.Button
            ) {
                Text(confirmLabel)
            }
        },
        shape = AppShapes.Dialog
    )
}

@Composable
internal fun MainActivityIntegrityDialogs(
    integrityStatus: DatabaseIntegrityStatus,
    onRetryRecovery: () -> Unit,
    onDismissQuarantine: () -> Unit
) {
    when (integrityStatus) {
        is DatabaseIntegrityStatus.TransientKeystoreError -> {
            IntegrityAlertDialog(
                title = stringResource(R.string.db_keystore_locked_title),
                description = stringResource(R.string.db_keystore_locked_desc),
                confirmLabel = stringResource(R.string.btn_retry),
                buttonTestTag = "db_keystore_retry_button",
                onDismissRequest = {},
                onConfirm = onRetryRecovery
            )
        }

        is DatabaseIntegrityStatus.NativeCryptoLoadError -> {
            IntegrityAlertDialog(
                title = stringResource(R.string.db_native_crypto_error_title),
                description = stringResource(R.string.db_native_crypto_error_desc),
                confirmLabel = stringResource(R.string.btn_retry),
                buttonTestTag = "db_native_crypto_retry_button",
                onDismissRequest = {},
                onConfirm = onRetryRecovery
            )
        }

        is DatabaseIntegrityStatus.CorruptedQuarantined -> {
            IntegrityAlertDialog(
                title = stringResource(R.string.db_quarantined_title),
                description = stringResource(R.string.db_quarantined_desc, integrityStatus.backupFileName),
                confirmLabel = stringResource(R.string.close),
                buttonTestTag = "db_quarantine_close_button",
                onDismissRequest = onDismissQuarantine,
                onConfirm = onDismissQuarantine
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
    val unlockScale by MotionTokens.rememberTactilePressScale(
        interactionSource = unlockInteraction,
        pressedScale = MotionTokens.ACTION_PRESS_SCALE,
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
                    color = if (isAmoled) AmoledSurfaceVariant else MaterialTheme.colorScheme.primaryContainer,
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
                        .tactileScale(badgePopScale.value)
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
                        .tactileScale(unlockScale)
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
