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

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationAdd
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.CallReminder
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.SquircleShape
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.BiometricReLockGuard
import io.github.securephoneapps.securedialer.util.DateTimeFormatHelper
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import io.github.securephoneapps.securedialer.util.launchWithReLockBypass

@Composable
fun ScheduledRemindersSettings(
    viewModel: DialerViewModel,
    cardBgColor: Color,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val reminders by viewModel.remindersFlow.collectAsStateWithLifecycle()

    val activeReminders = remember(reminders) { reminders.filter { !it.isCompleted } }
    val completedReminders = remember(reminders) { reminders.filter { it.isCompleted } }

    var permissionCheckTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionCheckTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val postNotificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { permissionCheckTick++ }
    val canScheduleExactAlarms = remember(permissionCheckTick) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager)?.canScheduleExactAlarms() == true
        } else true
    }
    val canPostNotifications = remember(permissionCheckTick) {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.TopCenter
    ) {
        Box(modifier = Modifier.widthIn(max = 600.dp)) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (activeReminders.isNotEmpty() || completedReminders.isNotEmpty()) {
                    item(key = "stats_header") {
                        val activeLabel = pluralStringResource(R.plurals.callback_reminders_active, activeReminders.size, activeReminders.size)
                        val completedLabel = pluralStringResource(R.plurals.callback_reminders_completed, completedReminders.size, completedReminders.size)
                        Text(
                            text = stringResource(R.string.callback_reminders_stats_format, activeLabel, completedLabel),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (!canPostNotifications || !canScheduleExactAlarms) {
                    item(key = "permission_warning") {
                        val noteText = if (!canPostNotifications) {
                            stringResource(R.string.inline_notifications_disabled_note)
                        } else {
                            stringResource(R.string.inline_exact_alarm_note)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(SquircleShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = noteText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                    if (!canPostNotifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        postNotificationLauncher.launchWithReLockBypass(Manifest.permission.POST_NOTIFICATIONS)
                                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                        try {
                                            BiometricReLockGuard.beginExternalFlow()
                                            context.startActivity(
                                                Intent(
                                                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                                    "package:${context.packageName}".toUri()
                                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            )
                                        } catch (_: Exception) {}
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                shape = AppShapes.Button
                            ) {
                                Text(stringResource(R.string.btn_allow_in_settings))
                            }
                        }
                    }
                }

                item(key = "active_header") {
                    Text(
                        text = stringResource(R.string.active_reminders_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (activeReminders.isEmpty()) {
                    item(key = "active_empty") {
                        SettingsEmptyState(
                            icon = Icons.Default.NotificationAdd,
                            title = stringResource(R.string.no_active_reminders_title),
                            description = stringResource(R.string.no_active_reminders_desc),
                            tintColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        )
                    }
                } else {
                    items(activeReminders, key = { "active_${it.id}" }) { reminder ->
                        ListItem(
                            modifier = Modifier
                                .clip(SquircleShape(12.dp))
                                .background(cardBgColor),
                            headlineContent = {
                                Text(
                                    text = reminder.name.ifEmpty { reminder.number },
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            supportingContent = {
                                Column {
                                    if (reminder.name.isNotBlank() && reminder.name != reminder.number) {
                                        Text(
                                            text = reminder.number,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = stringResource(R.string.scheduled_prefix, DateTimeFormatHelper.formatFullDateTime(context, reminder.reminderTime)),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            leadingContent = {
                                Surface(
                                    shape = SquircleShape(8.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Alarm,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            },
                            trailingContent = {
                                SquircleIconButton(onClick = {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
                                    viewModel.deleteReminder(reminder)
                                    Toast.makeText(context, context.getString(R.string.toast_reminder_cancelled), Toast.LENGTH_SHORT).show()
                                }) {
                                    Icon(
                                        imageVector = Icons.Default.Cancel,
                                        contentDescription = stringResource(R.string.btn_cancel),
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        )
                    }
                }

                if (completedReminders.isNotEmpty()) {
                    item(key = "completed_header") {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.history_passed_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    items(completedReminders, key = { "completed_${it.id}" }) { reminder ->
                        ListItem(
                            modifier = Modifier
                                .clip(SquircleShape(12.dp))
                                .background(cardBgColor.copy(alpha = 0.65f)),
                            headlineContent = {
                                Text(
                                    text = reminder.name.ifEmpty { reminder.number },
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            supportingContent = {
                                Column {
                                    if (reminder.name.isNotBlank() && reminder.name != reminder.number) {
                                        Text(
                                            text = reminder.number,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = stringResource(R.string.triggered_prefix, DateTimeFormatHelper.formatFullDateTime(context, reminder.reminderTime)),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                    modifier = Modifier.padding(8.dp)
                                )
                            },
                            trailingContent = {
                                SquircleIconButton(onClick = {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
                                    viewModel.deleteReminder(reminder)
                                }) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = stringResource(R.string.btn_delete),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
