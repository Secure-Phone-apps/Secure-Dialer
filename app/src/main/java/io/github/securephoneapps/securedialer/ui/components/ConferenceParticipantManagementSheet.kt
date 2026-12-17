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

package io.github.securephoneapps.securedialer.ui.components

import android.content.Context
import android.telecom.Call
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.securephoneapps.securedialer.util.compatState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.CallManager
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.getAvatarShape
import io.github.securephoneapps.securedialer.model.getInitials
import io.github.securephoneapps.securedialer.ui.theme.AmoledCardBorderSubtle
import io.github.securephoneapps.securedialer.ui.theme.AmoledDragHandle
import io.github.securephoneapps.securedialer.ui.theme.AmoledSurfaceContainerHigh
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.LocalAmoledMode
import io.github.securephoneapps.securedialer.ui.theme.getDeclineRedColor
import io.github.securephoneapps.securedialer.ui.theme.getOnDeclineRedColor
import io.github.securephoneapps.securedialer.util.PhoneFormatHelper
import io.github.securephoneapps.securedialer.util.RichHapticEngine

internal fun findConferenceParticipantCall(
    allCalls: List<Call>,
    number: String,
    context: Context
): Call? {
    val activeList = allCalls.filter { it.compatState() != Call.STATE_DISCONNECTED }
    val conferenceCall = activeList.find { it.children.isNotEmpty() || CallManager.isConference(it) }
    val children = conferenceCall?.children.orEmpty()
    val pools = listOf(children, activeList)
    for (pool in pools) {
        pool.firstOrNull { candidate ->
            val candidateNum = PhoneFormatHelper.extractPhoneNumber(candidate)
            (candidateNum.isNotBlank() && PhoneFormatHelper.isSameCaller(candidateNum, number, context)) ||
                candidate.details?.handle?.schemeSpecificPart == number
        }?.let { return it }
    }
    return null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConferenceParticipantManagementSheet(
    participants: List<Pair<String, String>>,
    allCalls: List<Call>,
    isFake: Boolean,
    contacts: List<Contact>,
    avatarShapeType: String = "circular",
    onDismiss: () -> Unit,
    onSimulatedDropParticipant: ((String) -> Unit)? = null,
    onSimulatedSplitParticipant: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val isAmoled = LocalAmoledMode.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = if (isAmoled) Color.Black else MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = if (isAmoled) 0.dp else BottomSheetDefaults.Elevation,
        dragHandle = {
            if (isAmoled) {
                Box(
                    modifier = Modifier
                        .padding(vertical = 12.dp)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(AppShapes.Chip)
                        .background(AmoledDragHandle)
                )
            } else {
                BottomSheetDefaults.DragHandle()
            }
        },
        modifier = Modifier.testTag("conference_participant_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Groups,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Text(
                        text = stringResource(R.string.call_status_conference),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = pluralStringResource(R.plurals.conference_participants_count, participants.size, participants.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(
                    items = participants,
                    key = { "${it.first}_${it.second}" }
                ) { (name, number) ->
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = if (isAmoled) AmoledSurfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = if (isAmoled) BorderStroke(1.dp, AmoledCardBorderSubtle) else null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    modifier = Modifier.size(40.dp),
                                    shape = getAvatarShape(avatarShapeType),
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = getInitials(name),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (number.isNotBlank()) {
                                        Text(
                                            text = number,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Split button
                                IconButton(
                                    onClick = {
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                        if (isFake) {
                                            onSimulatedSplitParticipant?.invoke(number)
                                        } else {
                                            val targetChild = findConferenceParticipantCall(allCalls, number, context)
                                            if (targetChild != null) {
                                                CallManager.splitCallFromConference(targetChild)
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("participant_split_$number")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.UnfoldLess,
                                        contentDescription = stringResource(R.string.desc_split_call),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                // Drop/Disconnect button
                                IconButton(
                                    onClick = {
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
                                        if (isFake) {
                                             onSimulatedDropParticipant?.invoke(number)
                                        } else {
                                            val targetChild = findConferenceParticipantCall(allCalls, number, context)
                                            if (targetChild != null) {
                                                CallManager.disconnectParticipant(targetChild)
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("participant_drop_$number")
                                 ) {
                                    Icon(
                                        imageVector = Icons.Default.CallEnd,
                                        contentDescription = stringResource(R.string.desc_drop_participant),
                                        tint = getDeclineRedColor(),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
