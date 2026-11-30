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
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalTextInputService
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.ContactCache
import com.example.R
import com.example.model.*
import com.example.ui.theme.*
import com.example.ui.viewmodel.DialerViewModel
import com.example.util.RichHapticEngine
import com.example.util.T9HighlightHelper
import com.example.ui.theme.AppShapes

val DIALPAD_KEYS = listOf(
    Triple("1", "", 1),
    Triple("2", "ABC", 2),
    Triple("3", "DEF", 3),
    Triple("4", "GHI", 4),
    Triple("5", "JKL", 5),
    Triple("6", "MNO", 6),
    Triple("7", "PQRS", 7),
    Triple("8", "TUV", 8),
    Triple("9", "WXYZ", 9),
    Triple("*", "", -1),
    Triple("0", "+", 0),
    Triple("#", "", -1)
)

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun DialpadTabContent(
    inputValue: String,
    onValueChange: (String) -> Unit,
    onCallClick: (String) -> Unit,
    onSpeedDialCall: (String) -> Unit,
    voicemailNumber: String,
    speedDialMap: Map<Int, String>,
    dialpadMatches: List<DialpadMatch>,
    onCollapseClick: () -> Unit,
    viewModel: DialerViewModel? = null,
    onCallWithSim: ((String, String) -> Unit)? = null,
    onPlayDtmf: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val isExpressive = LocalM3Expressive.current
    val isAmoled = LocalAmoledMode.current

    val dialKeyColor = if (isAmoled) {
        Color(0xFF141414)
    } else if (isExpressive) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
    } else {
        MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp)
    }

    val keyShape = AppShapes.Keypad
    val chipShape = AppShapes.Chip

    val isUnsavedNumber = remember(inputValue) {
        if (inputValue.isBlank()) false
        else viewModel?.isNumberUnsaved(inputValue) ?: (ContactCache.getContact(inputValue) == null)
    }

    var expandedClipboardMenu by remember { mutableStateOf(false) }
    val clipboardManager = remember { context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager }
    val vmTfv = viewModel?.dialpadTextFieldValue?.value
    val currentTfv = if (vmTfv != null && vmTfv.text == inputValue) {
        vmTfv
    } else {
        TextFieldValue(inputValue, TextRange(inputValue.length))
    }
    val keyboardController = LocalSoftwareKeyboardController.current

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val fontScale = LocalDensity.current.fontScale
        val adaptive = remember(maxWidth, maxHeight, fontScale) {
            computeAdaptiveLayoutMetrics(maxWidth, maxHeight, fontScale)
        }
        val useScrollForKeypad = adaptive.useTwoPaneDialpad || maxHeight < 520.dp || fontScale >= 1.45f

        val t9MatchesSection: @Composable (Modifier) -> Unit = { sectionModifier ->
            if (inputValue.isNotEmpty()) {
                Box(
                    modifier = sectionModifier.padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    if (dialpadMatches.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.dialpad_no_matches),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(
                                4.dp,
                                if (adaptive.useTwoPaneDialpad) Alignment.Top else Alignment.Bottom
                            )
                        ) {
                        itemsIndexed(
                            items = dialpadMatches,
                            key = { index, match -> if (match.number.isNotBlank()) "${match.number}_$index" else "match_$index" },
                            contentType = { _, _ -> "dialpad_match" }
                        ) { _, match ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onCallClick(match.number) },
                                colors = CardDefaults.cardColors(containerColor = dialKeyColor),
                                shape = keyShape
                            ) {
                                ListItem(
                                    headlineContent = {
                                        val primaryColor = MaterialTheme.colorScheme.primary
                                        val onSurfaceColor = MaterialTheme.colorScheme.onSurface
                                        val highlightedName = remember(match.name, inputValue, primaryColor, onSurfaceColor) {
                                            T9HighlightHelper.highlightName(
                                                displayName = match.name,
                                                query = inputValue,
                                                highlightColor = primaryColor,
                                                defaultColor = onSurfaceColor,
                                                highlightFontWeight = FontWeight.SemiBold,
                                                defaultFontWeight = FontWeight.Medium
                                            )
                                        }
                                        Text(text = highlightedName, style = MaterialTheme.typography.bodyLarge)
                                    },
                                    supportingContent = {
                                        val primaryColor = MaterialTheme.colorScheme.primary
                                        val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        val highlightedNumber = remember(match.number, inputValue, primaryColor, onSurfaceVariantColor) {
                                            T9HighlightHelper.highlightNumber(
                                                number = match.number,
                                                query = inputValue,
                                                highlightColor = primaryColor,
                                                defaultColor = onSurfaceVariantColor,
                                                highlightFontWeight = FontWeight.SemiBold,
                                                defaultFontWeight = FontWeight.Normal
                                            )
                                        }
                                        val labelPrefix = localizeContactLabel(match.label)
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "$labelPrefix • ",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                text = highlightedNumber,
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    },
                                    leadingContent = {
                                        Surface(
                                            modifier = Modifier.size(40.dp),
                                            shape = AppShapes.Avatar,
                                            color = match.avatarBg.copy(alpha = 0.85f)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                if (match.photoUri.isNotEmpty()) {
                                                    AsyncImage(
                                                        model = ImageRequest.Builder(LocalContext.current)
                                                            .data(match.photoUri)
                                                            .size(128, 128)
                                                            .crossfade(false)
                                                            .build(),
                                                        contentDescription = match.name,
                                                        modifier = Modifier.fillMaxSize(),
                                                        contentScale = ContentScale.Crop
                                                    )
                                                } else {
                                                    val isSaved = match.name.isNotBlank() && match.name != match.number && match.name != "Unknown"
                                                    if (isSaved) {
                                                        Text(
                                                            text = match.avatarText.ifEmpty { getInitials(match.name) },
                                                            style = MaterialTheme.typography.titleSmall,
                                                            color = match.avatarTextColor,
                                                            fontWeight = FontWeight.SemiBold
                                                        )
                                                    } else {
                                                        Icon(
                                                            imageVector = Icons.Default.Person,
                                                            contentDescription = null,
                                                            tint = match.avatarTextColor,
                                                            modifier = Modifier.size(22.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    trailingContent = {
                                        SquircleIconButton(
                                            onClick = {
                                                if (viewModel?.vibrateOnClickEnabled?.value != false) {
                                                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                                                }
                                                onCallClick(match.number)
                                            }
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Call,
                                                contentDescription = stringResource(R.string.action_call),
                                                tint = getCallGreenColor(),
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    },
                                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                                )
                            }
                        }
                    }
                }
                }
            } else if (adaptive.useTwoPaneDialpad) {
                Box(
                    modifier = sectionModifier.padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyStateIllustration(
                        title = stringResource(R.string.tab_dialpad),
                        subtitle = stringResource(R.string.dialpad_enter_number)
                    )
                }
            } else {
                Spacer(modifier = sectionModifier)
            }
        }

        val dialpadKeypadControlsSection: @Composable (Modifier) -> Unit = { controlsModifier ->
            Column(
                modifier = if (useScrollForKeypad) controlsModifier.verticalScroll(rememberScrollState()) else controlsModifier,
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Action Chips for Unsaved Number (Minimum 48dp accessible height + multi-row wrap on compact screens)
                if (isUnsavedNumber && inputValue.isNotBlank()) {
                    val useFlowChips = adaptive.isVeryNarrowWidth || fontScale >= 1.3f
                    if (useFlowChips) {
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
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
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("dialpad_create_contact_chip")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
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
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("dialpad_add_to_existing_chip")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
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

                            Surface(
                                onClick = {
                                    if (viewModel?.vibrateOnClickEnabled?.value != false) {
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                                    }
                                    com.example.util.WhatsAppHelper.openWhatsAppChat(context, inputValue)
                                },
                                shape = chipShape,
                                color = Color(0xFF25D366).copy(alpha = 0.18f),
                                contentColor = getWhatsAppAccentColor(),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("dialpad_whatsapp_chip")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val whatsappLabel = stringResource(R.string.label_whatsapp)
                                    val whatsappColor = getWhatsAppAccentColor()
                                    Icon(
                                        imageVector = Icons.Default.Chat,
                                        contentDescription = whatsappLabel,
                                        modifier = Modifier.size(16.dp),
                                        tint = whatsappColor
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
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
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
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("dialpad_create_contact_chip")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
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
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("dialpad_add_to_existing_chip")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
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

                            Surface(
                                onClick = {
                                    if (viewModel?.vibrateOnClickEnabled?.value != false) {
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                                    }
                                    com.example.util.WhatsAppHelper.openWhatsAppChat(context, inputValue)
                                },
                                shape = chipShape,
                                color = Color(0xFF25D366).copy(alpha = 0.18f),
                                contentColor = getWhatsAppAccentColor(),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("dialpad_whatsapp_chip")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val whatsappLabel = stringResource(R.string.label_whatsapp)
                                    val whatsappColor = getWhatsAppAccentColor()
                                    Icon(
                                        imageVector = Icons.Default.Chat,
                                        contentDescription = whatsappLabel,
                                        modifier = Modifier.size(16.dp),
                                        tint = whatsappColor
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
                    }
                }

        val countryIso = remember(context) { com.example.util.PhoneFormatHelper.getCountryIso(context) }
        val phoneVisualTransformation = remember(countryIso) { com.example.util.PhoneFormatHelper.createVisualTransformation(countryIso) }

        // Dialed Number Container (Locked to AppShapes.Keypad Squircle geometry)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp, max = 96.dp)
                .padding(horizontal = 8.dp),
            shape = keyShape,
            color = Color.Transparent,
            border = BorderStroke(
                width = if (isAmoled) 1.5.dp else 2.dp,
                color = if (isAmoled) Color(0xFF242424) else dialKeyColor
            )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 64.dp)
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                        onLongClick = { expandedClipboardMenu = true }
                    ),
                contentAlignment = Alignment.Center
            ) {
            @Suppress("DEPRECATION")
            CompositionLocalProvider(
                LocalTextInputService provides null,
                LocalLayoutDirection provides LayoutDirection.Ltr
            ) {
                BasicTextField(
                    value = currentTfv,
                    onValueChange = { newTfv ->
                        if (viewModel != null) viewModel.onDialpadTextFieldValueChange(newTfv)
                        else onValueChange(newTfv.text)
                    },
                    visualTransformation = phoneVisualTransformation,
                    textStyle = if (currentTfv.text.isEmpty()) {
                        MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Normal,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                            textAlign = TextAlign.Center
                        )
                    } else {
                        MaterialTheme.typography.displaySmall.copy(
                            fontSize = when {
                                currentTfv.text.length > 16 -> 24.sp
                                currentTfv.text.length > 12 -> 28.sp
                                else -> 36.sp
                            },
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                    },
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { if (it.isFocused) keyboardController?.hide() }
                        .testTag("dialpad_number_field"),
                    decorationBox = { innerTextField ->
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            if (currentTfv.text.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.dialpad_enter_number),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Normal,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                                    textAlign = TextAlign.Center
                                )
                            }
                            innerTextField()
                        }
                    }
                )
            }

            DropdownMenu(
                expanded = expandedClipboardMenu,
                onDismissRequest = { expandedClipboardMenu = false }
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
                                expandedClipboardMenu = false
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
                            expandedClipboardMenu = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.dialpad_clear)) },
                        onClick = {
                            if (viewModel != null) viewModel.clearDialpad()
                            else onValueChange("")
                            expandedClipboardMenu = false
                        }
                    )
                }
            }
        }
    }

        // Keypad Grid (12 Keys)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (i in 0 until 4) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (j in 0 until 3) {
                        val index = i * 3 + j
                        val key = DIALPAD_KEYS[index]
                        DialButton(
                            key = key,
                            inputValue = inputValue,
                            onValueChange = onValueChange,
                            onSpeedDialCall = onSpeedDialCall,
                            speedDialMap = speedDialMap,
                            voicemailNumber = voicemailNumber,
                            modifier = Modifier
                                .weight(1f)
                                .height(adaptive.dialButtonHeight),
                            viewModel = viewModel,
                            onPlayDtmf = onPlayDtmf
                        )
                    }
                }
            }
        }

        // Action Row: Paste | Hero Centered Call Button | Backspace
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val hasClipboardText = clipboardManager?.hasPrimaryClip() == true
            val pasteInteractionSource = remember { MutableInteractionSource() }
            val isPastePressed by pasteInteractionSource.collectIsPressedAsState()
            val pasteScale by animateFloatAsState(
                targetValue = if (isPastePressed) MotionTokens.KEY_PRESS_SCALE else 1.0f,
                animationSpec = MotionTokens.tactileKeySpring(),
                label = "paste_button_scale"
            )

            // Paste Button
            Surface(
                onClick = {
                    if (viewModel?.vibrateOnClickEnabled?.value != false) {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                    }
                    try {
                        val clipText = clipboardManager?.primaryClip?.getItemAt(0)?.text?.toString() ?: ""
                        val filteredDigits = clipText.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
                        if (filteredDigits.isNotEmpty()) {
                            onValueChange(filteredDigits)
                        } else {
                            Toast.makeText(context, context.getString(R.string.dialpad_no_matches), Toast.LENGTH_SHORT).show()
                        }
                    } catch (_: Exception) {}
                },
                shape = keyShape,
                color = if (isAmoled) Color(0xFF161616) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
                contentColor = if (hasClipboardText) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                interactionSource = pasteInteractionSource,
                modifier = Modifier
                    .weight(1f)
                    .height(adaptive.dialActionHeight)
                    .scale(pasteScale)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.ContentPaste,
                        contentDescription = stringResource(R.string.dialpad_paste),
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            // Hero Call Button (Clean, balanced 1:1 squircle)
            val callInteractionSource = remember { MutableInteractionSource() }
            val isCallPressed by callInteractionSource.collectIsPressedAsState()
            val callScale by animateFloatAsState(
                targetValue = if (isCallPressed) MotionTokens.KEY_PRESS_SCALE else 1.0f,
                animationSpec = MotionTokens.tactileKeySpring(),
                label = "dialpad_tab_call_button_scale"
            )

            Surface(
                onClick = {
                    if (viewModel?.vibrateOnClickEnabled?.value != false) {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
                    }
                    if (inputValue.isEmpty()) {
                        val lastNumber = viewModel?.getLastOutgoingNumber() ?: ""
                        if (lastNumber.isNotBlank()) onValueChange(lastNumber)
                    } else {
                        viewModel?.saveLastOutgoingNumber(inputValue)
                        onCallClick(inputValue)
                    }
                },
                shape = keyShape,
                color = getCallGreenColor(),
                contentColor = getOnCallGreenColor(),
                interactionSource = callInteractionSource,
                modifier = Modifier
                    .weight(1f)
                    .height(adaptive.dialActionHeight)
                    .scale(callScale)
                    .testTag("dialpad_call_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Call,
                        contentDescription = stringResource(R.string.action_call),
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            // Backspace Button
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(adaptive.dialActionHeight),
                contentAlignment = Alignment.Center
            ) {
                if (inputValue.isNotEmpty()) {
                    val backspaceInteractionSource = remember { MutableInteractionSource() }
                    val isBackspacePressed by backspaceInteractionSource.collectIsPressedAsState()
                    val backspaceScale by animateFloatAsState(
                        targetValue = if (isBackspacePressed) MotionTokens.KEY_PRESS_SCALE else 1.0f,
                        animationSpec = MotionTokens.tactileKeySpring(),
                        label = "backspace_button_scale"
                    )

                    Surface(
                        shape = keyShape,
                        color = if (isAmoled) Color(0xFF161616) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
                        contentColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .fillMaxSize()
                            .scale(backspaceScale)
                            .clip(keyShape)
                            .combinedClickable(
                                interactionSource = backspaceInteractionSource,
                                indication = ripple(),
                                onClick = {
                                    if (viewModel?.vibrateOnClickEnabled?.value != false) {
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                    }
                                    if (viewModel != null) viewModel.backspaceDialpad()
                                    else onValueChange(inputValue.dropLast(1))
                                },
                                onLongClick = {
                                    if (viewModel?.vibrateOnClickEnabled?.value != false) {
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
                                    }
                                    if (viewModel != null) viewModel.clearDialpad()
                                    else onValueChange("")
                                }
                            )
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Backspace,
                                contentDescription = stringResource(R.string.dialpad_clear),
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
            }
        }
            }
        }

        if (adaptive.useTwoPaneDialpad) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                t9MatchesSection(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                dialpadKeypadControlsSection(
                    Modifier
                        .weight(1f)
                        .widthIn(max = 440.dp)
                        .fillMaxHeight()
                )
            }
        } else {
            val horizontalPad = if (adaptive.isVeryNarrowWidth) 8.dp else 16.dp
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.BottomCenter
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 480.dp)
                        .fillMaxSize()
                        .padding(horizontal = horizontalPad),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (inputValue.isNotEmpty() || !adaptive.isTightVerticalSpace) {
                        t9MatchesSection(
                            Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .heightIn(min = if (inputValue.isNotEmpty()) 56.dp else 0.dp)
                        )
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                    dialpadKeypadControlsSection(Modifier.fillMaxWidth())
                }
            }
        }
    }
}