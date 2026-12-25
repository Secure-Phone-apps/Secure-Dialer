/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.securephoneapps.securedialer.ContactNameFormat
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.ui.theme.AmoledSurfaceElevated
import io.github.securephoneapps.securedialer.ui.theme.LocalAmoledMode
import io.github.securephoneapps.securedialer.ui.theme.MotionTokens
import io.github.securephoneapps.securedialer.ui.theme.SquircleShape
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun ContactListEntryWithHeader(
    contact: Contact,
    prevContact: Contact?,
    nameFormat: ContactNameFormat,
    viewModel: DialerViewModel,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onCallClick: (Contact) -> Unit,
    onToggleFavorite: (Contact) -> Unit,
    onEditContact: (Contact) -> Unit,
    onDeleteContact: (Contact) -> Unit,
    onToggleSelect: () -> Unit,
    onLongPress: () -> Unit,
    onMoveToPrivateVault: (Contact) -> Unit,
    onExportPrivateToSystem: (Contact) -> Unit
) {
    val currentDisplayName = io.github.securephoneapps.securedialer.formatContactName(contact.name, nameFormat).trim()
    val firstLetter = currentDisplayName.firstOrNull()?.uppercaseChar()?.toString() ?: "#"
    val prevDisplayName = if (prevContact != null) io.github.securephoneapps.securedialer.formatContactName(prevContact.name, nameFormat).trim() else ""
    val prevLetter = prevDisplayName.firstOrNull()?.uppercaseChar()?.toString() ?: ""

    if (firstLetter != prevLetter) {
        Text(
            text = firstLetter,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 10.dp, top = 8.dp, bottom = 2.dp)
        )
    }
    ContactRow(
        contact = contact,
        onCallClick = onCallClick,
        onToggleFavorite = onToggleFavorite,
        onEditContact = onEditContact,
        onDeleteContact = onDeleteContact,
        viewModel = viewModel,
        isSelectionMode = isSelectionMode,
        isSelected = isSelected,
        onToggleSelect = onToggleSelect,
        onLongPress = onLongPress,
        onMoveToPrivateVault = onMoveToPrivateVault,
        onExportPrivateToSystem = onExportPrivateToSystem
    )
}

