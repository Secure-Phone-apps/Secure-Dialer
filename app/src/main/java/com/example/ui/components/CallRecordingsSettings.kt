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
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.model.CallRecording
import com.example.ui.viewmodel.DialerViewModel
import com.example.util.CallAudioRecorder
import com.example.util.RichHapticEngine
import com.example.util.VaultBiometricAuthHelper
import com.example.util.launchWithReLockBypass
import java.io.File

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
    val playbackController = rememberCallRecordingsPlaybackController(
        context = context,
        isVaultLockEnabled = isVaultLockEnabled,
        onLockVault = { isVaultUnlocked = false }
    )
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
        CallRecordingsNoticeCard()

        val autoTuneVolume by viewModel.autoTuneRecordingVolume
        CallRecordingsToggleCard(
            context = context,
            title = stringResource(R.string.settings_auto_tune_volume),
            subtitle = stringResource(R.string.settings_auto_tune_volume_sub),
            checked = autoTuneVolume,
            cardBgColor = cardBgColor,
            onCheckedChange = { viewModel.updateAutoTuneRecordingVolume(it) }
        )

        CallRecordingsToggleCard(
            context = context,
            title = stringResource(R.string.settings_recordings_always_on),
            subtitle = stringResource(R.string.settings_recordings_always_on_sub),
            checked = isAlwaysRecordEnabled,
            cardBgColor = cardBgColor,
            onCheckedChange = { viewModel.updateAutoRecordCallsEnabled(it) }
        )

        val recordingChime by viewModel.recordingChimeEnabled
        CallRecordingsToggleCard(
            context = context,
            title = stringResource(R.string.settings_recording_chime),
            subtitle = stringResource(R.string.settings_recording_chime_sub),
            checked = recordingChime,
            cardBgColor = cardBgColor,
            onCheckedChange = { viewModel.updateRecordingChimeEnabled(it) }
        )

        CallRecordingsVaultBiometricCard(
            context = context,
            activity = activity,
            isVaultLockEnabled = isVaultLockEnabled,
            cardBgColor = cardBgColor,
            onUpdateBiometricLock = { viewModel.updateRecordingsBiometricLockEnabled(it) },
            onVaultUnlocked = { isVaultUnlocked = true }
        )

        CallRecordingsToggleCard(
            context = context,
            title = stringResource(R.string.settings_recordings_auto_export),
            subtitle = stringResource(R.string.settings_recordings_auto_export_sub),
            checked = isAutoExportEnabled,
            cardBgColor = cardBgColor,
            modifier = Modifier.padding(bottom = 4.dp),
            onCheckedChange = { viewModel.updateAutoExportRecordingsEnabled(it) }
        )

        // Audio Compression Profile Card (Modularized)
        CallRecordingsCompressionCard(
            cardBgColor = cardBgColor,
            selectedProfile = selectedProfile,
            onProfileSelected = { profile ->
                viewModel.updateRecordingCompressionProfile(profile)
            }
        )

        if (isVaultLockEnabled && !isVaultUnlocked) {
            CallRecordingsVaultLockedGuardCard(
                context = context,
                activity = activity,
                onVaultUnlocked = { isVaultUnlocked = true }
            )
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
                    val isPlaying = playbackController.playingId == rec.id
                    CompactRecordingRow(
                        recording = rec,
                        isPlaying = isPlaying,
                        currentPosMs = playbackController.currentPosMs,
                        durationMs = playbackController.durationMs,
                        playbackSpeed = playbackController.playbackSpeed,
                        cardBgColor = cardBgColor,
                        onPlayToggle = { playbackController.togglePlay(rec) },
                        onSpeedChange = { speed -> playbackController.updateSpeed(speed) },
                        onEditNote = { noteEditingRecording = rec },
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
                                playbackController.stopAndRelease()
                            }
                            viewModel.deleteCallRecording(rec.id)
                            try { File(rec.filePath).delete() } catch (_: Exception) {}
                            Toast.makeText(context, context.getString(R.string.toast_deleted_recording), Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }
        }
    }
}