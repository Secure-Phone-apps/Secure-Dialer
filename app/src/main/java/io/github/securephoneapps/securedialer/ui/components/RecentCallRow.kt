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

import android.provider.CallLog
import android.text.format.DateFormat
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.CallType
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.LabeledNumber
import io.github.securephoneapps.securedialer.ui.icons.AppIcons
import io.github.securephoneapps.securedialer.ui.icons.AppTelephonyIcons
import io.github.securephoneapps.securedialer.ui.theme.*
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.BlockedNumberContractManager
import io.github.securephoneapps.securedialer.util.DateTimeFormatHelper
import io.github.securephoneapps.securedialer.util.LocaleHelper
import io.github.securephoneapps.securedialer.util.PhoneFormatHelper
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import io.github.securephoneapps.securedialer.ui.theme.AppShapes

private data class RecentAvatarContentState(
    val photoUri: String,
    val isSaved: Boolean,
    val initials: String
)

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
    allContacts: List<Contact> = emptyList()
) {
    val record = group.primary
    val context = LocalContext.current
    var isExpanded by remember { mutableStateOf(false) }

    val isExpressive = LocalM3Expressive.current
    val isAmoled = LocalAmoledMode.current

    // SQUIRCLE ARCHITECTURE: Strictly enforce AppShapes.Avatar (percent = 32)
    val avatarShape = AppShapes.Avatar

    val searchBarColor = if (isAmoled) {
        MaterialTheme.colorScheme.surface
    } else if (isExpressive) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
    } else {
        MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp)
    }

    val containerColor = if (isExpanded) {
        if (isAmoled) MaterialTheme.colorScheme.surfaceVariant else searchBarColor.copy(alpha = minOf(1f, searchBarColor.alpha + 0.15f))
    } else {
        searchBarColor
    }
    val cardBorderColor = when {
        isExpanded -> MaterialTheme.colorScheme.primary.copy(alpha = if (isAmoled) 0.45f else 0.30f)
        isAmoled -> MaterialTheme.colorScheme.outlineVariant
        else -> Color.Transparent
    }
    val cardElevation = if (isExpanded && !isAmoled) 3.dp else 0.dp
    val avatarScale = if (isExpanded) 1.06f else 1.0f

    val isRowSwipeEnabled by viewModel.isRowSwipeEnabled
    var showCallerActionsDialog by remember { mutableStateOf(false) }

    val isNameSameAsNumber = remember(record.name, record.number, context) {
        PhoneFormatHelper.isSameCallerNumberText(record.name, record.number, context)
    }
    val showCarrierIdBadge = record.isVerified && !isNameSameAsNumber
    val isSavedContact = remember(record.name, record.number, record.isVerified, record.numberPresentation, context) {
        isSavedCallLogEntry(record, context)
    }
    val is24Hour = DateFormat.is24HourFormat(context)
    val currentLocaleTag = remember(context) { getCurrentLocale(context).toLanguageTag() }
    val displayTimestamp = remember(record.timestampMs, record.timestamp, is24Hour, currentLocaleTag, context) {
        if (record.timestampMs > 0L) {
            DateTimeFormatHelper.formatCallLogDateTime(context, record.timestampMs)
        } else {
            record.timestamp
        }
    }

    val rowCardContent = @Composable {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("recent_call_card_${record.id}")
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
            elevation = CardDefaults.cardElevation(defaultElevation = cardElevation),
            border = if (cardBorderColor.alpha > 0.01f) BorderStroke(1.dp, cardBorderColor) else null,
            shape = AppShapes.Card
        ) {
            Column {
                ListItem(
                    headlineContent = {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val displayNameText = when {
                                    record.numberPresentation == CallLog.Calls.PRESENTATION_RESTRICTED &&
                                            (record.name == "Unknown" || record.name.isBlank()) -> stringResource(R.string.private_number)
                                    record.name == "Unknown" || record.name.isBlank() || record.name in listOf("-1", "-2", "-3") -> stringResource(R.string.unknown)
                                    else -> io.github.securephoneapps.securedialer.formatContactName(record.name, viewModel.contactNameFormat.value)
                                }
                                val headlineColor = when (record.type) {
                                    CallType.MISSED -> getMissedCallColor()
                                    CallType.BLOCKED -> getBlockedCallColor()
                                    CallType.REJECTED -> getRejectedCallColor()
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                                AnimatedContent(
                                    targetState = displayNameText,
                                    transitionSpec = {
                                        MotionTokens.callerIdentityCrossfade() using
                                            SizeTransform(clip = false)
                                    },
                                    contentAlignment = Alignment.CenterStart,
                                    modifier = Modifier.weight(1f, fill = false),
                                    label = "recent_caller_name_crossfade"
                                ) { targetName ->
                                    Text(
                                        text = targetName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        lineHeight = 20.sp,
                                        color = headlineColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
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
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val (icon, iconColor) = when (record.type) {
                                    CallType.MISSED -> AppIcons.CallMissed to getMissedCallColor()
                                    CallType.OUTGOING -> AppIcons.CallMade to getDialedCallColor()
                                    CallType.INCOMING -> AppIcons.CallReceived to getReceivedCallColor()
                                    CallType.REJECTED -> AppIcons.PhoneDisabled to getRejectedCallColor()
                                    CallType.BLOCKED -> AppIcons.Block to getBlockedCallColor()
                                }
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = iconColor,
                                    modifier = Modifier
                                        .size(16.dp)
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
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (isSim1) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                                        )
                                    }
                                }

                                val screeningBadgeColor = if (record.type == CallType.REJECTED) getRejectedCallColor() else getBlockedCallColor()
                                if (record.callScreeningAppName.isNotBlank()) {
                                    Surface(
                                        shape = AppShapes.Chip,
                                        color = screeningBadgeColor.copy(alpha = 0.14f),
                                        border = BorderStroke(0.5.dp, screeningBadgeColor.copy(alpha = 0.4f)),
                                        modifier = Modifier.align(Alignment.CenterVertically)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.screened_by_app, record.callScreeningAppName),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = screeningBadgeColor,
                                            maxLines = 2,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                                        )
                                    }
                                } else if (record.type == CallType.REJECTED || record.type == CallType.BLOCKED) {
                                    Surface(
                                        shape = AppShapes.Chip,
                                        color = screeningBadgeColor.copy(alpha = 0.14f),
                                        border = BorderStroke(0.5.dp, screeningBadgeColor.copy(alpha = 0.4f)),
                                        modifier = Modifier.align(Alignment.CenterVertically)
                                    ) {
                                        Text(
                                            text = stringResource(
                                                if (record.type == CallType.REJECTED) R.string.call_type_rejected else R.string.call_type_blocked
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = screeningBadgeColor,
                                            maxLines = 1,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                                        )
                                    }
                                }

                                if (showCarrierIdBadge) {
                                    val carrierChipBg = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f)
                                    val resolvedCardBg = if (isAmoled) containerColor else compositeOver(containerColor, MaterialTheme.colorScheme.surface)
                                    val carrierInk = checkContrast(
                                        MaterialTheme.colorScheme.onSecondaryContainer,
                                        compositeOver(carrierChipBg, resolvedCardBg)
                                    )
                                    Surface(
                                        shape = AppShapes.Chip,
                                        color = carrierChipBg,
                                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
                                        modifier = Modifier.align(Alignment.CenterVertically)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Icon(
                                                imageVector = AppTelephonyIcons.CellTower,
                                                contentDescription = null,
                                                tint = carrierInk,
                                                modifier = Modifier.size(11.dp)
                                            )
                                            Text(
                                                text = stringResource(R.string.caller_source_carrier_id),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = carrierInk
                                            )
                                        }
                                    }
                                } else if (isSavedContact) {
                                    val contactChipBg = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
                                    val resolvedCardBg = if (isAmoled) containerColor else compositeOver(containerColor, MaterialTheme.colorScheme.surface)
                                    val contactInk = checkContrast(
                                        MaterialTheme.colorScheme.onPrimaryContainer,
                                        compositeOver(contactChipBg, resolvedCardBg)
                                    )
                                    Surface(
                                        shape = AppShapes.Chip,
                                        color = contactChipBg,
                                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                        modifier = Modifier
                                            .align(Alignment.CenterVertically)
                                            .testTag("recent_call_contact_badge_${record.id}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Person,
                                                contentDescription = null,
                                                tint = contactInk,
                                                modifier = Modifier.size(11.dp)
                                            )
                                            Text(
                                                text = stringResource(R.string.caller_source_contact),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = contactInk
                                            )
                                        }
                                    }
                                }

                                val formattedNum = LocaleHelper.formatLtrIsolate(record.number)
                                val extraInfo = when {
                                    showCarrierIdBadge && record.number.isNotBlank() -> "$formattedNum • "
                                    record.label.isNotBlank() && !record.label.equals("Mobile", ignoreCase = true) -> "${localizeContactLabel(record.label)} • "
                                    else -> ""
                                }
                                Text(
                                    text = "$extraInfo$displayTimestamp",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    modifier = Modifier.align(Alignment.CenterVertically)
                                )
                            }
                        }
                    },
                    supportingContent = null,
                    leadingContent = {
                        val animatedAvatarBg by animateColorAsState(
                            targetValue = record.avatarBg.copy(alpha = 0.85f),
                            animationSpec = MotionTokens.colorSpring(),
                            label = "recent_avatar_bg"
                        )
                        val animatedAvatarInk by animateColorAsState(
                            targetValue = record.avatarTextColor,
                            animationSpec = MotionTokens.colorSpring(),
                            label = "recent_avatar_ink"
                        )
                        val avatarContentState = remember(record.photoUri, isSavedContact, record.avatarText) {
                            RecentAvatarContentState(
                                photoUri = record.photoUri,
                                isSaved = isSavedContact,
                                initials = record.avatarText
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .graphicsLayer {
                                    scaleX = avatarScale
                                    scaleY = avatarScale
                                }
                                .clip(avatarShape)
                                .background(animatedAvatarBg),
                            contentAlignment = Alignment.Center
                        ) {
                            AnimatedContent(
                                targetState = avatarContentState,
                                transitionSpec = { MotionTokens.avatarIdentityTransition() },
                                contentAlignment = Alignment.Center,
                                label = "recent_avatar_content_crossfade"
                            ) { state ->
                                when {
                                    state.photoUri.isNotEmpty() -> {
                                        val imageRequest = remember(state.photoUri) {
                                            ImageRequest.Builder(context)
                                                .data(state.photoUri)
                                                .size(128, 128)
                                                .crossfade(false)
                                                .build()
                                        }
                                        AsyncImage(
                                            model = imageRequest,
                                            contentDescription = record.name,
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop
                                        )
                                    }
                                    state.isSaved -> {
                                        Text(
                                            text = state.initials,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = animatedAvatarInk,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    else -> {
                                        Icon(
                                            imageVector = Icons.Default.Person,
                                            contentDescription = null,
                                            tint = animatedAvatarInk,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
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

                AnimatedVisibility(
                    visible = isExpanded,
                    enter = MotionTokens.expandVerticalEnter(),
                    exit = MotionTokens.shrinkVerticalExit()
                ) {
                    val isBlocked = remember(blockedNumbers, record.number, context) {
                        BlockedNumberContractManager.matchesAnyRule(record.number, blockedNumbers, context)
                    }
                    val expandedMatchedContact = remember(record.number, record.name, allContacts) {
                        val contactsPool = if (allContacts.isNotEmpty()) allContacts else viewModel.allContactsFlow.value
                        io.github.securephoneapps.securedialer.ContactCache.getContact(record.number) ?: run {
                            if (record.name.isNotBlank() && record.name != "Unknown" && contactsPool.isNotEmpty()) {
                                contactsPool.firstOrNull { it.name.equals(record.name, ignoreCase = true) }
                            } else null
                        }
                    }
                    Box(
                        modifier = Modifier.animateEnterExit(
                            enter = scaleIn(
                                initialScale = 0.96f,
                                animationSpec = MotionTokens.tactileSurfaceSpring()
                            ) + slideInVertically(
                                initialOffsetY = { -it / 6 },
                                animationSpec = MotionTokens.sheetEnterOffsetSpring()
                            ),
                            exit = scaleOut(
                                targetScale = 0.96f,
                                animationSpec = MotionTokens.modalScaleSpring()
                            )
                        )
                    ) {
                        RecentCallRowExpandedActions(
                            context = context,
                            record = record,
                            isBlocked = isBlocked,
                            matchedContact = expandedMatchedContact,
                            viewModel = viewModel,
                            onDeleteRecord = onDeleteRecord,
                            onHistoryClick = onHistoryClick
                        )
                    }
                }
            }
        }
    }

    if (isRowSwipeEnabled) {
        RecentCallRowSwipeWrapper(
            context = context,
            number = record.number,
            onCallClick = onCallClick
        ) {
            rowCardContent()
        }
    } else {
        rowCardContent()
    }

    if (showCallerActionsDialog) {
        val dialogMatchedContact = remember(record.number, record.name, allContacts) {
            val contactsPool = if (allContacts.isNotEmpty()) allContacts else viewModel.allContactsFlow.value
            io.github.securephoneapps.securedialer.ContactCache.getContact(record.number) ?: run {
                if (record.name.isNotBlank() && record.name != "Unknown" && contactsPool.isNotEmpty()) {
                    contactsPool.firstOrNull { it.name.equals(record.name, ignoreCase = true) }
                } else null
            }
        }
        val availableNumbers = remember(dialogMatchedContact, record.number, record.label) {
            val nums = dialogMatchedContact?.getAllNumbers()
            if (!nums.isNullOrEmpty()) {
                nums.distinctBy { io.github.securephoneapps.securedialer.model.extractPhoneDigits(it.number).ifEmpty { it.number } }
            } else {
                listOf(LabeledNumber(number = record.number, label = record.label.ifBlank { "Mobile" }, isPrimary = true))
            }
        }
        RecentCallCallerActionsDialog(
            context = context,
            record = record,
            matchedContact = dialogMatchedContact,
            availableNumbers = availableNumbers,
            viewModel = viewModel,
            onCallClick = onCallClick,
            onCallRecord = onCallRecord,
            onDismiss = { showCallerActionsDialog = false }
        )
    }
}