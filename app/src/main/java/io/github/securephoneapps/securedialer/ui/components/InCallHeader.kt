/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.components

import android.os.Build
import android.telecom.Call
import android.telecom.Connection
import android.telecom.TelecomManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonOutline
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.securephoneapps.securedialer.CallManager
import io.github.securephoneapps.securedialer.CallerIdentitySource
import io.github.securephoneapps.securedialer.ContactCache
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.LocalAdaptiveLayout
import io.github.securephoneapps.securedialer.ui.theme.MotionTokens
import io.github.securephoneapps.securedialer.ui.theme.SquircleShape
import io.github.securephoneapps.securedialer.util.LocaleHelper
import io.github.securephoneapps.securedialer.util.PhoneFormatHelper
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun CallDurationText(
    activeStartTimestamp: Long,
    callState: Int,
    fallbackFormattedTime: String = "",
    isFake: Boolean = false,
    fakeState: String = "RINGING",
    fakeActiveStartTimestamp: Long = 0L,
    compact: Boolean = false
) {
    if (callState != Call.STATE_ACTIVE && callState != Call.STATE_HOLDING) return

    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(callState, isFake, fakeState) {
        val isActive = if (isFake) fakeState == "ACTIVE" else callState == Call.STATE_ACTIVE
        if (isActive) {
            while (true) {
                delay(1000)
                tick++
            }
        }
    }

    val durationSeconds = remember(tick, activeStartTimestamp, callState, isFake, fakeState, fakeActiveStartTimestamp) {
        if (isFake) {
            if (fakeState == "ACTIVE" && fakeActiveStartTimestamp > 0L) {
                ((System.currentTimeMillis() - fakeActiveStartTimestamp) / 1000).coerceAtLeast(0L).toInt()
            } else 0
        } else {
            if (callState == Call.STATE_ACTIVE) {
                val start = if (activeStartTimestamp > 0L) activeStartTimestamp else System.currentTimeMillis()
                ((System.currentTimeMillis() - start) / 1000).coerceAtLeast(0L).toInt()
            } else 0
        }
    }

    val formatted = if (fallbackFormattedTime.isNotBlank() && durationSeconds == 0) {
        fallbackFormattedTime
    } else {
        val mins = durationSeconds / 60
        val secs = durationSeconds % 60
        "%02d:%02d".format(Locale.US, mins, secs)
    }

    Text(
        text = formatted,
        style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
fun InCallHeader(
    isOnHold: Boolean,
    callState: Int,
    participants: List<Pair<String, String>>,
    preferredSim: String,
    contactName: String,
    contactNumber: String,
    formattedTime: String = "",
    heldCall: Call?,
    contacts: List<Contact>,
    onMerge: (() -> Unit)? = null,
    isConference: Boolean = false,
    activeStartTimestamp: Long = 0L,
    isFake: Boolean = false,
    fakeState: String = "RINGING",
    fakeActiveStartTimestamp: Long = 0L,
    simulatedHeldName: String? = null,
    simulatedHeldNumber: String? = null,
    onSimulatedSwap: (() -> Unit)? = null,
    onManageConference: (() -> Unit)? = null,
    callerIdentitySource: CallerIdentitySource? = null
) {
    val allCalls by CallManager.calls.collectAsStateWithLifecycle()
    val currentCallObj by CallManager.currentCall.collectAsStateWithLifecycle()
    val trackedIdentitySource by CallManager.callerIdentitySource.collectAsStateWithLifecycle()
    val compactHeader = LocalAdaptiveLayout.current.isTightVerticalSpace
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(top = if (compactHeader) 2.dp else 8.dp)
    ) {
        val unknownLabel = stringResource(R.string.unknown)
        val conferenceLabel = stringResource(R.string.call_status_conference)
        val simDisplay = when {
            preferredSim.equals("Ask", ignoreCase = true) -> stringResource(R.string.sim_ask)
            preferredSim.equals("System Default", ignoreCase = true) ||
                preferredSim.equals("Default", ignoreCase = true) -> stringResource(R.string.language_system_default)
            preferredSim.equals("SIM 1", ignoreCase = true) -> stringResource(R.string.sim_1)
            preferredSim.equals("SIM 2", ignoreCase = true) -> stringResource(R.string.sim_2)
            else -> preferredSim.trim()
        }
        val simSuffix = if (simDisplay.isNotBlank()) " • $simDisplay" else ""

        val displayHeader = when {
            CallManager.isInPreAttachPlacementWindow() -> stringResource(R.string.call_status_dialing)
            callState == Call.STATE_DISCONNECTED || callState == Call.STATE_DISCONNECTING ->
                stringResource(R.string.call_status_ended)
            isOnHold || callState == Call.STATE_HOLDING -> stringResource(R.string.call_status_hold)
            callState == Call.STATE_DIALING -> stringResource(R.string.call_status_dialing)
            callState == Call.STATE_RINGING -> stringResource(R.string.call_status_ringing)
            callState == Call.STATE_CONNECTING ||
                callState == Call.STATE_NEW ||
                callState == Call.STATE_SELECT_PHONE_ACCOUNT -> stringResource(R.string.call_status_connecting)
            isConference || participants.size > 1 -> "$conferenceLabel$simSuffix"
            else -> "${stringResource(R.string.call_status_ongoing)}$simSuffix"
        }

        val context = LocalContext.current
        var isParticipantSheetOpen by remember { mutableStateOf(false) }

        if (isConference || participants.size > 1) {
            Surface(
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    onManageConference?.invoke() ?: run { isParticipantSheetOpen = true }
                },
                shape = SquircleShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                shadowElevation = 2.dp,
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics(mergeDescendants = true) {
                        contentDescription = conferenceLabel
                        role = Role.Button
                    }
                    .testTag("incall_conference_pill")
            ) {
                Box(
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Groups,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = conferenceLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))

            if (isParticipantSheetOpen) {
                ConferenceParticipantManagementSheet(
                    participants = participants,
                    allCalls = allCalls,
                    isFake = isFake,
                    contacts = contacts,
                    avatarShapeType = "circular",
                    onDismiss = { isParticipantSheetOpen = false }
                )
            }
        }

        val isEnding = callState == Call.STATE_DISCONNECTED || callState == Call.STATE_DISCONNECTING
        val isPreConnect = callState == Call.STATE_DIALING ||
            callState == Call.STATE_RINGING ||
            callState == Call.STATE_CONNECTING ||
            callState == Call.STATE_NEW ||
            callState == Call.STATE_SELECT_PHONE_ACCOUNT
        val headerColor by animateColorAsState(
            targetValue = when {
                isEnding -> MaterialTheme.colorScheme.error
                callState == Call.STATE_ACTIVE -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            animationSpec = MotionTokens.colorSpring(),
            label = "incall_header_color"
        )
        val statusPillBg by animateColorAsState(
            targetValue = when {
                isEnding -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f)
                callState == Call.STATE_ACTIVE -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
                isPreConnect -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.48f)
                else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            },
            animationSpec = MotionTokens.colorSpring(),
            label = "incall_status_pill_bg"
        )

        val handlePresentation = remember(currentCallObj, isFake) {
            if (isFake) null else currentCallObj?.details?.handlePresentation
        }
        val isEmergencyCall = remember(contactNumber, context) {
            contactNumber.isNotBlank() && CallManager.isEmergencyNumber(contactNumber, context)
        }
        val showIdentityBadge = shouldShowCallerIdentityBadge(
            contactNumber = contactNumber,
            unknownLabel = unknownLabel,
            isConference = isConference,
            participantsSize = participants.size,
            callState = callState,
            numberPresentation = handlePresentation,
            isEmergency = isEmergencyCall
        )
        val effectiveIdentitySource = remember(
            callerIdentitySource,
            trackedIdentitySource,
            isFake,
            contactNumber,
            contacts,
            context
        ) {
            when {
                callerIdentitySource != null -> callerIdentitySource
                isFake -> {
                    val isSaved = ContactCache.getContact(contactNumber)?.name?.isNotBlank() == true ||
                        contacts.any { PhoneFormatHelper.isSameCaller(it.number, contactNumber, context) }
                    if (isSaved) CallerIdentitySource.SAVED_CONTACT else CallerIdentitySource.UNKNOWN_UNSAVED
                }
                trackedIdentitySource != CallerIdentitySource.UNKNOWN_UNSAVED -> trackedIdentitySource
                ContactCache.getContact(contactNumber)?.name?.isNotBlank() == true -> CallerIdentitySource.SAVED_CONTACT
                else -> CallerIdentitySource.UNKNOWN_UNSAVED
            }
        }

        val renderStatusPill: @Composable () -> Unit = {
            Surface(
                shape = AppShapes.Chip,
                color = statusPillBg,
                modifier = Modifier.padding(horizontal = if (compactHeader) 0.dp else 4.dp)
            ) {
                AnimatedContent(
                    targetState = displayHeader,
                    transitionSpec = {
                        MotionTokens.callStatusEnter().togetherWith(MotionTokens.callStatusExit())
                    },
                    label = "incall_status_text_transition"
                ) { statusLabel ->
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = headerColor,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        modifier = Modifier.padding(
                            horizontal = if (compactHeader) 8.dp else 10.dp,
                            vertical = if (compactHeader) 2.dp else 4.dp
                        )
                    )
                }
            }
        }

        if (compactHeader && showIdentityBadge) {
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                renderStatusPill()
                CallerIdentityBadge(source = effectiveIdentitySource, compact = true)
            }
        } else {
            renderStatusPill()
        }

        Spacer(modifier = Modifier.height(if (compactHeader) 2.dp else 8.dp))

        val displayName = if (isConference || participants.size > 1) {
            if (participants.size >= 2) {
                "${participants[0].first.ifEmpty { participants[0].second }} & ${participants[1].first.ifEmpty { participants[1].second }}"
            } else if (participants.size == 1 && participants[0].first.isNotEmpty() && participants[0].first != participants[0].second) {
                "${participants[0].first} (${stringResource(R.string.call_status_conference)})"
            } else if (contactName.isNotEmpty() && contactName != contactNumber) {
                "$contactName (${stringResource(R.string.call_status_conference)})"
            } else {
                stringResource(R.string.call_status_conference)
            }
        } else {
            val rawName = contactName.ifEmpty { contactNumber }.trim()
            if (rawName.isEmpty() ||
                rawName.equals("Unknown", ignoreCase = true) ||
                rawName.equals(unknownLabel, ignoreCase = true)
            ) {
                unknownLabel
            } else {
                rawName
            }
        }

        Text(
            text = displayName,
            style = if (compactHeader) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        if (!compactHeader) {
            Spacer(modifier = Modifier.height(4.dp))
        }

        val displaySubtitle = if (isConference || participants.size > 1) {
            if (participants.size > 2) {
                participants.joinToString(", ") { it.first.ifEmpty { it.second } }
            } else if (participants.size == 2) {
                "${participants[0].second} • ${participants[1].second}"
            } else if (participants.size == 1 && participants[0].second.isNotEmpty()) {
                participants[0].second
            } else if (contactNumber.isNotEmpty()) {
                contactNumber
            } else {
                stringResource(R.string.call_status_conference)
            }
        } else {
            if (contactName.isNotEmpty() && contactNumber.isNotEmpty() && contactName != contactNumber) contactNumber else ""
        }

        if (displaySubtitle.isNotEmpty()) {
            Text(
                text = LocaleHelper.formatLtrIsolate(displaySubtitle),
                style = if (compactHeader) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2
            )
        }

        if (showIdentityBadge && !compactHeader) {
            Spacer(modifier = Modifier.height(6.dp))
            CallerIdentityBadge(source = effectiveIdentitySource)
        }

        // STIR/SHAKEN Anti-Spoofing Detection (Android 11+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && callState == Call.STATE_RINGING) {
            val verificationStatus = currentCallObj?.details?.callerNumberVerificationStatus
            if (verificationStatus == Connection.VERIFICATION_STATUS_FAILED) {
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    shape = SquircleShape(8.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.label_potential_spoofed_number),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(if (compactHeader) 2.dp else 8.dp))

        AnimatedVisibility(
            visible = callState == Call.STATE_ACTIVE || callState == Call.STATE_HOLDING,
            enter = MotionTokens.expandVerticalEnter(),
            exit = MotionTokens.shrinkVerticalExit()
        ) {
            CallDurationText(
                activeStartTimestamp = activeStartTimestamp,
                callState = callState,
                fallbackFormattedTime = formattedTime,
                isFake = isFake,
                fakeState = fakeState,
                fakeActiveStartTimestamp = fakeActiveStartTimestamp,
                compact = compactHeader
            )
        }

        val hasHeld = heldCall != null || !simulatedHeldName.isNullOrBlank()
        if (hasHeld) {
            Spacer(modifier = Modifier.height(16.dp))
            val heldNumber = heldCall?.details?.handle?.schemeSpecificPart ?: (simulatedHeldNumber ?: "")
            val rawHeldName = simulatedHeldName?.takeIf { it.isNotBlank() }
                ?: heldNumber.takeIf { it.isNotBlank() }?.let { num ->
                    ContactCache.getContact(num)?.name
                        ?: contacts.firstOrNull { PhoneFormatHelper.isSameCaller(it.number, num, context) }?.name
                        ?: num
                }
                ?: ""
            val heldName = if (rawHeldName.isBlank() ||
                rawHeldName.equals("Unknown", ignoreCase = true) ||
                rawHeldName.equals(unknownLabel, ignoreCase = true)
            ) {
                unknownLabel
            } else {
                rawHeldName
            }

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                shape = MaterialTheme.shapes.medium
            ) {
                @OptIn(ExperimentalLayoutApi::class)
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                ) {
                    val fontScale = LocalDensity.current.fontScale
                    val stackHeldActions = maxWidth < 360.dp || fontScale >= 1.25f

                    val heldInfoContent: @Composable (Modifier) -> Unit = { infoMod ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = infoMod
                        ) {
                            Icon(
                                imageVector = Icons.Default.Pause,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "${stringResource(R.string.on_hold_prefix)} $heldName",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 2
                                )
                                if (heldName != heldNumber && heldNumber.isNotEmpty()) {
                                    Text(
                                        text = LocaleHelper.formatLtrIsolate(heldNumber),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    val heldButtonsContent: @Composable () -> Unit = {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Button(
                                onClick = {
                                    if (heldCall != null) {
                                        CallManager.swapCalls(heldCall)
                                    } else {
                                        onSimulatedSwap?.invoke()
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 48.dp).testTag("incall_swap_btn"),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                    contentColor = MaterialTheme.colorScheme.onSecondary
                                ),
                                shape = AppShapes.Button
                            ) {
                                Text(
                                    text = stringResource(R.string.btn_swap),
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 2
                                )
                            }
                            if (onMerge != null) {
                                Button(
                                    onClick = onMerge,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    shape = AppShapes.Button
                                ) {
                                    Text(
                                        text = stringResource(R.string.btn_add_merge),
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 2
                                    )
                                }
                            }
                        }
                    }

                    if (stackHeldActions) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            heldInfoContent(Modifier.fillMaxWidth())
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.CenterEnd
                            ) {
                                heldButtonsContent()
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            heldInfoContent(Modifier.weight(1f).padding(end = 8.dp))
                            heldButtonsContent()
                        }
                    }
                }
            }
        }
    }
}

