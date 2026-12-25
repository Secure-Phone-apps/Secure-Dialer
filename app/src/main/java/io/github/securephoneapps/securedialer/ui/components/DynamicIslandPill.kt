/*
 * Copyright (C) 2026 Secure-Phone-apps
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

import android.telecom.Call
import android.telecom.CallAudioState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import io.github.securephoneapps.securedialer.CallManager
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.ui.icons.AppTelephonyIcons
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.DynamicIslandAvatarSurface
import io.github.securephoneapps.securedialer.ui.theme.DynamicIslandCoral
import io.github.securephoneapps.securedialer.ui.theme.DynamicIslandCyan
import io.github.securephoneapps.securedialer.ui.theme.DynamicIslandDeclineRed
import io.github.securephoneapps.securedialer.ui.theme.DynamicIslandGreen
import io.github.securephoneapps.securedialer.ui.theme.DynamicIslandOnGreen
import io.github.securephoneapps.securedialer.ui.theme.DynamicIslandSurface
import io.github.securephoneapps.securedialer.ui.theme.MotionTokens
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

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
    onMinimizedChange: ((Boolean) -> Unit)? = null,
    startTimestampOverrideMs: Long? = null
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
    var isDragging by remember { mutableStateOf(false) }
    var dragOffsetX by remember { mutableFloatStateOf(0f) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isExpanded, isMinimized) {
        isDragging = false
        dragOffsetX = 0f
        dragOffsetY = 0f
    }

    val activeStartTimestamp by CallManager.activeStartTimestamp.collectAsStateWithLifecycle()
    val effectiveStartTimestamp = startTimestampOverrideMs ?: activeStartTimestamp
    var tickTrigger by remember { mutableLongStateOf(0L) }

    LaunchedEffect(callState) {
        if (callState == Call.STATE_ACTIVE) {
            while (true) {
                delay(1000)
                tickTrigger++
            }
        }
    }

    val callDurationSec = remember(effectiveStartTimestamp, tickTrigger, callState) {
        if (callState == Call.STATE_ACTIVE) {
            val start = if (effectiveStartTimestamp > 0L) effectiveStartTimestamp else System.currentTimeMillis()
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
    val statusAccentColor = when {
        callState == Call.STATE_RINGING -> DynamicIslandGreen
        isSpeakerOn -> DynamicIslandCyan
        isMuted -> DynamicIslandCoral
        else -> DynamicIslandGreen
    }

    Box(
        modifier = modifier
            .wrapContentWidth()
            .padding(top = 0.dp, start = 8.dp, end = 8.dp, bottom = 2.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        if (isMinimized) {
            DynamicIslandMinimizedDot(
                dotTint = statusAccentColor,
                isConference = isConference,
                isSpeakerOn = isSpeakerOn,
                isMuted = isMuted,
                onRestore = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                    isMinimized = false
                    onMinimizedChange?.invoke(false)
                }
            )
        } else {
            AnimatedContent(
                targetState = isExpanded,
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (if (isDragging) dragOffsetX else animOffsetX.value).roundToInt(),
                            (if (isDragging) dragOffsetY else animOffsetY.value).roundToInt()
                        )
                    }
                    .pointerInput(isExpanded) {
                        if (!isExpanded) {
                            val velocityTracker = VelocityTracker()
                            detectDragGestures(
                                onDragStart = {
                                    velocityTracker.resetTracking()
                                    hasCrossedMinimizeThreshold = false
                                    dragOffsetX = animOffsetX.value
                                    dragOffsetY = animOffsetY.value
                                    isDragging = true
                                    coroutineScope.launch {
                                        animOffsetX.stop()
                                        animOffsetY.stop()
                                    }
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    val nextY = (dragOffsetY + dragAmount.y).coerceIn(minDragYPx, maxDragYPx)
                                    val crossed = nextY < -minimizeThresholdPx
                                    if (crossed && !hasCrossedMinimizeThreshold) {
                                        hasCrossedMinimizeThreshold = true
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                    } else if (!crossed && hasCrossedMinimizeThreshold) {
                                        hasCrossedMinimizeThreshold = false
                                    }
                                    dragOffsetX += dragAmount.x * 0.35f
                                    dragOffsetY = nextY
                                },
                                onDragEnd = {
                                    val velocityY = velocityTracker.calculateVelocity().y
                                    val isFlickUp = velocityY < -750f
                                    val finalX = dragOffsetX
                                    val finalY = dragOffsetY
                                    if (finalY < -minimizeThresholdPx || isFlickUp) {
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                                        coroutineScope.launch {
                                            animOffsetX.snapTo(finalX)
                                            animOffsetY.snapTo(finalY)
                                            isDragging = false
                                            animOffsetY.animateTo(minimizeSnapPx, MotionTokens.fastSnapSpring())
                                            isMinimized = true
                                            onMinimizedChange?.invoke(true)
                                            animOffsetX.snapTo(0f)
                                            animOffsetY.snapTo(0f)
                                        }
                                    } else {
                                        coroutineScope.launch {
                                            animOffsetX.snapTo(finalX)
                                            animOffsetY.snapTo(finalY)
                                            isDragging = false
                                            launch { animOffsetX.animateTo(0f, MotionTokens.expressivePopSpring()) }
                                            animOffsetY.animateTo(0f, MotionTokens.expressivePopSpring())
                                        }
                                    }
                                },
                                onDragCancel = {
                                    hasCrossedMinimizeThreshold = false
                                    val finalX = dragOffsetX
                                    val finalY = dragOffsetY
                                    coroutineScope.launch {
                                        animOffsetX.snapTo(finalX)
                                        animOffsetY.snapTo(finalY)
                                        isDragging = false
                                        launch { animOffsetX.animateTo(0f, MotionTokens.modalScaleSpring()) }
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
                                    dragOffsetX = animOffsetX.value
                                    dragOffsetY = animOffsetY.value
                                    isDragging = true
                                    coroutineScope.launch {
                                        animOffsetX.stop()
                                        animOffsetY.stop()
                                    }
                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    val effectiveDragY = if (dragAmount.y > 0) dragAmount.y * 0.28f else dragAmount.y
                                    val nextY = (dragOffsetY + effectiveDragY).coerceIn(minExpandedDragYPx, maxExpandedDragYPx)
                                    val crossed = nextY < -collapseThresholdPx
                                    if (crossed && !hasCrossedCollapseThreshold) {
                                        hasCrossedCollapseThreshold = true
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                    } else if (!crossed && hasCrossedCollapseThreshold) {
                                        hasCrossedCollapseThreshold = false
                                    }
                                    dragOffsetX += dragAmount.x * 0.2f
                                    dragOffsetY = nextY
                                },
                                onDragEnd = {
                                    val velocityY = velocityTracker.calculateVelocity().y
                                    val isFlickUp = velocityY < -700f
                                    val finalX = dragOffsetX
                                    val finalY = dragOffsetY
                                    if (finalY < -collapseThresholdPx || isFlickUp) {
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                                        coroutineScope.launch {
                                            animOffsetX.snapTo(finalX)
                                            animOffsetY.snapTo(finalY)
                                            isDragging = false
                                            animOffsetY.animateTo(minExpandedDragYPx, MotionTokens.fastSnapSpring())
                                            isExpanded = false
                                            onExpandedChange?.invoke(false)
                                            animOffsetX.snapTo(0f)
                                            animOffsetY.snapTo(0f)
                                        }
                                    } else {
                                        coroutineScope.launch {
                                            animOffsetX.snapTo(finalX)
                                            animOffsetY.snapTo(finalY)
                                            isDragging = false
                                            launch { animOffsetX.animateTo(0f, MotionTokens.expressivePopSpring()) }
                                            animOffsetY.animateTo(0f, MotionTokens.expressivePopSpring())
                                        }
                                    }
                                },
                                onDragCancel = {
                                    hasCrossedCollapseThreshold = false
                                    val finalX = dragOffsetX
                                    val finalY = dragOffsetY
                                    coroutineScope.launch {
                                        animOffsetX.snapTo(finalX)
                                        animOffsetY.snapTo(finalY)
                                        isDragging = false
                                        launch { animOffsetX.animateTo(0f, MotionTokens.modalScaleSpring()) }
                                        animOffsetY.animateTo(0f, MotionTokens.modalScaleSpring())
                                    }
                                }
                            )
                        }
                    },
                transitionSpec = { MotionTokens.islandModeTransition() },
                label = "DynamicIslandContent"
            ) { expanded ->
                if (!expanded) {
                    val isRinging = callState == Call.STATE_RINGING
                    val pillWidthScale = density.fontScale.coerceAtLeast(1f)
                    // Compact Dynamic Island Squircle Capsule
                    Surface(
                        shape = AppShapes.Pill,
                        color = DynamicIslandSurface,
                        contentColor = Color.White,
                        border = BorderStroke(
                            1.dp,
                            if (isRinging) DynamicIslandGreen.copy(alpha = 0.4f) else Color.White.copy(alpha = 0.2f)
                        ),
                        shadowElevation = 8.dp,
                        modifier = Modifier
                            .wrapContentWidth()
                            .widthIn(
                                min = if (isRinging) 180.dp else 150.dp,
                                max = (if (isRinging) 270.dp else 210.dp) * pillWidthScale
                            )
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
                                        color = DynamicIslandAvatarSurface
                                    ) {
                                        val pillImageRequest = remember(photoUri) {
                                            ImageRequest.Builder(context)
                                                .data(photoUri)
                                                .size(96, 96)
                                                .crossfade(true)
                                                .build()
                                        }
                                        AsyncImage(
                                            model = pillImageRequest,
                                            contentDescription = displayName,
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop
                                        )
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .background(statusAccentColor.copy(alpha = 0.25f), AppShapes.FullSquircle),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = when {
                                                isConference -> AppTelephonyIcons.Groups
                                                isRinging -> Icons.Default.Call
                                                isSpeakerOn -> AppTelephonyIcons.VolumeUp
                                                isMuted -> AppTelephonyIcons.MicOff
                                                else -> Icons.Default.Call
                                            },
                                            contentDescription = null,
                                            tint = statusAccentColor,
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
                                    modifier = Modifier.widthIn(max = (if (isRinging) 72.dp else 80.dp) * pillWidthScale)
                                )
                            }

                            Spacer(modifier = Modifier.width(4.dp))

                            if (isRinging) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    DynamicIslandPillQuickButton(
                                        icon = AppTelephonyIcons.CallEnd,
                                        contentDescription = stringResource(R.string.btn_decline),
                                        containerColor = DynamicIslandDeclineRed,
                                        iconTint = Color.White,
                                        onClick = {
                                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
                                            onHangUp()
                                        }
                                    )
                                    DynamicIslandPillQuickButton(
                                        icon = Icons.Default.Call,
                                        contentDescription = stringResource(R.string.btn_answer),
                                        containerColor = DynamicIslandGreen,
                                        iconTint = DynamicIslandOnGreen,
                                        onClick = {
                                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                                            (onAnswer ?: { CallManager.answer() }).invoke()
                                        }
                                    )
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
                                            callState == Call.STATE_DISCONNECTING || callState == Call.STATE_DISCONNECTED -> DynamicIslandCoral
                                            isSpeakerOn -> DynamicIslandCyan
                                            else -> DynamicIslandGreen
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