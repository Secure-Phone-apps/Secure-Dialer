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

import android.Manifest
import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.CallManager
import com.example.R
import com.example.model.ScheduledFakeCall
import com.example.ui.viewmodel.DialerViewModel
import com.example.util.BiometricReLockGuard
import com.example.util.CallAudioRecorder
import com.example.util.FakeCallAudioStorage
import com.example.util.FakeCallManager
import com.example.util.FakeCallReceiver
import com.example.util.FakeCallVoicePlayer
import com.example.util.RichHapticEngine
import com.example.util.launchWithReLockBypass
import kotlinx.coroutines.launch
import java.util.*
import com.example.ui.theme.AppShapes
import com.example.ui.theme.SquircleShape

enum class FakeCallDelayUnit(@StringRes val labelRes: Int, val multiplier: Int) {
    SEC(R.string.unit_sec, 1),
    MIN(R.string.unit_min, 60),
    HOUR(R.string.unit_hour, 3600)
}

private enum class ScheduleMode {
    TIMER_DELAY,
    DATE_TIME
}

@Composable
fun FakeCallSettings(
    viewModel: DialerViewModel,
    cardBgColor: Color
) {
    val context = LocalContext.current

    var fakeName by remember { mutableStateOf("Boss") }
    var fakeNumber by remember { mutableStateOf("+1 (555) 492-0192") }

    // Schedule Mode: Timer delay vs Specific Date & Time
    var scheduleMode by remember { mutableStateOf(ScheduleMode.TIMER_DELAY) }

    // Mode A: Timer Delay
    var delayValue by remember { mutableStateOf("10") }
    var selectedDelayUnit by remember { mutableStateOf(FakeCallDelayUnit.SEC) }

    val finalDelaySeconds = remember(delayValue, selectedDelayUnit) {
        val value = delayValue.toIntOrNull() ?: 0
        (value * selectedDelayUnit.multiplier).coerceAtLeast(0)
    }

    // Mode B: Specific Date & Time
    val now = remember { Calendar.getInstance() }
    var targetCalendar by remember {
        mutableStateOf(Calendar.getInstance().apply {
            add(Calendar.MINUTE, 15)
        })
    }

    // Formatted Date & Time strings use CallAudioRecorder to respect 12h/24h system setting and locale

    val computedDelayFromDateTime = remember(targetCalendar) {
        val diff = (targetCalendar.timeInMillis - System.currentTimeMillis()) / 1000
        diff.coerceAtLeast(1).toInt()
    }

    // Sequential repeat options
    var repeatCount by remember { mutableIntStateOf(1) }
    var intervalValue by remember { mutableStateOf("1") }
    var selectedIntervalUnit by remember { mutableStateOf(FakeCallDelayUnit.MIN) }

    val finalIntervalSeconds = remember(intervalValue, selectedIntervalUnit) {
        val value = intervalValue.toIntOrNull() ?: 0
        (value * selectedIntervalUnit.multiplier).coerceAtLeast(0)
    }

    // Voice Audio on Answer Options
    var selectedVoiceType by remember { mutableStateOf("OFFICE") }
    var customAudioUri by remember { mutableStateOf<String?>(null) }
    var customAudioName by remember { mutableStateOf<String?>(null) }
    var isVoicePreviewPlaying by remember { mutableStateOf(false) }

    val coroutineScope = rememberCoroutineScope()
    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch {
                val imported = FakeCallAudioStorage.importCustomAudio(
                    context = context,
                    sourceUri = uri,
                    preservedUris = setOfNotNull(customAudioUri)
                )
                if (imported != null) {
                    customAudioUri = imported.localUri
                    customAudioName = imported.displayName
                    selectedVoiceType = "CUSTOM"
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                } else {
                    Toast.makeText(
                        context,
                        context.getString(R.string.fake_call_custom_audio_copy_failed),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    // Stop voice preview when leaving screen
    DisposableEffect(Unit) {
        onDispose {
            FakeCallVoicePlayer.stop(context)
        }
    }

    // Scheduled calls list refresh state
    var scheduledCallsVersion by remember { mutableIntStateOf(0) }
    val scheduledCalls = remember(scheduledCallsVersion) {
        FakeCallManager.getScheduledCalls(context)
    }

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

    val effectiveDelaySeconds = if (scheduleMode == ScheduleMode.TIMER_DELAY) {
        finalDelaySeconds
    } else {
        computedDelayFromDateTime
    }

    val isValidConfig = effectiveDelaySeconds >= 1 && fakeNumber.trim().isNotEmpty()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Configuration Inputs: Caller Identity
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
                    onValueChange = { fakeName = it },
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
                                fakeName = presetName
                                fakeNumber = presetNum
                            },
                            label = { Text(presetName, maxLines = 1) },
                            shape = AppShapes.Chip
                        )
                    }
                }

                OutlinedTextField(
                    value = fakeNumber,
                    onValueChange = { fakeNumber = it },
                    label = { Text(stringResource(R.string.label_phone_number_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    shape = SquircleShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
        }

        // Timing Selection: Mode Selector (Timer Delay vs Date & Time)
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
                        selected = scheduleMode == ScheduleMode.TIMER_DELAY,
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            scheduleMode = ScheduleMode.TIMER_DELAY
                        },
                        label = { Text(stringResource(R.string.fake_call_mode_timer), maxLines = 1) },
                        leadingIcon = {
                            Icon(Icons.Default.HourglassBottom, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier.weight(1f),
                        shape = AppShapes.Chip
                    )

                    FilterChip(
                        selected = scheduleMode == ScheduleMode.DATE_TIME,
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            scheduleMode = ScheduleMode.DATE_TIME
                        },
                        label = { Text(stringResource(R.string.fake_call_mode_datetime), maxLines = 1) },
                        leadingIcon = {
                            Icon(Icons.Default.CalendarToday, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier.weight(1f),
                        shape = AppShapes.Chip
                    )
                }

                if (scheduleMode == ScheduleMode.TIMER_DELAY) {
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
                                    delayValue = config.first
                                    selectedDelayUnit = config.second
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
                                    delayValue = newValue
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
                                        selectedDelayUnit = unit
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
                                        targetCalendar = newCal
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
                            Text(CallAudioRecorder.formatDateOnly(context, targetCalendar.timeInMillis), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                                        targetCalendar = newCal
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
                            Text(CallAudioRecorder.formatTimeOnly(context, targetCalendar.timeInMillis), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                                                Uri.parse("package:${context.packageName}")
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

        // Voice Audio on Answer Options Card (Modularized)
        FakeCallVoiceOptionsCard(
            selectedVoiceType = selectedVoiceType,
            onVoiceTypeSelected = { key ->
                FakeCallVoicePlayer.stop(context)
                isVoicePreviewPlaying = false
                selectedVoiceType = key
                if (key == "CUSTOM" && customAudioUri == null) {
                    audioPickerLauncher.launchWithReLockBypass("audio/*")
                }
            },
            customAudioName = customAudioName,
            onChooseCustomFile = {
                audioPickerLauncher.launchWithReLockBypass("audio/*")
            },
            isVoicePreviewPlaying = isVoicePreviewPlaying,
            onTogglePreview = {
                if (isVoicePreviewPlaying) {
                    FakeCallVoicePlayer.stop(context)
                    isVoicePreviewPlaying = false
                } else {
                    isVoicePreviewPlaying = true
                    FakeCallVoicePlayer.playVoice(
                        context = context,
                        voiceType = selectedVoiceType,
                        customAudioUri = customAudioUri,
                        isSpeakerOn = true,
                        onPlaybackCompleted = {
                            isVoicePreviewPlaying = false
                        }
                    )
                }
            }
        )

        // Sequential multi-call repeat options Card (Modularized)
        FakeCallSequentialRepeatCard(
            repeatCount = repeatCount,
            onRepeatCountChange = { repeatCount = it },
            intervalValue = intervalValue,
            onIntervalValueChange = { intervalValue = it },
            selectedIntervalUnit = selectedIntervalUnit,
            onIntervalUnitChange = { selectedIntervalUnit = it }
        )

        // Multi-Call & Call Waiting Testing Card (Modularized)
        FakeCallWaitingTestingCard(
            viewModel = viewModel,
            fakeName = fakeName,
            fakeNumber = fakeNumber
        )

        // Action Buttons: Schedule and Cancel
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                enabled = isValidConfig,
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                    FakeCallReceiver.scheduleFakeCall(
                        context = context,
                        name = fakeName.trim(),
                        number = fakeNumber.trim(),
                        delaySeconds = effectiveDelaySeconds,
                        repeatCount = repeatCount,
                        repeatIntervalSeconds = finalIntervalSeconds,
                        audioUri = customAudioUri,
                        audioVoiceType = selectedVoiceType
                    )
                    scheduledCallsVersion++
                    Toast.makeText(context, context.getString(R.string.fake_call_scheduled_success), Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.fillMaxWidth(),
                shape = SquircleShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Icon(Icons.Default.AccessTime, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                val btnText = if (repeatCount > 1) {
                    stringResource(R.string.schedule_sequential_calls, repeatCount)
                } else if (scheduleMode == ScheduleMode.TIMER_DELAY) {
                    stringResource(R.string.schedule_escape_call, effectiveDelaySeconds)
                } else {
                    stringResource(R.string.schedule_call_btn)
                }
                Text(btnText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            if (scheduledCalls.isNotEmpty()) {
                OutlinedButton(
                    onClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
                        FakeCallManager.cancelAll(context)
                        scheduledCallsVersion++
                        Toast.makeText(context, context.getString(R.string.fake_call_all_cancelled), Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = SquircleShape(14.dp)
                ) {
                    Icon(Icons.Default.Cancel, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.btn_cancel_scheduled_escape_calls), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // Upcoming Scheduled Calls Section (Modularized)
        FakeCallUpcomingListSection(
            scheduledCalls = scheduledCalls,
            onCancelCall = { callId ->
                FakeCallManager.cancelCall(context, callId)
                scheduledCallsVersion++
            },
            onCancelAll = {
                FakeCallManager.cancelAll(context)
                scheduledCallsVersion++
            }
        )
    }
}