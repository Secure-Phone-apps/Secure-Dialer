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

import android.telecom.Call
import android.telecom.CallAudioState
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.CallManager
import com.example.R
import com.example.ui.theme.AppShapes
import com.example.ui.theme.MotionTokens
import com.example.util.RichHapticEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun EqualizerBars(isSpeakerOn: Boolean) {
    val infiniteTransition = rememberInfiniteTransition(label = "DynamicIslandEqualizer")
    val bar1Height by infiniteTransition.animateFloat(
        initialValue = 4f,
        targetValue = 13f,
        animationSpec = infiniteRepeatable(animation = tween(400, easing = LinearEasing), repeatMode = RepeatMode.Reverse),
        label = "bar1"
    )
    val bar2Height by infiniteTransition.animateFloat(
        initialValue = 11f,
        targetValue = 5f,
        animationSpec = infiniteRepeatable(animation = tween(350, easing = LinearEasing), repeatMode = RepeatMode.Reverse),
        label = "bar2"
    )
    val bar3Height by infiniteTransition.animateFloat(
        initialValue = 5f,
        targetValue = 14f,
        animationSpec = infiniteRepeatable(animation = tween(480, easing = LinearEasing), repeatMode = RepeatMode.Reverse),
        label = "bar3"
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.height(14.dp)
    ) {
        val barColor = if (isSpeakerOn) Color(0xFF00E5FF) else Color(0xFF00E676)
        Box(modifier = Modifier.width(2.5.dp).height(bar1Height.dp).background(barColor, AppShapes.Small))
        Box(modifier = Modifier.width(2.5.dp).height(bar2Height.dp).background(barColor, AppShapes.Small))
        Box(modifier = Modifier.width(2.5.dp).height(bar3Height.dp).background(barColor, AppShapes.Small))
    }
}