@Composable
internal fun BoxScope.ContactsAlphabetScrollerRail(
    alphabet: List<Char>,
    letterToIndex: Map<Char, Int>,
    maxScrollTarget: Int,
    activeLetter: State<Char>,
    listState: LazyListState,
    isTightVerticalSpace: Boolean
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val hapticFeedback = LocalHapticFeedback.current
    val isAmoled = LocalAmoledMode.current
    val coroutineScope = rememberCoroutineScope()

    val verticalPaddingDp = if (isTightVerticalSpace) 8.dp else 28.dp
    var railHeightPx by remember { mutableIntStateOf(0) }
    var isDragging by remember { mutableStateOf(false) }
    var tapPreviewToken by remember { mutableIntStateOf(0) }
    var isTapPreviewActive by remember { mutableStateOf(false) }
    var scrubbedChar by remember { mutableStateOf<Char?>(null) }
    var scrubOffsetYFraction by remember { mutableFloatStateOf(0f) }
    var activeScrollJob by remember { mutableStateOf<Job?>(null) }

    fun fireScrollerDetent(style: RichHapticEngine.HapticStyle) {
        if (!RichHapticEngine.isHapticsEnabled(context)) return
        RichHapticEngine.performHaptic(context, style)
        if (style == RichHapticEngine.HapticStyle.KEY_TICK) {
            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    LaunchedEffect(tapPreviewToken) {
        if (tapPreviewToken > 0) {
            isTapPreviewActive = true
            delay(550L)
            if (!isDragging) {
                isTapPreviewActive = false
            }
        }
    }

    val isPreviewVisible = isDragging || isTapPreviewActive

    BoxWithConstraints(
        modifier = Modifier
            .align(Alignment.CenterEnd)
            .fillMaxHeight()
            .width(48.dp)
            .testTag("contacts_az_rail")
            .padding(vertical = verticalPaddingDp)
    ) {
        val maxRailSlots = (maxHeight.value / 16f).toInt().coerceAtLeast(8)
        val step = if (alphabet.size > maxRailSlots) ((alphabet.size + maxRailSlots - 1) / maxRailSlots) else 1
        val visibleAlphabet = remember(alphabet, step) {
            if (step <= 1) alphabet else alphabet.filterIndexed { i, _ -> i % step == 0 || i == alphabet.lastIndex }
        }
        var lastScrubbedChar by remember { mutableStateOf<Char?>(null) }
        var lastScrolledIndex by remember { mutableIntStateOf(-1) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { railHeightPx = it.height }
                .pointerInput(visibleAlphabet, letterToIndex, maxScrollTarget) {
                    detectTapGestures { offset ->
                        if (visibleAlphabet.isEmpty()) return@detectTapGestures
                        val fraction = if (size.height > 0) (offset.y / size.height).coerceIn(0f, 1f) else 0f
                        val index = (fraction * visibleAlphabet.size).toInt().coerceIn(0, visibleAlphabet.size - 1)
                        val char = visibleAlphabet[index]
                        scrubOffsetYFraction = fraction
                        scrubbedChar = char
                        tapPreviewToken += 1
                        letterToIndex[char]?.let { targetIndex ->
                            val safeIndex = targetIndex.coerceIn(0, maxScrollTarget.coerceAtLeast(0))
                            lastScrolledIndex = safeIndex
                            fireScrollerDetent(RichHapticEngine.HapticStyle.CLICK)
                            activeScrollJob?.cancel()
                            activeScrollJob = coroutineScope.launch {
                                listState.animateScrollToItem(safeIndex)
                            }
                        }
                    }
                }
                .pointerInput(visibleAlphabet, letterToIndex, maxScrollTarget) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            lastScrubbedChar = null
                            lastScrolledIndex = -1
                            isDragging = true
                            isTapPreviewActive = false
                            if (visibleAlphabet.isNotEmpty()) {
                                val fraction = if (size.height > 0) (offset.y / size.height).coerceIn(0f, 1f) else 0f
                                val index = (fraction * visibleAlphabet.size).toInt().coerceIn(0, visibleAlphabet.size - 1)
                                val char = visibleAlphabet[index]
                                scrubOffsetYFraction = fraction
                                scrubbedChar = char
                                lastScrubbedChar = char
                                letterToIndex[char]?.let { targetIndex ->
                                    val safeIndex = targetIndex.coerceIn(0, maxScrollTarget.coerceAtLeast(0))
                                    lastScrolledIndex = safeIndex
                                    fireScrollerDetent(RichHapticEngine.HapticStyle.KEY_TICK)
                                    activeScrollJob?.cancel()
                                    activeScrollJob = coroutineScope.launch {
                                        listState.scrollToItem(safeIndex)
                                    }
                                }
                            }
                        },
                        onDragEnd = {
                            lastScrubbedChar = null
                            lastScrolledIndex = -1
                            isDragging = false
                        },
                        onDragCancel = {
                            lastScrubbedChar = null
                            lastScrolledIndex = -1
                            isDragging = false
                        }
                    ) { change, _ ->
                        if (visibleAlphabet.isEmpty()) return@detectDragGestures
                        val fraction = if (size.height > 0) (change.position.y / size.height).coerceIn(0f, 1f) else 0f
                        scrubOffsetYFraction = fraction
                        val index = (fraction * visibleAlphabet.size).toInt().coerceIn(0, visibleAlphabet.size - 1)
                        val char = visibleAlphabet[index]
                        scrubbedChar = char
                        if (char != lastScrubbedChar) {
                            lastScrubbedChar = char
                            letterToIndex[char]?.let { targetIndex ->
                                val safeIndex = targetIndex.coerceIn(0, maxScrollTarget.coerceAtLeast(0))
                                if (safeIndex != lastScrolledIndex) {
                                    lastScrolledIndex = safeIndex
                                    fireScrollerDetent(RichHapticEngine.HapticStyle.KEY_TICK)
                                    activeScrollJob?.cancel()
                                    activeScrollJob = coroutineScope.launch {
                                        listState.scrollToItem(safeIndex)
                                    }
                                }
                            }
                        }
                    }
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            val highlightedChar = if (isPreviewVisible && scrubbedChar != null) scrubbedChar else activeLetter.value
            visibleAlphabet.forEach { char ->
                key(char) {
                    AlphabetLetterPill(
                        char = char,
                        isActive = (char == highlightedChar),
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }
        }
    }

    val bubbleSizeDp = if (isTightVerticalSpace) 48.dp else 56.dp
    val bubbleSizePx = with(density) { bubbleSizeDp.toPx() }
    val verticalPadPx = with(density) { verticalPaddingDp.toPx() }
    val minBubbleTopPx = verticalPadPx * 0.5f
    val maxBubbleTopPx = (verticalPadPx + railHeightPx - bubbleSizePx).coerceAtLeast(minBubbleTopPx)
    val rawBubbleTopPx = (verticalPadPx + scrubOffsetYFraction * railHeightPx.toFloat().coerceAtLeast(1f) - bubbleSizePx / 2f)
        .coerceIn(minBubbleTopPx, maxBubbleTopPx)
    val animatedBubbleTopPx by animateFloatAsState(
        targetValue = rawBubbleTopPx,
        animationSpec = MotionTokens.fastSnapSpring(),
        label = "contacts_fast_scroll_bubble_y"
    )

    AnimatedVisibility(
        visible = isPreviewVisible && scrubbedChar != null,
        enter = scaleIn(
            initialScale = 0.68f,
            animationSpec = MotionTokens.expressivePopSpring()
        ) + fadeIn(animationSpec = tween(MotionTokens.FADE_ENTER_MS)),
        exit = scaleOut(
            targetScale = 0.74f,
            animationSpec = MotionTokens.modalScaleSpring()
        ) + fadeOut(animationSpec = tween(MotionTokens.FADE_EXIT_MS)),
        modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(end = 58.dp)
            .graphicsLayer {
                translationY = if (isDragging) rawBubbleTopPx else animatedBubbleTopPx
            }
    ) {
        Surface(
            modifier = Modifier
                .size(bubbleSizeDp)
                .testTag("contacts_fast_scroll_preview"),
            shape = SquircleShape(18.dp),
            color = if (isAmoled) AmoledSurfaceElevated else MaterialTheme.colorScheme.primaryContainer,
            border = if (isAmoled) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)) else null,
            tonalElevation = if (isAmoled) 0.dp else 6.dp,
            shadowElevation = if (isAmoled) 0.dp else 6.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                AnimatedContent(
                    targetState = scrubbedChar ?: activeLetter.value,
                    transitionSpec = { MotionTokens.fastLetterSwapTransition() },
                    label = "contacts_fast_scroll_letter_swap"
                ) { letter ->
                    Text(
                        text = letter.toString(),
                        style = if (isTightVerticalSpace) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (isAmoled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
    }
}

@Composable
private fun AlphabetLetterPill(
    char: Char,
    isActive: Boolean,
    modifier: Modifier = Modifier
) {
    val pillColor = if (isActive) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    val letterTint = if (isActive) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
    }
    val letterScale = if (isActive) 1.16f else 1.0f

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .sizeIn(minWidth = 24.dp, minHeight = 16.dp, maxHeight = 22.dp)
            .graphicsLayer {
                scaleX = letterScale
                scaleY = letterScale
            }
            .clip(SquircleShape(16.dp))
            .background(color = pillColor)
    ) {
        Text(
            text = char.toString(),
            style = MaterialTheme.typography.labelSmall,
            fontSize = if (isActive) 10.5.sp else 9.sp,
            fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Medium,
            color = letterTint
        )
    }
}
