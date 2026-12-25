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

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.CallManager
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.ui.theme.AmoledCardBorderSubtle
import io.github.securephoneapps.securedialer.ui.theme.AmoledOutline
import io.github.securephoneapps.securedialer.ui.theme.AmoledSurfaceContainerHigh
import io.github.securephoneapps.securedialer.ui.theme.AmoledSurfaceElevated
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.LocalAmoledMode
import io.github.securephoneapps.securedialer.util.RichHapticEngine

@Composable
fun InCallQuickDeclineSheet(
    contactNumber: String,
    quickResponses: List<String>,
    onClose: () -> Unit,
    onQuickDecline: (String) -> Unit
) {
    val context = LocalContext.current
    val isAmoled = LocalAmoledMode.current

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (isAmoled) AmoledSurfaceContainerHigh else MaterialTheme.colorScheme.surfaceColorAtElevation(4.dp),
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        border = if (isAmoled) BorderStroke(1.dp, AmoledOutline) else null,
        elevation = CardDefaults.cardElevation(defaultElevation = if (isAmoled) 0.dp else 4.dp)
    ) {
        Column(
            modifier = Modifier
                .padding(20.dp)
                .fillMaxWidth()
        ) {
            Text(
                text = stringResource(R.string.quick_responses),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 16.dp)
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(quickResponses, key = { it }) { resp ->
                    Card(
                        onClick = {
                            RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                            CallManager.rejectCallWithMessage(context, contactNumber, resp)
                            onQuickDecline(resp)
                        },
                        colors = CardDefaults.cardColors(
                            containerColor = if (isAmoled) AmoledSurfaceElevated else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        border = if (isAmoled) BorderStroke(1.dp, AmoledCardBorderSubtle) else null,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = resp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            TextButton(
                onClick = {
                    RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                    onClose()
                },
                modifier = Modifier.align(Alignment.End),
                shape = AppShapes.Button
            ) {
                Text(stringResource(R.string.btn_cancel))
            }
        }
    }
}