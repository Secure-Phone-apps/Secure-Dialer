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
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.telecom.TelecomManager
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.viewmodel.DialerViewModel
import com.example.util.BiometricReLockGuard
import com.example.util.CallScreenPermissionHelper
import com.example.util.RichHapticEngine
import com.example.ui.theme.AppShapes

@Composable
fun CallingAccountsSettings(
    viewModel: DialerViewModel,
    cardBgColor: Color,
    highlightedTitle: String? = null,
    onOpenBatteryGuide: () -> Unit = { viewModel.openSettingsToTab(9) }
) {
    val context = LocalContext.current
    val callWaitingEnabled by viewModel.callWaitingEnabled
    val flashAlertsEnabled by viewModel.flashAlertsEnabled
    val oemFamily = remember { CallScreenPermissionHelper.detectOemFamily() }
    val oemName = remember(oemFamily) { CallScreenPermissionHelper.getOemDisplayName(oemFamily) }
    var isBatteryUnrestricted by remember {
        mutableStateOf(CallScreenPermissionHelper.isIgnoringBatteryOptimizations(context))
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                isBatteryUnrestricted = CallScreenPermissionHelper.isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        // [Header] SIM & CARRIER CONFIGURATION
        item {
            PreferenceHeader(stringResource(R.string.header_sim_carrier))
        }

        // Preferred SIM
        item {
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle("Preferred SIM Card", highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                SettingsPreferredSimRow(
                    preferredSim = viewModel.preferredSim.value,
                    onSimChange = { viewModel.updatePreferredSim(it) }
                )
            }
        }

        // Rename SIM Cards
        item {
            var showSimRenameDialog by remember { mutableStateOf(false) }
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle("Rename SIM Cards", highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                SettingsRowNav(
                    title = stringResource(R.string.settings_rename_sims),
                    subtitle = stringResource(R.string.settings_rename_sims_sub),
                    onClick = { showSimRenameDialog = true },
                    icon = Icons.Default.Edit,
                    iconBgColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    iconTint = MaterialTheme.colorScheme.primary
                )
            }
            if (showSimRenameDialog) {
                SimRenameDialog(
                    viewModel = viewModel,
                    onDismiss = { showSimRenameDialog = false }
                )
            }
        }

        // Carrier Call Settings
        item {
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle("Call Forwarding", highlightedTitle) || isMatchTitle("Carrier", highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                SettingsRowNav(
                    title = stringResource(R.string.settings_carrier_call_settings),
                    subtitle = stringResource(R.string.settings_carrier_call_settings_sub),
                    onClick = { openSystemPhoneAccountSettings(context) },
                    icon = Icons.Default.SettingsPhone,
                    iconBgColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    iconTint = MaterialTheme.colorScheme.primary
                )
            }
        }

        // Call Waiting
        item {
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle("Call Waiting", highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                SettingsRowToggle(
                    title = stringResource(R.string.settings_call_waiting),
                    subtitle = stringResource(R.string.settings_call_waiting_sub),
                    checked = callWaitingEnabled,
                    onCheckedChange = { viewModel.updateCallWaitingEnabled(it) },
                    icon = Icons.Default.PhonePaused,
                    iconBgColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    iconTint = MaterialTheme.colorScheme.secondary
                )
            }
        }

        // [Header] OUTGOING CALLER ID & PRIVACY (CLIR)
        item {
            Spacer(modifier = Modifier.height(16.dp))
            PreferenceHeader(stringResource(R.string.header_caller_id_privacy))
            CallerIdClirCard(
                viewModel = viewModel,
                cardBgColor = cardBgColor,
                highlightedTitle = highlightedTitle
            )
        }

        // [Header] CARRIER VOICEMAIL
        item {
            Spacer(modifier = Modifier.height(16.dp))
            PreferenceHeader(stringResource(R.string.header_carrier_voicemail))
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle("Carrier Voicemail Setup", highlightedTitle) || isMatchTitle("Voicemail", highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                VoicemailCallingAccountsRow(viewModel = viewModel)
            }
        }

        // [Header] INCOMING CALL ALERTS
        item {
            Spacer(modifier = Modifier.height(16.dp))
            PreferenceHeader(stringResource(R.string.header_incoming_alerts))
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = cardBgColor),
                shape = MaterialTheme.shapes.medium
            ) {
                Column {
                    SettingsRowToggle(
                        title = stringResource(R.string.settings_flash_alerts),
                        subtitle = stringResource(R.string.settings_flash_alerts_sub),
                        checked = flashAlertsEnabled,
                        onCheckedChange = { viewModel.updateFlashAlertsEnabled(it) },
                        icon = Icons.Default.FlashlightOn,
                        iconBgColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        iconTint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // [Header] BACKGROUND & OEM RELIABILITY
        item {
            Spacer(modifier = Modifier.height(16.dp))
            PreferenceHeader(stringResource(R.string.header_background_reliability))
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("oem_background_settings_card"),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle("Background", highlightedTitle) ||
                    isMatchTitle("Battery", highlightedTitle) ||
                    isMatchTitle("OEM", highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                SettingsRowNav(
                    title = stringResource(R.string.settings_oem_background_title),
                    subtitle = if (isBatteryUnrestricted) {
                        stringResource(R.string.settings_oem_background_unrestricted, oemName)
                    } else {
                        stringResource(R.string.settings_oem_background_restricted, oemName)
                    },
                    onClick = { onOpenBatteryGuide() },
                    icon = Icons.Default.BatteryChargingFull,
                    iconBgColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    iconTint = MaterialTheme.colorScheme.secondary
                )
            }
        }
    }
}

@Composable
private fun VoicemailCallingAccountsRow(
    viewModel: DialerViewModel
) {
    val context = LocalContext.current
    val voicemailNum by viewModel.voicemailNumber
    var voicemailInput by remember(voicemailNum) { mutableStateOf(voicemailNum) }
    var showVoicemailDialog by remember { mutableStateOf(false) }

    SettingsRowNav(
        title = stringResource(R.string.settings_voicemail_num),
        subtitle = if (voicemailNum.isNotBlank()) voicemailNum else stringResource(R.string.settings_voicemail_num_sub),
        onClick = { showVoicemailDialog = true },
        icon = Icons.Default.Voicemail,
        iconBgColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
        iconTint = MaterialTheme.colorScheme.tertiary
    )

    if (showVoicemailDialog) {
        AlertDialog(
            onDismissRequest = { showVoicemailDialog = false },
            title = { Text(stringResource(R.string.settings_voicemail_num)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        stringResource(R.string.settings_voicemail_num_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = voicemailInput,
                        onValueChange = { voicemailInput = it },
                        label = { Text(stringResource(R.string.voicemail_directory_number)) },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Phone, null) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (voicemailInput.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                try {
                                    val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$voicemailInput")).apply {
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                    }
                                    BiometricReLockGuard.beginExternalFlow()
                                    context.startActivity(dialIntent)
                                } catch (_: Exception) {
                                    BiometricReLockGuard.clear()
                                    Toast.makeText(context, context.getString(R.string.error_open_dialer), Toast.LENGTH_SHORT).show()
                                }
                            },
                            shape = AppShapes.Button
                        ) {
                            Icon(Icons.Default.Call, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.action_call))
                        }
                    }
                    Button(
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                            viewModel.updateVoicemailNumber(voicemailInput.trim())
                            Toast.makeText(context, context.getString(R.string.save_voicemail_number), Toast.LENGTH_SHORT).show()
                            showVoicemailDialog = false
                        },
                        shape = AppShapes.Button
                    ) {
                        Text(stringResource(R.string.btn_save))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    showVoicemailDialog = false
                },
                shape = AppShapes.Button) {
                    Text(stringResource(R.string.btn_cancel))
                }
            },
            shape = AppShapes.Dialog
        )
    }
}

