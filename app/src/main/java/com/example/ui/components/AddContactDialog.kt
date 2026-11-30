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

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ContactAccount
import com.example.model.LabeledAddress
import com.example.model.LabeledEmail
import com.example.model.LabeledNumber
import com.example.model.PRIVATE_VAULT_ACCOUNT_NAME
import com.example.model.PRIVATE_VAULT_ACCOUNT_TYPE
import com.example.util.RichHapticEngine
import java.util.UUID
import com.example.ui.theme.AppShapes
import com.example.ui.theme.SquircleShape

data class PhoneInputState(
    val id: String = UUID.randomUUID().toString(),
    val rawNumber: String = "",
    val label: String = "Mobile",
    val isPrimary: Boolean = false
)

data class EmailInputState(
    val id: String = UUID.randomUUID().toString(),
    val email: String = "",
    val label: String = "Home"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddContactDialog(
    initialName: String,
    initialNumber: String,
    initialLabel: String,
    initialEmail: String = "",
    initialNote: String = "",
    isEditing: Boolean = false,
    initialNumbers: List<LabeledNumber> = emptyList(),
    initialEmails: List<LabeledEmail> = emptyList(),
    initialAddresses: List<LabeledAddress> = emptyList(),
    availableAccounts: List<ContactAccount> = emptyList(),
    selectedAccountFilter: String = "",
    defaultAccountName: String = "",
    onDismiss: () -> Unit,
    onConfirm: (name: String, number: String, label: String, email: String, accountName: String, accountType: String) -> Unit = { _, _, _, _, _, _ -> },
    onConfirmWithDetails: ((name: String, numbers: List<LabeledNumber>, emails: List<LabeledEmail>, addresses: List<LabeledAddress>, accountName: String, accountType: String) -> Unit)? = null,
    onConfirmWithFullDetails: ((name: String, numbers: List<LabeledNumber>, emails: List<LabeledEmail>, addresses: List<LabeledAddress>, accountName: String, accountType: String, note: String) -> Unit)? = null
) {
    val context = LocalContext.current
    val fieldShape = SquircleShape(18.dp)
    val buttonShape = SquircleShape(20.dp)

    var firstName by remember { mutableStateOf("") }
    var lastName by remember { mutableStateOf("") }
    var addressInput by remember { mutableStateOf(initialAddresses.firstOrNull()?.address ?: "") }
    var noteInput by remember { mutableStateOf(initialNote) }

    val privateVaultDisplayName = stringResource(R.string.contact_source_private_vault)
    val privateVaultAccount = remember(privateVaultDisplayName) {
        ContactAccount(
            name = PRIVATE_VAULT_ACCOUNT_NAME,
            type = PRIVATE_VAULT_ACCOUNT_TYPE,
            displayName = privateVaultDisplayName
        )
    }

    val phoneStorageLabel = stringResource(R.string.contact_source_phone)
    val phoneAccount = remember(availableAccounts, phoneStorageLabel) {
        availableAccounts.firstOrNull {
            it.name == "Phone" || it.type.contains("local") || it.displayName.contains("Phone", ignoreCase = true) || it.displayName == phoneStorageLabel
        } ?: ContactAccount(name = "Phone", type = "com.android.localphone", displayName = phoneStorageLabel)
    }

    val accountsToPick = remember(availableAccounts, phoneAccount, privateVaultAccount) {
        val list = availableAccounts.filterNot { it.type == PRIVATE_VAULT_ACCOUNT_TYPE || it.name == PRIVATE_VAULT_ACCOUNT_NAME }.toMutableList()
        if (list.none { it.name == phoneAccount.name && it.type == phoneAccount.type }) {
            list.add(0, phoneAccount)
        }
        list.add(0, privateVaultAccount)
        list
    }

    val defaultSaveAccount = remember(accountsToPick, defaultAccountName, selectedAccountFilter, privateVaultAccount, phoneAccount, phoneStorageLabel) {
        val isPrivateSelected = selectedAccountFilter == PRIVATE_VAULT_ACCOUNT_NAME
        val isPrivateDefault = defaultAccountName == PRIVATE_VAULT_ACCOUNT_NAME

        val isLocalSelected = selectedAccountFilter.equals("Phone", ignoreCase = true) ||
                selectedAccountFilter.equals("Phone storage", ignoreCase = true) ||
                selectedAccountFilter.equals(phoneStorageLabel, ignoreCase = true) ||
                selectedAccountFilter.contains("local", ignoreCase = true)

        val isLocalDefault = defaultAccountName.isBlank() ||
                defaultAccountName.equals("Phone", ignoreCase = true) ||
                defaultAccountName.equals("Phone storage", ignoreCase = true) ||
                defaultAccountName.equals(phoneStorageLabel, ignoreCase = true) ||
                defaultAccountName.contains("local", ignoreCase = true)

        when {
            isPrivateSelected -> privateVaultAccount
            selectedAccountFilter.isNotBlank() && !isLocalSelected -> {
                accountsToPick.firstOrNull { it.name == selectedAccountFilter }
                    ?: accountsToPick.firstOrNull { it.type == "com.google" }
                    ?: phoneAccount
            }
            selectedAccountFilter.isNotBlank() && isLocalSelected -> phoneAccount
            isPrivateDefault -> privateVaultAccount
            defaultAccountName.isNotBlank() && !isLocalDefault -> {
                accountsToPick.firstOrNull { it.name == defaultAccountName }
                    ?: accountsToPick.firstOrNull { it.type == "com.google" }
                    ?: phoneAccount
            }
            isLocalDefault -> phoneAccount
            else -> accountsToPick.firstOrNull { it.type == "com.google" } ?: phoneAccount
        }
    }

    var selectedAccount by remember(defaultSaveAccount) { mutableStateOf<ContactAccount?>(defaultSaveAccount) }
    var accountMenuExpanded by remember { mutableStateOf(false) }

    var showEmailField by remember { mutableStateOf(initialEmails.isNotEmpty() || initialEmail.isNotBlank()) }
    var showAddressField by remember { mutableStateOf(initialAddresses.isNotEmpty() || addressInput.isNotBlank()) }
    var showNoteField by remember { mutableStateOf(initialNote.isNotBlank()) }

    val phoneInputs = remember {
        mutableStateListOf<PhoneInputState>().apply {
            if (initialNumbers.isNotEmpty()) {
                initialNumbers.forEach { item ->
                    add(PhoneInputState(rawNumber = item.number, label = item.label, isPrimary = item.isPrimary))
                }
            } else if (initialNumber.isNotBlank()) {
                add(PhoneInputState(rawNumber = initialNumber, label = initialLabel.ifBlank { "Mobile" }, isPrimary = true))
            } else {
                add(PhoneInputState(rawNumber = "", label = "Mobile", isPrimary = true))
            }
        }
    }

    val emailInputs = remember {
        mutableStateListOf<EmailInputState>().apply {
            if (initialEmails.isNotEmpty()) {
                initialEmails.forEach { item ->
                    add(EmailInputState(email = item.email, label = item.label))
                }
            } else if (initialEmail.isNotBlank()) {
                add(EmailInputState(email = initialEmail, label = "Home"))
            }
        }
    }

    LaunchedEffect(initialName) {
        val trimmed = initialName.trim()
        if (trimmed.isNotEmpty()) {
            val parts = trimmed.split("\\s+".toRegex())
            if (parts.isNotEmpty()) {
                firstName = parts[0]
                if (parts.size > 1) {
                    lastName = parts.subList(1, parts.size).joinToString(" ")
                }
            }
        }
    }

    val expressiveFieldColors = TextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        focusedIndicatorColor = MaterialTheme.colorScheme.primary,
        unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent
    )

    val isPrivateVaultSelected = selectedAccount?.type == PRIVATE_VAULT_ACCOUNT_TYPE

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = SquircleShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = {
            Text(
                text = if (!isEditing && initialName.isEmpty() && initialNumber.isEmpty()) stringResource(R.string.add_contact_dialog_title) else stringResource(R.string.edit_contact_dialog_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().testTag("dialog_fields_list"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (accountsToPick.isNotEmpty()) {
                    item {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            Surface(
                                onClick = {
                                    if (!isEditing) {
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                        accountMenuExpanded = true
                                    }
                                },
                                enabled = !isEditing,
                                modifier = Modifier.fillMaxWidth().testTag("dialog_account_selector"),
                                shape = fieldShape,
                                color = if (isPrivateVaultSelected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = if (isPrivateVaultSelected) Icons.Default.Lock else Icons.Outlined.AccountCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Column {
                                            Text(
                                                text = stringResource(R.string.contact_source_label),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = selectedAccount?.displayName ?: stringResource(R.string.contact_source_phone),
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                    if (!isEditing) {
                                        Icon(
                                            imageVector = Icons.Default.ArrowDropDown,
                                            contentDescription = stringResource(R.string.contact_source_select),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            DropdownMenu(
                                expanded = accountMenuExpanded,
                                onDismissRequest = { accountMenuExpanded = false }
                            ) {
                                accountsToPick.forEach { account ->
                                    val isVault = account.type == PRIVATE_VAULT_ACCOUNT_TYPE
                                    DropdownMenuItem(
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (isVault) Icons.Default.Lock else Icons.Outlined.AccountCircle,
                                                contentDescription = null,
                                                tint = if (isVault) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        },
                                        text = {
                                            Text(
                                                text = account.displayName,
                                                fontWeight = if (account.name == selectedAccount?.name) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        onClick = {
                                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                            selectedAccount = account
                                            accountMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        if (isPrivateVaultSelected) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.contact_source_private_vault_desc),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        }
                    }
                }

                // Name inputs
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextField(
                            value = firstName,
                            onValueChange = { firstName = it },
                            label = { Text(stringResource(R.string.label_first_name)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("dialog_first_name_input"),
                            shape = fieldShape,
                            colors = expressiveFieldColors
                        )
                        TextField(
                            value = lastName,
                            onValueChange = { lastName = it },
                            label = { Text(stringResource(R.string.label_last_name)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("dialog_last_name_input"),
                            shape = fieldShape,
                            colors = expressiveFieldColors
                        )
                    }
                }

                // FIXED: itemsIndexed with unique key eliminates stale state on item removal
                itemsIndexed(phoneInputs, key = { _, item -> item.id }) { index, phoneItem ->
                    var labelMenuExpanded by remember { mutableStateOf(false) }

                    TextField(
                        value = phoneItem.rawNumber,
                        onValueChange = { phoneInputs[index] = phoneItem.copy(rawNumber = it) },
                        label = { Text(stringResource(R.string.label_phone_number)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        colors = expressiveFieldColors,
                        shape = fieldShape,
                        modifier = Modifier.fillMaxWidth().testTag("dialog_phone_input_$index"),
                        leadingIcon = {
                            Box {
                                TextButton(
                                    onClick = {
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                        labelMenuExpanded = true
                                    },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    shape = AppShapes.Button
                                ) {
                                    Text(localizeContactLabel(phoneItem.label), style = MaterialTheme.typography.labelSmall)
                                    Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                                DropdownMenu(
                                    expanded = labelMenuExpanded,
                                    onDismissRequest = { labelMenuExpanded = false }
                                ) {
                                    listOf("Mobile", "Work", "Home", "Main", "Other").forEach { lbl ->
                                        DropdownMenuItem(
                                            text = { Text(localizeContactLabel(lbl)) },
                                            onClick = {
                                                phoneInputs[index] = phoneItem.copy(label = lbl)
                                                labelMenuExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        },
                        trailingIcon = {
                            SquircleIconButton(
                                onClick = {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                    if (phoneInputs.size > 1) {
                                        phoneInputs.removeAt(index)
                                    } else {
                                        phoneInputs[0] = phoneItem.copy(rawNumber = "")
                                    }
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = stringResource(R.string.btn_delete),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    )
                }

                item {
                    FilledTonalButton(
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            phoneInputs.add(PhoneInputState(rawNumber = "", label = "Mobile", isPrimary = false))
                        },
                        shape = buttonShape,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.label_phone_number), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    }
                }

                if (showEmailField) {
                    itemsIndexed(emailInputs, key = { _, item -> item.id }) { index, emailItem ->
                        var labelMenuExpanded by remember { mutableStateOf(false) }

                        TextField(
                            value = emailItem.email,
                            onValueChange = { emailInputs[index] = emailItem.copy(email = it) },
                            label = { Text(stringResource(R.string.label_email)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            colors = expressiveFieldColors,
                            shape = fieldShape,
                            modifier = Modifier.fillMaxWidth().testTag("dialog_email_input_$index"),
                            leadingIcon = {
                                Box {
                                    TextButton(
                                        onClick = {
                                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                            labelMenuExpanded = true
                                        },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                        shape = AppShapes.Button
                                    ) {
                                        Text(localizeContactLabel(emailItem.label), style = MaterialTheme.typography.labelSmall)
                                        Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                    DropdownMenu(
                                        expanded = labelMenuExpanded,
                                        onDismissRequest = { labelMenuExpanded = false }
                                    ) {
                                        listOf("Home", "Work", "Other").forEach { lbl ->
                                            DropdownMenuItem(
                                                text = { Text(localizeContactLabel(lbl)) },
                                                onClick = {
                                                    emailInputs[index] = emailItem.copy(label = lbl)
                                                    labelMenuExpanded = false
                                                }
                                            )
                                        }
                                    }
                                }
                            },
                            trailingIcon = {
                                SquircleIconButton(
                                    onClick = {
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                        if (emailInputs.size > 1) {
                                            emailInputs.removeAt(index)
                                        } else {
                                            emailInputs.clear()
                                            showEmailField = false
                                        }
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = stringResource(R.string.btn_delete),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        )
                    }
                }

                if (showAddressField) {
                    item {
                        TextField(
                            value = addressInput,
                            onValueChange = { addressInput = it },
                            label = { Text(stringResource(R.string.label_address)) },
                            singleLine = false,
                            maxLines = 2,
                            modifier = Modifier.fillMaxWidth().testTag("dialog_address_input"),
                            shape = fieldShape,
                            colors = expressiveFieldColors,
                            trailingIcon = {
                                SquircleIconButton(
                                    onClick = {
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                        addressInput = ""
                                        showAddressField = false
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = stringResource(R.string.btn_delete),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        )
                    }
                }

                if (showNoteField) {
                    item {
                        TextField(
                            value = noteInput,
                            onValueChange = { noteInput = it },
                            label = { Text(stringResource(R.string.label_notes)) },
                            singleLine = false,
                            minLines = 2,
                            maxLines = 5,
                            modifier = Modifier.fillMaxWidth().testTag("dialog_note_input"),
                            shape = fieldShape,
                            colors = expressiveFieldColors,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Description,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            trailingIcon = {
                                SquircleIconButton(
                                    onClick = {
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                        noteInput = ""
                                        showNoteField = false
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = stringResource(R.string.btn_delete),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        )
                    }
                }

                item {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!showEmailField || emailInputs.isEmpty()) {
                            FilledTonalButton(
                                onClick = {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                    if (emailInputs.isEmpty()) {
                                        emailInputs.add(EmailInputState(email = "", label = "Home"))
                                    }
                                    showEmailField = true
                                },
                                shape = buttonShape,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.label_email), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            FilledTonalButton(
                                onClick = {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                    emailInputs.add(EmailInputState(email = "", label = "Home"))
                                },
                                shape = buttonShape,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.label_email), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        if (!showAddressField) {
                            FilledTonalButton(
                                onClick = {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                    showAddressField = true
                                },
                                shape = buttonShape,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.label_address), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        if (!showNoteField) {
                            FilledTonalButton(
                                onClick = {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                    showNoteField = true
                                },
                                modifier = Modifier.testTag("dialog_add_notes_btn"),
                                shape = buttonShape,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.add_notes), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val hasValidNumber = phoneInputs.any { it.rawNumber.trim().isNotEmpty() }
            Button(
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                    val finalName = "${firstName.trim()} ${lastName.trim()}".trim()
                    val numbersList = phoneInputs.filter { it.rawNumber.trim().isNotEmpty() }.mapIndexed { idx, p ->
                        LabeledNumber(
                            number = p.rawNumber.trim(),
                            label = p.label.ifBlank { "Mobile" },
                            isPrimary = idx == 0
                        )
                    }
                    val emailsList = emailInputs.filter { it.email.trim().isNotEmpty() }.map {
                        LabeledEmail(email = it.email.trim(), label = it.label.ifBlank { "Home" })
                    }
                    val addressesList = if (addressInput.trim().isNotEmpty()) {
                        listOf(LabeledAddress(address = addressInput.trim(), label = "Home"))
                    } else emptyList()

                    val accName = selectedAccount?.name ?: ""
                    val accType = selectedAccount?.type ?: ""
                    val cleanNote = noteInput.trim()

                    when {
                        onConfirmWithFullDetails != null -> {
                            onConfirmWithFullDetails(finalName, numbersList, emailsList, addressesList, accName, accType, cleanNote)
                        }
                        onConfirmWithDetails != null -> {
                            onConfirmWithDetails(finalName, numbersList, emailsList, addressesList, accName, accType)
                        }
                        else -> {
                            val primaryNum = numbersList.firstOrNull()?.number ?: ""
                            val primaryLabel = numbersList.firstOrNull()?.label ?: "Mobile"
                            val primaryEmail = emailsList.firstOrNull()?.email ?: ""
                            onConfirm(finalName, primaryNum, primaryLabel, primaryEmail, accName, accType)
                        }
                    }
                },
                enabled = (firstName.trim().isNotEmpty() || lastName.trim().isNotEmpty()) && hasValidNumber,
                modifier = Modifier.testTag("dialog_save_contact_button"),
                shape = buttonShape
            ) {
                Text(stringResource(R.string.btn_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    onDismiss()
                },
                shape = buttonShape
            ) {
                Text(stringResource(R.string.btn_cancel))
            }
        }
    )
}