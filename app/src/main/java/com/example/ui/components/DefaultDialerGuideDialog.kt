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

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.ui.theme.AppShapes
import com.example.ui.theme.LocalAmoledMode
import com.example.ui.viewmodel.DialerViewModel
import com.example.util.CallScreenPermissionHelper
import com.example.util.RichHapticEngine

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DefaultDialerGuideDialog(
    viewModel: DialerViewModel? = null,
    pendingOutgoingNumber: String? = null,
    onDismiss: () -> Unit,
    onProceedSystemDialerCall: (() -> Unit)? = null,
    onBecameDefaultDialer: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val isAmoled = LocalAmoledMode.current
    val showRestrictedUnlockStep = CallScreenPermissionHelper.needsRestrictedSettingsUnlockStep()
    val initiallyDefaultDialer = remember { CallScreenPermissionHelper.isDefaultDialer(context) }
    var isCallScreeningHeld by remember {
        mutableStateOf(CallScreenPermissionHelper.isCallScreeningRoleHeld(context))
    }
    var areAlertsReady by remember {
        mutableStateOf(
            CallScreenPermissionHelper.areNotificationsEnabled(context) &&
                CallScreenPermissionHelper.canUseFullScreenIntent(context)
        )
    }
    var systemDefaultPkg by remember {
        mutableStateOf(CallScreenPermissionHelper.getCurrentDefaultDialerPackage(context))
    }

    val roleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        val updatedDefault = CallScreenPermissionHelper.isDefaultDialer(context)
        viewModel?.isDefaultDialer?.value = updatedDefault
        systemDefaultPkg = CallScreenPermissionHelper.getCurrentDefaultDialerPackage(context)
        isCallScreeningHeld = CallScreenPermissionHelper.isCallScreeningRoleHeld(context)
        if (updatedDefault) {
            onBecameDefaultDialer?.invoke()
            onDismiss()
        } else if (showRestrictedUnlockStep) {
            Toast.makeText(
                context,
                context.getString(R.string.default_dialer_still_blocked_toast),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val screeningLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        isCallScreeningHeld = CallScreenPermissionHelper.isCallScreeningRoleHeld(context)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val updatedDefault = CallScreenPermissionHelper.isDefaultDialer(context)
                viewModel?.isDefaultDialer?.value = updatedDefault
                isCallScreeningHeld = CallScreenPermissionHelper.isCallScreeningRoleHeld(context)
                areAlertsReady = CallScreenPermissionHelper.areNotificationsEnabled(context) &&
                    CallScreenPermissionHelper.canUseFullScreenIntent(context)
                systemDefaultPkg = CallScreenPermissionHelper.getCurrentDefaultDialerPackage(context)
                if (!initiallyDefaultDialer && updatedDefault) {
                    onBecameDefaultDialer?.invoke()
                    onDismiss()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val containerBg = if (isAmoled) {
        Color(0xFF0A0A0A)
    } else {
        MaterialTheme.colorScheme.surfaceColorAtElevation(6.dp)
    }
    val stepCardBg = if (isAmoled) {
        Color(0xFF141414)
    } else {
        MaterialTheme.colorScheme.surfaceColorAtElevation(2.dp)
    }
    val cardBorder = BorderStroke(
        width = 1.dp,
        color = if (isAmoled) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        }
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 520.dp)
                .testTag("default_dialer_guide_dialog"),
            shape = AppShapes.Dialog,
            color = containerBg,
            tonalElevation = 6.dp,
            border = if (isAmoled) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)) else null
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = AppShapes.Small,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            Icon(
                                imageVector = Icons.Default.PhoneInTalk,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (pendingOutgoingNumber != null) {
                                stringResource(R.string.default_dialer_outgoing_notice_title)
                            } else {
                                stringResource(R.string.default_dialer_guide_title)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (!pendingOutgoingNumber.isNullOrBlank()) {
                            Text(
                                text = stringResource(
                                    R.string.default_dialer_outgoing_number_label,
                                    pendingOutgoingNumber
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                Text(
                    text = if (pendingOutgoingNumber != null) {
                        stringResource(R.string.default_dialer_outgoing_notice_desc)
                    } else {
                        stringResource(R.string.default_dialer_guide_subtitle)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Step 1: Allow Restricted Settings (Android 13-17 / API 33+)
                if (showRestrictedUnlockStep) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("guide_step1_restricted_settings_card"),
                        shape = AppShapes.Card,
                        colors = CardDefaults.cardColors(containerColor = stepCardBg),
                        border = cardBorder
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AdminPanelSettings,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(R.string.default_dialer_step1_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = stringResource(R.string.default_dialer_step1_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                    CallScreenPermissionHelper.openAppDetailsSettings(context)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("guide_open_app_info_button"),
                                shape = AppShapes.Button,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Settings,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.btn_allow_restricted_settings),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                // Step 2: Set Default Phone App / Open Default Apps
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("guide_step2_default_phone_card"),
                    shape = AppShapes.Card,
                    colors = CardDefaults.cardColors(containerColor = stepCardBg),
                    border = cardBorder
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.default_dialer_step2_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.default_dialer_step2_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                    CallScreenPermissionHelper.requestDefaultDialer(context, roleLauncher)
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("guide_set_default_dialer_button"),
                                shape = AppShapes.Button,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.btn_set_default),
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                    CallScreenPermissionHelper.openDefaultAppsSettings(context)
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("guide_open_default_apps_button"),
                                shape = AppShapes.Button,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.btn_open_default_apps),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        systemDefaultPkg?.takeIf { it.isNotBlank() && it != context.packageName }?.let { mismatchPkg ->
                            Text(
                                text = stringResource(
                                    R.string.default_dialer_system_mismatch_note,
                                    mismatchPkg
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                // Step 3: Caller ID & Spam role + Incoming Call Alert readiness
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("guide_step3_call_screening_card"),
                    shape = AppShapes.Card,
                    colors = CardDefaults.cardColors(containerColor = stepCardBg),
                    border = cardBorder
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (isCallScreeningHeld) Icons.Default.CheckCircle else Icons.Default.VerifiedUser,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.default_dialer_step3_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = stringResource(R.string.default_dialer_step3_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                    CallScreenPermissionHelper.requestCallScreeningRole(context, screeningLauncher)
                                },
                                enabled = !isCallScreeningHeld,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("guide_set_call_screening_button"),
                                shape = AppShapes.Button,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = stringResource(
                                        if (isCallScreeningHeld) R.string.btn_call_screening_active
                                        else R.string.btn_set_call_screening
                                    ),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            if (!areAlertsReady) {
                                OutlinedButton(
                                    onClick = {
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                        if (!CallScreenPermissionHelper.areNotificationsEnabled(context)) {
                                            CallScreenPermissionHelper.openChannelNotificationSettings(context)
                                        } else {
                                            CallScreenPermissionHelper.requestFullScreenIntentPermission(context)
                                        }
                                    },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("guide_enable_incoming_alerts_button"),
                                    shape = AppShapes.Button,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.NotificationsActive,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.btn_enable_incoming_alerts),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }

                } // end scrollable content

                // Pinned footer action buttons
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (onProceedSystemDialerCall != null) {
                        TextButton(
                            onClick = {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                onDismiss()
                                onProceedSystemDialerCall()
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("default_dialer_call_anyway_button"),
                            shape = AppShapes.Button
                        ) {
                            Icon(
                                imageVector = Icons.Default.Call,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.btn_call_via_system_dialer),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    TextButton(
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            onDismiss()
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("default_dialer_guide_close_button"),
                        shape = AppShapes.Button
                    ) {
                        Text(
                            text = stringResource(R.string.close),
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
