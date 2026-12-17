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
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.FakeCallAudioStorage
import io.github.securephoneapps.securedialer.util.FakeCallManager
import io.github.securephoneapps.securedialer.util.FakeCallReceiver
import io.github.securephoneapps.securedialer.util.FakeCallVoicePlayer
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import io.github.securephoneapps.securedialer.util.launchWithReLockBypass
import kotlinx.coroutines.launch
import java.util.*
import io.github.securephoneapps.securedialer.ui.theme.SquircleShape

enum class FakeCallDelayUnit(@param:StringRes val labelRes: Int, val multiplier: Int) {
    SEC(R.string.unit_sec, 1),
    MIN(R.string.unit_min, 60),
    HOUR(R.string.unit_hour, 3600)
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
    var scheduleMode by remember { mutableStateOf(FakeCallScheduleMode.TIMER_DELAY) }

    // Mode A: Timer Delay
    var delayValue by remember { mutableStateOf("10") }
    var selectedDelayUnit by remember { mutableStateOf(FakeCallDelayUnit.SEC) }

    val finalDelaySeconds = remember(delayValue, selectedDelayUnit) {
        val value = delayValue.toIntOrNull() ?: 0
        (value * selectedDelayUnit.multiplier).coerceAtLeast(0)
    }

    // Mode B: Specific Date & Time
    var targetCalendar by remember {
        mutableStateOf(Calendar.getInstance().apply {
            add(Calendar.MINUTE, 15)
        })
    }

    // Formatted Date & Time strings use DateTimeFormatHelper to respect 12h/24h system setting and locale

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

    val effectiveDelaySeconds = if (scheduleMode == FakeCallScheduleMode.TIMER_DELAY) {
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
        FakeCallCallerIdentityCard(
            context = context,
            fakeName = fakeName,
            onNameChange = { fakeName = it },
            fakeNumber = fakeNumber,
            onNumberChange = { fakeNumber = it }
        )

        // Timing Selection: Mode Selector (Timer Delay vs Date & Time)
        FakeCallTimingSelectionCard(
            context = context,
            scheduleMode = scheduleMode,
            onScheduleModeChange = { scheduleMode = it },
            delayValue = delayValue,
            onDelayValueChange = { delayValue = it },
            selectedDelayUnit = selectedDelayUnit,
            onDelayUnitChange = { selectedDelayUnit = it },
            targetCalendar = targetCalendar,
            onTargetCalendarChange = { targetCalendar = it },
            computedDelayFromDateTime = computedDelayFromDateTime,
            canPostNotifications = canPostNotifications,
            canScheduleExactAlarms = canScheduleExactAlarms,
            postNotificationLauncher = postNotificationLauncher
        )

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
                    pluralStringResource(R.plurals.schedule_sequential_calls, repeatCount, repeatCount)
                } else if (scheduleMode == FakeCallScheduleMode.TIMER_DELAY) {
                    pluralStringResource(R.plurals.schedule_escape_call, effectiveDelaySeconds, effectiveDelaySeconds)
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