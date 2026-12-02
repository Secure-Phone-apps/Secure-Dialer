/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.AppShapes
import com.example.ui.theme.LocalAmoledMode
import com.example.ui.theme.LocalM3Expressive
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.getWhatsAppAccentColor
import com.example.ui.viewmodel.DialerViewModel
import com.example.util.RichHapticEngine
import com.example.util.WhatsAppHelper

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DialpadUnsavedNumberActions(
    inputValue: String,
    dialKeyColor: Color,
    tagPrefix: String,
    useFlowChips: Boolean,
    whatsAppIcon: ImageVector = Icons.Default.Chat,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    viewModel: DialerViewModel?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val chipShape = AppShapes.Chip

    val createChip: @Composable (Modifier) -> Unit = { chipModifier ->
        Surface(
            onClick = {
                if (viewModel?.vibrateOnClickEnabled?.value != false) {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                }
                viewModel?.openAddContactWithNumber(inputValue)
            },
            shape = chipShape,
            color = dialKeyColor,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = chipModifier
                .heightIn(min = 48.dp)
                .testTag("${tagPrefix}_create_contact_chip")
        ) {
            Row(
                modifier = Modifier.padding(
                    horizontal = if (useFlowChips) 10.dp else 8.dp,
                    vertical = 8.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.PersonAdd,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.dialpad_create_contact),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    val addExistingChip: @Composable (Modifier) -> Unit = { chipModifier ->
        Surface(
            onClick = {
                if (viewModel?.vibrateOnClickEnabled?.value != false) {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                }
                viewModel?.addToExistingPendingNumber?.value = inputValue
                viewModel?.isAddToExistingSheetVisible?.value = true
            },
            shape = chipShape,
            color = dialKeyColor,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = chipModifier
                .heightIn(min = 48.dp)
                .testTag("${tagPrefix}_add_to_existing_chip")
        ) {
            Row(
                modifier = Modifier.padding(
                    horizontal = if (useFlowChips) 10.dp else 8.dp,
                    vertical = 8.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.GroupAdd,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = stringResource(R.string.dialpad_add_to_existing),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    val whatsAppChip: @Composable () -> Unit = {
        Surface(
            onClick = {
                if (viewModel?.vibrateOnClickEnabled?.value != false) {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                }
                WhatsAppHelper.openWhatsAppChat(context, inputValue)
            },
            shape = chipShape,
            color = Color(0xFF25D366).copy(alpha = 0.18f),
            contentColor = getWhatsAppAccentColor(),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("${tagPrefix}_whatsapp_chip")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val whatsappLabel = stringResource(R.string.label_whatsapp)
                Icon(
                    imageVector = whatsAppIcon,
                    contentDescription = whatsappLabel,
                    modifier = Modifier.size(16.dp),
                    tint = getWhatsAppAccentColor()
                )
                Text(
                    text = whatsappLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    if (useFlowChips) {
        FlowRow(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            createChip(Modifier)
            addExistingChip(Modifier)
            whatsAppChip()
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            createChip(Modifier.weight(1f))
            addExistingChip(Modifier.weight(1f))
            whatsAppChip()
        }
    }
}

@Composable
internal fun DialpadClipboardDropdownMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    clipboardManager: ClipboardManager?,
    inputValue: String,
    viewModel: DialerViewModel?,
    onValueChange: (String) -> Unit
) {
    val context = LocalContext.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss
    ) {
        val hasClipboardText = clipboardManager?.hasPrimaryClip() == true
        if (hasClipboardText) {
            val clipText = clipboardManager?.primaryClip?.getItemAt(0)?.text?.toString() ?: ""
            val filteredDigits = clipText.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
            if (filteredDigits.isNotEmpty()) {
                DropdownMenuItem(
                    text = { Text("${stringResource(R.string.dialpad_paste)}: $filteredDigits") },
                    onClick = {
                        if (viewModel != null) viewModel.insertDialpadDigit(filteredDigits)
                        else onValueChange(filteredDigits)
                        onDismiss()
                    }
                )
            }
        }
        if (inputValue.isNotEmpty()) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.dialpad_copy)) },
                onClick = {
                    try {
                        val clip = ClipData.newPlainText("phone_number", inputValue)
                        clipboardManager?.setPrimaryClip(clip)
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                            Toast.makeText(context, context.getString(R.string.number_copied), Toast.LENGTH_SHORT).show()
                        }
                    } catch (_: Exception) {}
                    onDismiss()
                }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.dialpad_clear)) },
                onClick = {
                    if (viewModel != null) viewModel.clearDialpad()
                    else onValueChange("")
                    onDismiss()
                }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DialButton(
    key: Triple<String, String, Int>,
    inputValue: String,
    onValueChange: (String) -> Unit,
    onSpeedDialCall: (String) -> Unit,
    speedDialMap: Map<Int, String>,
    voicemailNumber: String,
    modifier: Modifier = Modifier,
    viewModel: DialerViewModel? = null,
    onPlayDtmf: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val fontScale = LocalDensity.current.fontScale
    val isExpressive = LocalM3Expressive.current
    val isAmoled = LocalAmoledMode.current

    // Keypad buttons are permanently locked to AppShapes.Keypad (SquircleShape)
    val buttonShape = AppShapes.Keypad

    val buttonColor = if (isAmoled) {
        Color(0xFF141414)
    } else if (isExpressive) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
    } else {
        MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp)
    }

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) MotionTokens.KEY_PRESS_SCALE else 1.0f,
        animationSpec = MotionTokens.tactileKeySpring(),
        label = "dial_button_scale"
    )

    Surface(
        modifier = modifier
            .heightIn(min = 52.dp)
            .scale(scale)
            .clip(buttonShape)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = ripple(),
                onClick = {
                    if (viewModel?.vibrateOnClickEnabled?.value != false) {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    }
                    if (viewModel?.dialpadTonesEnabled?.value != false) {
                        onPlayDtmf?.invoke(key.first)
                    }
                    if (viewModel != null) {
                        viewModel.insertDialpadDigit(key.first)
                    } else {
                        onValueChange(inputValue + key.first)
                    }
                },
                onLongClick = {
                    if (viewModel?.vibrateOnClickEnabled?.value != false) {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.HEAVY_CLICK)
                    }
                    if (key.first == "1") {
                        if (voicemailNumber.isNotBlank()) onSpeedDialCall(voicemailNumber)
                        else Toast.makeText(context, context.getString(R.string.voicemail_settings), Toast.LENGTH_SHORT).show()
                    } else if (key.first == "0") {
                        if (viewModel != null) viewModel.insertDialpadDigit("+")
                        else onValueChange(inputValue + "+")
                    } else if (key.third != -1) {
                        val speedNum = speedDialMap[key.third]
                        if (speedNum != null) onSpeedDialCall(speedNum)
                        else Toast.makeText(context, context.getString(R.string.speed_dial), Toast.LENGTH_SHORT).show()
                    }
                }
            )
            .testTag("dialpad_key_${key.first}"),
        shape = buttonShape,
        color = buttonColor,
        tonalElevation = if (isExpressive) 4.dp else 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = key.first,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontSize = if (fontScale >= 1.35f) 24.sp else 28.sp,
                    lineHeight = if (fontScale >= 1.35f) 26.sp else 32.sp
                ),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false
            )
            if (key.second.isNotEmpty()) {
                Text(
                    text = key.second,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = if (fontScale >= 1.35f) 9.5.sp else 11.sp,
                        lineHeight = 12.sp
                    ),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}
