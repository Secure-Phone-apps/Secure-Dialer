/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example.ui.components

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
import com.example.model.Contact
import com.example.ui.theme.AdaptiveLayoutMetrics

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
    renderBottomBar: @Composable () -> Unit
) {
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
                        isConference = isConference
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
                    when {
                        isIncoming && isQuickDeclineMenuOpen -> InCallQuickDeclineSheet(
                            contactNumber = contactNumber,
                            quickResponses = quickResponses,
                            onClose = onCloseQuickDecline,
                            onQuickDecline = onQuickDecline
                        )
                        isInCallDialpadOpen -> InCallKeypad(
                            onClose = onCloseDialpad,
                            avatarShapeType = avatarShapeType
                        )
                        else -> renderControlGrid()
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

                when {
                    isIncoming && isQuickDeclineMenuOpen -> InCallQuickDeclineSheet(
                        contactNumber = contactNumber,
                        quickResponses = quickResponses,
                        onClose = onCloseQuickDecline,
                        onQuickDecline = onQuickDecline
                    )
                    isInCallDialpadOpen -> InCallKeypad(
                        onClose = onCloseDialpad,
                        avatarShapeType = avatarShapeType
                    )
                    else -> InCallAvatarDisplay(
                        participants = participants,
                        contactName = contactName,
                        contactNumber = contactNumber,
                        contacts = contacts,
                        avatarShapeType = avatarShapeType,
                        isConference = isConference
                    )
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
