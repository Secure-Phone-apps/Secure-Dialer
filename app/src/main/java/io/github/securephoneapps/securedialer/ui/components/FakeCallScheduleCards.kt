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
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.SquircleShape
import io.github.securephoneapps.securedialer.util.BiometricReLockGuard
import io.github.securephoneapps.securedialer.util.DateTimeFormatHelper
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import io.github.securephoneapps.securedialer.util.launchWithReLockBypass
import java.util.Calendar

internal enum class FakeCallScheduleMode {
    TIMER_DELAY,
    DATE_TIME
}

@Composable
internal fun FakeCallCallerIdentityCard(
    context: Context,
    fakeName: String,
    onNameChange: (String) -> Unit,
    fakeNumber: String,
    onNumberChange: (String) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = SquircleShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.caller_identity),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            OutlinedTextField(
                value = fakeName,
                onValueChange = onNameChange,
                label = { Text(stringResource(R.string.caller_name_label)) },
                shape = SquircleShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            // Quick presets
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val presets = listOf(
                    "Boss" to "+1 (555) 492-0192",
                    "Mom" to "+1 (555) 728-1100",
                    "Doctor" to "+1 (800) 555-0133",
                    "Lawyer" to "+1 (888) 555-9128",
                    "Driver" to "+1 (555) 233-1090"
                )
                items(presets) { (presetName, presetNum) ->
                    FilterChip(
                        selected = fakeName == presetName,
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            onNameChange(presetName)
                            onNumberChange(presetNum)
                        },
                        label = { Text(presetName, maxLines = 1) },
                        shape = AppShapes.Chip
                    )
                }
            }

            OutlinedTextField(
                value = fakeNumber,
                onValueChange = onNumberChange,
                label = { Text(stringResource(R.string.label_phone_number_hint)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                shape = SquircleShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
        }
    }
}

