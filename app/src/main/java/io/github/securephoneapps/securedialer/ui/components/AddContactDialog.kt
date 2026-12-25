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

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.ContactAccount
import io.github.securephoneapps.securedialer.model.LabeledAddress
import io.github.securephoneapps.securedialer.model.LabeledEmail
import io.github.securephoneapps.securedialer.model.LabeledNumber
import io.github.securephoneapps.securedialer.model.PRIVATE_VAULT_ACCOUNT_NAME
import io.github.securephoneapps.securedialer.model.PRIVATE_VAULT_ACCOUNT_TYPE
import io.github.securephoneapps.securedialer.ui.theme.SquircleShape
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import java.util.UUID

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
        resolveDefaultContactSaveAccount(
            accountsToPick = accountsToPick,
            defaultAccountName = defaultAccountName,
            selectedAccountFilter = selectedAccountFilter,
            privateVaultAccount = privateVaultAccount,
            phoneAccount = phoneAccount,
            phoneStorageLabel = phoneStorageLabel
        )
    }

    var selectedAccount by remember(defaultSaveAccount) { mutableStateOf<ContactAccount?>(defaultSaveAccount) }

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


    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .widthIn(max = 560.dp),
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
                        AddContactAccountSelectorCard(
                            context = context,
                            accountsToPick = accountsToPick,
                            selectedAccount = selectedAccount,
                            isEditing = isEditing,
                            fieldShape = fieldShape,
                            onSelectAccount = { selectedAccount = it }
                        )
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

                itemsIndexed(phoneInputs, key = { _, item -> item.id }) { index, phoneItem ->
                    AddContactPhoneInputRow(
                        context = context,
                        index = index,
                        phoneItem = phoneItem,
                        fieldShape = fieldShape,
                        expressiveFieldColors = expressiveFieldColors,
                        onNumberChange = { phoneInputs[index] = phoneItem.copy(rawNumber = it) },
                        onLabelChange = { phoneInputs[index] = phoneItem.copy(label = it) },
                        onSetPrimary = {
                            phoneInputs.indices.forEach { i ->
                                phoneInputs[i] = phoneInputs[i].copy(isPrimary = i == index)
                            }
                        },
                        onRemoveOrClear = {
                            if (phoneInputs.size > 1) {
                                val wasPrimary = phoneItem.isPrimary
                                phoneInputs.removeAt(index)
                                if (wasPrimary && phoneInputs.isNotEmpty()) {
                                    phoneInputs[0] = phoneInputs[0].copy(isPrimary = true)
                                }
                            } else {
                                phoneInputs[0] = phoneItem.copy(rawNumber = "", isPrimary = true)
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
                        AddContactEmailInputRow(
                            context = context,
                            index = index,
                            emailItem = emailItem,
                            fieldShape = fieldShape,
                            expressiveFieldColors = expressiveFieldColors,
                            onEmailChange = { emailInputs[index] = emailItem.copy(email = it) },
                            onLabelChange = { emailInputs[index] = emailItem.copy(label = it) },
                            onRemove = {
                                if (emailInputs.size > 1) {
                                    emailInputs.removeAt(index)
                                } else {
                                    emailInputs.clear()
                                    showEmailField = false
                                }
                            }
                        )
                    }
                }

                if (showAddressField) {
                    item {
                        AddContactAddressInputRow(
                            context = context,
                            addressInput = addressInput,
                            fieldShape = fieldShape,
                            expressiveFieldColors = expressiveFieldColors,
                            onAddressChange = { addressInput = it },
                            onClearAndHide = {
                                addressInput = ""
                                showAddressField = false
                            }
                        )
                    }
                }

                if (showNoteField) {
                    item {
                        AddContactNoteInputRow(
                            context = context,
                            noteInput = noteInput,
                            fieldShape = fieldShape,
                            expressiveFieldColors = expressiveFieldColors,
                            onNoteChange = { noteInput = it },
                            onClearAndHide = {
                                noteInput = ""
                                showNoteField = false
                            }
                        )
                    }
                }

                item {
                    AddContactOptionalFieldsChipsRow(
                        context = context,
                        buttonShape = buttonShape,
                        showEmailField = showEmailField,
                        hasEmails = emailInputs.isNotEmpty(),
                        showAddressField = showAddressField,
                        showNoteField = showNoteField,
                        onAddOrShowEmail = {
                            if (!showEmailField || emailInputs.isEmpty()) {
                                if (emailInputs.isEmpty()) {
                                    emailInputs.add(EmailInputState(email = "", label = "Home"))
                                }
                                showEmailField = true
                            } else {
                                emailInputs.add(EmailInputState(email = "", label = "Home"))
                            }
                        },
                        onShowAddress = { showAddressField = true },
                        onShowNote = { showNoteField = true }
                    )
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
                            isPrimary = p.isPrimary || (idx == 0 && phoneInputs.none { it.isPrimary })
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