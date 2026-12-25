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

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.ui.icons.AppIcons
import io.github.securephoneapps.securedialer.ui.icons.AppTelephonyIcons
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.LocalAdaptiveLayout

@Composable
fun InCallControlGrid(
    isInCallDialpadOpen: Boolean,
    onToggleDialpad: () -> Unit,
    isMuted: Boolean,
    onToggleMute: () -> Unit,
    isSpeakerOn: Boolean,
    onToggleSpeaker: () -> Unit,
    isOnHold: Boolean,
    onToggleHold: () -> Unit,
    isBluetoothOn: Boolean,
    onToggleBluetooth: () -> Unit,
    isAddCallDialogOpen: Boolean,
    onOpenAddCallDialog: () -> Unit,
    canMerge: Boolean = false,
    onMergeCalls: (() -> Unit)? = null,
    callNotesEnabled: Boolean = true,
    isNoteDialogOpen: Boolean,
    onOpenNoteDialog: () -> Unit,
    onLongClickBluetooth: (() -> Unit)? = null,
    bluetoothLabel: String? = null,
    hasMultipleBluetoothDevices: Boolean = false
) {
    val adaptive = LocalAdaptiveLayout.current
    val btnShape = AppShapes.Keypad
    val buttonHeight = adaptive.inCallControlButtonHeight
    val horizontalPad = if (adaptive.isVeryNarrowWidth) 4.dp else 24.dp
    val gridSpacing = if (adaptive.isVeryNarrowWidth || adaptive.isTightVerticalSpace) 8.dp else 12.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPad, vertical = if (adaptive.isTightVerticalSpace) 4.dp else 8.dp),
        verticalArrangement = Arrangement.spacedBy(gridSpacing)
    ) {
        // Row 1: Keypad, Mute, Speaker
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(gridSpacing),
            verticalAlignment = Alignment.CenterVertically
        ) {
            InCallButton(
                icon = AppIcons.Dialpad,
                label = stringResource(R.string.keypad),
                isActive = isInCallDialpadOpen,
                onClick = onToggleDialpad,
                shape = btnShape,
                modifier = Modifier.weight(1f).height(buttonHeight)
            )
            InCallButton(
                icon = if (isMuted) AppTelephonyIcons.MicOff else AppTelephonyIcons.Mic,
                label = stringResource(R.string.mute),
                isActive = isMuted,
                onClick = onToggleMute,
                shape = btnShape,
                modifier = Modifier.weight(1f).height(buttonHeight)
            )
            InCallButton(
                icon = AppTelephonyIcons.VolumeUp,
                label = stringResource(R.string.speaker),
                isActive = isSpeakerOn,
                onClick = onToggleSpeaker,
                shape = btnShape,
                modifier = Modifier.weight(1f).height(buttonHeight)
            )
        }

        // Row 2: Hold, Bluetooth, Add Call
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(gridSpacing),
            verticalAlignment = Alignment.CenterVertically
        ) {
            InCallButton(
                icon = AppTelephonyIcons.Pause,
                label = stringResource(R.string.hold),
                isActive = isOnHold,
                onClick = onToggleHold,
                shape = btnShape,
                modifier = Modifier.weight(1f).height(buttonHeight)
            )
            InCallButton(
                icon = AppTelephonyIcons.Bluetooth,
                label = bluetoothLabel?.takeIf { it.isNotBlank() } ?: stringResource(R.string.bluetooth),
                isActive = isBluetoothOn,
                onClick = onToggleBluetooth,
                onLongClick = onLongClickBluetooth,
                trailingIcon = Icons.Default.ArrowDropDown,
                showBadgeDot = hasMultipleBluetoothDevices,
                shape = btnShape,
                modifier = Modifier.weight(1f).height(buttonHeight).testTag("incall_btn_bluetooth")
            )
            if (canMerge && onMergeCalls != null) {
                InCallButton(
                    icon = AppTelephonyIcons.CallMerge,
                    label = stringResource(R.string.btn_add_merge),
                    isActive = true,
                    onClick = onMergeCalls,
                    shape = btnShape,
                    modifier = Modifier.weight(1f).height(buttonHeight).testTag("incall_btn_merge")
                )
            } else {
                InCallButton(
                    icon = AppTelephonyIcons.GroupAdd,
                    label = stringResource(R.string.add_call),
                    isActive = isAddCallDialogOpen,
                    onClick = onOpenAddCallDialog,
                    shape = btnShape,
                    modifier = Modifier.weight(1f).height(buttonHeight).testTag("incall_btn_add_call")
                )
            }
        }

        // Row 3: Call Note (Centered in 3-slot grid when enabled)
        if (callNotesEnabled) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(gridSpacing),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(modifier = Modifier.weight(1f))
                InCallButton(
                    icon = AppTelephonyIcons.EditNote,
                    label = stringResource(R.string.call_note),
                    isActive = isNoteDialogOpen,
                    onClick = onOpenNoteDialog,
                    shape = btnShape,
                    modifier = Modifier.weight(1f).height(buttonHeight)
                )
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}