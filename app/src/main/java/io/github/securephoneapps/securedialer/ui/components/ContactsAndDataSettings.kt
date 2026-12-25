/*
 * Copyright (C) 2026 Secure-Phone-apps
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

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import io.github.securephoneapps.securedialer.ContactNameFormat
import io.github.securephoneapps.securedialer.ui.icons.AppIcons
import io.github.securephoneapps.securedialer.ui.icons.AppSettingsIcons
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.data.BackupPayloadFormat
import io.github.securephoneapps.securedialer.data.BackupRestoreManager
import io.github.securephoneapps.securedialer.model.PRIVATE_VAULT_ACCOUNT_NAME
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.launchWithReLockBypass
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ContactsAndDataSettings(
    viewModel: DialerViewModel,
    cardBgColor: Color,
    highlightedTitle: String? = null
) {
    val context = LocalContext.current
    fun getFreshTimestamp(): String = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    var showContactsToDisplayDialog by remember { mutableStateOf(false) }
    var showDefaultAccountDialog by remember { mutableStateOf(false) }
    var showNameFormatDialog by remember { mutableStateOf(false) }

    var showExportPasswordDialog by remember { mutableStateOf(false) }
    var exportPasswordInput by remember { mutableStateOf("") }
    var pendingBackupData by remember { mutableStateOf<String?>(null) }
    var pendingEncryptedRestoreContent by remember { mutableStateOf<String?>(null) }
    var restorePasswordInput by remember { mutableStateOf("") }
    var showPasswordPromptDialog by remember { mutableStateOf(false) }
    var pendingVcfImportContent by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            exportPasswordInput = ""
            restorePasswordInput = ""
            pendingBackupData = null
            pendingEncryptedRestoreContent = null
        }
    }

    val saveBackupFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        val backupData = pendingBackupData
        if (uri != null && backupData != null) {
            viewModel.writeTextToUri(uri, backupData) { success ->
                if (success) {
                    Toast.makeText(context, context.getString(R.string.file_saved_success), Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(context, context.getString(R.string.file_save_failed), Toast.LENGTH_LONG).show()
                }
                pendingBackupData = null
            }
        }
    }

    val openBackupFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.readTextFromUri(uri) { content ->
                if (!content.isNullOrBlank()) {
                    when (BackupRestoreManager.detectBackupFormat(content)) {
                        BackupPayloadFormat.ENCRYPTED_V2,
                        BackupPayloadFormat.ENCRYPTED_V1 -> {
                            pendingEncryptedRestoreContent = content
                            showPasswordPromptDialog = true
                        }
                        BackupPayloadFormat.PLAINTEXT_JSON -> {
                            viewModel.importBackup(content, "") { success ->
                                if (success) {
                                    Toast.makeText(context, context.getString(R.string.backup_restored_success_toast), Toast.LENGTH_LONG).show()
                                } else {
                                    Toast.makeText(context, context.getString(R.string.backup_restore_failed_toast), Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                        BackupPayloadFormat.VCARD -> {
                            Toast.makeText(context, context.getString(R.string.backup_restore_vcard_wrong_importer_toast), Toast.LENGTH_LONG).show()
                        }
                        BackupPayloadFormat.INVALID -> {
                            Toast.makeText(context, context.getString(R.string.backup_restore_failed_toast), Toast.LENGTH_LONG).show()
                        }
                    }
                } else {
                    Toast.makeText(context, context.getString(R.string.file_read_failed), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val saveVcfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/x-vcard")
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.exportContactsVcf { vcfData ->
                viewModel.writeTextToUri(uri, vcfData) { success ->
                    if (success) {
                        Toast.makeText(context, context.getString(R.string.file_saved_success), Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(context, context.getString(R.string.file_save_failed), Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    val openVcfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.readTextFromUri(uri) { rawVcf ->
                if (!rawVcf.isNullOrBlank()) {
                    pendingVcfImportContent = rawVcf
                } else {
                    Toast.makeText(context, context.getString(R.string.file_read_failed), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Box(modifier = Modifier.widthIn(max = 600.dp)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 32.dp)
            ) {
        // [Header] CONTACTS MANAGEMENT
        item {
            PreferenceHeader(stringResource(R.string.header_contacts_management))
        }

        // Contacts to display Card
        item {
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle("Account Display Filters", highlightedTitle) ||
                        isMatchTitle("Contacts & Data Settings", highlightedTitle) ||
                        isMatchTitle("Contacts to display", highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                val currentFilter = viewModel.selectedAccountFilter.value
                val filterSub = when {
                    currentFilter.isBlank() -> stringResource(R.string.account_filter_all)
                    currentFilter == PRIVATE_VAULT_ACCOUNT_NAME -> stringResource(R.string.contact_source_private_vault)
                    else -> viewModel.availableAccounts.firstOrNull { it.name == currentFilter }?.displayName ?: currentFilter
                }
                SettingsRowNav(
                    title = stringResource(R.string.settings_contacts_to_display),
                    subtitle = filterSub,
                    onClick = { showContactsToDisplayDialog = true },
                    icon = AppSettingsIcons.FilterList,
                    iconBgColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    iconTint = MaterialTheme.colorScheme.primary
                )
            }
        }

        // Default Account Card
        item {
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle("Default Save Account", highlightedTitle) ||
                        isMatchTitle("Default Account", highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                val defaultAccName = viewModel.defaultContactAccountName.value
                val defaultAccSub = when {
                    defaultAccName.isBlank() -> stringResource(R.string.contact_source_phone)
                    defaultAccName == PRIVATE_VAULT_ACCOUNT_NAME -> stringResource(R.string.contact_source_private_vault)
                    else -> viewModel.availableAccounts.firstOrNull { it.name == defaultAccName }?.displayName ?: defaultAccName
                }
                SettingsRowNav(
                    title = stringResource(R.string.settings_default_account_for_new),
                    subtitle = defaultAccSub,
                    onClick = { showDefaultAccountDialog = true },
                    icon = AppIcons.PersonAdd,
                    iconBgColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    iconTint = MaterialTheme.colorScheme.secondary
                )
            }
        }

        // Name format & sort order Card
        item {
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle("Name format & sort order", highlightedTitle) ||
                        isMatchTitle("Sort contacts", highlightedTitle) ||
                        isMatchTitle("Name Format", highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                val currentFormat = viewModel.contactNameFormat.value
                val formatSub = if (currentFormat == ContactNameFormat.FIRST_NAME_FIRST) {
                    stringResource(R.string.name_format_first_name_first)
                } else {
                    stringResource(R.string.name_format_last_name_first)
                }
                SettingsRowNav(
                    title = stringResource(R.string.settings_name_format_title),
                    subtitle = formatSub,
                    onClick = { showNameFormatDialog = true },
                    icon = AppIcons.SortByAlpha,
                    iconBgColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
                    iconTint = MaterialTheme.colorScheme.tertiary
                )
            }
        }

        // [Header] BACKUP & RESTORE
        item {
            Spacer(modifier = Modifier.height(12.dp))
            PreferenceHeader(stringResource(R.string.header_data_backup))
        }

        // Export Local Backup Card
        item {
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle("Database Backup & Restore", highlightedTitle) ||
                        isMatchTitle("Backup", highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                SettingsRowNav(
                    title = stringResource(R.string.backup_export_title),
                    subtitle = stringResource(R.string.backup_export_desc),
                    onClick = {
                        exportPasswordInput = ""
                        showExportPasswordDialog = true
                    },
                    icon = AppSettingsIcons.CloudDownload,
                    iconBgColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    iconTint = MaterialTheme.colorScheme.primary
                )
            }
        }

        // Restore Local Backup Card
        item {
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle("Restore", highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                SettingsRowNav(
                    title = stringResource(R.string.btn_restore_backup_file),
                    subtitle = stringResource(R.string.settings_backup_restore_sub),
                    onClick = {
                        openBackupFileLauncher.launchWithReLockBypass(arrayOf("application/json", "text/plain", "*/*"))
                    },
                    icon = AppSettingsIcons.Restore,
                    iconBgColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    iconTint = MaterialTheme.colorScheme.secondary
                )
            }
        }

        // [Header] CONTACTS IMPORT & EXPORT
        item {
            Spacer(modifier = Modifier.height(12.dp))
            PreferenceHeader(stringResource(R.string.header_contacts_import_export))
        }

        // Export Contacts (.vcf) Card
        item {
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle("Export Contacts (vCard / .vcf)", highlightedTitle) ||
                        isMatchTitle("Export Contacts", highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                SettingsRowNav(
                    title = stringResource(R.string.settings_export_contacts_vcard),
                    subtitle = stringResource(R.string.vcf_migration_desc),
                    onClick = {
                        saveVcfLauncher.launchWithReLockBypass("contacts_${getFreshTimestamp()}.vcf")
                    },
                    icon = AppIcons.Contacts,
                    iconBgColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
                    iconTint = MaterialTheme.colorScheme.tertiary
                )
            }
        }

        // Import Contacts (.vcf) Card
        item {
            HighlightableCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                cardBgColor = cardBgColor,
                isHighlighted = isMatchTitle("Import Contacts", highlightedTitle),
                shape = MaterialTheme.shapes.medium
            ) {
                SettingsRowNav(
                    title = stringResource(R.string.settings_import_contacts_vcard),
                    subtitle = stringResource(R.string.settings_import_contacts_vcard_sub),
                    onClick = {
                        openVcfLauncher.launchWithReLockBypass(arrayOf("text/x-vcard", "text/vcard", "text/plain", "*/*"))
                    },
                    icon = AppSettingsIcons.UploadFile,
                    iconBgColor = MaterialTheme.colorScheme.surfaceVariant,
                    iconTint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
        }
    }

    if (showExportPasswordDialog) {
        ExportBackupPasswordDialog(
            passwordInput = exportPasswordInput,
            onPasswordChange = { exportPasswordInput = it },
            onDismiss = {
                exportPasswordInput = ""
                showExportPasswordDialog = false
            },
            onConfirmSave = { chars ->
                exportPasswordInput = ""
                showExportPasswordDialog = false
                viewModel.exportBackup(chars) { data ->
                    pendingBackupData = data
                    saveBackupFileLauncher.launchWithReLockBypass("dialer_backup_${getFreshTimestamp()}.json")
                }
            }
        )
    }

    if (showContactsToDisplayDialog) {
        ContactsToDisplayDialog(
            viewModel = viewModel,
            onDismiss = { showContactsToDisplayDialog = false }
        )
    }

    if (showDefaultAccountDialog) {
        DefaultAccountDialog(
            viewModel = viewModel,
            onDismiss = { showDefaultAccountDialog = false }
        )
    }

    if (showNameFormatDialog) {
        NameFormatDialog(
            viewModel = viewModel,
            onDismiss = { showNameFormatDialog = false }
        )
    }

    val encryptedRestoreContent = pendingEncryptedRestoreContent
    if (showPasswordPromptDialog && encryptedRestoreContent != null) {
        RestorePasswordPromptDialog(
            passwordInput = restorePasswordInput,
            onPasswordChange = { restorePasswordInput = it },
            onDismiss = {
                restorePasswordInput = ""
                showPasswordPromptDialog = false
                pendingEncryptedRestoreContent = null
            },
            onConfirmRestore = { chars ->
                restorePasswordInput = ""
                viewModel.importBackup(encryptedRestoreContent, chars) { success ->
                    if (success) {
                        Toast.makeText(context, context.getString(R.string.backup_restored_success_toast), Toast.LENGTH_LONG).show()
                        showPasswordPromptDialog = false
                        pendingEncryptedRestoreContent = null
                    } else {
                        Toast.makeText(context, context.getString(R.string.backup_restore_failed_toast), Toast.LENGTH_LONG).show()
                    }
                }
            }
        )
    }

    val rawVcfToImport = pendingVcfImportContent
    if (rawVcfToImport != null) {
        VcfImportDestinationDialog(
            viewModel = viewModel,
            rawVcf = rawVcfToImport,
            onDismiss = { pendingVcfImportContent = null }
        )
    }
}