@Composable
fun DynamicIslandPill(
    callerName: String,
    callerNumber: String,
    callState: Int,
    audioState: CallAudioState?,
    onExpandToFullScreen: () -> Unit,
    onHangUp: () -> Unit,
    modifier: Modifier = Modifier,
    photoUri: String = "",
    callerLabel: String = "",
    simSlot: Int = 1,
    onAnswer: (() -> Unit)? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    onMinimizedChange: ((Boolean) -> Unit)? = null
) {
    var isExpanded by remember { mutableStateOf(false) }
    var isMinimized by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()

    val minimizeThresholdPx = remember(density) { with(density) { 24.dp.toPx() } }
    val minDragYPx = remember(density) { with(density) { (-64).dp.toPx() } }
    val maxDragYPx = remember(density) { with(density) { 32.dp.toPx() } }
    val minimizeSnapPx = remember(density) { with(density) { (-48).dp.toPx() } }
    var hasCrossedMinimizeThreshold by remember { mutableStateOf(false) }

    val collapseThresholdPx = remember(density) { with(density) { 36.dp.toPx() } }
    val minExpandedDragYPx = remember(density) { with(density) { (-90).dp.toPx() } }
    val maxExpandedDragYPx = remember(density) { with(density) { 24.dp.toPx() } }
    var hasCrossedCollapseThreshold by remember { mutableStateOf(false) }

    val animOffsetX = remember { Animatable(0f) }
    val animOffsetY = remember { Animatable(0f) }

    val activeStartTimestamp by CallManager.activeStartTimestamp.collectAsStateWithLifecycle()
    var tickTrigger by remember { mutableLongStateOf(0L) }

    LaunchedEffect(callState) {
        if (callState == Call.STATE_ACTIVE) {
            while (true) {
                delay(1000)
                tickTrigger++
            }
        }
    }

    val callDurationSec = remember(activeStartTimestamp, tickTrigger, callState) {
        if (callState == Call.STATE_ACTIVE) {
            val start = if (activeStartTimestamp > 0L) activeStartTimestamp else System.currentTimeMillis()
            ((System.currentTimeMillis() - start) / 1000).coerceAtLeast(0L).toInt()
        } else {
            0
        }
    }

    val formattedDuration = remember(callDurationSec) {
        val mins = callDurationSec / 60
        val secs = callDurationSec % 60
        "%02d:%02d".format(mins, secs)
    }

    val isSpeakerOn = audioState?.route == CallAudioState.ROUTE_SPEAKER
    val isMuted = audioState?.isMuted == true
    val isConference by CallManager.isConferenceActive.collectAsStateWithLifecycle()
    val displayName = if (callerName.isNotBlank()) callerName else callerNumber.ifEmpty { stringResource(R.string.unknown) }

    Box(
        modifier = modifier
            .wrapContentWidth()
            .padding(top = 0.dp, start = 8.dp, end = 8.dp, bottom = 2.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        if (isMinimized) {
            val isRinging = callState == Call.STATE_RINGING
            val dotTint = when {
                isRinging -> Color(0xFF00E676)
                isSpeakerOn -> Color(0xFF00E5FF)
                isMuted -> Color(0xFFFF5252)
                else -> Color(0xFF00E676)
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(AppShapes.FullSquircle)
                    .clickable {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                        isMinimized = false
                        onMinimizedChange?.invoke(false)
                    }
                    .testTag("dynamic_island_minimized_dot"),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = AppShapes.FullSquircle,
                    color = Color(0xFF0F0F12),
                    contentColor = Color.White,
                    border = BorderStroke(1.5.dp, dotTint),
                    shadowElevation = 8.dp,
                    modifier = Modifier.size(32.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            imageVector = when {
                                isConference -> Icons.Default.Groups
                                isSpeakerOn -> Icons.AutoMirrored.Filled.VolumeUp
                                isMuted -> Icons.Default.MicOff
                                else -> Icons.Default.Call
                            },
                            contentDescription = stringResource(R.string.desc_restore_call_pill),
                            tint = dotTint,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        } else {
            AnimatedContent(
                targetState = isExpanded,
                modifier = Modifier
                    .offset { IntOffset(animOffsetX.value.roundToInt(), animOffsetY.value.roundToInt()) }
                    .pointerInput(isExpanded) {
                        if (!isExpanded) {
                            val velocityTracker = VelocityTracker()
                            detectDragGestures(
                                onDragStart = {
                                    velocityTracker.resetTracking()
                                    hasCrossedMinimizeThreshold = false
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    val nextY = (animOffsetY.value + dragAmount.y).coerceIn(minDragYPx, maxDragYPx)
                                    val crossed = nextY < -minimizeThresholdPx
                                    if (crossed && !hasCrossedMinimizeThreshold) {
                                        hasCrossedMinimizeThreshold = true
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                    } else if (!crossed && hasCrossedMinimizeThreshold) {
                                        hasCrossedMinimizeThreshold = false
                                    }
                                    coroutineScope.launch {
                                        animOffsetX.snapTo(animOffsetX.value + dragAmount.x * 0.35f)
                                        animOffsetY.snapTo(nextY)
                                    }
                                },
                                onDragEnd = {
                                    val velocityY = velocityTracker.calculateVelocity().y
                                    val isFlickUp = velocityY < -750f
                                    if (animOffsetY.value < -minimizeThresholdPx || isFlickUp) {
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                                        coroutineScope.launch {
                                            animOffsetY.animateTo(
                                                minimizeSnapPx,
                                                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessHigh)
                                            )
                                            isMinimized = true
                                            onMinimizedChange?.invoke(true)
                                            animOffsetX.snapTo(0f)
                                            animOffsetY.snapTo(0f)
                                        }
                                    } else {
                                        coroutineScope.launch {
                                            animOffsetX.animateTo(0f, MotionTokens.expressivePopSpring())
                                        }
                                        coroutineScope.launch {
                                            animOffsetY.animateTo(0f, MotionTokens.expressivePopSpring())
                                        }
                                    }
                                },
                                onDragCancel = {
                                    hasCrossedMinimizeThreshold = false
                                    coroutineScope.launch {
                                        animOffsetX.animateTo(0f, MotionTokens.modalScaleSpring())
                                        animOffsetY.animateTo(0f, MotionTokens.modalScaleSpring())
                                    }
                                }
                            )
                        } else {
                            val velocityTracker = VelocityTracker()
                            detectDragGestures(
                                onDragStart = {
                                    velocityTracker.resetTracking()
                                    hasCrossedCollapseThreshold = false
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    val effectiveDragY = if (dragAmount.y > 0) dragAmount.y * 0.28f else dragAmount.y
                                    val nextY = (animOffsetY.value + effectiveDragY).coerceIn(minExpandedDragYPx, maxExpandedDragYPx)
                                    val crossed = nextY < -collapseThresholdPx
                                    if (crossed && !hasCrossedCollapseThreshold) {
                                        hasCrossedCollapseThreshold = true
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                    } else if (!crossed && hasCrossedCollapseThreshold) {
                                        hasCrossedCollapseThreshold = false
                                    }
                                    coroutineScope.launch {
                                        animOffsetX.snapTo(animOffsetX.value + dragAmount.x * 0.2f)
                                        animOffsetY.snapTo(nextY)
                                    }
                                },
                                onDragEnd = {
                                    val velocityY = velocityTracker.calculateVelocity().y
                                    val isFlickUp = velocityY < -700f
                                    if (animOffsetY.value < -collapseThresholdPx || isFlickUp) {
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                                        coroutineScope.launch {
                                            animOffsetY.animateTo(
                                                minExpandedDragYPx,
                                                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessHigh)
                                            )
                                            isExpanded = false
                                            onExpandedChange?.invoke(false)
                                            animOffsetX.snapTo(0f)
                                            animOffsetY.snapTo(0f)
                                        }
                                    } else {
                                        coroutineScope.launch {
                                            animOffsetX.animateTo(0f, MotionTokens.expressivePopSpring())
                                        }
                                        coroutineScope.launch {
                                            animOffsetY.animateTo(0f, MotionTokens.expressivePopSpring())
                                        }
                                    }
                                },
                                onDragCancel = {
                                    hasCrossedCollapseThreshold = false
                                    coroutineScope.launch {
                                        animOffsetX.animateTo(0f, MotionTokens.modalScaleSpring())
                                        animOffsetY.animateTo(0f, MotionTokens.modalScaleSpring())
                                    }
                                }
                            )
                        }
                    },
                transitionSpec = {
                    (fadeIn(tween(MotionTokens.FADE_ENTER_MS)) +
                            scaleIn(
                                initialScale = 0.85f,
                                animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMedium)
                            ))
                        .togetherWith(
                            fadeOut(tween(MotionTokens.FADE_EXIT_MS)) +
                                scaleOut(targetScale = 0.9f, animationSpec = MotionTokens.modalScaleSpring())
                        )
                },
                label = "DynamicIslandContent"
            ) { expanded ->
                if (!expanded) {
                    val isRinging = callState == Call.STATE_RINGING
                    // Compact Dynamic Island Squircle Capsule
                    Surface(
                        shape = AppShapes.Pill,
                        color = Color(0xFF0F0F12),
                        contentColor = Color.White,
                        border = BorderStroke(1.dp, if (isRinging) Color(0x6600E676) else Color(0x33FFFFFF)),
                        shadowElevation = 8.dp,
                        modifier = Modifier
                            .wrapContentWidth()
                            .widthIn(min = if (isRinging) 180.dp else 150.dp, max = if (isRinging) 270.dp else 210.dp)
                            .heightIn(min = 48.dp)
                            .clip(AppShapes.Pill)
                            .clickable {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                                isExpanded = true
                                onExpandedChange?.invoke(true)
                            }
                            .testTag("dynamic_island_pill")
                    ) {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f, fill = false)
                            ) {
                                if (photoUri.isNotBlank()) {
                                    Surface(
                                        modifier = Modifier.size(28.dp),
                                        shape = AppShapes.Avatar,
                                        color = Color(0xFF26262D)
                                    ) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context)
                                                .data(photoUri)
                                                .crossfade(true)
                                                .build(),
                                            contentDescription = displayName,
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop
                                        )
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .background(
                                                when {
                                                    isRinging -> Color(0xFF00E676).copy(alpha = 0.25f)
                                                    isSpeakerOn -> Color(0xFF00E5FF).copy(alpha = 0.25f)
                                                    isMuted -> Color(0xFFFF5252).copy(alpha = 0.25f)
                                                    else -> Color(0xFF00E676).copy(alpha = 0.25f)
                                                },
                                                AppShapes.FullSquircle
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = when {
                                                isConference -> Icons.Default.Groups
                                                isRinging -> Icons.Default.Call
                                                isSpeakerOn -> Icons.AutoMirrored.Filled.VolumeUp
                                                isMuted -> Icons.Default.MicOff
                                                else -> Icons.Default.Call
                                            },
                                            contentDescription = null,
                                            tint = when {
                                                isRinging -> Color(0xFF00E676)
                                                isSpeakerOn -> Color(0xFF00E5FF)
                                                isMuted -> Color(0xFFFF5252)
                                                else -> Color(0xFF00E676)
                                            },
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = displayName,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = Color.White,
                                    modifier = Modifier.widthIn(max = if (isRinging) 72.dp else 80.dp)
                                )
                            }

                            Spacer(modifier = Modifier.width(4.dp))

                            if (isRinging) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    // Quick Decline button with 48dp accessible hit target
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(AppShapes.FullSquircle)
                                            .clickable {
                                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
                                                onHangUp()
                                            }
                                    ) {
                                        Surface(
                                            shape = AppShapes.FullSquircle,
                                            color = Color(0xFFFF1744),
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                                Icon(
                                                    imageVector = Icons.Default.CallEnd,
                                                    contentDescription = stringResource(R.string.btn_decline),
                                                    tint = Color.White,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }

                                    // Quick Answer button with 48dp accessible hit target & WCAG AAA contrast
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(AppShapes.FullSquircle)
                                            .clickable {
                                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                                                (onAnswer ?: { CallManager.answer() }).invoke()
                                            }
                                    ) {
                                        Surface(
                                            shape = AppShapes.FullSquircle,
                                            color = Color(0xFF00E676),
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                                Icon(
                                                    imageVector = Icons.Default.Call,
                                                    contentDescription = stringResource(R.string.btn_answer),
                                                    tint = Color(0xFF002910),
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (callState == Call.STATE_ACTIVE) {
                                        EqualizerBars(isSpeakerOn = isSpeakerOn)
                                    }

                                    val statusText = when (callState) {
                                        Call.STATE_ACTIVE -> formattedDuration
                                        Call.STATE_DIALING -> stringResource(R.string.call_status_dialing)
                                        Call.STATE_CONNECTING, Call.STATE_NEW, Call.STATE_SELECT_PHONE_ACCOUNT ->
                                            stringResource(R.string.call_status_connecting)
                                        Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED ->
                                            stringResource(R.string.call_status_ended)
                                        else -> stringResource(R.string.call_status_hold)
                                    }
                                    val statusTint by animateColorAsState(
                                        targetValue = when {
                                            callState == Call.STATE_DISCONNECTING || callState == Call.STATE_DISCONNECTED -> Color(0xFFFF5252)
                                            isSpeakerOn -> Color(0xFF00E5FF)
                                            else -> Color(0xFF00E676)
                                        },
                                        animationSpec = MotionTokens.colorSpring(),
                                        label = "dynamic_island_status_tint"
                                    )
                                    AnimatedContent(
                                        targetState = statusText,
                                        transitionSpec = {
                                            if (callState == Call.STATE_ACTIVE && initialState.contains(':')) {
                                                EnterTransition.None.togetherWith(ExitTransition.None)
                                            } else {
                                                MotionTokens.callStatusEnter().togetherWith(MotionTokens.callStatusExit())
                                            }
                                        },
                                        label = "dynamic_island_status_transition"
                                    ) { currentLabel ->
                                        Text(
                                            text = currentLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = statusTint
                                        )
                                    }

                                    SquircleIconButton(
                                        onClick = {
                                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                            isMinimized = true
                                            onMinimizedChange?.invoke(true)
                                        },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.KeyboardArrowUp,
                                            contentDescription = stringResource(R.string.desc_minimize_camera_dot),
                                            tint = Color.White.copy(alpha = 0.6f),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    DynamicIslandExpandedCard(
                        displayName = displayName,
                        callerName = callerName,
                        callerNumber = callerNumber,
                        callerLabel = callerLabel,
                        photoUri = photoUri,
                        callState = callState,
                        formattedDuration = formattedDuration,
                        simSlot = simSlot,
                        isSpeakerOn = isSpeakerOn,
                        isMuted = isMuted,
                        audioState = audioState,
                        onExpandToFullScreen = onExpandToFullScreen,
                        onHangUp = onHangUp,
                        onAnswer = onAnswer,
                        onCollapse = {
                            isExpanded = false
                            onExpandedChange?.invoke(false)
                        },
                        onMinimize = {
                            isExpanded = false
                            onExpandedChange?.invoke(false)
                            isMinimized = true
                            onMinimizedChange?.invoke(true)
                        }
                    )
                }
            }
        }
    }
}