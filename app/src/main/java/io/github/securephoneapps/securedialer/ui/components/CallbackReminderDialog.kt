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

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import androidx.annotation.StringRes
import io.github.securephoneapps.securedialer.ui.theme.SquircleShape

private enum class ReminderUnit(@param:StringRes val stringRes: Int, val multiplier: Long) {
    SEC(R.string.unit_sec, 1L),
    MIN(R.string.unit_min, 60L),
    HOUR(R.string.unit_hour, 3600L),
    DAY(R.string.unit_day, 86400L)
}

@Composable
fun CallbackReminderDialog(
    context: Context,
    primaryRecord: CallRecord,
    viewModel: DialerViewModel,
    onDismiss: () -> Unit
) {
    var reminderNoteText by remember { mutableStateOf("") }
    var reminderDelayValue by remember { mutableStateOf("15") }
    var selectedUnit by remember { mutableStateOf(ReminderUnit.MIN) }

    val finalDelaySeconds = remember(reminderDelayValue, selectedUnit) {
        val value = reminderDelayValue.toLongOrNull() ?: 0L
        value * selectedUnit.multiplier
    }

    val isValidDelay = finalDelaySeconds > 0L

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = SquircleShape(24.dp),
        icon = {
            Icon(
                imageVector = Icons.Default.NotificationsActive,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = stringResource(R.string.callback_reminders_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(
                        R.string.remind_call_back_prompt,
                        if (primaryRecord.name == "Unknown") primaryRecord.number else primaryRecord.name
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = reminderDelayValue,
                    onValueChange = { newValue ->
                        if (newValue.all { it.isDigit() } && newValue.length <= 4) {
                            reminderDelayValue = newValue
                        }
                    },
                    label = { Text(stringResource(R.string.duration_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = SquircleShape(12.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ReminderUnit.entries.forEach { unit ->
                        FilterChip(
                            selected = selectedUnit == unit,
                            onClick = {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                selectedUnit = unit
                            },
                            label = {
                                Text(
                                    text = stringResource(unit.stringRes),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.fillMaxWidth(),
                                    textAlign = TextAlign.Center
                                )
                            },
                            modifier = Modifier.weight(1f),
                            shape = AppShapes.Chip
                        )
                    }
                }

                OutlinedTextField(
                    value = reminderNoteText,
                    onValueChange = { reminderNoteText = it },
                    label = { Text(stringResource(R.string.optional_note_label)) },
                    shape = SquircleShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3
                )
            }
        },
        confirmButton = {
            Button(
                // FIXED: Disables Save button if delay is invalid (0 or empty) to prevent silent drops
                enabled = isValidDelay,
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                    val triggerTime = System.currentTimeMillis() + (finalDelaySeconds * 1000L)
                    viewModel.addReminder(
                        number = primaryRecord.number,
                        name = if (primaryRecord.name == "Unknown") primaryRecord.number else primaryRecord.name,
                        triggerTime = triggerTime,
                        note = reminderNoteText.trim()
                    )
                    Toast.makeText(context, context.getString(R.string.schedule_callback_reminder_title), Toast.LENGTH_SHORT).show()
                    onDismiss()
                },
                shape = SquircleShape(100.dp)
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
                shape = AppShapes.Button
            ) {
                Text(stringResource(R.string.btn_cancel))
            }
        }
    )
}