@Composable
private fun CallerIdClirCard(
    viewModel: DialerViewModel,
    cardBgColor: Color,
    highlightedTitle: String?
) {
    val context = LocalContext.current
    val hideCallerIdEnabled by viewModel.isHideCallerIdEnabled
    val clirPrefix by viewModel.clirPrefix
    var showPrefixDialog by remember { mutableStateOf(false) }
    var showCustomInputDialog by remember { mutableStateOf(false) }
    var customPrefixInput by remember(clirPrefix) { mutableStateOf(clirPrefix) }

    HighlightableCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        cardBgColor = cardBgColor,
        isHighlighted = isMatchTitle("Hide Caller ID", highlightedTitle) ||
                isMatchTitle("Caller ID", highlightedTitle) ||
                isMatchTitle("CLIR", highlightedTitle),
        shape = MaterialTheme.shapes.medium
    ) {
        Column {
            SettingsRowToggle(
                title = stringResource(R.string.settings_hide_caller_id),
                subtitle = stringResource(R.string.settings_hide_caller_id_sub),
                checked = hideCallerIdEnabled,
                onCheckedChange = { viewModel.updateHideCallerIdEnabled(it) },
                icon = if (hideCallerIdEnabled) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                iconBgColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
                iconTint = MaterialTheme.colorScheme.tertiary
            )

            if (hideCallerIdEnabled) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                )

                SettingsRowNav(
                    title = stringResource(R.string.settings_clir_prefix),
                    subtitle = stringResource(R.string.settings_clir_prefix_sub, clirPrefix),
                    onClick = { showPrefixDialog = true },
                    icon = Icons.Default.Pin,
                    iconBgColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    iconTint = MaterialTheme.colorScheme.secondary
                )

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier
                                .size(20.dp)
                                .padding(top = 2.dp)
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.settings_clir_warning_title),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.settings_clir_warning_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            )

            SettingsRowNav(
                title = stringResource(R.string.settings_system_sim_caller_id),
                subtitle = stringResource(R.string.settings_system_sim_caller_id_sub),
                onClick = { openSystemCallerIdSettings(context) },
                icon = Icons.Default.SimCard,
                iconBgColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                iconTint = MaterialTheme.colorScheme.primary
            )
        }
    }

    if (showPrefixDialog) {
        AlertDialog(
            onDismissRequest = { showPrefixDialog = false },
            title = { Text(stringResource(R.string.settings_clir_prefix_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val presets = listOf(
                        "#31#" to stringResource(R.string.settings_clir_prefix_gsm),
                        "*67" to stringResource(R.string.settings_clir_prefix_us),
                        "141" to stringResource(R.string.settings_clir_prefix_uk),
                        "184" to stringResource(R.string.settings_clir_prefix_japan)
                    )
                    presets.forEach { (code, label) ->
                        val isSelected = clirPrefix == code
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                    viewModel.updateClirPrefix(code)
                                    showPrefixDialog = false
                                },
                            shape = MaterialTheme.shapes.small,
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else Color.Transparent
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SquircleRadioButton(
                                    selected = isSelected,
                                    onClick = {
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                        viewModel.updateClirPrefix(code)
                                        showPrefixDialog = false
                                    }
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }

                    val isCustom = clirPrefix !in listOf("#31#", "*67", "141", "184")
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                showPrefixDialog = false
                                showCustomInputDialog = true
                            },
                        shape = MaterialTheme.shapes.small,
                        color = if (isCustom) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else Color.Transparent
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SquircleRadioButton(
                                selected = isCustom,
                                onClick = {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                    showPrefixDialog = false
                                    showCustomInputDialog = true
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isCustom) "${stringResource(R.string.settings_clir_prefix_custom)}: $clirPrefix" else stringResource(R.string.settings_clir_prefix_custom),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isCustom) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    showPrefixDialog = false
                },
                shape = AppShapes.Button) {
                    Text(stringResource(R.string.btn_cancel))
                }
            },
            shape = AppShapes.Dialog
        )
    }

    if (showCustomInputDialog) {
        AlertDialog(
            onDismissRequest = { showCustomInputDialog = false },
            title = { Text(stringResource(R.string.settings_clir_prefix_custom)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.settings_clir_custom_label),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = customPrefixInput,
                        onValueChange = { customPrefixInput = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("#31#") }
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                        val sanitized = customPrefixInput.trim()
                        if (sanitized.isNotEmpty()) {
                            viewModel.updateClirPrefix(sanitized)
                        }
                        showCustomInputDialog = false
                    },
                    shape = AppShapes.Button
                ) {
                    Text(stringResource(R.string.btn_save))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    showCustomInputDialog = false
                },
                shape = AppShapes.Button) {
                    Text(stringResource(R.string.btn_cancel))
                }
            },
            shape = AppShapes.Dialog
        )
    }
}

internal fun openSystemPhoneAccountSettings(context: Context) {
    val intents = listOf(
        Intent(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS),
        Intent("android.telecom.action.SHOW_CALL_SETTINGS"),
        Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS),
        Intent(Settings.ACTION_WIRELESS_SETTINGS),
        Intent(Settings.ACTION_SETTINGS)
    )
    for (intent in intents) {
        try {
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
            BiometricReLockGuard.beginExternalFlow()
            context.startActivity(intent)
            return
        } catch (_: Exception) {
            BiometricReLockGuard.clear()
        }
    }
}

fun openSystemCallerIdSettings(context: Context) {
    val intents = listOf(
        Intent(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS),
        Intent("android.telecom.action.SHOW_CALL_SETTINGS"),
        Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS),
        Intent(Settings.ACTION_WIRELESS_SETTINGS),
        Intent(Settings.ACTION_SETTINGS)
    )
    for (intent in intents) {
        try {
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
            BiometricReLockGuard.beginExternalFlow()
            context.startActivity(intent)
            return
        } catch (_: Exception) {
            BiometricReLockGuard.clear()
        }
    }
}