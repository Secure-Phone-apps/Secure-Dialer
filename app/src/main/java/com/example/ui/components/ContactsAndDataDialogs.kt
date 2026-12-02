/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example.ui.components

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.ContactNameFormat
import com.example.R
import com.example.model.PRIVATE_VAULT_ACCOUNT_NAME
import com.example.model.PRIVATE_VAULT_ACCOUNT_TYPE
import com.example.ui.theme.AppShapes
import com.example.ui.viewmodel.DialerViewModel
import com.example.util.RichHapticEngine

@Composable
internal fun ExportBackupPasswordDialog(
    passwordInput: String,
    onPasswordChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirmSave: (CharArray) -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_export_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.backup_export_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = passwordInput,
                    onValueChange = onPasswordChange,
                    label = { Text(stringResource(R.string.backup_password_label)) },
                    placeholder = { Text(stringResource(R.string.optional_note_label)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                    onConfirmSave(passwordInput.toCharArray())
                },
                shape = AppShapes.Button
            ) {
                Text(stringResource(R.string.btn_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = AppShapes.Button) {
                Text(stringResource(R.string.btn_cancel))
            }
        },
        shape = AppShapes.Dialog
    )
}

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
        confirmButton = {
            TextButton(onClick = onDismiss, shape = AppShapes.Button) {
                Text(stringResource(R.string.close))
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
        confirmButton = {
            TextButton(onClick = onDismiss, shape = AppShapes.Button) {
                Text(stringResource(R.string.close))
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
        confirmButton = {
            TextButton(onClick = onDismiss, shape = AppShapes.Button) {
                Text(stringResource(R.string.close))
            }
        },
        shape = AppShapes.Dialog
    )
}

@Composable
internal fun RestorePasswordPromptDialog(
    passwordInput: String,
    onPasswordChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirmRestore: (CharArray) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_password_label)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.backup_restore_desc),
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = passwordInput,
                    onValueChange = onPasswordChange,
                    label = { Text(stringResource(R.string.backup_password_label)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmRestore(passwordInput.toCharArray()) },
                shape = AppShapes.Button
            ) {
                Text(stringResource(R.string.backup_restore_btn))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = AppShapes.Button) {
                Text(stringResource(R.string.close))
            }
        },
        shape = AppShapes.Dialog
    )
}

@Composable
internal fun VcfImportDestinationDialog(
    viewModel: DialerViewModel,
    rawVcf: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.UploadFile,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = { Text(stringResource(R.string.vcf_import_dest_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.vcf_import_dest_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    onClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                        onDismiss()
                        viewModel.importContactsVcfDetailed(
                            rawData = rawVcf,
                            saveToPrivateVault = true
                        ) { res ->
                            Toast.makeText(
                                context,
                                if (res.importedCount > 0) {
                                    context.getString(R.string.vcf_imported_summary, res.importedCount)
                                } else {
                                    context.getString(R.string.file_read_failed)
                                },
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    },
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth().testTag("vcf_import_dest_private_btn")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.vcf_import_dest_private),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = stringResource(R.string.vcf_import_dest_private_sub),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                        }
                    }
                }

                Surface(
                    onClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                        onDismiss()
                        val defName = viewModel.defaultContactAccountName.value.takeUnless { it == PRIVATE_VAULT_ACCOUNT_NAME } ?: ""
                        val defType = viewModel.defaultContactAccountType.value.takeUnless { it == PRIVATE_VAULT_ACCOUNT_TYPE } ?: ""
                        viewModel.importContactsVcfDetailed(
                            rawData = rawVcf,
                            saveToPrivateVault = false,
                            accountName = defName,
                            accountType = defType
                        ) { res ->
                            Toast.makeText(
                                context,
                                if (res.importedCount > 0) {
                                    context.getString(R.string.vcf_imported_summary, res.importedCount)
                                } else {
                                    context.getString(R.string.file_read_failed)
                                },
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    },
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth().testTag("vcf_import_dest_system_btn")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Contacts,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.vcf_import_dest_system),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.vcf_import_dest_system_sub),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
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
