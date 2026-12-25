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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.ui.icons.AppSettingsIcons
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.util.RichHapticEngine

@Composable
internal fun AddContactPhoneInputRow(
    context: Context,
    index: Int,
    phoneItem: PhoneInputState,
    fieldShape: Shape,
    expressiveFieldColors: TextFieldColors,
    onNumberChange: (String) -> Unit,
    onLabelChange: (String) -> Unit,
    onSetPrimary: () -> Unit,
    onRemoveOrClear: () -> Unit
) {
    var labelMenuExpanded by remember { mutableStateOf(false) }

    TextField(
        value = phoneItem.rawNumber,
        onValueChange = onNumberChange,
        label = {
            Text(
                text = stringResource(R.string.label_phone_number),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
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
                    Text(
                        text = localizeContactLabel(phoneItem.label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.width(2.dp))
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
                                onLabelChange(lbl)
                                labelMenuExpanded = false
                            }
                        )
                    }
                }
            }
        },
        trailingIcon = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(end = 4.dp)
            ) {
                // Unified "Default" pill in highlighted or non-highlighted state with 48dp touch target
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(AppShapes.Chip)
                        .clickable {
                            if (!phoneItem.isPrimary) {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                                onSetPrimary()
                            } else {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = AppShapes.Chip,
                        color = if (phoneItem.isPrimary) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        }
                    ) {
                        Text(
                            text = stringResource(R.string.label_default_number),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (phoneItem.isPrimary) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                            },
                            fontWeight = if (phoneItem.isPrimary) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                SquircleIconButton(
                    onClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        onRemoveOrClear()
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
        }
    )
}

@Composable
internal fun AddContactEmailInputRow(
    context: Context,
    index: Int,
    emailItem: EmailInputState,
    fieldShape: Shape,
    expressiveFieldColors: TextFieldColors,
    onEmailChange: (String) -> Unit,
    onLabelChange: (String) -> Unit,
    onRemove: () -> Unit
) {
    var labelMenuExpanded by remember { mutableStateOf(false) }

    TextField(
        value = emailItem.email,
        onValueChange = onEmailChange,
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
                                onLabelChange(lbl)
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
                    onRemove()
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

@Composable
internal fun AddContactAddressInputRow(
    context: Context,
    addressInput: String,
    fieldShape: Shape,
    expressiveFieldColors: TextFieldColors,
    onAddressChange: (String) -> Unit,
    onClearAndHide: () -> Unit
) {
    TextField(
        value = addressInput,
        onValueChange = onAddressChange,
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
                    onClearAndHide()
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

@Composable
internal fun AddContactNoteInputRow(
    context: Context,
    noteInput: String,
    fieldShape: Shape,
    expressiveFieldColors: TextFieldColors,
    onNoteChange: (String) -> Unit,
    onClearAndHide: () -> Unit
) {
    TextField(
        value = noteInput,
        onValueChange = onNoteChange,
        label = { Text(stringResource(R.string.label_notes)) },
        singleLine = false,
        minLines = 2,
        maxLines = 5,
        modifier = Modifier.fillMaxWidth().testTag("dialog_note_input"),
        shape = fieldShape,
        colors = expressiveFieldColors,
        leadingIcon = {
            Icon(
                imageVector = AppSettingsIcons.Description,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        trailingIcon = {
            SquircleIconButton(
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    onClearAndHide()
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AddContactOptionalFieldsChipsRow(
    context: Context,
    buttonShape: Shape,
    showEmailField: Boolean,
    hasEmails: Boolean,
    showAddressField: Boolean,
    showNoteField: Boolean,
    onAddOrShowEmail: () -> Unit,
    onShowAddress: () -> Unit,
    onShowNote: () -> Unit
) {
    val chipColors = ButtonDefaults.filledTonalButtonColors(
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
    )
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilledTonalButton(
            onClick = {
                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                onAddOrShowEmail()
            },
            shape = buttonShape,
            colors = chipColors,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(stringResource(R.string.label_email), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }

        if (!showAddressField) {
            FilledTonalButton(
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    onShowAddress()
                },
                shape = buttonShape,
                colors = chipColors,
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
                    onShowNote()
                },
                modifier = Modifier.testTag("dialog_add_notes_btn"),
                shape = buttonShape,
                colors = chipColors,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.add_notes), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
