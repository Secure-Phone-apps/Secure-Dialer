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
import android.content.Context
import android.content.pm.PackageManager
import android.telecom.CallAudioState
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.CallManager
import com.example.R
import com.example.data.AppDatabase
import com.example.model.CallRecording
import com.example.ui.theme.AppShapes
import com.example.ui.theme.MotionTokens
import com.example.util.CallAudioHelper
import com.example.util.CallAudioRecorder
import com.example.util.DirectBootPrefs
import com.example.util.RecordingFeedbackHelper
import com.example.util.RichHapticEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun DynamicIslandActionButton(
    icon: ImageVector,
    label: String,
    isActive: Boolean,
    activeColor: Color,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) MotionTokens.KEY_PRESS_SCALE else 1.0f,
        animationSpec = MotionTokens.tactileKeySpring(),
        label = "dynamic_island_action_scale"
    )
    val containerColor by animateColorAsState(
        targetValue = if (isActive) activeColor else Color(0xFF222229),
        animationSpec = MotionTokens.colorSpring(),
        label = "dynamic_island_action_bg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (isActive) Color.Black else Color.White,
        animationSpec = MotionTokens.colorSpring(),
        label = "dynamic_island_action_fg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isActive) activeColor.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.14f),
        animationSpec = MotionTokens.colorSpring(),
        label = "dynamic_island_action_border"
    )
    val labelColor by animateColorAsState(
        targetValue = if (isActive) activeColor else Color.White.copy(alpha = 0.78f),
        animationSpec = MotionTokens.colorSpring(),
        label = "dynamic_island_action_label"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Surface(
            shape = AppShapes.Keypad,
            color = containerColor,
            contentColor = contentColor,
            border = BorderStroke(1.dp, borderColor),
            modifier = Modifier
                .size(44.dp)
                .scale(scale)
                .clip(AppShapes.Keypad)
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(color = contentColor)
                ) { onClick() }
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    modifier = Modifier.size(20.dp),
                    tint = contentColor
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            color = labelColor
        )
    }
}

@Composable
internal fun DynamicIslandRingingControlsRow(
    context: Context,
    onExpandToFullScreen: () -> Unit,
    onHangUp: () -> Unit,
    onAnswer: (() -> Unit)?
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        DynamicIslandRingingCircleButton(
            icon = Icons.Default.CallEnd,
            label = stringResource(R.string.btn_decline),
            containerColor = Color(0xFFFF1744),
            borderColor = Color.White.copy(alpha = 0.25f),
            iconSize = 26.dp,
            onClick = {
                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
                onHangUp()
            }
        )

        DynamicIslandRingingCircleButton(
            icon = Icons.Default.OpenInFull,
            label = stringResource(R.string.dynamic_island_full_screen),
            containerColor = Color.White.copy(alpha = 0.16f),
            borderColor = Color.White.copy(alpha = 0.24f),
            iconSize = 24.dp,
            onClick = {
                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                onExpandToFullScreen()
            }
        )

        DynamicIslandRingingCircleButton(
            icon = Icons.Default.Call,
            label = stringResource(R.string.btn_answer),
            containerColor = Color(0xFF00E676),
            borderColor = Color.White.copy(alpha = 0.28f),
            iconSize = 26.dp,
            onClick = {
                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                (onAnswer ?: { CallManager.answer() }).invoke()
            }
        )
    }
}

@Composable
private fun DynamicIslandRingingCircleButton(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    borderColor: Color,
    iconSize: Dp,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) MotionTokens.ACTION_PRESS_SCALE else 1.0f,
        animationSpec = MotionTokens.tactileKeySpring(),
        label = "dynamic_island_ringing_scale"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Surface(
            shape = AppShapes.FullSquircle,
            color = containerColor,
            contentColor = Color.White,
            border = BorderStroke(1.dp, borderColor),
            modifier = Modifier
                .size(56.dp)
                .scale(scale)
                .clip(AppShapes.FullSquircle)
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(color = Color.White)
                ) { onClick() }
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = Color.White,
                    modifier = Modifier.size(iconSize)
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.85f)
        )
    }
}

internal fun handleDynamicIslandRecordingToggle(
    context: Context,
    coroutineScope: CoroutineScope,
    isRecording: Boolean,
    callerNumber: String,
    callerName: String,
    audioState: CallAudioState?
) {
    val prefs = DirectBootPrefs.getPrefs(context, "dialer_prefs")
    val chimeEnabled = prefs.getBoolean("recording_chime_enabled", false)
    val autoTune = prefs.getBoolean("auto_tune_recording_volume", true)

    if (isRecording) {
        RecordingFeedbackHelper.triggerRecordingStopFeedback(context, chimeEnabled)
        val result = CallAudioRecorder.stopRecording(context)
        if (autoTune) {
            CallAudioHelper.restoreAudioState(context, CallManager.inCallService)
        }
        val file = result.file
        if (file != null && file.exists() && file.length() > 0L) {
            val dur = result.durationSeconds.coerceAtLeast(1L)
            val num = callerNumber.ifEmpty { "Unknown" }
            val rec = CallRecording(
                number = num,
                name = callerName,
                timestamp = CallAudioRecorder.formatRecordingTimestamp(context),
                duration = dur,
                filePath = file.absolutePath
            )
            coroutineScope.launch(Dispatchers.IO) {
                try {
                    val db = AppDatabase.getDatabase(context)
                    if (db.dialerDao().getCallRecordingByPath(rec.filePath) == null) {
                        db.dialerDao().insertCallRecording(rec)
                    }
                    val isAutoExport = db.dialerDao().getSetting("is_auto_export_recordings_enabled")?.toBooleanStrictOrNull() ?: false
                    if (isAutoExport) {
                        CallAudioRecorder.exportRecordingToPublicDownloads(context, file)
                    }
                } catch (_: Exception) {}
            }
        }
    } else {
        val hasAudioPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasAudioPermission) {
            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
            Toast.makeText(
                context,
                context.getString(R.string.toast_mic_permission_required),
                Toast.LENGTH_SHORT
            ).show()
        } else {
            RecordingFeedbackHelper.triggerRecordingStartFeedback(context, chimeEnabled)
            if (autoTune) {
                CallAudioHelper.prepareSpeakerForRecording(context, CallManager.inCallService, audioState)
            }
            val num = callerNumber.ifEmpty { "Unknown" }
            CallAudioRecorder.startRecording(context, num)
        }
    }
}
