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

package io.github.securephoneapps.securedialer.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Quickreply
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel

@Composable
fun SpeedDialAndQuickResponsesSettings(
    viewModel: DialerViewModel,
    cardBgColor: Color,
    highlightedTitle: String? = null
) {
    val scrollState = rememberScrollState()
    val speedDialEntities by viewModel.speedDialFlow.collectAsStateWithLifecycle()
    val quickResponsesEntities by viewModel.quickResponsesFlow.collectAsStateWithLifecycle()

    val speedDialCategoryKey = stringResource(R.string.search_item_speed_dial_quick_reply)
    val speedDialSearchKey = stringResource(R.string.search_item_speed_dial_shortcuts)
    val speedDialTitle = stringResource(R.string.settings_speed_dial)
    val quickReplySearchKey = stringResource(R.string.search_item_quick_decline_replies)
    val quickReplyTitle = stringResource(R.string.settings_quick_responses)
    val isSpeedDialSearchMatch = isMatchTitle(speedDialSearchKey, highlightedTitle)
    val isQuickReplySearchMatch = isMatchTitle(quickReplySearchKey, highlightedTitle)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Expandable Speed Dial
        HighlightableCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            cardBgColor = cardBgColor,
            isHighlighted = isSpeedDialSearchMatch ||
                    isMatchTitle(speedDialCategoryKey, highlightedTitle) ||
                    isMatchTitle(speedDialTitle, highlightedTitle),
            shape = MaterialTheme.shapes.medium
        ) {
            ExpandableSettingsCard(
                title = speedDialTitle,
                subtitle = stringResource(R.string.settings_speed_dial_sub),
                icon = Icons.Default.TouchApp,
                iconBgColor = MaterialTheme.colorScheme.primaryContainer,
                iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                cardBgColor = Color.Transparent,
                badgeText = if (speedDialEntities.isNotEmpty()) "${speedDialEntities.size}" else null,
                initiallyExpanded = isSpeedDialSearchMatch
            ) {
                SpeedDialSettings(viewModel = viewModel, cardBgColor = cardBgColor)
            }
        }

        // Expandable Quick Responses
        HighlightableCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            cardBgColor = cardBgColor,
            isHighlighted = isQuickReplySearchMatch ||
                    isMatchTitle(quickReplyTitle, highlightedTitle),
            shape = MaterialTheme.shapes.medium
        ) {
            ExpandableSettingsCard(
                title = quickReplyTitle,
                subtitle = stringResource(R.string.quick_decline_messages),
                icon = Icons.Default.Quickreply,
                iconBgColor = MaterialTheme.colorScheme.secondaryContainer,
                iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                cardBgColor = Color.Transparent,
                badgeText = if (quickResponsesEntities.isNotEmpty()) "${quickResponsesEntities.size}" else null,
                initiallyExpanded = isQuickReplySearchMatch
            ) {
                QuickResponsesSettings(viewModel = viewModel, cardBgColor = cardBgColor)
            }
        }
    }
}