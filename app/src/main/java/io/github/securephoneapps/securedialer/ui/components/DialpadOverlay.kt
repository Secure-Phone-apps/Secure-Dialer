/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.components

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.securephoneapps.securedialer.ContactCache
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.DialpadMatch
import io.github.securephoneapps.securedialer.ui.theme.AmoledDragHandle
import io.github.securephoneapps.securedialer.ui.theme.AmoledOutline
import io.github.securephoneapps.securedialer.ui.theme.AmoledOutlineVariant
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.LocalAmoledMode
import io.github.securephoneapps.securedialer.ui.theme.MotionTokens
import io.github.securephoneapps.securedialer.ui.theme.computeAdaptiveLayoutMetrics
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.PhoneFormatHelper
import io.github.securephoneapps.securedialer.util.RichHapticEngine

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun DialpadOverlay(
    inputValue: String,
    onValueChange: (String) -> Unit,
    onClose: () -> Unit,
    onCallClick: (String) -> Unit,
    onSpeedDialCall: (String) -> Unit,
    speedDialMap: Map<Int, String>,
    voicemailNumber: String,
    viewModel: DialerViewModel? = null,
    onCallWithSim: ((String, String) -> Unit)? = null,
    onPlayDtmf: ((String) -> Unit)? = null,
    dialpadMatches: List<DialpadMatch> = emptyList()
) {
    val context = LocalContext.current
    val isAmoled = LocalAmoledMode.current
    val dialKeyColor = rememberDialKeyContainerColor()
    val effectiveMatches = dialpadMatches.ifEmpty { viewModel?.dialpadMatches?.value ?: emptyList() }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 500.dp)
    ) {
        val fontScale = LocalDensity.current.fontScale
        val adaptive = remember(maxWidth, maxHeight, fontScale) {
            computeAdaptiveLayoutMetrics(maxWidth, maxHeight, fontScale)
        }
        val rowSpacing = when {
            adaptive.maxHeight < 420.dp -> 6.dp
            adaptive.isTightVerticalSpace -> 8.dp
            else -> 12.dp
        }
        val horizontalPadding = if (adaptive.isVeryNarrowWidth) 12.dp else 20.dp

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(AppShapes.BottomSheet),
            color = if (isAmoled) Color.Black else MaterialTheme.colorScheme.surface,
            border = if (isAmoled) BorderStroke(1.dp, AmoledOutlineVariant) else null,
            tonalElevation = if (isAmoled) 0.dp else 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(start = horizontalPadding, end = horizontalPadding, top = 0.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val collapseDescription = stringResource(R.string.desc_collapse)
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(width = 56.dp, height = 48.dp)
                        .clip(AppShapes.Chip)
                        .clickable(onClickLabel = collapseDescription) {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            onClose()
                        }
                        .semantics(mergeDescendants = true) {
                            contentDescription = collapseDescription
                            role = Role.Button
                        }
                        .testTag("dialpad_overlay_drag_handle"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(40.dp)
                            .height(4.dp)
                            .clip(AppShapes.Chip)
                            .background(if (isAmoled) AmoledDragHandle else MaterialTheme.colorScheme.outlineVariant)
                    )
                }

                AnimatedVisibility(
                    visible = inputValue.isNotEmpty() && effectiveMatches.isNotEmpty(),
                    enter = MotionTokens.expandVerticalEnter(),
                    exit = MotionTokens.shrinkVerticalExit()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = if (adaptive.isTightVerticalSpace) 112.dp else 160.dp)
                                .testTag("dialpad_overlay_t9_matches")
                        ) {
                            DialpadMatchesSection(
                                inputValue = inputValue,
                                dialpadMatches = effectiveMatches,
                                useTwoPaneDialpad = false,
                                dialKeyColor = dialKeyColor,
                                keyShape = AppShapes.Keypad,
                                onCallClick = onCallClick,
                                viewModel = viewModel,
                                fillHeight = false,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }

                val isUnsavedNumber = remember(inputValue) {
                    if (inputValue.isBlank()) false
                    else viewModel?.isNumberUnsaved(inputValue) ?: (ContactCache.getContact(inputValue) == null)
                }

                AnimatedVisibility(
                    visible = isUnsavedNumber && inputValue.isNotBlank(),
                    enter = MotionTokens.expandVerticalEnter(),
                    exit = MotionTokens.shrinkVerticalExit()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        DialpadUnsavedNumberActions(
                            inputValue = inputValue,
                            dialKeyColor = dialKeyColor,
                            tagPrefix = "overlay",
                            useFlowChips = adaptive.isVeryNarrowWidth || fontScale >= 1.3f,
                            whatsAppIcon = Icons.AutoMirrored.Filled.Chat,
                            horizontalPadding = 4.dp,
                            viewModel = viewModel
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }

                var expandedOverlayClipboardMenu by remember { mutableStateOf(false) }
                val overlayClipboardManager = remember { context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager }
                val vmTfv = viewModel?.dialpadTextFieldValue?.value
                val currentTfv = if (vmTfv != null && vmTfv.text == inputValue) {
                    vmTfv
                } else {
                    TextFieldValue(inputValue, TextRange(inputValue.length))
                }
                val countryIso = remember(context) { PhoneFormatHelper.getCountryIso(context) }
                val phoneVisualTransformation = remember(countryIso) { PhoneFormatHelper.createVisualTransformation(countryIso) }
                val numberContainerBorderColor by animateColorAsState(
                    targetValue = when {
                        inputValue.isNotEmpty() -> MaterialTheme.colorScheme.primary.copy(alpha = if (isAmoled) 0.55f else 0.45f)
                        isAmoled -> AmoledOutline
                        else -> dialKeyColor
                    },
                    animationSpec = MotionTokens.colorSpring(),
                    label = "dialpad_overlay_border_color"
                )

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(
                            min = if (adaptive.maxHeight < 420.dp) 52.dp else 60.dp,
                            max = 88.dp * fontScale.coerceAtLeast(1f)
                        ),
                    shape = AppShapes.Keypad,
                    color = Color.Transparent,
                    border = BorderStroke(
                        width = if (isAmoled) 1.5.dp else 2.dp,
                        color = numberContainerBorderColor
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = if (adaptive.maxHeight < 420.dp) 52.dp else 60.dp)
                            .combinedClickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {},
                                onLongClick = { expandedOverlayClipboardMenu = true }
                            )
                            .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp)
                            .testTag("dialpad_overlay_number_container"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            DialpadNumberTextField(
                                currentTfv = currentTfv,
                                visualTransformation = phoneVisualTransformation,
                                viewModel = viewModel,
                                onValueChange = onValueChange,
                                placeholderAlpha = 0.68f,
                                baseFontSize = 32.sp,
                                mediumFontSize = 26.sp,
                                longFontSize = 22.sp,
                                placeholderMaxLines = 2,
                                fieldTestTag = "dialpad_overlay_number_field"
                            )

                            DialpadClipboardDropdownMenu(
                                expanded = expandedOverlayClipboardMenu,
                                onDismiss = { expandedOverlayClipboardMenu = false },
                                clipboardManager = overlayClipboardManager,
                                inputValue = inputValue,
                                viewModel = viewModel,
                                onValueChange = onValueChange
                            )
                        }

                        AnimatedVisibility(
                            visible = inputValue.isNotEmpty(),
                            enter = scaleIn(
                                initialScale = 0.72f,
                                animationSpec = MotionTokens.tactileKeySpring()
                            ) + fadeIn(animationSpec = tween(MotionTokens.FADE_ENTER_MS)),
                            exit = scaleOut(
                                targetScale = 0.72f,
                                animationSpec = MotionTokens.modalScaleSpring()
                            ) + fadeOut(animationSpec = tween(MotionTokens.FADE_EXIT_MS))
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(AppShapes.Chip)
                                    .combinedClickable(
                                        onClick = {
                                            if (viewModel?.vibrateOnClickEnabled?.value != false) RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                            if (viewModel != null) viewModel.backspaceDialpad() else onValueChange(inputValue.dropLast(1))
                                        },
                                        onLongClick = {
                                            if (viewModel?.vibrateOnClickEnabled?.value != false) RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
                                            if (viewModel != null) viewModel.clearDialpad() else onValueChange("")
                                        }
                                    )
                                    .testTag("dialpad_overlay_backspace_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = stringResource(R.string.dialpad_clear), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Dialer Grid
                DialpadKeypadGrid(
                    inputValue = inputValue,
                    onValueChange = onValueChange,
                    onSpeedDialCall = onSpeedDialCall,
                    speedDialMap = speedDialMap,
                    voicemailNumber = voicemailNumber,
                    verticalSpacing = rowSpacing,
                    horizontalSpacing = rowSpacing,
                    buttonModifier = Modifier.heightIn(min = adaptive.overlayDialButtonHeight),
                    viewModel = viewModel,
                    onPlayDtmf = onPlayDtmf
                )

                Spacer(modifier = Modifier.height(if (adaptive.isTightVerticalSpace) 12.dp else 24.dp))

                DialpadOverlayCallBar(
                    inputValue = inputValue,
                    overlayCallButtonHeight = adaptive.overlayCallButtonHeight,
                    viewModel = viewModel,
                    onCallClick = onCallClick,
                    onCallWithSim = onCallWithSim
                )

                Spacer(modifier = Modifier.height(if (adaptive.isTightVerticalSpace) 8.dp else 16.dp))
            }
        }
    }
}