internal fun isHiddenOrUnknownCallerNumber(number: String, unknownLabel: String = ""): Boolean {
    val trimmed = number.trim()
    if (trimmed.isEmpty()) return true
    if (unknownLabel.isNotBlank() && trimmed.equals(unknownLabel, ignoreCase = true)) return true
    return trimmed == "-1" ||
        trimmed == "-2" ||
        trimmed == "-3" ||
        trimmed.equals("p", ignoreCase = true) ||
        trimmed == "0" ||
        trimmed.equals("unknown", ignoreCase = true) ||
        trimmed.equals("private", ignoreCase = true) ||
        trimmed.equals("private number", ignoreCase = true) ||
        trimmed.equals("restricted", ignoreCase = true) ||
        trimmed.equals("anonymous", ignoreCase = true)
}

internal fun shouldShowCallerIdentityBadge(
    contactNumber: String,
    unknownLabel: String,
    isConference: Boolean,
    participantsSize: Int,
    callState: Int,
    numberPresentation: Int? = null,
    isEmergency: Boolean = false
): Boolean {
    if (isConference || participantsSize > 1) return false
    if (callState == Call.STATE_DISCONNECTED || callState == Call.STATE_DISCONNECTING) return false
    if (isEmergency) return false
    if (numberPresentation == TelecomManager.PRESENTATION_RESTRICTED ||
        numberPresentation == TelecomManager.PRESENTATION_UNKNOWN ||
        numberPresentation == TelecomManager.PRESENTATION_PAYPHONE
    ) {
        return false
    }
    return !isHiddenOrUnknownCallerNumber(contactNumber, unknownLabel)
}

