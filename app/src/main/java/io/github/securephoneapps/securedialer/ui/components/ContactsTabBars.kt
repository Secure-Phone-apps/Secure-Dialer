/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.ui.icons.AppIcons
import io.github.securephoneapps.securedialer.ui.icons.AppSettingsIcons
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.SquircleShape
import io.github.securephoneapps.securedialer.util.RichHapticEngine

@Composable
internal fun ContactsPermissionBanner(
    onRequestPermission: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .testTag("contacts_permission_card"),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer
        ),
        shape = MaterialTheme.shapes.medium
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.permissions_required),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.contacts_perm_desc),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = onRequestPermission,
                modifier = Modifier.heightIn(min = 48.dp),
                shape = AppShapes.Button
            ) {
                Text(stringResource(R.string.enable_contacts_perm))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ContactsMultiSelectBar(
    selectedCount: Int,
    selectedContactsList: List<Contact>,
    allVisibleIds: Set<Long>,
    selectedContactIds: Set<Long>,
    onCloseSelection: () -> Unit,
    onUpdateSelection: (Set<Long>) -> Unit,
    onDeleteSelected: () -> Unit,
    onExportSelectedVcf: () -> Unit,
    onMoveSelectedToVault: (List<Contact>) -> Unit
) {
    val context = LocalContext.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .testTag("multi_select_bar"),
        shape = SquircleShape(18.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    SquircleIconButton(
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            onCloseSelection()
                        },
                        modifier = Modifier.size(48.dp).testTag("multi_select_close_btn")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.close))
                    }
                    Text(
                        text = pluralStringResource(R.plurals.multi_select_title, selectedCount, selectedCount),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val isAllSelected = allVisibleIds.isNotEmpty() && selectedContactIds.containsAll(allVisibleIds)
                TextButton(
                    onClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        onUpdateSelection(if (isAllSelected) emptySet() else allVisibleIds)
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("multi_select_all_btn"),
                    shape = AppShapes.Button
                ) {
                    Text(
                        text = stringResource(
                            if (isAllSelected) R.string.action_deselect_all else R.string.action_select_all
                        ),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
                        if (selectedContactsList.isNotEmpty()) {
                            onDeleteSelected()
                        }
                    },
                    enabled = selectedContactsList.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    shape = SquircleShape(14.dp),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("multi_select_delete_btn"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.btn_delete), maxLines = 1)
                }

                FilledTonalButton(
                    onClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                        if (selectedContactsList.isNotEmpty()) {
                            onExportSelectedVcf()
                        }
                    },
                    enabled = selectedContactsList.isNotEmpty(),
                    shape = SquircleShape(14.dp),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("multi_select_export_vcf_btn"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_export_vcf), maxLines = 1)
                }

                val hasNonPrivateSelected = selectedContactsList.any { !it.isPrivateVault }
                if (hasNonPrivateSelected) {
                    FilledTonalButton(
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                            val toMove = selectedContactsList.filter { !it.isPrivateVault }
                            if (toMove.isNotEmpty()) {
                                onMoveSelectedToVault(toMove)
                            }
                        },
                        shape = SquircleShape(14.dp),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("multi_select_move_vault_btn"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.move_to_private_vault), maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ContactsFilterActionBar(
    showOnlyFavorites: Boolean,
    hasAnyContacts: Boolean,
    isVeryNarrowWidth: Boolean,
    onToggleFavorites: () -> Unit,
    onEnterSelectionMode: () -> Unit,
    onAddContactClick: () -> Unit
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Button(
            onClick = onToggleFavorites,
            shape = SquircleShape(16.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (showOnlyFavorites) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                contentColor = if (showOnlyFavorites) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
            ),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("favorites_toggle_fab")
        ) {
            Icon(
                imageVector = if (showOnlyFavorites) Icons.Default.Star else AppIcons.StarBorder,
                contentDescription = stringResource(R.string.tab_favorites),
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.tab_favorites),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (hasAnyContacts) {
            FilledTonalButton(
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    onEnterSelectionMode()
                },
                shape = SquircleShape(16.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("multi_select_toggle_btn")
            ) {
                Icon(
                    imageVector = AppSettingsIcons.Checklist,
                    contentDescription = stringResource(R.string.action_select_contacts),
                    modifier = Modifier.size(18.dp)
                )
                if (!isVeryNarrowWidth) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.action_select_contacts),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Button(
            onClick = onAddContactClick,
            shape = SquircleShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("add_contact_fab")
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = stringResource(R.string.action_add_contact),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.action_add_contact),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun ContactsDeleteConfirmDialog(
    targetsToDelete: List<Contact>,
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    val context = LocalContext.current
    val isBulk = targetsToDelete.size > 1
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (isBulk) {
                    pluralStringResource(R.plurals.confirm_delete_contacts_title, targetsToDelete.size, targetsToDelete.size)
                } else {
                    stringResource(R.string.confirm_delete_contact_title)
                }
            )
        },
        text = {
            Text(
                text = if (isBulk) {
                    pluralStringResource(R.plurals.confirm_delete_contacts_msg, targetsToDelete.size, targetsToDelete.size)
                } else {
                    stringResource(R.string.confirm_delete_contact_msg, targetsToDelete.first().name)
                }
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
                    onConfirmDelete()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier.testTag("confirm_delete_contacts_btn"),
                shape = AppShapes.Button
            ) {
                Text(stringResource(R.string.btn_delete))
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
