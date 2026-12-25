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

package io.github.securephoneapps.securedialer.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.telecom.Call
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.core.content.ContextCompat
import io.github.securephoneapps.securedialer.CallManager
import io.github.securephoneapps.securedialer.CallerIdentitySource
import io.github.securephoneapps.securedialer.getContactNameFromNumberAsync
import io.github.securephoneapps.securedialer.getSavedCnapName
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@SuppressLint("InlinedApi")
internal fun buildOnboardingPermissionsList(sdkInt: Int = Build.VERSION.SDK_INT): Array<String> {
    val perms = mutableListOf(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.WRITE_CONTACTS,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.WRITE_CALL_LOG,
        Manifest.permission.CALL_PHONE,
        Manifest.permission.READ_PHONE_STATE
    )
    if (sdkInt >= Build.VERSION_CODES.S) {
        perms.add(Manifest.permission.BLUETOOTH_CONNECT)
    }
    if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
        perms.add(Manifest.permission.POST_NOTIFICATIONS)
    }
    return perms.toTypedArray()
}

@Composable
internal fun MainScreenLifecycleEffects(
    context: Context,
    viewModel: DialerViewModel,
    focusManager: FocusManager,
    keyboardController: SoftwareKeyboardController?,
    selectedTab: Int,
    isSettingsVisible: Boolean,
    onHideSettings: () -> Unit,
    isCallActive: Boolean,
    onSetCallActive: (Boolean) -> Unit,
    onResetCallMinimized: () -> Unit,
    systemActiveCall: Call?,
    systemCallState: Int,
    systemCallerNumber: String,
    systemCallerCnapName: String,
    onUpdateCallingContact: (name: String, number: String) -> Unit,
    onToneGeneratorChanged: (ToneGenerator?) -> Unit,
    onInitialPermissionsEvaluated: (
        contactsGranted: Boolean,
        callLogGranted: Boolean,
        notificationsGranted: Boolean
    ) -> Unit
) {
    LaunchedEffect(selectedTab) {
        focusManager.clearFocus()
        keyboardController?.hide()
    }

    LaunchedEffect(isSettingsVisible) {
        if (isSettingsVisible) {
            focusManager.clearFocus()
            keyboardController?.hide()
        }
    }

    LaunchedEffect(isCallActive, viewModel.isFakeCallActive.value) {
        if (isCallActive || viewModel.isFakeCallActive.value) {
            onHideSettings()
            focusManager.clearFocus()
            keyboardController?.hide()
        }
    }

    LaunchedEffect(isCallActive) {
        if (!isCallActive) {
            onResetCallMinimized()
        }
    }

    var activeToneGen by remember { mutableStateOf<ToneGenerator?>(null) }
    LaunchedEffect(Unit) {
        val created = withContext(Dispatchers.IO) {
            try {
                ToneGenerator(AudioManager.STREAM_DTMF, 80)
            } catch (_: Exception) {
                try {
                    ToneGenerator(AudioManager.STREAM_MUSIC, 80)
                } catch (_: Exception) {
                    null
                }
            }
        }
        activeToneGen = created
        onToneGeneratorChanged(created)
    }

    val toneGenRef = activeToneGen
    DisposableEffect(toneGenRef) {
        onDispose {
            try { toneGenRef?.release() } catch (_: Exception) {}
            onToneGeneratorChanged(null)
        }
    }

    LaunchedEffect(Unit) {
        val contactsGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        val callLogGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED
        val notificationsGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        onInitialPermissionsEvaluated(contactsGranted, callLogGranted, notificationsGranted)

        if (contactsGranted || callLogGranted) {
            viewModel.startDataSyncAndObservation()
        }
    }

    LaunchedEffect(systemActiveCall, systemCallState, systemCallerNumber, systemCallerCnapName, isCallActive) {
        if (systemActiveCall != null) {
            onSetCallActive(true)
            if (systemCallState == Call.STATE_RINGING) {
                onResetCallMinimized()
            }
            if (systemCallerNumber.isNotEmpty()) {
                val contactName = getContactNameFromNumberAsync(context, systemCallerNumber)
                val dbCnap = if (contactName.isNullOrBlank() && systemCallerCnapName.isEmpty()) {
                    getSavedCnapName(context, systemCallerNumber)
                } else null
                val resolvedSource = when {
                    !contactName.isNullOrBlank() -> CallerIdentitySource.SAVED_CONTACT
                    systemCallerCnapName.isNotEmpty() -> CallerIdentitySource.CARRIER_ID
                    !dbCnap.isNullOrBlank() -> CallerIdentitySource.CARRIER_ID
                    else -> CallerIdentitySource.UNKNOWN_UNSAVED
                }
                val resolvedName = when {
                    !contactName.isNullOrBlank() -> contactName
                    systemCallerCnapName.isNotEmpty() -> systemCallerCnapName
                    !dbCnap.isNullOrBlank() -> dbCnap
                    else -> systemCallerNumber
                }
                onUpdateCallingContact(resolvedName, systemCallerNumber)
                CallManager.setCallerName(resolvedName)
                CallManager.updateCallerIdentitySource(resolvedSource, allowDowngrade = false)
            }
        } else if (isCallActive) {
            if (CallManager.hasPendingOutgoingCancel()) {
                onSetCallActive(false)
                return@LaunchedEffect
            }
            if (CallManager.isInPreAttachPlacementWindow()) {
                // Telecom is attaching the outgoing call asynchronously; avoid closing UI prematurely
                // while still bounding wait if the OEM/system never attaches a Call object.
                val startWaitMs = System.currentTimeMillis()
                while (CallManager.currentCall.value == null &&
                    !CallManager.hasPendingOutgoingCancel() &&
                    (System.currentTimeMillis() - startWaitMs) < 3500L
                ) {
                    delay(120)
                }
                if (CallManager.currentCall.value == null) {
                    onSetCallActive(false)
                }
            } else {
                delay(100)
                onSetCallActive(false)
                // Auto-switch to Recents tab so the user immediately sees the latest completed call
                viewModel.selectTabBySlotKey("RECENTS")
                // Targeted call-log-only sync (skips full contacts scan) with single follow-up check
                viewModel.syncCallLogs(force = true)
                delay(750)
                viewModel.syncCallLogs(force = false)
            }
        }
    }
}
