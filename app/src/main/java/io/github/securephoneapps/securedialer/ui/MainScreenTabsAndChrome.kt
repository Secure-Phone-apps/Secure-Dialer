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

import android.app.ActivityManager
import android.content.Context
import android.telecom.CallAudioState
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import io.github.securephoneapps.securedialer.CallManager
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.ui.components.ContactsTabContent
import io.github.securephoneapps.securedialer.ui.components.DialpadTabContent
import io.github.securephoneapps.securedialer.ui.components.MinimizedCallBanner
import io.github.securephoneapps.securedialer.ui.components.RecentsTabContent
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.BiometricReLockGuard
import kotlinx.coroutines.delay

@Composable
internal fun MainScreenProminentDisclosureDialog(
    onDismiss: () -> Unit,
    onContinue: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.permissions_dialog_title), fontWeight = FontWeight.Bold) },
        text = {
            Text(
                stringResource(R.string.permissions_dialog_desc),
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    BiometricReLockGuard.beginExternalFlow()
                    onContinue()
                },
                shape = AppShapes.Button
            ) {
                Text(stringResource(R.string.btn_continue))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = AppShapes.Button) {
                Text(stringResource(R.string.btn_not_now))
            }
        },
        shape = AppShapes.Dialog
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MainScreenTabContentPager(
    context: Context,
    viewModel: DialerViewModel,
    pagerState: PagerState,
    tabSlots: List<String>,
    currentSlotKey: String,
    currentPagerSlot: String,
    isRowSwipeEnabled: Boolean,
    hasCallLogPermission: Boolean,
    hasContactsPermission: Boolean,
    isLoadingPermissions: Boolean,
    dialpadInput: String,
    onPlayDtmf: (String) -> Unit,
    onRequestPermission: () -> Unit,
    onInitiateCall: (name: String, number: String, label: String, simChoice: String?) -> Unit,
    onAddContactClick: () -> Unit,
    onEditContact: (Contact) -> Unit,
    onMeaningfulContentReady: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        val currentSlot = tabSlots.getOrElse(pagerState.currentPage) { "RECENTS" }
        var isLowRamDevice by remember { mutableStateOf(false) }
        var precomposeAdjacentPages by remember { mutableStateOf(false) }
        LaunchedEffect(context) {
            withFrameNanos { }
            val lowRam = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true
                } catch (_: Exception) {
                    false
                }
            }
            isLowRamDevice = lowRam
            if (!lowRam) {
                // Let Recents settle completely before pre-composing adjacent tabs
                delay(250L)
                precomposeAdjacentPages = true
            }
        }
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = if (precomposeAdjacentPages && !isLowRamDevice) 1 else 0,
            userScrollEnabled = !isRowSwipeEnabled || currentSlot != "RECENTS"
        ) { page ->
            when (tabSlots.getOrElse(page) { "RECENTS" }) {
                "RECENTS" -> {
                    val callHistoryPaged = viewModel.callHistoryPaged.collectAsLazyPagingItems()
                    val allCallHistory by viewModel.allCallHistoryFlow.collectAsStateWithLifecycle()
                    RecentsTabContent(
                        viewModel = viewModel,
                        callRecords = allCallHistory,
                        callHistoryPaged = callHistoryPaged,
                        onCallClick = { onInitiateCall(it.name, it.number, it.label, null) },
                        onDeleteRecord = { id -> viewModel.deleteCallLog(id) },
                        hasPermission = hasCallLogPermission,
                        isLoading = isLoadingPermissions,
                        onRequestPermission = onRequestPermission,
                        isTabActive = (currentSlotKey == "RECENTS" && currentPagerSlot == "RECENTS"),
                        isInitialLoadComplete = viewModel.isCallLogInitialLoadComplete.value,
                        onMeaningfulContentReady = onMeaningfulContentReady
                    )
                }
                "CONTACTS" -> {
                    val contactsPaged = viewModel.contactsPaged.collectAsLazyPagingItems()
                    val favoriteContacts by viewModel.favoriteContacts.collectAsStateWithLifecycle()
                    val allContacts by viewModel.allContactsFlow.collectAsStateWithLifecycle()
                    ContactsTabContent(
                        viewModel = viewModel,
                        contactsPaged = contactsPaged,
                        favoriteContacts = favoriteContacts,
                        fallbackContacts = allContacts,
                        onCallClick = { onInitiateCall(it.name, it.number, it.label, null) },
                        onAddContactClick = onAddContactClick,
                        onToggleFavorite = { contact -> viewModel.toggleFavorite(contact, !contact.favorite) },
                        hasPermission = hasContactsPermission,
                        isLoading = isLoadingPermissions,
                        onRequestPermission = onRequestPermission,
                        onEditContact = onEditContact,
                        onDeleteContact = { contact ->
                            viewModel.deleteContact(contact) { deleted ->
                                Toast.makeText(
                                    context,
                                    context.resources.getQuantityString(R.plurals.toast_deleted_contacts, deleted, deleted),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        isTabActive = (currentSlotKey == "CONTACTS" && currentPagerSlot == "CONTACTS"),
                        onMeaningfulContentReady = onMeaningfulContentReady
                    )
                }
                "DIALPAD" -> {
                    val dialpadTonesEnabled by viewModel.dialpadTonesEnabled
                    val voicemailNumber by viewModel.voicemailNumber
                    val speedDialEntities by viewModel.speedDialFlow.collectAsStateWithLifecycle()
                    val speedDialMap = remember(speedDialEntities) { speedDialEntities.associate { it.key to it.number } }
                    val dialpadMatches by viewModel.dialpadMatches.collectAsStateWithLifecycle()

                    val unknownLabel = stringResource(R.string.unknown)
                    val speedDialLabel = stringResource(R.string.speed_dial)
                    val mobileLabel = stringResource(R.string.label_mobile)

                    val isDialpadTabActive = currentSlotKey == "DIALPAD" && currentPagerSlot == "DIALPAD"
                    LaunchedEffect(isDialpadTabActive) {
                        if (isDialpadTabActive) {
                            withFrameNanos { }
                            onMeaningfulContentReady("dialpad_ready")
                        }
                    }

                    DialpadTabContent(
                        inputValue = dialpadInput,
                        onValueChange = {
                            if (it.length > dialpadInput.length) {
                                if (dialpadTonesEnabled) onPlayDtmf(it.last().toString())
                            }
                            viewModel.onDialpadInputChange(it)
                        },
                        onCallClick = {
                            if (it.isNotEmpty()) {
                                onInitiateCall(unknownLabel, it, mobileLabel, null)
                                viewModel.onDialpadInputChange("")
                            }
                        },
                        onCallWithSim = { num, sim ->
                            if (num.isNotEmpty()) {
                                onInitiateCall(unknownLabel, num, mobileLabel, sim)
                                viewModel.onDialpadInputChange("")
                            }
                        },
                        onSpeedDialCall = { onInitiateCall(speedDialLabel, it, mobileLabel, null) },
                        voicemailNumber = voicemailNumber,
                        speedDialMap = speedDialMap,
                        dialpadMatches = dialpadMatches,
                        onCollapseClick = {},
                        viewModel = viewModel,
                        onPlayDtmf = onPlayDtmf
                    )
                }
            }
        }
    }
}

@Composable
internal fun MainScreenMinimizedCallBanner(
    viewModel: DialerViewModel,
    callingContactName: String,
    callingContactNumber: String,
    systemCallState: Int,
    systemAudioState: CallAudioState?,
    onExpand: () -> Unit,
    onHangUpClearActive: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDynamicIsland = viewModel.isDynamicIslandEnabled.value
    val speakerOnly = viewModel.isDynamicIslandSpeakerOnly.value
    val isSpeakerOn = systemAudioState?.route == CallAudioState.ROUTE_SPEAKER

    if (!isDynamicIsland || (speakerOnly && !isSpeakerOn)) {
        Box(modifier = modifier.widthIn(max = 640.dp)) {
            MinimizedCallBanner(
                contactName = callingContactName,
                contactNumber = callingContactNumber,
                callState = systemCallState,
                onExpand = onExpand,
                onHangUp = {
                    CallManager.disconnect()
                    if (CallManager.currentCall.value == null && CallManager.calls.value.isEmpty()) {
                        onHangUpClearActive()
                    }
                }
            )
        }
    }
}
