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

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PhonePaused
import androidx.compose.material.icons.filled.SettingsPhone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.CallScreenPermissionHelper

@Composable
fun CallingAccountsSettings(
    viewModel: DialerViewModel,
    cardBgColor: Color,
    highlightedTitle: String? = null,
    onOpenBatteryGuide: () -> Unit = { viewModel.openSettingsToTab(9) },
    onOpenRingtoneSettings: () -> Unit = { viewModel.openSettingsToTab(2, "Ringtone") }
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
        modifier = Modifier
            .fillMaxSize()
            .testTag("calling_accounts_list"),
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
                    Box(modifier = Modifier.testTag("calling_accounts_sim_ringtones_nav")) {
                        SettingsRowNav(
                            title = stringResource(R.string.settings_sim_ringtones_nav),
                            subtitle = stringResource(R.string.settings_sim_ringtones_nav_sub),
                            onClick = onOpenRingtoneSettings,
                            icon = Icons.Default.MusicNote,
                            iconBgColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                            iconTint = MaterialTheme.colorScheme.secondary
                        )
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    )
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