@Composable
internal fun FakeCallTimingSelectionCard(
    context: Context,
    scheduleMode: FakeCallScheduleMode,
    onScheduleModeChange: (FakeCallScheduleMode) -> Unit,
    delayValue: String,
    onDelayValueChange: (String) -> Unit,
    selectedDelayUnit: FakeCallDelayUnit,
    onDelayUnitChange: (FakeCallDelayUnit) -> Unit,
    targetCalendar: Calendar,
    onTargetCalendarChange: (Calendar) -> Unit,
    computedDelayFromDateTime: Int,
    canPostNotifications: Boolean,
    canScheduleExactAlarms: Boolean,
    postNotificationLauncher: ActivityResultLauncher<String>
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = SquircleShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.trigger_delay_timer),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // Tab Switcher between Timer Delay and Date/Time
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = scheduleMode == FakeCallScheduleMode.TIMER_DELAY,
                    onClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        onScheduleModeChange(FakeCallScheduleMode.TIMER_DELAY)
                    },
                    label = { Text(stringResource(R.string.fake_call_mode_timer), maxLines = 1) },
                    leadingIcon = {
                        Icon(Icons.Default.HourglassBottom, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    modifier = Modifier.weight(1f),
                    shape = AppShapes.Chip
                )

                FilterChip(
                    selected = scheduleMode == FakeCallScheduleMode.DATE_TIME,
                    onClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        onScheduleModeChange(FakeCallScheduleMode.DATE_TIME)
                    },
                    label = { Text(stringResource(R.string.fake_call_mode_datetime), maxLines = 1) },
                    leadingIcon = {
                        Icon(Icons.Default.CalendarToday, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    modifier = Modifier.weight(1f),
                    shape = AppShapes.Chip
                )
            }

            if (scheduleMode == FakeCallScheduleMode.TIMER_DELAY) {
                val unitSec = stringResource(R.string.unit_sec)
                val unitMin = stringResource(R.string.unit_min)
                val quickTimers = remember(unitSec, unitMin) {
                    listOf(
                        "10 $unitSec" to ("10" to FakeCallDelayUnit.SEC),
                        "30 $unitSec" to ("30" to FakeCallDelayUnit.SEC),
                        "1 $unitMin" to ("1" to FakeCallDelayUnit.MIN),
                        "5 $unitMin" to ("5" to FakeCallDelayUnit.MIN),
                        "15 $unitMin" to ("15" to FakeCallDelayUnit.MIN)
                    )
                }
                // Quick duration presets
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(quickTimers) { (label, config) ->
                        FilterChip(
                            selected = delayValue == config.first && selectedDelayUnit == config.second,
                            onClick = {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                onDelayValueChange(config.first)
                                onDelayUnitChange(config.second)
                            },
                            label = { Text(label, maxLines = 1) },
                            shape = AppShapes.Chip
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = delayValue,
                        onValueChange = { newValue ->
                            if (newValue.all { it.isDigit() } && newValue.length <= 4) {
                                onDelayValueChange(newValue)
                            }
                        },
                        label = { Text(stringResource(R.string.duration_label)) },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FakeCallDelayUnit.entries.forEach { unit ->
                            FilterChip(
                                selected = selectedDelayUnit == unit,
                                onClick = {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                    onDelayUnitChange(unit)
                                },
                                label = { Text(stringResource(unit.labelRes), maxLines = 1) },
                                shape = AppShapes.Chip
                            )
                        }
                    }
                }
            } else {
                // Date & Time picker buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                            val year = targetCalendar.get(Calendar.YEAR)
                            val month = targetCalendar.get(Calendar.MONTH)
                            val day = targetCalendar.get(Calendar.DAY_OF_MONTH)

                            DatePickerDialog(
                                context,
                                { _, y, m, d ->
                                    val newCal = (targetCalendar.clone() as Calendar).apply {
                                        set(Calendar.YEAR, y)
                                        set(Calendar.MONTH, m)
                                        set(Calendar.DAY_OF_MONTH, d)
                                    }
                                    onTargetCalendarChange(newCal)
                                },
                                year,
                                month,
                                day
                            ).show()
                        },
                        modifier = Modifier.weight(1f),
                        shape = SquircleShape(12.dp)
                    ) {
                        Icon(Icons.Default.DateRange, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(DateTimeFormatHelper.formatDateOnly(context, targetCalendar.timeInMillis), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    OutlinedButton(
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                            val hour = targetCalendar.get(Calendar.HOUR_OF_DAY)
                            val minute = targetCalendar.get(Calendar.MINUTE)

                            TimePickerDialog(
                                context,
                                { _, h, m ->
                                    val newCal = (targetCalendar.clone() as Calendar).apply {
                                        set(Calendar.HOUR_OF_DAY, h)
                                        set(Calendar.MINUTE, m)
                                        set(Calendar.SECOND, 0)
                                    }
                                    onTargetCalendarChange(newCal)
                                },
                                hour,
                                minute,
                                DateFormat.is24HourFormat(context)
                            ).show()
                        },
                        modifier = Modifier.weight(1f),
                        shape = SquircleShape(12.dp)
                    ) {
                        Icon(Icons.Default.AccessTime, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(DateTimeFormatHelper.formatTimeOnly(context, targetCalendar.timeInMillis), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                val minutesUntil = (computedDelayFromDateTime / 60)
                val triggerHint = if (minutesUntil > 60) {
                    "${minutesUntil / 60}h ${minutesUntil % 60}m"
                } else if (minutesUntil > 0) {
                    "${minutesUntil}m"
                } else {
                    "${computedDelayFromDateTime}s"
                }

                Text(
                    text = stringResource(R.string.fake_call_triggers_in, triggerHint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
            }

            if (!canPostNotifications || !canScheduleExactAlarms) {
                val noteText = if (!canPostNotifications) {
                    stringResource(R.string.inline_notifications_disabled_note)
                } else {
                    stringResource(R.string.inline_exact_alarm_note)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(SquircleShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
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
    }
}
