/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.ContactNameFormat
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.PRIVATE_VAULT_ACCOUNT_NAME
import io.github.securephoneapps.securedialer.model.PRIVATE_VAULT_ACCOUNT_TYPE
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.RichHapticEngine

@Composable
internal fun ContactsToDisplayDialog(
    viewModel: DialerViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_contacts_to_display)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                val accounts = viewModel.availableAccounts
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            viewModel.onAccountFilterChange("")
                            onDismiss()
                        }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SquircleRadioButton(
                        selected = viewModel.selectedAccountFilter.value.isBlank(),
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            viewModel.onAccountFilterChange("")
                            onDismiss()
                        }
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.account_filter_all))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            viewModel.onAccountFilterChange(PRIVATE_VAULT_ACCOUNT_NAME)
                            onDismiss()
                        }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SquircleRadioButton(
                        selected = viewModel.selectedAccountFilter.value == PRIVATE_VAULT_ACCOUNT_NAME,
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            viewModel.onAccountFilterChange(PRIVATE_VAULT_ACCOUNT_NAME)
                            onDismiss()
                        }
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.contact_source_private_vault))
                }
                accounts.forEach { acc ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                viewModel.onAccountFilterChange(acc.name)
                                onDismiss()
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SquircleRadioButton(
                            selected = viewModel.selectedAccountFilter.value == acc.name,
                            onClick = {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                viewModel.onAccountFilterChange(acc.name)
                                onDismiss()
                            }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(acc.displayName)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss, shape = AppShapes.Button) {
                Text(stringResource(R.string.btn_cancel))
            }
        },
        shape = AppShapes.Dialog
    )
}

@Composable
internal fun DefaultAccountDialog(
    viewModel: DialerViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_default_account_for_new)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                val accounts = viewModel.availableAccounts
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            viewModel.updateDefaultContactAccount("", "")
                            onDismiss()
                        }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SquircleRadioButton(
                        selected = viewModel.defaultContactAccountName.value.isBlank(),
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            viewModel.updateDefaultContactAccount("", "")
                            onDismiss()
                        }
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.contact_source_phone))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            viewModel.updateDefaultContactAccount(PRIVATE_VAULT_ACCOUNT_NAME, PRIVATE_VAULT_ACCOUNT_TYPE)
                            onDismiss()
                        }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SquircleRadioButton(
                        selected = viewModel.defaultContactAccountName.value == PRIVATE_VAULT_ACCOUNT_NAME,
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            viewModel.updateDefaultContactAccount(PRIVATE_VAULT_ACCOUNT_NAME, PRIVATE_VAULT_ACCOUNT_TYPE)
                            onDismiss()
                        }
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.contact_source_private_vault))
                }
                accounts.forEach { acc ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                viewModel.updateDefaultContactAccount(acc.name, acc.type)
                                onDismiss()
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SquircleRadioButton(
                            selected = viewModel.defaultContactAccountName.value == acc.name,
                            onClick = {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                viewModel.updateDefaultContactAccount(acc.name, acc.type)
                                onDismiss()
                            }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(acc.displayName)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss, shape = AppShapes.Button) {
                Text(stringResource(R.string.btn_cancel))
            }
        },
        shape = AppShapes.Dialog
    )
}

@Composable
internal fun NameFormatDialog(
    viewModel: DialerViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val currentFormat = viewModel.contactNameFormat.value
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_name_format_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            viewModel.setContactNameFormat(ContactNameFormat.FIRST_NAME_FIRST)
                            onDismiss()
                        }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SquircleRadioButton(
                        selected = currentFormat == ContactNameFormat.FIRST_NAME_FIRST,
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            viewModel.setContactNameFormat(ContactNameFormat.FIRST_NAME_FIRST)
                            onDismiss()
                        }
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.name_format_first_name_first))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            viewModel.setContactNameFormat(ContactNameFormat.LAST_NAME_FIRST)
                            onDismiss()
                        }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SquircleRadioButton(
                        selected = currentFormat == ContactNameFormat.LAST_NAME_FIRST,
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            viewModel.setContactNameFormat(ContactNameFormat.LAST_NAME_FIRST)
                            onDismiss()
                        }
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.name_format_last_name_first))
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss, shape = AppShapes.Button) {
                Text(stringResource(R.string.btn_cancel))
            }
        },
        shape = AppShapes.Dialog
    )
}
