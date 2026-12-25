/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.components

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.CallManager
import io.github.securephoneapps.securedialer.ui.icons.AppIcons
import io.github.securephoneapps.securedialer.ui.icons.AppTelephonyIcons
import io.github.securephoneapps.securedialer.ui.theme.AmoledCardBorderSubtle
import io.github.securephoneapps.securedialer.ui.theme.AmoledDragHandle
import io.github.securephoneapps.securedialer.ui.theme.AmoledSurfaceContainerHigh
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.LocalAmoledMode
import io.github.securephoneapps.securedialer.ui.theme.LocalM3Expressive
import io.github.securephoneapps.securedialer.ui.theme.checkContrast
import io.github.securephoneapps.securedialer.ui.theme.compositeOver
import io.github.securephoneapps.securedialer.util.CallAudioRouteCoordinator
import io.github.securephoneapps.securedialer.util.DirectBootPrefs
import io.github.securephoneapps.securedialer.util.RichHapticEngine

data class AudioDeviceItem(
    val id: String,
    val name: String,
    val type: Int, // Route constant or endpoint type
    val isCurrent: Boolean,
    val isBluetooth: Boolean,
    val rawEndpoint: Any? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BluetoothDevicePickerSheet(
    isOpen: Boolean,
    onDismiss: () -> Unit
) {
    if (!isOpen) return

    val context = LocalContext.current
    val isExpressive = LocalM3Expressive.current
    val isAmoled = LocalAmoledMode.current

    val sheetShape = AppShapes.BottomSheet
    val cardShape = AppShapes.Card

    val audioState by CallManager.audioState.collectAsStateWithLifecycle()
    val availableEndpoints by CallManager.availableEndpoints.collectAsStateWithLifecycle()
    val currentCallEndpoint by CallManager.currentCallEndpoint.collectAsStateWithLifecycle()
    val currentRoute = audioState?.route ?: CallAudioState.ROUTE_EARPIECE
    val supportedMask = audioState?.supportedRouteMask ?: 0

    val prefs = remember(context) { DirectBootPrefs.getPrefs(context, "dialer_audio_prefs") }
    var preferredBluetoothId by remember {
        mutableStateOf(prefs.getString("preferred_bluetooth_id", "") ?: "")
    }

    val devices = remember(currentRoute, supportedMask, availableEndpoints, currentCallEndpoint, preferredBluetoothId) {
        val list = mutableListOf<AudioDeviceItem>()

        // 1. Earpiece
        if ((supportedMask and CallAudioState.ROUTE_EARPIECE) != 0 || supportedMask == 0) {
            list.add(
                AudioDeviceItem(
                    id = "earpiece",
                    name = context.getString(R.string.earpiece),
                    type = CallAudioState.ROUTE_EARPIECE,
                    isCurrent = currentRoute == CallAudioState.ROUTE_EARPIECE,
                    isBluetooth = false
                )
            )
        }

        // 2. Wired Headset
        if ((supportedMask and CallAudioState.ROUTE_WIRED_HEADSET) != 0) {
            list.add(
                AudioDeviceItem(
                    id = "wired_headset",
                    name = context.getString(R.string.wired_headset),
                    type = CallAudioState.ROUTE_WIRED_HEADSET,
                    isCurrent = currentRoute == CallAudioState.ROUTE_WIRED_HEADSET,
                    isBluetooth = false
                )
            )
        }

        // 3. Speaker
        if ((supportedMask and CallAudioState.ROUTE_SPEAKER) != 0 || supportedMask == 0) {
            list.add(
                AudioDeviceItem(
                    id = "speaker",
                    name = context.getString(R.string.speaker),
                    type = CallAudioState.ROUTE_SPEAKER,
                    isCurrent = currentRoute == CallAudioState.ROUTE_SPEAKER,
                    isBluetooth = false
                )
            )
        }

        // 4. Bluetooth endpoints (API 34+) or fallback bluetooth
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val btEndpoints = availableEndpoints.filterIsInstance<CallEndpoint>().filter { it.endpointType == CallEndpoint.TYPE_BLUETOOTH }
            val activeEndpoint = currentCallEndpoint as? CallEndpoint
            if (btEndpoints.isNotEmpty()) {
                for (ep in btEndpoints) {
                    val id = ep.identifier.toString()
                    val isCurr = if (activeEndpoint != null) {
                        activeEndpoint.identifier == ep.identifier
                    } else {
                        currentRoute == CallAudioState.ROUTE_BLUETOOTH && btEndpoints.size == 1
                    }
                    list.add(
                        AudioDeviceItem(
                            id = id,
                            name = ep.endpointName.toString().takeIf { !it.isBlank() } ?: context.getString(R.string.bluetooth),
                            type = CallAudioState.ROUTE_BLUETOOTH,
                            isCurrent = isCurr,
                            isBluetooth = true,
                            rawEndpoint = ep
                        )
                    )
                }
            } else if ((supportedMask and CallAudioState.ROUTE_BLUETOOTH) != 0) {
                list.add(
                    AudioDeviceItem(
                        id = "bluetooth_generic",
                        name = context.getString(R.string.bluetooth_audio),
                        type = CallAudioState.ROUTE_BLUETOOTH,
                        isCurrent = currentRoute == CallAudioState.ROUTE_BLUETOOTH,
                        isBluetooth = true
                    )
                )
            }
        } else {
            if ((supportedMask and CallAudioState.ROUTE_BLUETOOTH) != 0) {
                list.add(
                    AudioDeviceItem(
                        id = "bluetooth_legacy",
                        name = context.getString(R.string.bluetooth),
                        type = CallAudioState.ROUTE_BLUETOOTH,
                        isCurrent = currentRoute == CallAudioState.ROUTE_BLUETOOTH,
                        isBluetooth = true
                    )
                )
            }
        }

        list
    }

    val backgroundColor = if (isAmoled) Color.Black else MaterialTheme.colorScheme.surface
    val containerColor = if (isAmoled) AmoledSurfaceContainerHigh else MaterialTheme.colorScheme.surfaceColorAtElevation(2.dp)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = sheetShape,
        containerColor = backgroundColor,
        tonalElevation = if (isAmoled) 0.dp else BottomSheetDefaults.Elevation,
        dragHandle = {
            if (isAmoled) {
                Box(
                    modifier = Modifier
                        .padding(vertical = 12.dp)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(AppShapes.Chip)
                        .background(AmoledDragHandle)
                )
            } else {
                BottomSheetDefaults.DragHandle()
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 12.dp)
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = AppShapes.Small,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = AppTelephonyIcons.Bluetooth,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.select_audio_device),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.bluetooth_devices),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.desc_collapse),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(devices, key = { it.id }) { device ->
                    val isPreferred = device.isBluetooth && preferredBluetoothId == device.id
                    val itemBg = if (device.isCurrent) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                    } else {
                        containerColor
                    }
                    val resolvedBg = compositeOver(itemBg, backgroundColor)
                    val activeAccentInk = checkContrast(MaterialTheme.colorScheme.primary, resolvedBg)
                    val preferredSubInk = checkContrast(MaterialTheme.colorScheme.secondary, resolvedBg)

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(cardShape)
                            .testTag("audio_device_${device.id}")
                            .clickable {
                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                if (device.rawEndpoint != null) {
                                    CallManager.routeToEndpoint(device.rawEndpoint, device.type, isUserAction = true)
                                } else {
                                    CallManager.routeAudio(device.type, isUserAction = true)
                                }
                                onDismiss()
                            },
                        shape = cardShape,
                        color = itemBg,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = when {
                            device.isCurrent -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                            isAmoled -> BorderStroke(1.dp, AmoledCardBorderSubtle)
                            else -> null
                        }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = when {
                                        device.type == CallAudioState.ROUTE_SPEAKER -> AppTelephonyIcons.VolumeUp
                                        device.type == CallAudioState.ROUTE_WIRED_HEADSET -> AppTelephonyIcons.Headphones
                                        device.isBluetooth -> AppTelephonyIcons.BluetoothConnected
                                        else -> AppTelephonyIcons.PhoneInTalk
                                    },
                                    contentDescription = null,
                                    tint = if (device.isCurrent) activeAccentInk else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Column {
                                    Text(
                                        text = device.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (device.isCurrent) FontWeight.Bold else FontWeight.Medium,
                                        color = if (device.isCurrent) activeAccentInk else MaterialTheme.colorScheme.onSurface
                                    )
                                    if (isPreferred) {
                                        Text(
                                            text = stringResource(R.string.preferred_device),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = preferredSubInk
                                        )
                                    }
                                }
                            }

                            if (device.isBluetooth) {
                                IconButton(
                                    onClick = {
                                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
                                        preferredBluetoothId = if (isPreferred) "" else device.id
                                        prefs.edit { putString("preferred_bluetooth_id", preferredBluetoothId) }
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("audio_device_preferred_${device.id}")
                                ) {
                                    Icon(
                                        imageVector = if (isPreferred) Icons.Default.Star else AppIcons.StarBorder,
                                        contentDescription = stringResource(R.string.set_as_preferred),
                                        tint = if (isPreferred) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else if (device.isCurrent) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}
