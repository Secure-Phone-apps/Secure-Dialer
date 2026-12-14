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

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PhoneCallback
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.CallManager
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.SquircleShape

@Composable
fun FakeCallVoiceOptionsCard(
    selectedVoiceType: String,
    onVoiceTypeSelected: (String) -> Unit,
    customAudioName: String?,
    onChooseCustomFile: () -> Unit,
    isVoicePreviewPlaying: Boolean,
    onTogglePreview: () -> Unit
) {
    val context = LocalContext.current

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
                text = stringResource(R.string.fake_call_voice_audio_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = stringResource(R.string.fake_call_voice_audio_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Voice preset chips
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val voices = listOf(
                    "OFFICE" to R.string.fake_call_voice_office,
                    "FAMILY" to R.string.fake_call_voice_family,
                    "FRIEND" to R.string.fake_call_voice_friend,
                    "NONE" to R.string.fake_call_voice_none,
                    "CUSTOM" to R.string.fake_call_voice_custom
                )
                items(voices) { (key, resId) ->
                    FilterChip(
                        selected = selectedVoiceType == key,
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            onVoiceTypeSelected(key)
                        },
                        label = { Text(stringResource(resId), maxLines = 1) },
                        shape = AppShapes.Chip
                    )
                }
            }

            if (selectedVoiceType == "CUSTOM") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            onChooseCustomFile()
                        },
                        modifier = Modifier.weight(1f),
                        shape = SquircleShape(12.dp)
                    ) {
                        Icon(Icons.Default.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = customAudioName ?: stringResource(R.string.fake_call_voice_choose_file),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Voice Preview Button
            if (selectedVoiceType != "NONE") {
                OutlinedButton(
                    onClick = onTogglePreview,
                    modifier = Modifier.fillMaxWidth(),
                    shape = SquircleShape(12.dp)
                ) {
                    val icon = if (isVoicePreviewPlaying) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp
                    Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    val text = if (isVoicePreviewPlaying) {
                        stringResource(R.string.fake_call_voice_stop)
                    } else {
                        stringResource(R.string.fake_call_voice_preview)
                    }
                    Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun FakeCallSequentialRepeatCard(
    repeatCount: Int,
    onRepeatCountChange: (Int) -> Unit,
    intervalValue: String,
    onIntervalValueChange: (String) -> Unit,
    selectedIntervalUnit: FakeCallDelayUnit,
    onIntervalUnitChange: (FakeCallDelayUnit) -> Unit
) {
    val context = LocalContext.current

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
                text = stringResource(R.string.sequential_multi_call_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = stringResource(R.string.sequential_multi_call_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.call_count_label),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(1, 2, 3, 5).forEach { num ->
                        FilterChip(
                            selected = repeatCount == num,
                            onClick = {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                onRepeatCountChange(num)
                            },
                            label = { Text(num.toString(), maxLines = 1) },
                            shape = AppShapes.Chip
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = intervalValue,
                    onValueChange = { newValue ->
                        if (newValue.all { it.isDigit() } && newValue.length <= 4) {
                            onIntervalValueChange(newValue)
                        }
                    },
                    label = { Text(stringResource(R.string.repeat_interval_label)) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    enabled = repeatCount > 1,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FakeCallDelayUnit.entries.forEach { unit ->
                        FilterChip(
                            selected = selectedIntervalUnit == unit,
                            enabled = repeatCount > 1,
                            onClick = {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                onIntervalUnitChange(unit)
                            },
                            label = { Text(stringResource(unit.labelRes), maxLines = 1) },
                            shape = AppShapes.Chip
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FakeCallWaitingTestingCard(
    viewModel: DialerViewModel,
    fakeName: String,
    fakeNumber: String
) {
    val context = LocalContext.current

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = SquircleShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.PhoneCallback,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.fake_call_waiting_test_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Text(
                text = stringResource(R.string.fake_call_waiting_test_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        val isCallCurrentlyActive = (CallManager.currentCall.value != null && CallManager.callState.value != android.telecom.Call.STATE_DISCONNECTED) ||
                                (viewModel.isFakeCallActive.value && viewModel.fakeCallState.value == "ACTIVE")

                        if (!isCallCurrentlyActive) {
                            viewModel.isFakeCallActive.value = true
                            viewModel.fakeCallerName.value = fakeName.trim().ifBlank { "Boss" }
                            viewModel.fakeCallerNumber.value = fakeNumber.trim().ifBlank { "+1 (555) 492-0192" }
                            viewModel.fakeCallState.value = "ACTIVE"
                            viewModel.fakeCallStartTimestamp = System.currentTimeMillis()
                            viewModel.isCallMinimized.value = false
                            viewModel.isSettingsVisible.value = false
                        }
                        viewModel.triggerSimulatedCallWaiting(
                            name = "Alice Cooper",
                            number = "+1 (555) 987-6543",
                            delayMillis = 3500L,
                            context = context
                        )
                        Toast.makeText(
                            context,
                            context.getString(R.string.toast_fake_call_waiting_scheduled, "Alice Cooper", "+1 (555) 987-6543"),
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    modifier = Modifier.weight(1f),
                    shape = SquircleShape(12.dp)
                ) {
                    Text(stringResource(R.string.fake_call_waiting_diff_caller), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                OutlinedButton(
                    onClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        val isCallCurrentlyActive = (CallManager.currentCall.value != null && CallManager.callState.value != android.telecom.Call.STATE_DISCONNECTED) ||
                                (viewModel.isFakeCallActive.value && viewModel.fakeCallState.value == "ACTIVE")

                        val sameNum = if (viewModel.isFakeCallActive.value) {
                            viewModel.fakeCallerNumber.value
                        } else if (CallManager.currentCall.value != null) {
                            CallManager.callerNumber.value
                        } else {
                            fakeNumber.trim().ifBlank { "+1 (555) 492-0192" }
                        }

                        if (!isCallCurrentlyActive) {
                            viewModel.isFakeCallActive.value = true
                            viewModel.fakeCallerName.value = fakeName.trim().ifBlank { "Boss" }
                            viewModel.fakeCallerNumber.value = sameNum
                            viewModel.fakeCallState.value = "ACTIVE"
                            viewModel.fakeCallStartTimestamp = System.currentTimeMillis()
                            viewModel.isCallMinimized.value = false
                            viewModel.isSettingsVisible.value = false
                        }

                        viewModel.triggerSimulatedCallWaiting(
                            name = "Same Caller Retry",
                            number = sameNum,
                            delayMillis = 2000L,
                            context = context
                        )
                    },
                    modifier = Modifier.weight(1f),
                    shape = SquircleShape(12.dp)
                ) {
                    Text(stringResource(R.string.fake_call_waiting_same_caller), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
