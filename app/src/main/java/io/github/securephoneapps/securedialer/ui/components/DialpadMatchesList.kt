/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.DialpadMatch
import io.github.securephoneapps.securedialer.model.getInitials
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.getCallGreenColor
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import io.github.securephoneapps.securedialer.util.T9HighlightHelper

@Composable
internal fun DialpadMatchesSection(
    inputValue: String,
    dialpadMatches: List<DialpadMatch>,
    useTwoPaneDialpad: Boolean,
    dialKeyColor: Color,
    keyShape: Shape,
    onCallClick: (String) -> Unit,
    viewModel: DialerViewModel?,
    modifier: Modifier = Modifier,
    fillHeight: Boolean = true
) {
    val context = LocalContext.current

    if (inputValue.isNotEmpty()) {
        Box(
            modifier = modifier.padding(horizontal = 4.dp, vertical = 2.dp)
        ) {
            if (dialpadMatches.isEmpty()) {
                Box(
                    modifier = if (fillHeight) Modifier.fillMaxSize() else Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.dialpad_no_matches),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = if (fillHeight) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(
                        4.dp,
                        if (useTwoPaneDialpad || !fillHeight) Alignment.Top else Alignment.Bottom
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
                                .testTag("dialpad_match_card_${match.number}")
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
    } else if (useTwoPaneDialpad) {
        Box(
            modifier = modifier.padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            EmptyStateIllustration(
                title = stringResource(R.string.tab_dialpad),
                subtitle = stringResource(R.string.dialpad_enter_number)
            )
        }
    } else {
        Spacer(modifier = modifier)
    }
}
