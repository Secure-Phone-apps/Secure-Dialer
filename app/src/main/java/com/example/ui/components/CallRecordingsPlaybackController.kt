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

import android.content.Context
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.model.CallRecording
import com.example.util.RecordingVaultCrypto
import com.example.util.RichHapticEngine
import kotlinx.coroutines.delay
import java.io.File

@Stable
internal class CallRecordingsPlaybackController(
    private val context: Context
) {
    var playingId by mutableIntStateOf(-1)
        private set
    var currentPosMs by mutableIntStateOf(0)
        private set
    var durationMs by mutableIntStateOf(1)
        private set
    var playbackSpeed by mutableFloatStateOf(1.0f)
        private set

    private var mediaPlayer: MediaPlayer? = null
    private var mediaDataSource: MediaDataSource? = null

    fun stopAndRelease() {
        try { mediaPlayer?.stop() } catch (_: Exception) {}
        mediaPlayer?.release()
        mediaPlayer = null
        try { mediaDataSource?.close() } catch (_: Exception) {}
        mediaDataSource = null
        playingId = -1
    }

    fun releaseQuietly() {
        mediaPlayer?.release()
        mediaPlayer = null
        try { mediaDataSource?.close() } catch (_: Exception) {}
        mediaDataSource = null
    }

    fun isMediaPlayingFor(id: Int): Boolean =
        playingId == id && mediaPlayer?.isPlaying == true

    fun refreshPosition() {
        currentPosMs = mediaPlayer?.currentPosition ?: 0
    }

    fun togglePlay(rec: CallRecording) {
        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
        if (playingId == rec.id) {
            stopAndRelease()
            return
        }
        releaseQuietly()
        val file = File(rec.filePath)
        if (!file.exists() || file.length() == 0L) {
            Toast.makeText(context, context.getString(R.string.toast_recording_playback_error), Toast.LENGTH_SHORT).show()
            return
        }
        var mp: MediaPlayer? = null
        var dataSource: MediaDataSource? = null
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
            // Immediate release prevents native C++ audio track leak on corrupt files
            mp?.release()
            try { dataSource?.close() } catch (_: Exception) {}
            Toast.makeText(context, context.getString(R.string.toast_recording_playback_error), Toast.LENGTH_SHORT).show()
        }
    }

    fun updateSpeed(speed: Float) {
        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
        playbackSpeed = speed
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                mediaPlayer?.playbackParams = mediaPlayer?.playbackParams?.setSpeed(speed)
                    ?: PlaybackParams().apply { this.speed = speed }
            } catch (_: Exception) {}
        }
    }
}

@Composable
internal fun rememberCallRecordingsPlaybackController(
    context: Context,
    isVaultLockEnabled: Boolean,
    onLockVault: () -> Unit
): CallRecordingsPlaybackController {
    val controller = remember(context) { CallRecordingsPlaybackController(context) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, isVaultLockEnabled) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && isVaultLockEnabled) {
                onLockVault()
                controller.stopAndRelease()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller.releaseQuietly()
            if (isVaultLockEnabled) {
                onLockVault()
            }
        }
    }

    val activeId = controller.playingId
    if (activeId != -1) {
        LaunchedEffect(activeId) {
            while (controller.isMediaPlayingFor(activeId)) {
                controller.refreshPosition()
                delay(150)
            }
        }
    }

    return controller
}
