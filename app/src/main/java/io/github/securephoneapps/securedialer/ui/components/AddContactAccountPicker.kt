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

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.ContactAccount
import io.github.securephoneapps.securedialer.model.PRIVATE_VAULT_ACCOUNT_NAME
import io.github.securephoneapps.securedialer.model.PRIVATE_VAULT_ACCOUNT_TYPE
import io.github.securephoneapps.securedialer.ui.icons.AppIcons
import io.github.securephoneapps.securedialer.util.RichHapticEngine

internal fun resolveDefaultContactSaveAccount(
    accountsToPick: List<ContactAccount>,
    defaultAccountName: String,
    selectedAccountFilter: String,
    privateVaultAccount: ContactAccount,
    phoneAccount: ContactAccount,
    phoneStorageLabel: String
): ContactAccount {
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

    return when {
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

@Composable
internal fun AddContactAccountSelectorCard(
    context: Context,
    accountsToPick: List<ContactAccount>,
    selectedAccount: ContactAccount?,
    isEditing: Boolean,
    fieldShape: Shape,
    onSelectAccount: (ContactAccount) -> Unit
) {
    var accountMenuExpanded by remember { mutableStateOf(false) }
    val isPrivateVaultSelected = selectedAccount?.type == PRIVATE_VAULT_ACCOUNT_TYPE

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
                        imageVector = if (isPrivateVaultSelected) Icons.Default.Lock else AppIcons.AccountCircleOutlined,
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
                            imageVector = if (isVault) Icons.Default.Lock else AppIcons.AccountCircleOutlined,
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
                        onSelectAccount(account)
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