@Composable
internal fun CallerIdentityBadge(
    source: CallerIdentitySource,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    AnimatedContent(
        targetState = source,
        transitionSpec = {
            MotionTokens.callStatusEnter().togetherWith(MotionTokens.callStatusExit())
        },
        label = "incall_caller_identity_badge",
        modifier = modifier
    ) { target ->
        val (icon, labelRes, containerColor, borderColor, contentColor) = when (target) {
            CallerIdentitySource.SAVED_CONTACT -> IdentityBadgeStyle(
                icon = Icons.Default.Person,
                labelRes = R.string.caller_source_contact,
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
            CallerIdentitySource.CARRIER_ID -> IdentityBadgeStyle(
                icon = Icons.Default.CellTower,
                labelRes = R.string.caller_source_carrier_id,
                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f),
                borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f),
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
            )
            CallerIdentitySource.UNKNOWN_UNSAVED -> IdentityBadgeStyle(
                icon = Icons.Default.PersonOutline,
                labelRes = R.string.caller_source_not_in_contacts,
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        val label = stringResource(labelRes)
        Surface(
            shape = AppShapes.Chip,
            color = containerColor,
            border = BorderStroke(0.5.dp, borderColor),
            modifier = Modifier
                .padding(horizontal = if (compact) 0.dp else 4.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = label
                }
                .testTag("incall_caller_identity_badge")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(
                    horizontal = if (compact) 7.dp else 9.dp,
                    vertical = if (compact) 2.dp else 3.dp
                )
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private data class IdentityBadgeStyle(
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val labelRes: Int,
    val containerColor: Color,
    val borderColor: Color,
    val contentColor: Color
)