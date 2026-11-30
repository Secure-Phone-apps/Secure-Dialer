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
import android.app.Activity
import android.content.Context
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.model.CallRecording
import com.example.ui.theme.AppShapes
import com.example.ui.viewmodel.DialerViewModel
import com.example.util.CallAudioRecorder
import com.example.util.RecordingCompressionProfile
import com.example.util.RecordingVaultCrypto
import com.example.util.RichHapticEngine
import com.example.util.VaultBiometricAuthHelper
import com.example.util.launchWithReLockBypass
import kotlinx.coroutines.delay
import java.io.File
import com.example.ui.theme.SquircleShape

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CallRecordingsSettings(
    viewModel: DialerViewModel,
    cardBgColor: Color
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val recordings by viewModel.recordingsFlow.collectAsStateWithLifecycle()
    val isVaultLockEnabled by viewModel.isRecordingsBiometricLockEnabled
    val isAutoExportEnabled by viewModel.isAutoExportRecordingsEnabled
    val isAlwaysRecordEnabled by viewModel.isAutoRecordCallsEnabled
    val selectedProfile by viewModel.recordingCompressionProfile
    var isVaultUnlocked by remember { mutableStateOf(!isVaultLockEnabled) }

    var playingId by remember { mutableIntStateOf(-1) }
    var currentPosMs by remember { mutableIntStateOf(0) }
    var durationMs by remember { mutableIntStateOf(1) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var mediaDataSource by remember { mutableStateOf<android.media.MediaDataSource?>(null) }
    var noteEditingRecording by remember { mutableStateOf<CallRecording?>(null) }
    var shareSheetRecording by remember { mutableStateOf<CallRecording?>(null) }
    var pendingSingleExportPath by remember { mutableStateOf<String?>(null) }
    var pendingExportAll by remember { mutableStateOf(false) }
    var isStorageOpInProgress by remember { mutableStateOf(false) }

    val legacyWritePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val path = pendingSingleExportPath
        val doAll = pendingExportAll
        pendingSingleExportPath = null
        pendingExportAll = false
        if (granted) {
            if (path != null) {
                val exported = viewModel.exportRecordingToDownloads(context, path)
                Toast.makeText(
                    context,
                    context.getString(if (exported) R.string.file_saved_success else R.string.file_save_failed),
                    Toast.LENGTH_SHORT
                ).show()
            } else if (doAll) {
                isStorageOpInProgress = true
                viewModel.exportAllRecordingsToDownloadsAsync(context) { count ->
                    isStorageOpInProgress = false
                    Toast.makeText(
                        context,
                        context.getString(if (count > 0) R.string.file_saved_success else R.string.file_save_failed),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        } else {
            Toast.makeText(context, context.getString(R.string.file_save_failed), Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(isVaultLockEnabled) {
        if (!isVaultLockEnabled) {
            isVaultUnlocked = true
        }
    }

    LaunchedEffect(Unit) {
        viewModel.recoverRecordingsFromDisk(context)
        if (isVaultLockEnabled && !isVaultUnlocked && activity != null) {
            VaultBiometricAuthHelper.authenticate(
                activity = activity,
                title = context.getString(R.string.vault_locked_title),
                subtitle = context.getString(R.string.vault_locked_desc),
                onSuccess = { isVaultUnlocked = true }
            )
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, isVaultLockEnabled) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && isVaultLockEnabled) {
                isVaultUnlocked = false
                try { mediaPlayer?.stop() } catch (_: Exception) {}
                mediaPlayer?.release()
                mediaPlayer = null
                try { mediaDataSource?.close() } catch (_: Exception) {}
                mediaDataSource = null
                playingId = -1
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mediaPlayer?.release()
            mediaPlayer = null
            try { mediaDataSource?.close() } catch (_: Exception) {}
            mediaDataSource = null
            if (isVaultLockEnabled) {
                isVaultUnlocked = false
            }
        }
    }

    shareSheetRecording?.let { rec ->
        RecordingShareBottomSheet(
            recording = rec,
            cardBgColor = cardBgColor,
            onDismiss = { shareSheetRecording = null },
            onSaveToDownloads = { selected ->
                if (!CallAudioRecorder.hasLegacyStorageWritePermission(context)) {
                    pendingSingleExportPath = selected.filePath
                    pendingExportAll = false
                    legacyWritePermissionLauncher.launchWithReLockBypass(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                } else {
                    val exported = viewModel.exportRecordingToDownloads(context, selected.filePath)
                    if (exported) {
                        Toast.makeText(context, context.getString(R.string.file_saved_success), Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, context.getString(R.string.file_save_failed), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )
    }

    noteEditingRecording?.let { rec ->
        CallRecordingsNoteEditDialog(
            recording = rec,
            onDismiss = { noteEditingRecording = null },
            onSave = { note ->
                viewModel.updateCallRecordingNote(rec.id, note)
                if (note.isNotBlank() && rec.number.isNotBlank()) {
                    viewModel.saveCallNote(rec.number, note)
                }
                noteEditingRecording = null
                Toast.makeText(context, context.getString(R.string.note_saved), Toast.LENGTH_SHORT).show()
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Notice Card
        Surface(
            shape = SquircleShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp).padding(top = 2.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.recording_details),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.settings_call_recording_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp
                    )
                    Text(
                        text = stringResource(R.string.recordings_oem_hardware_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        lineHeight = 16.sp
                    )
                }
            }
        }

        // Auto-tune Speaker Volume Option
        val autoTuneVolume by viewModel.autoTuneRecordingVolume
        Surface(
            shape = SquircleShape(12.dp),
            color = cardBgColor,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = stringResource(R.string.settings_auto_tune_volume),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.settings_auto_tune_volume_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp
                    )
                }
                SquircleSwitch(
                    checked = autoTuneVolume,
                    onCheckedChange = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        viewModel.updateAutoTuneRecordingVolume(it)
                    }
                )
            }
        }

        // Always ON / Auto Call Recording Switch Card
        Surface(
            shape = SquircleShape(12.dp),
            color = cardBgColor,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = stringResource(R.string.settings_recordings_always_on),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.settings_recordings_always_on_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp
                    )
                }
                SquircleSwitch(
                    checked = isAlwaysRecordEnabled,
                    onCheckedChange = { enabled ->
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        viewModel.updateAutoRecordCallsEnabled(enabled)
                    }
                )
            }
        }

        // Recording Audio Chime Option
        val recordingChime by viewModel.recordingChimeEnabled
        Surface(
            shape = SquircleShape(12.dp),
            color = cardBgColor,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = stringResource(R.string.settings_recording_chime),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.settings_recording_chime_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp
                    )
                }
                SquircleSwitch(
                    checked = recordingChime,
                    onCheckedChange = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        viewModel.updateRecordingChimeEnabled(it)
                    }
                )
            }
        }

        // Lock Recordings with Biometrics Switch Card
        Surface(
            shape = SquircleShape(12.dp),
            color = cardBgColor,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = stringResource(R.string.settings_recordings_biometric_lock),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.settings_recordings_biometric_lock_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp
                    )
                }
                SquircleSwitch(
                    checked = isVaultLockEnabled,
                    modifier = Modifier.testTag("recordings_vault_biometric_switch"),
                    onCheckedChange = { enabled ->
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
                        val isDeviceSecure = keyguardManager?.isDeviceSecure == true
                        if (enabled) {
                            if (!isDeviceSecure) {
                                Toast.makeText(context, context.getString(R.string.vault_locked_desc), Toast.LENGTH_LONG).show()
                            } else {
                                viewModel.updateRecordingsBiometricLockEnabled(true)
                                isVaultUnlocked = true
                            }
                        } else {
                            if (!isDeviceSecure) {
                                viewModel.updateRecordingsBiometricLockEnabled(false)
                                isVaultUnlocked = true
                            } else if (activity != null) {
                                VaultBiometricAuthHelper.authenticate(
                                    activity = activity,
                                    title = context.getString(R.string.biometric_disable_title),
                                    subtitle = context.getString(R.string.vault_locked_desc),
                                    onSuccess = {
                                        viewModel.updateRecordingsBiometricLockEnabled(false)
                                        isVaultUnlocked = true
                                    },
                                    onError = { err ->
                                        Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                                    }
                                )
                            } else {
                                Toast.makeText(context, context.getString(R.string.vault_locked_desc), Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                )
            }
        }

        // Auto-Export to Downloads Switch Card
        Surface(
            shape = SquircleShape(12.dp),
            color = cardBgColor,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = stringResource(R.string.settings_recordings_auto_export),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.settings_recordings_auto_export_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp
                    )
                }
                SquircleSwitch(
                    checked = isAutoExportEnabled,
                    onCheckedChange = { enabled ->
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        viewModel.updateAutoExportRecordingsEnabled(enabled)
                    }
                )
            }
        }

        // Audio Compression Profile Card (Modularized)
        CallRecordingsCompressionCard(
            cardBgColor = cardBgColor,
            selectedProfile = selectedProfile,
            onProfileSelected = { profile ->
                viewModel.updateRecordingCompressionProfile(profile)
            }
        )

        if (isVaultLockEnabled && !isVaultUnlocked) {
            // Locked Vault Guard View
            Surface(
                shape = SquircleShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = AppShapes.Avatar,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(56.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = stringResource(R.string.vault_locked_title),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.vault_locked_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.vault_locked_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            if (activity != null) {
                                VaultBiometricAuthHelper.authenticate(
                                    activity = activity,
                                    title = context.getString(R.string.vault_locked_title),
                                    subtitle = context.getString(R.string.vault_locked_desc),
                                    onSuccess = { isVaultUnlocked = true }
                                )
                            } else {
                                isVaultUnlocked = true
                            }
                        },
                        shape = AppShapes.Keypad
                    ) {
                        Icon(
                            imageVector = Icons.Default.Fingerprint,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.btn_unlock_vault))
                    }
                }
            }
        } else {
            // Storage & Auto-Recovery Card (Modularized)
            val totalDiskFiles = remember(recordings) {
                CallAudioRecorder.getRecordedFiles(context).size
            }
            CallRecordingsStorageCard(
                cardBgColor = cardBgColor,
                totalDiskFiles = totalDiskFiles,
                isStorageOpInProgress = isStorageOpInProgress,
                onSyncDisk = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    isStorageOpInProgress = true
                    viewModel.syncRecordingsFromDisk(context) {
                        isStorageOpInProgress = false
                        Toast.makeText(context, context.getString(R.string.toast_recordings_synced), Toast.LENGTH_SHORT).show()
                    }
                },
                onExportAll = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    if (!CallAudioRecorder.hasLegacyStorageWritePermission(context)) {
                        pendingSingleExportPath = null
                        pendingExportAll = true
                        legacyWritePermissionLauncher.launchWithReLockBypass(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    } else {
                        isStorageOpInProgress = true
                        viewModel.exportAllRecordingsToDownloadsAsync(context) { count ->
                            isStorageOpInProgress = false
                            if (count > 0) {
                                Toast.makeText(context, context.getString(R.string.file_saved_success), Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, context.getString(R.string.file_save_failed), Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                },
                onCleanupEmpty = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    isStorageOpInProgress = true
                    viewModel.cleanupCorruptOrEmptyRecordingsAsync(context) { cleaned ->
                        isStorageOpInProgress = false
                        Toast.makeText(
                            context,
                            if (cleaned > 0) context.getString(R.string.toast_recordings_cleaned, cleaned) else context.getString(R.string.toast_recordings_none_empty),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            )

            if (recordings.isEmpty()) {
                SettingsEmptyState(
                    icon = Icons.Default.Mic,
                    title = stringResource(R.string.no_recordings_title),
                    description = stringResource(R.string.no_recordings_desc),
                    tintColor = MaterialTheme.colorScheme.primary
                )
            } else {
                recordings.forEach { rec ->
                    val isPlaying = playingId == rec.id
                    CompactRecordingRow(
                        recording = rec,
                        isPlaying = isPlaying,
                        currentPosMs = currentPosMs,
                        durationMs = durationMs,
                        playbackSpeed = playbackSpeed,
                        cardBgColor = cardBgColor,
                        onPlayToggle = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            if (isPlaying) {
                                try { mediaPlayer?.stop() } catch (_: Exception) {}
                                mediaPlayer?.release()
                                mediaPlayer = null
                                try { mediaDataSource?.close() } catch (_: Exception) {}
                                mediaDataSource = null
                                playingId = -1
                            } else {
                                mediaPlayer?.release()
                                try { mediaDataSource?.close() } catch (_: Exception) {}
                                mediaDataSource = null
                                val file = File(rec.filePath)
                                if (!file.exists() || file.length() == 0L) {
                                    Toast.makeText(context, context.getString(R.string.toast_recording_playback_error), Toast.LENGTH_SHORT).show()
                                    return@CompactRecordingRow
                                }
                                var mp: MediaPlayer? = null
                                var dataSource: android.media.MediaDataSource? = null
                                try {
                                    dataSource = RecordingVaultCrypto.createMediaDataSource(context, file)
                                    mp = MediaPlayer().apply {
                                        if (dataSource != null) {
                                            setDataSource(dataSource)
                                        } else {
                                            setDataSource(rec.filePath)
                                        }
                                        prepare()
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && playbackSpeed != 1.0f) {
                                            try {
                                                playbackParams = playbackParams.setSpeed(playbackSpeed)
                                            } catch (_: Exception) {}
                                        }
                                        start()
                                        setOnCompletionListener {
                                            playingId = -1
                                            currentPosMs = 0
                                        }
                                    }
                                    mediaDataSource = dataSource
                                    mediaPlayer = mp
                                    durationMs = mp.duration.coerceAtLeast(1)
                                    playingId = rec.id
                                } catch (_: Exception) {
                                    // FIXED: Immediate release prevents native C++ audio track leak on corrupt files
                                    mp?.release()
                                    try { dataSource?.close() } catch (_: Exception) {}
                                    Toast.makeText(context, context.getString(R.string.toast_recording_playback_error), Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        onSpeedChange = { speed ->
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            playbackSpeed = speed
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                try {
                                    mediaPlayer?.playbackParams = mediaPlayer?.playbackParams?.setSpeed(speed)
                                        ?: PlaybackParams().apply { this.speed = speed }
                                } catch (_: Exception) {}
                            }
                        },
                        onEditNote = {
                            noteEditingRecording = rec
                        },
                        onExport = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            shareSheetRecording = rec
                        },
                        onShare = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            shareSheetRecording = rec
                        },
                        onDelete = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
                            if (isPlaying) {
                                try { mediaPlayer?.stop() } catch (_: Exception) {}
                                mediaPlayer?.release()
                                mediaPlayer = null
                                try { mediaDataSource?.close() } catch (_: Exception) {}
                                mediaDataSource = null
                                playingId = -1
                            }
                            viewModel.deleteCallRecording(rec.id)
                            try { File(rec.filePath).delete() } catch (_: Exception) {}
                            Toast.makeText(context, context.getString(R.string.toast_deleted_recording), Toast.LENGTH_SHORT).show()
                        }
                    )

                    if (isPlaying) {
                        LaunchedEffect(playingId) {
                            while (playingId == rec.id && mediaPlayer?.isPlaying == true) {
                                currentPosMs = mediaPlayer?.currentPosition ?: 0
                                delay(150)
                            }
                        }
                    }
                }
            }
        }
    }
}