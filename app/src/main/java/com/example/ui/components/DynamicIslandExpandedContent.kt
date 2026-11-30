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
import android.telecom.Call
import android.telecom.CallAudioState
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.CallManager
import com.example.R
import com.example.data.AppDatabase
import com.example.model.CallRecording
import com.example.model.getInitials
import com.example.ui.theme.AppShapes
import com.example.ui.theme.MotionTokens
import com.example.util.CallAudioHelper
import com.example.util.CallAudioRecorder
import com.example.util.RecordingFeedbackHelper
import com.example.util.RichHapticEngine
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
        targetValue = if (isPressed) MotionTokens.ACTION_PRESS_SCALE else 1.0f,
        animationSpec = MotionTokens.tactileSurfaceSpring(),
        label = "dynamic_island_action_scale"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Surface(
            shape = AppShapes.Keypad,
            color = if (isActive) activeColor else Color(0xFF26262D),
            contentColor = if (isActive) Color.Black else Color.White,
            modifier = Modifier
                .size(44.dp)
                .scale(scale)
                .clip(AppShapes.Keypad)
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple()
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
                    tint = if (isActive) Color.Black else Color.White
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            color = if (isActive) activeColor else Color.White.copy(alpha = 0.7f)
        )
    }
}

@Composable
fun DynamicIslandExpandedCard(
    displayName: String,
    callerName: String,
    callerNumber: String,
    callerLabel: String,
    photoUri: String,
    callState: Int,
    formattedDuration: String,
    simSlot: Int,
    isSpeakerOn: Boolean,
    isMuted: Boolean,
    isRecording: Boolean,
    audioState: CallAudioState?,
    onExpandToFullScreen: () -> Unit,
    onHangUp: () -> Unit,
    onAnswer: (() -> Unit)?,
    onCollapse: () -> Unit,
    onMinimize: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    Surface(
        shape = AppShapes.Dialog,
        color = Color(0xFF141418),
        contentColor = Color.White,
        border = BorderStroke(1.dp, Color(0x44FFFFFF)),
        shadowElevation = 14.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .clip(AppShapes.Dialog)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        modifier = Modifier.size(44.dp),
                        shape = AppShapes.Avatar,
                        color = when {
                            isSpeakerOn -> Color(0xFF00E5FF).copy(alpha = 0.2f)
                            else -> Color(0xFF00E676).copy(alpha = 0.2f)
                        }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (photoUri.isNotBlank()) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(photoUri)
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = displayName,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            } else if (displayName != callerNumber && displayName != stringResource(R.string.unknown)) {
                                Text(
                                    text = getInitials(displayName),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSpeakerOn) Color(0xFF00E5FF) else Color(0xFF00E676)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Person,
                                    contentDescription = null,
                                    tint = if (isSpeakerOn) Color(0xFF00E5FF) else Color(0xFF00E676),
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f, fill = false)) {
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = Color.White
                        )
                        if (displayName != callerNumber && callerNumber.isNotBlank()) {
                            Text(
                                text = if (callerLabel.isNotBlank()) "$callerLabel • $callerNumber" else callerNumber,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.7f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(top = 2.dp)
                        ) {
                            Text(
                                text = when (callState) {
                                    Call.STATE_RINGING -> stringResource(R.string.notification_incoming_call_title)
                                    Call.STATE_ACTIVE -> formattedDuration
                                    Call.STATE_DIALING -> stringResource(R.string.call_status_dialing)
                                    Call.STATE_CONNECTING, Call.STATE_NEW, Call.STATE_SELECT_PHONE_ACCOUNT ->
                                        stringResource(R.string.call_status_connecting)
                                    Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED ->
                                        stringResource(R.string.call_status_ended)
                                    else -> stringResource(R.string.call_status_hold)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (callState == Call.STATE_RINGING) Color(0xFF00E676) else if (isSpeakerOn) Color(0xFF00E5FF) else Color(0xFF00E676)
                            )
                            if (simSlot > 0) {
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = Color.White.copy(alpha = 0.15f)
                                ) {
                                    Text(
                                        text = stringResource(R.string.label_sim_slot, simSlot),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = Color.White.copy(alpha = 0.9f),
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            if (isSpeakerOn) {
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = Color(0xFF00E5FF).copy(alpha = 0.2f)
                                ) {
                                    Text(
                                        text = stringResource(R.string.speaker).uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 9.sp,
                                        color = Color(0xFF00E5FF),
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            if (isRecording) {
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = Color(0xFFFF5252).copy(alpha = 0.25f)
                                ) {
                                    Text(
                                        text = stringResource(R.string.label_rec_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFFFF5252),
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            if (isMuted) {
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = Color(0xFFFF5252).copy(alpha = 0.25f)
                                ) {
                                    Text(
                                        text = stringResource(R.string.dynamic_island_muted).uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFFFF5252),
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                    IconButton(
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            onExpandToFullScreen()
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.OpenInFull,
                            contentDescription = stringResource(R.string.btn_answer),
                            tint = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            onCollapse()
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowUp,
                            contentDescription = stringResource(R.string.btn_cancel),
                            tint = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            onMinimize()
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.desc_minimize_camera_dot),
                            tint = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (callState == Call.STATE_RINGING) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 1. Decline Action Button
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xFFFF1744),
                            contentColor = Color.White,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .clickable {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
                                    onHangUp()
                                }
                        ) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.CallEnd,
                                    contentDescription = stringResource(R.string.btn_decline),
                                    tint = Color.White,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.btn_decline),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.8f)
                        )
                    }

                    // 2. Open Full Screen Button
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.15f),
                            contentColor = Color.White,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .clickable {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                                    onExpandToFullScreen()
                                }
                        ) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.OpenInFull,
                                    contentDescription = stringResource(R.string.dynamic_island_full_screen),
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.dynamic_island_full_screen),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.8f)
                        )
                    }

                    // 3. Answer Action Button
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xFF00E676),
                            contentColor = Color.White,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .clickable {
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                                    (onAnswer ?: { CallManager.answer() }).invoke()
                                }
                        ) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Call,
                                    contentDescription = stringResource(R.string.btn_answer),
                                    tint = Color.White,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.btn_answer),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.8f)
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 1. Mute Action Button
                    DynamicIslandActionButton(
                        icon = if (isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                        label = stringResource(R.string.mute),
                        isActive = isMuted,
                        activeColor = Color(0xFFFF5252),
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            CallManager.setMuted(!isMuted)
                        }
                    )

                    // 2. Speaker Action Button
                    DynamicIslandActionButton(
                        icon = if (isSpeakerOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.Default.VolumeDown,
                        label = stringResource(R.string.speaker),
                        isActive = isSpeakerOn,
                        activeColor = Color(0xFF00E5FF),
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            CallManager.setSpeaker(!isSpeakerOn)
                        }
                    )

                    // 3. Call Recording Button
                    DynamicIslandActionButton(
                        icon = if (isRecording) Icons.Default.Stop else Icons.Default.FiberManualRecord,
                        label = if (isRecording) stringResource(R.string.recording) else stringResource(R.string.record),
                        isActive = isRecording,
                        activeColor = Color(0xFFFF5252),
                        onClick = {
                            val prefs = context.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE)
                            val chimeEnabled = prefs.getBoolean("recording_chime_enabled", false)
                            val autoTune = prefs.getBoolean("auto_tune_recording_volume", true)

                            if (isRecording) {
                                RecordingFeedbackHelper.triggerRecordingStopFeedback(context, chimeEnabled)
                                val result = CallAudioRecorder.stopRecording()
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
                                            val isAutoExport = db.dialerDao().getSetting("is_auto_export_recordings_enabled")?.toBooleanStrictOrNull() ?: true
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
                    )

                    // 4. End Call Button
                    Surface(
                        shape = AppShapes.Keypad,
                        color = Color(0xFFFF1744),
                        contentColor = Color.White,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(AppShapes.Keypad)
                            .clickable {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
                                onHangUp()
                            }
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.CallEnd,
                                contentDescription = stringResource(R.string.call_status_ended),
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
