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
import android.content.Intent
import android.net.Uri
import android.provider.CallLog
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.model.CallRecord
import com.example.model.CallRecording
import com.example.model.CallType
import com.example.model.Contact
import com.example.model.LabeledNumber
import com.example.ui.theme.*
import com.example.ui.viewmodel.DialerViewModel
import com.example.util.BlockedNumberContractManager
import com.example.util.LocaleHelper
import com.example.util.RichHapticEngine
import com.example.ui.theme.AppShapes


@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun RecentCallRow(
    group: CallGroup,
    onCallClick: () -> Unit,
    onDeleteRecord: (Int) -> Unit,
    getHistory: suspend (String) -> List<CallRecord>,
    viewModel: DialerViewModel,
    onHistoryClick: (String) -> Unit,
    onCallRecord: ((CallRecord) -> Unit)? = null,
    blockedNumbers: Set<String> = emptySet(),
    physicalSimCount: Int = 1,
    allRecordings: List<CallRecording> = emptyList(),
    allContacts: List<Contact> = emptyList()
) {
    val record = group.primary
    val context = LocalContext.current
    val rowContentOffsetX = if (LocalDensity.current.fontScale >= 1.3f) 0.dp else (-8).dp
    var isExpanded by remember { mutableStateOf(false) }

    val isExpressive = LocalM3Expressive.current
    val isAmoled = LocalAmoledMode.current

    // SQUIRCLE ARCHITECTURE: Strictly enforce AppShapes.Avatar (percent = 32)
    val avatarShape = AppShapes.Avatar

    val searchBarColor = if (isAmoled) {
        Color(0xFF0C0C0C)
    } else if (isExpressive) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
    } else {
        MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp)
    }

    val targetContainerColor = if (isExpanded) {
        if (isAmoled) Color(0xFF141414) else searchBarColor.copy(alpha = minOf(1f, searchBarColor.alpha + 0.15f))
    } else {
        searchBarColor
    }
    val containerColor by animateColorAsState(
        targetValue = targetContainerColor,
        animationSpec = MotionTokens.colorSpring(),
        label = "recent_row_container_color"
    )

    val isRowSwipeEnabled by viewModel.isRowSwipeEnabled

    val matchedContact = remember(allContacts, record.number, record.name) {
        val digits = record.number.filter { it.isDigit() }
        allContacts.firstOrNull { contact ->
            val cAllNums = contact.getAllNumbers()
            val numMatch = cAllNums.any { ln ->
                val cDigits = ln.number.filter { it.isDigit() }
                (digits.isNotEmpty() && cDigits.isNotEmpty() && (digits == cDigits || digits.endsWith(cDigits.takeLast(7)) || cDigits.endsWith(digits.takeLast(7)))) ||
                (ln.number == record.number)
            }
            numMatch || (record.name.isNotBlank() && record.name != "Unknown" && contact.name.equals(record.name, ignoreCase = true))
        }
    }

    val availableNumbers = remember(matchedContact, record.number, record.label) {
        val nums = matchedContact?.getAllNumbers()
        if (!nums.isNullOrEmpty()) {
            nums.distinctBy { it.number.filter { c -> c.isDigit() }.ifEmpty { it.number } }
        } else {
            listOf(LabeledNumber(number = record.number, label = record.label.ifBlank { "Mobile" }, isPrimary = true))
        }
    }

    var showCallerActionsDialog by remember { mutableStateOf(false) }

    val matchingRecordings = remember(allRecordings, record.number) {
        val digits = record.number.filter { it.isDigit() }
        allRecordings.filter { rec ->
            val recDigits = rec.number.filter { it.isDigit() }
            (digits.isNotEmpty() && recDigits.isNotEmpty() && (digits.endsWith(recDigits) || recDigits.endsWith(digits))) ||
            (rec.number == record.number) ||
            (record.name.isNotEmpty() && record.name != "Unknown" && rec.name.equals(record.name, ignoreCase = true))
        }
    }
    var showPlaybackDialog by remember { mutableStateOf(false) }

    val rowCardContent = @Composable {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        isExpanded = !isExpanded
                    },
                    onLongClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.HEAVY_CLICK)
                        showCallerActionsDialog = true
                    }
                ),
            colors = CardDefaults.cardColors(containerColor = containerColor),
            border = if (isAmoled) BorderStroke(1.dp, Color(0xFF1C1C1C)) else null,
            shape = AppShapes.Card
        ) {
            Column {
                ListItem(
                    headlineContent = {
                        Column(
                            modifier = Modifier.offset(x = rowContentOffsetX),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val displayNameText = when {
                                    record.numberPresentation == CallLog.Calls.PRESENTATION_RESTRICTED &&
                                            (record.name == "Unknown" || record.name.isBlank()) -> stringResource(R.string.private_number)
                                    record.name == "Unknown" || record.name.isBlank() || record.name in listOf("-1", "-2", "-3") -> stringResource(R.string.unknown)
                                    else -> com.example.formatContactName(record.name, viewModel.contactNameFormat.value)
                                }
                                Text(
                                    text = displayNameText,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    lineHeight = 18.sp,
                                    color = when (record.type) {
                                        CallType.MISSED -> MaterialTheme.colorScheme.error
                                        CallType.REJECTED, CallType.BLOCKED -> getBlockedCallColor()
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.weight(1f, fill = false),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (group.calls.size > 1) {
                                    Text(
                                        text = " (${group.calls.size})",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            FlowRow(
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                val (icon, iconColor) = when (record.type) {
                                    CallType.MISSED -> Icons.AutoMirrored.Filled.CallMissed to getMissedCallColor()
                                    CallType.OUTGOING -> Icons.AutoMirrored.Filled.CallMade to getDialedCallColor()
                                    CallType.INCOMING -> Icons.AutoMirrored.Filled.CallReceived to getReceivedCallColor()
                                    CallType.REJECTED -> Icons.Default.PhoneDisabled to getBlockedCallColor()
                                    CallType.BLOCKED -> Icons.Default.Block to getBlockedCallColor()
                                }
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = iconColor,
                                    modifier = Modifier
                                        .size(13.dp)
                                        .align(Alignment.CenterVertically)
                                )

                                if (physicalSimCount > 1) {
                                    val isSim1 = record.simSlot <= 1
                                    Surface(
                                        shape = AppShapes.Chip,
                                        color = if (isSim1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                        border = if (!isSim1) BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)) else null,
                                        modifier = Modifier.align(Alignment.CenterVertically)
                                    ) {
                                        Text(
                                            text = stringResource(if (isSim1) R.string.sim_1 else R.string.sim_2),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (isSim1) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            modifier = Modifier.padding(horizontal = 4.5.dp, vertical = 0.5.dp)
                                        )
                                    }
                                }

                                if (record.callScreeningAppName.isNotBlank()) {
                                    Surface(
                                        shape = AppShapes.Chip,
                                        color = getBlockedCallColor().copy(alpha = 0.14f),
                                        border = BorderStroke(0.5.dp, getBlockedCallColor().copy(alpha = 0.4f)),
                                        modifier = Modifier.align(Alignment.CenterVertically)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.screened_by_app, record.callScreeningAppName),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = getBlockedCallColor(),
                                            maxLines = 2,
                                            modifier = Modifier.padding(horizontal = 4.5.dp, vertical = 1.dp)
                                        )
                                    }
                                } else if (record.type == CallType.REJECTED || record.type == CallType.BLOCKED) {
                                    Surface(
                                        shape = AppShapes.Chip,
                                        color = getBlockedCallColor().copy(alpha = 0.14f),
                                        border = BorderStroke(0.5.dp, getBlockedCallColor().copy(alpha = 0.4f)),
                                        modifier = Modifier.align(Alignment.CenterVertically)
                                    ) {
                                        Text(
                                            text = stringResource(
                                                if (record.type == CallType.REJECTED) R.string.call_type_rejected else R.string.call_type_blocked
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = getBlockedCallColor(),
                                            maxLines = 1,
                                            modifier = Modifier.padding(horizontal = 4.5.dp, vertical = 1.dp)
                                        )
                                    }
                                }

                                if (record.isVerified) {
                                    Surface(
                                        shape = AppShapes.Chip,
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                                        modifier = Modifier.align(Alignment.CenterVertically)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(10.dp)
                                            )
                                            Text(
                                                text = stringResource(R.string.caller_verified),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }

                                if (matchingRecordings.isNotEmpty()) {
                                    Surface(
                                        shape = AppShapes.Chip,
                                        color = MaterialTheme.colorScheme.tertiaryContainer,
                                        modifier = Modifier
                                            .align(Alignment.CenterVertically)
                                            .clickable {
                                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                                showPlaybackDialog = true
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 4.5.dp, vertical = 1.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Mic,
                                                contentDescription = stringResource(R.string.recording),
                                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                                modifier = Modifier.size(10.dp)
                                            )
                                            Text(
                                                text = stringResource(R.string.badge_rec),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontSize = 8.5.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer
                                            )
                                        }
                                    }
                                }

                                val formattedNum = LocaleHelper.formatLtrIsolate(record.number)
                                val extraInfo = when {
                                    record.isVerified && record.number.isNotBlank() -> "$formattedNum • "
                                    record.label.isNotBlank() && !record.label.equals("Mobile", ignoreCase = true) -> "${localizeContactLabel(record.label)} • "
                                    else -> ""
                                }
                                Text(
                                    text = "$extraInfo${record.timestamp}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontSize = 11.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    modifier = Modifier.align(Alignment.CenterVertically)
                                )
                            }
                        }
                    },
                    supportingContent = null,
                    leadingContent = {
                        Box(
                            modifier = Modifier
                                .offset(x = rowContentOffsetX)
                                .size(42.dp)
                                .clip(avatarShape)
                                .background(record.avatarBg.copy(alpha = 0.85f)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (record.photoUri.isNotEmpty()) {
                                AsyncImage(
                                    model = ImageRequest.Builder(LocalContext.current)
                                        .data(record.photoUri)
                                        .size(128, 128)
                                        .crossfade(false)
                                        .build(),
                                    contentDescription = record.name,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                val isSaved = record.name != record.number && record.name != "Unknown" && record.name.isNotBlank()
                                if (isSaved) {
                                    Text(
                                        text = record.avatarText,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = record.avatarTextColor,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Person,
                                        contentDescription = null,
                                        tint = record.avatarTextColor,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                    },
                    trailingContent = {
                        if (record.number.isNotBlank()) {
                            SquircleIconButton(onClick = {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                                onCallClick()
                            }) {
                                Icon(
                                    imageVector = Icons.Default.Call,
                                    contentDescription = stringResource(R.string.action_call),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )

                val isBlocked = remember(blockedNumbers, record.number, context) {
                    BlockedNumberContractManager.matchesAnyRule(record.number, blockedNumbers.toList(), context)
                }

                AnimatedVisibility(
                    visible = isExpanded,
                    enter = MotionTokens.expandVerticalEnter(),
                    exit = MotionTokens.shrinkVerticalExit()
                ) {
                    RecentCallRowExpandedActions(
                        context = context,
                        record = record,
                        isBlocked = isBlocked,
                        hasMatchingRecordings = matchingRecordings.isNotEmpty(),
                        matchedContact = matchedContact,
                        viewModel = viewModel,
                        onDeleteRecord = onDeleteRecord,
                        onHistoryClick = onHistoryClick,
                        onShowPlayback = { showPlaybackDialog = true }
                    )
                }
            }
        }
    }

    if (isRowSwipeEnabled) {
        val dismissState = rememberSwipeToDismissBoxState(
            confirmValueChange = { dismissValue ->
                when (dismissValue) {
                    SwipeToDismissBoxValue.StartToEnd -> {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                        onCallClick()
                        false
                    }
                    SwipeToDismissBoxValue.EndToStart -> {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                        try {
                            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${record.number}")).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                            }
                            context.startActivity(intent)
                        } catch (_: Exception) {
                            Toast.makeText(context, context.getString(R.string.error_open_messages), Toast.LENGTH_SHORT).show()
                        }
                        false
                    }
                    else -> false
                }
            }
        )

        var lastSwipeTarget by remember { mutableStateOf(SwipeToDismissBoxValue.Settled) }
        LaunchedEffect(dismissState.targetValue) {
            val target = dismissState.targetValue
            if (target != SwipeToDismissBoxValue.Settled && lastSwipeTarget == SwipeToDismissBoxValue.Settled) {
                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
            }
            lastSwipeTarget = target
        }

        SwipeToDismissBox(
            state = dismissState,
            backgroundContent = {
                val direction = dismissState.dismissDirection
                val bgContainerColor = when (direction) {
                    SwipeToDismissBoxValue.StartToEnd -> getCallGreenColor()
                    SwipeToDismissBoxValue.EndToStart -> MaterialTheme.colorScheme.primaryContainer
                    else -> Color.Transparent
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(MaterialTheme.shapes.medium)
                        .background(bgContainerColor)
                        .padding(horizontal = 20.dp),
                    contentAlignment = if (direction == SwipeToDismissBoxValue.StartToEnd) Alignment.CenterStart else Alignment.CenterEnd
                ) {
                    if (direction == SwipeToDismissBoxValue.StartToEnd) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Call, contentDescription = stringResource(R.string.action_swipe_call), tint = Color.White)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.action_swipe_call), color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    } else if (direction == SwipeToDismissBoxValue.EndToStart) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.action_swipe_message), color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(Icons.Default.Email, contentDescription = stringResource(R.string.action_swipe_message), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                }
            }
        ) {
            rowCardContent()
        }
    } else {
        rowCardContent()
    }

    if (showPlaybackDialog && matchingRecordings.isNotEmpty()) {
        DirectRecordingPlayerDialog(
            recordings = matchingRecordings,
            onDismiss = { showPlaybackDialog = false },
            viewModel = viewModel
        )
    }

    if (showCallerActionsDialog) {
        RecentCallCallerActionsDialog(
            context = context,
            record = record,
            matchedContact = matchedContact,
            availableNumbers = availableNumbers,
            viewModel = viewModel,
            onCallClick = onCallClick,
            onCallRecord = onCallRecord,
            onDismiss = { showCallerActionsDialog = false }
        )
    }
}

@Composable
fun RecentActionItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tint: Color
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .defaultMinSize(minWidth = 56.dp, minHeight = 48.dp)
            .clip(AppShapes.Small)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .widthIn(min = 56.dp, max = 80.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            maxLines = 2,
            softWrap = true,
            overflow = TextOverflow.Ellipsis
        )
    }
}