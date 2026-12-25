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
import android.telecom.VideoProfile
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.CallManager
import io.github.securephoneapps.securedialer.ContactCache
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.getAvatarShape
import io.github.securephoneapps.securedialer.model.getInitials
import io.github.securephoneapps.securedialer.ui.icons.AppTelephonyIcons
import io.github.securephoneapps.securedialer.ui.theme.AmoledSurfaceContainerHigh
import io.github.securephoneapps.securedialer.ui.theme.LocalAmoledMode
import io.github.securephoneapps.securedialer.ui.theme.MotionTokens
import io.github.securephoneapps.securedialer.ui.theme.getCallGreenColor
import io.github.securephoneapps.securedialer.ui.theme.getDeclineRedColor
import io.github.securephoneapps.securedialer.ui.theme.getOnCallGreenColor
import io.github.securephoneapps.securedialer.ui.theme.getOnDeclineRedColor
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun InCallWaitingCallDialog(
    waitingCall: Call? = null,
    simulatedWaitingName: String? = null,
    simulatedWaitingNumber: String? = null,
    contacts: List<Contact>,
    avatarShapeType: String = "circular",
    onSimulatedAnswerHold: (() -> Unit)? = null,
    onSimulatedEndAnswer: (() -> Unit)? = null,
    onSimulatedDecline: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val isAmoled = LocalAmoledMode.current
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current

    val waitingNumber = waitingCall?.details?.handle?.schemeSpecificPart ?: (simulatedWaitingNumber ?: "")
    // Multi-number & normalized cache lookup with CNAP / Simulated fallback
    val waitingName = remember(waitingNumber, contacts, simulatedWaitingName) {
        if (!simulatedWaitingName.isNullOrBlank()) {
            simulatedWaitingName
        } else {
            ContactCache.getContact(waitingNumber)?.name
                ?: contacts.find { it.number == waitingNumber }?.name
                ?: waitingCall?.details?.callerDisplayName?.takeIf { it.isNotBlank() }
                ?: waitingNumber
        }
    }

    val initials = getInitials(waitingName)
    val avatarShape = getAvatarShape(avatarShapeType)

    val swipeOffsetX = remember { Animatable(0f) }
    val velocityTracker = remember { VelocityTracker() }
    val swipeThresholdPx = remember(density) { with(density) { 72.dp.toPx() } }
    var hasTriggeredThresholdHaptic by remember { mutableStateOf(false) }

    fun dismissAndSilenceWaitingCall() {
        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
        CallManager.silenceWaitingToneOnly()
        if (waitingCall != null) {
            CallManager.updateWaitingCall(null)
        } else {
            onSimulatedDecline?.invoke()
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    AlertDialog(
        onDismissRequest = { dismissAndSilenceWaitingCall() },
        modifier = Modifier
            .testTag("call_waiting_dialog")
            .offset { IntOffset(swipeOffsetX.value.roundToInt(), 0) }
            .graphicsLayer {
                val progress = (abs(swipeOffsetX.value) / (swipeThresholdPx * 2f)).coerceIn(0f, 1f)
                alpha = (1f - progress * 0.75f).coerceIn(0.25f, 1f)
                rotationZ = (swipeOffsetX.value / swipeThresholdPx) * 3.5f
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = {
                        velocityTracker.resetTracking()
                        hasTriggeredThresholdHaptic = false
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        coroutineScope.launch {
                            swipeOffsetX.snapTo(swipeOffsetX.value + dragAmount.x)
                            val absOffset = abs(swipeOffsetX.value)
                            if (absOffset >= swipeThresholdPx && !hasTriggeredThresholdHaptic) {
                                hasTriggeredThresholdHaptic = true
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            } else if (absOffset < swipeThresholdPx && hasTriggeredThresholdHaptic) {
                                hasTriggeredThresholdHaptic = false
                            }
                        }
                    },
                    onDragEnd = {
                        val velocityX = velocityTracker.calculateVelocity().x
                        val absOffset = abs(swipeOffsetX.value)
                        val shouldDismiss = absOffset > swipeThresholdPx || abs(velocityX) > 900f

                        if (shouldDismiss) {
                            coroutineScope.launch {
                                val target = if (swipeOffsetX.value >= 0 || velocityX > 0) 1200f else -1200f
                                swipeOffsetX.animateTo(
                                    targetValue = target,
                                    animationSpec = MotionTokens.expressivePopSpring()
                                )
                                dismissAndSilenceWaitingCall()
                            }
                        } else {
                            coroutineScope.launch {
                                swipeOffsetX.animateTo(
                                    targetValue = 0f,
                                    animationSpec = MotionTokens.tactileSurfaceSpring()
                                )
                            }
                        }
                    },
                    onDragCancel = {
                        coroutineScope.launch {
                            swipeOffsetX.animateTo(0f)
                        }
                    }
                )
            },
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = if (isAmoled) AmoledSurfaceContainerHigh else MaterialTheme.colorScheme.surface,
        tonalElevation = if (isAmoled) 0.dp else 6.dp,
        icon = {
            Icon(
                imageVector = Icons.Default.Call,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
        },
        title = {
            Text(
                text = stringResource(R.string.call_waiting_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .background(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = avatarShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = initials,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.Bold
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.call_waiting_incoming_from),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = waitingName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (waitingName != waitingNumber && waitingNumber.isNotBlank()) {
                        Text(
                            text = waitingNumber,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.call_waiting_notice),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("call_waiting_swipe_hint"),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = AppTelephonyIcons.VolumeDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.call_waiting_swipe_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                    )
                }
            }
        },
        confirmButton = {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val useVerticalStack = maxWidth < 360.dp || density.fontScale >= 1.25f
                val endAnswerButton: @Composable (Modifier) -> Unit = { btnModifier ->
                    OutlinedButton(
                        onClick = {
                            CallManager.silenceWaitingToneOnly()
                            if (waitingCall != null) {
                                CallManager.answerWaitingCall(holdCurrent = false)
                            } else {
                                onSimulatedEndAnswer?.invoke()
                            }
                        },
                        modifier = btnModifier
                            .heightIn(min = 48.dp)
                            .testTag("waiting_end_answer_btn"),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Text(
                            text = stringResource(R.string.btn_end_answer),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            softWrap = true,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                val answerHoldButton: @Composable (Modifier) -> Unit = { btnModifier ->
                    Button(
                        onClick = {
                            CallManager.silenceWaitingToneOnly()
                            if (waitingCall != null) {
                                CallManager.answerWaitingCall(holdCurrent = true)
                            } else {
                                onSimulatedAnswerHold?.invoke()
                            }
                        },
                        modifier = btnModifier
                            .heightIn(min = 48.dp)
                            .testTag("waiting_answer_hold_btn"),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = getCallGreenColor(),
                            contentColor = getOnCallGreenColor()
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.btn_answer_hold),
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            softWrap = true,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                val declineButton: @Composable (Modifier) -> Unit = { btnModifier ->
                    Button(
                        onClick = {
                            CallManager.silenceWaitingToneOnly()
                            if (waitingCall != null) {
                                CallManager.rejectWaitingCall()
                            } else {
                                onSimulatedDecline?.invoke()
                            }
                        },
                        modifier = btnModifier
                            .heightIn(min = 48.dp)
                            .testTag("waiting_decline_btn"),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = getDeclineRedColor(),
                            contentColor = getOnDeclineRedColor()
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.btn_decline),
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            softWrap = true,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                if (useVerticalStack) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        answerHoldButton(Modifier.fillMaxWidth())
                        endAnswerButton(Modifier.fillMaxWidth())
                        declineButton(Modifier.fillMaxWidth())
                    }
                } else {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        declineButton(Modifier)
                        endAnswerButton(Modifier)
                        answerHoldButton(Modifier)
                    }
                }
            }
        }
    )
}