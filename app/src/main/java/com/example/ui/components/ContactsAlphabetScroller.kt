/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ContactNameFormat
import com.example.model.Contact
import com.example.ui.theme.SquircleShape
import com.example.ui.viewmodel.DialerViewModel
import com.example.util.RichHapticEngine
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
    val currentDisplayName = com.example.formatContactName(contact.name, nameFormat).trim()
    val firstLetter = currentDisplayName.firstOrNull()?.uppercaseChar()?.toString() ?: "#"
    val prevDisplayName = if (prevContact != null) com.example.formatContactName(prevContact.name, nameFormat).trim() else ""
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
    val coroutineScope = rememberCoroutineScope()

    BoxWithConstraints(
        modifier = Modifier
            .align(Alignment.CenterEnd)
            .fillMaxHeight()
            .width(48.dp)
            .testTag("contacts_az_rail")
            .padding(vertical = if (isTightVerticalSpace) 8.dp else 28.dp)
    ) {
        val maxRailSlots = (maxHeight.value / 16f).toInt().coerceAtLeast(8)
        val step = if (alphabet.size > maxRailSlots) ((alphabet.size + maxRailSlots - 1) / maxRailSlots) else 1
        val visibleAlphabet = remember(alphabet, step) {
            if (step <= 1) alphabet else alphabet.filterIndexed { i, _ -> i % step == 0 || i == alphabet.lastIndex }
        }
        var lastScrubbedChar by remember { mutableStateOf<Char?>(null) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(visibleAlphabet, letterToIndex, maxScrollTarget) {
                    detectTapGestures { offset ->
                        if (visibleAlphabet.isEmpty()) return@detectTapGestures
                        val index = (offset.y / size.height * visibleAlphabet.size).toInt().coerceIn(0, visibleAlphabet.size - 1)
                        val char = visibleAlphabet[index]
                        letterToIndex[char]?.let { targetIndex ->
                            val safeIndex = targetIndex.coerceIn(0, maxScrollTarget.coerceAtLeast(0))
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            coroutineScope.launch {
                                listState.animateScrollToItem(safeIndex)
                            }
                        }
                    }
                }
                .pointerInput(visibleAlphabet, letterToIndex, maxScrollTarget) {
                    detectDragGestures(
                        onDragStart = { lastScrubbedChar = null },
                        onDragEnd = { lastScrubbedChar = null },
                        onDragCancel = { lastScrubbedChar = null }
                    ) { change, _ ->
                        if (visibleAlphabet.isEmpty()) return@detectDragGestures
                        val index = (change.position.y / size.height * visibleAlphabet.size).toInt().coerceIn(0, visibleAlphabet.size - 1)
                        val char = visibleAlphabet[index]
                        if (char != lastScrubbedChar) {
                            lastScrubbedChar = char
                            letterToIndex[char]?.let { targetIndex ->
                                val safeIndex = targetIndex.coerceIn(0, maxScrollTarget.coerceAtLeast(0))
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                coroutineScope.launch {
                                    listState.scrollToItem(safeIndex)
                                }
                            }
                        }
                    }
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            visibleAlphabet.forEach { char ->
                val isActive = char == activeLetter.value
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .sizeIn(minWidth = 24.dp, minHeight = 16.dp, maxHeight = 22.dp)
                        .background(
                            color = if (isActive) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                            shape = SquircleShape(16.dp)
                        )
                ) {
                    Text(
                        text = char.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = if (isActive) 11.sp else 9.sp,
                        fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Medium,
                        color = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                    )
                }
            }
        }
    }
}
