/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import io.github.securephoneapps.securedialer.CallManager
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.PostCallData
import io.github.securephoneapps.securedialer.model.getAvatarShape
import io.github.securephoneapps.securedialer.model.getInitials
import io.github.securephoneapps.securedialer.ui.theme.AmoledOutline
import io.github.securephoneapps.securedialer.ui.theme.AmoledSurfaceContainerHigh
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.LocalAmoledMode
import io.github.securephoneapps.securedialer.ui.theme.LocalM3Expressive
import io.github.securephoneapps.securedialer.ui.theme.MotionTokens
import io.github.securephoneapps.securedialer.ui.theme.checkContrast
import io.github.securephoneapps.securedialer.ui.theme.compositeOver
import io.github.securephoneapps.securedialer.ui.theme.getCallGreenColor
import io.github.securephoneapps.securedialer.ui.theme.getOnCallGreenColor
import io.github.securephoneapps.securedialer.ui.theme.getWhatsAppAccentColor
import io.github.securephoneapps.securedialer.util.PhoneFormatHelper
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import io.github.securephoneapps.securedialer.util.WhatsAppHelper
import kotlinx.coroutines.delay

@Composable
fun PostCallSheet(
    data: PostCallData,
    dismissDurationSeconds: Int = 5,
    onDismiss: () -> Unit = { CallManager.dismissPostCallData() },
    onCallBack: (String, String) -> Unit,
    onSaveContact: (String) -> Unit
) {
    val context = LocalContext.current
    val isExpressive = LocalM3Expressive.current
    val isAmoled = LocalAmoledMode.current

    val isAutoDismissEnabled = dismissDurationSeconds > 0
    val dismissMillis = (dismissDurationSeconds * 1000L).coerceAtLeast(0L)

    // Auto-dismiss countdown timer (configurable seconds, or persistent if 0)
    var progressTarget by remember(dismissDurationSeconds, data) { mutableFloatStateOf(1f) }
    LaunchedEffect(data, dismissDurationSeconds) {
        if (isAutoDismissEnabled) {
            progressTarget = 0f
            delay(dismissMillis)
            onDismiss()
        }
    }

    val animatedProgress by animateFloatAsState(
        targetValue = if (isAutoDismissEnabled) progressTarget else 1f,
        animationSpec = tween(
            durationMillis = if (isAutoDismissEnabled) dismissMillis.toInt() else 0,
            easing = LinearEasing
        ),
        label = "post_call_progress"
    )

    val cardColor = when {
        isAmoled -> AmoledSurfaceContainerHigh
        isExpressive -> MaterialTheme.colorScheme.surfaceColorAtElevation(6.dp)
        else -> MaterialTheme.colorScheme.surfaceVariant
    }

    val countryIso = remember(context) { PhoneFormatHelper.getCountryIso(context) }
    val formattedNumber = remember(data.number, countryIso) {
        PhoneFormatHelper.formatDisplayNumber(data.number, countryIso)
    }

    val endedText = stringResource(R.string.call_status_ended)
    val durationText = if (data.durationSeconds <= 0L) {
        endedText
    } else {
        val mins = data.durationSeconds / 60
        val secs = data.durationSeconds % 60
        if (mins > 0) {
            stringResource(R.string.post_call_ended_min_sec, mins.toInt(), secs.toInt())
        } else {
            stringResource(R.string.post_call_ended_sec, secs.toInt())
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 520.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("post_call_card"),
        shape = AppShapes.Card,
        colors = CardDefaults.cardColors(containerColor = cardColor),
        border = if (isAmoled) BorderStroke(1.dp, AmoledOutline) else null,
        elevation = CardDefaults.cardElevation(defaultElevation = if (isAmoled) 0.dp else 8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 10.dp, start = 14.dp, end = 14.dp)
        ) {
            // Header with duration, timer progress, and dismiss button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(AppShapes.Avatar)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                    Text(
                        text = durationText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                SquircleIconButton(
                    onClick = {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        onDismiss()
                    },
                    modifier = Modifier.size(48.dp).testTag("post_call_close")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.close),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Caller Identity Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Squircle Avatar
                Surface(
                    modifier = Modifier.size(46.dp),
                    shape = AppShapes.Avatar,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    tonalElevation = 2.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (data.photoUri.isNotBlank()) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(data.photoUri)
                                    .crossfade(true)
                                    .build(),
                                contentDescription = data.name,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Text(
                                text = getInitials(data.name.ifBlank { data.number }),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                // Name and Formatted Number
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = data.name.ifBlank { formattedNumber },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = formattedNumber,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Action Chips: WhatsApp | Call Back | Message | Save
            val postCallFontScale = LocalDensity.current.fontScale
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val scrollChips = maxWidth < 360.dp || postCallFontScale >= 1.3f
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (scrollChips) Modifier.horizontalScroll(rememberScrollState()) else Modifier),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val resolvedCardBg = if (isAmoled) cardColor else compositeOver(cardColor, MaterialTheme.colorScheme.surface)
                    val chipModifier = if (scrollChips) Modifier else Modifier.weight(1f)
                    // 1. WhatsApp Action
                    val waChipBg = getWhatsAppAccentColor().copy(alpha = 0.20f)
                    val waChipFg = checkContrast(getWhatsAppAccentColor(), compositeOver(waChipBg, resolvedCardBg))
                    PostCallActionChip(
                        icon = Icons.AutoMirrored.Filled.Chat,
                        label = stringResource(R.string.whatsapp_standard),
                        containerColor = waChipBg,
                        contentColor = waChipFg,
                        modifier = chipModifier,
                        testTag = "post_call_whatsapp"
                    ) {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                        WhatsAppHelper.openWhatsAppChat(context, data.number)
                        onDismiss()
                    }

                    // 2. Call Back Action
                    val callChipBg = getCallGreenColor().copy(alpha = 0.22f)
                    val callChipFg = checkContrast(getCallGreenColor(), compositeOver(callChipBg, resolvedCardBg))
                    PostCallActionChip(
                        icon = Icons.Default.Call,
                        label = stringResource(R.string.btn_call_back),
                        containerColor = callChipBg,
                        contentColor = callChipFg,
                        modifier = chipModifier,
                        testTag = "post_call_callback"
                    ) {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                        onDismiss()
                        onCallBack(data.number, data.name)
                    }

                    // 3. Message / SMS Action
                    val smsChipBg = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                    val smsChipFg = checkContrast(MaterialTheme.colorScheme.onSecondaryContainer, compositeOver(smsChipBg, resolvedCardBg))
                    PostCallActionChip(
                        icon = Icons.AutoMirrored.Filled.Message,
                        label = stringResource(R.string.post_call_sms_chip),
                        containerColor = smsChipBg,
                        contentColor = smsChipFg,
                        modifier = chipModifier,
                        testTag = "post_call_sms"
                    ) {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        try {
                            val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", data.number, null)).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                            }
                            context.startActivity(intent)
                        } catch (_: Exception) {
                            Toast.makeText(context, context.getString(R.string.error_open_messages), Toast.LENGTH_SHORT).show()
                        }
                        onDismiss()
                    }

                    // 4. Save Contact Action (if unsaved)
                    if (data.isUnsaved) {
                        val saveChipBg = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f)
                        val saveChipFg = checkContrast(MaterialTheme.colorScheme.onTertiaryContainer, compositeOver(saveChipBg, resolvedCardBg))
                        PostCallActionChip(
                            icon = Icons.Default.PersonAdd,
                            label = stringResource(R.string.btn_save),
                            containerColor = saveChipBg,
                            contentColor = saveChipFg,
                            modifier = chipModifier,
                            testTag = "post_call_save"
                        ) {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            onDismiss()
                            onSaveContact(data.number)
                        }
                    }
                }
            }

            if (isAutoDismissEnabled) {
                Spacer(modifier = Modifier.height(8.dp))

                // Subdued Linear Progress Indicator showing auto-dismiss time
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .clip(AppShapes.Avatar),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                    trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f),
                )
            }
        }
    }
}

@Composable
private fun PostCallActionChip(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    testTag: String = "",
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) MotionTokens.ACTION_PRESS_SCALE else 1.0f,
        animationSpec = MotionTokens.tactileSurfaceSpring(),
        label = "post_call_chip_scale"
    )

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = AppShapes.Chip,
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier
            .heightIn(min = 48.dp)
            .scale(scale)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = contentColor
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
