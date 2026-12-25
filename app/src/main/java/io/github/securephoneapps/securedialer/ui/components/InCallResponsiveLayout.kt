/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.components

import android.telecom.Call
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.ui.theme.AdaptiveLayoutMetrics
import io.github.securephoneapps.securedialer.ui.theme.MotionTokens

private enum class InCallCenterMode { QUICK_DECLINE, KEYPAD, DEFAULT }

@Composable
internal fun InCallScreenAdaptiveBody(
    adaptive: AdaptiveLayoutMetrics,
    isIncoming: Boolean,
    isQuickDeclineMenuOpen: Boolean,
    isInCallDialpadOpen: Boolean,
    contactName: String,
    contactNumber: String,
    quickResponses: List<String>,
    participants: List<Pair<String, String>>,
    contacts: List<Contact>,
    avatarShapeType: String,
    isConference: Boolean,
    onCloseQuickDecline: () -> Unit,
    onQuickDecline: (String) -> Unit,
    onCloseDialpad: () -> Unit,
    renderHeader: @Composable () -> Unit,
    renderWaitingBanner: @Composable () -> Unit,
    renderControlGrid: @Composable () -> Unit,
    renderBottomBar: @Composable () -> Unit,
    callState: Int = Call.STATE_ACTIVE
) {
    val centerMode = when {
        isIncoming && isQuickDeclineMenuOpen -> InCallCenterMode.QUICK_DECLINE
        isInCallDialpadOpen -> InCallCenterMode.KEYPAD
        else -> InCallCenterMode.DEFAULT
    }
    if (adaptive.useTwoPaneInCall) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = 460.dp)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    renderHeader()
                    Spacer(modifier = Modifier.height(12.dp))
                    renderWaitingBanner()
                    InCallAvatarDisplay(
                        participants = participants,
                        contactName = contactName,
                        contactNumber = contactNumber,
                        contacts = contacts,
                        avatarShapeType = avatarShapeType,
                        isConference = isConference,
                        callState = callState
                    )
                }
                renderBottomBar()
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = 460.dp)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AnimatedContent(
                        targetState = centerMode,
                        transitionSpec = {
                            (fadeIn(tween(MotionTokens.FADE_ENTER_MS)) +
                                scaleIn(initialScale = 0.94f, animationSpec = MotionTokens.tactileSurfaceSpring()))
                                .togetherWith(
                                    fadeOut(tween(MotionTokens.FADE_EXIT_MS)) +
                                        scaleOut(targetScale = 0.94f, animationSpec = MotionTokens.modalScaleSpring())
                                )
                        },
                        label = "incall_two_pane_right"
                    ) { mode ->
                        when (mode) {
                            InCallCenterMode.QUICK_DECLINE -> InCallQuickDeclineSheet(
                                contactNumber = contactNumber,
                                quickResponses = quickResponses,
                                onClose = onCloseQuickDecline,
                                onQuickDecline = onQuickDecline
                            )
                            InCallCenterMode.KEYPAD -> InCallKeypad(
                                onClose = onCloseDialpad,
                                avatarShapeType = avatarShapeType
                            )
                            InCallCenterMode.DEFAULT -> renderControlGrid()
                        }
                    }
                }
            }
        }
        return
    }

    val horizontalPad = if (adaptive.isVeryNarrowWidth) 12.dp else 24.dp
    val verticalPad = if (adaptive.isTightVerticalSpace) 6.dp else 12.dp
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .padding(horizontal = horizontalPad, vertical = verticalPad),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                renderHeader()
                Spacer(modifier = Modifier.weight(1f, fill = false))
                renderWaitingBanner()

                AnimatedContent(
                    targetState = centerMode,
                    transitionSpec = {
                        (fadeIn(tween(MotionTokens.FADE_ENTER_MS)) +
                            scaleIn(initialScale = 0.94f, animationSpec = MotionTokens.tactileSurfaceSpring()))
                            .togetherWith(
                                fadeOut(tween(MotionTokens.FADE_EXIT_MS)) +
                                    scaleOut(targetScale = 0.94f, animationSpec = MotionTokens.modalScaleSpring())
                            )
                    },
                    label = "incall_compact_center"
                ) { mode ->
                    when (mode) {
                        InCallCenterMode.QUICK_DECLINE -> InCallQuickDeclineSheet(
                            contactNumber = contactNumber,
                            quickResponses = quickResponses,
                            onClose = onCloseQuickDecline,
                            onQuickDecline = onQuickDecline
                        )
                        InCallCenterMode.KEYPAD -> InCallKeypad(
                            onClose = onCloseDialpad,
                            avatarShapeType = avatarShapeType
                        )
                        InCallCenterMode.DEFAULT -> InCallAvatarDisplay(
                            participants = participants,
                            contactName = contactName,
                            contactNumber = contactNumber,
                            contacts = contacts,
                            avatarShapeType = avatarShapeType,
                            isConference = isConference,
                            callState = callState
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f, fill = false))
                if (!isInCallDialpadOpen) {
                    renderControlGrid()
                }
            }

            renderBottomBar()
        }
    }
}
