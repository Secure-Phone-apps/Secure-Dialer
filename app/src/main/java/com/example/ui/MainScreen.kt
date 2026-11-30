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

package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import com.example.CallManager
import com.example.R
import com.example.getContactNameFromNumber
import com.example.getSavedCnapName
import com.example.ui.components.*
import com.example.ui.theme.LocalAdaptiveLayout
import com.example.ui.theme.computeAdaptiveLayoutMetrics
import com.example.ui.viewmodel.DialerViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.example.ui.theme.AppShapes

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

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun MainScreen(
    viewModel: DialerViewModel,
    onShowRestrictedSettings: () -> Unit,
    isDefaultDialer: Boolean
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val preferredSim by viewModel.preferredSim
    val blockedNumbersEntities by viewModel.blockedNumbersFlow.collectAsStateWithLifecycle()
    val blockedNumbers = remember(blockedNumbersEntities) { blockedNumbersEntities.map { it.number } }

    var selectedTab by viewModel.selectedTab
    val searchQuery by viewModel.searchQuery
    val isCallHistoryDetailsOpen by viewModel.isCallHistoryDetailsOpen
    var isDialpadVisible by viewModel.isDialpadVisible
    var dialpadInput by viewModel.dialpadInput
    var isSettingsVisible by viewModel.isSettingsVisible
    var isCallActive by viewModel.isCallActive
    var isCallMinimized by viewModel.isCallMinimized

    val postCallData by CallManager.postCallData.collectAsStateWithLifecycle()
    val ussdDialogData by com.example.util.UssdManager.ussdDialogData.collectAsStateWithLifecycle()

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
            isSettingsVisible = false
            focusManager.clearFocus()
            keyboardController?.hide()
        }
    }

    LaunchedEffect(isCallActive) {
        if (!isCallActive) {
            isCallMinimized = false
        }
    }

    var callingContactName by viewModel.callingContactName
    var callingContactNumber by viewModel.callingContactNumber
    var isAddContactDialogVisible by viewModel.isAddContactDialogVisible
    var oldContactToEdit by viewModel.oldContactToEdit
    var editContactName by viewModel.editContactName
    var editContactNumber by viewModel.editContactNumber
    var editContactLabel by viewModel.editContactLabel
    var isEditContactDialogVisible by viewModel.isEditContactDialogVisible

    var hasContactsPermission by viewModel.hasContactsPermission
    var hasCallLogPermission by viewModel.hasCallLogPermission
    var hasNotificationPermission by viewModel.hasNotificationPermission
    var isLoadingPermissions by viewModel.isLoadingPermissions
    var showProminentDisclosure by remember { mutableStateOf(false) }

    val systemActiveCall by CallManager.currentCall.collectAsStateWithLifecycle()
    val systemCallState by CallManager.callState.collectAsStateWithLifecycle()
    val systemAudioState by CallManager.audioState.collectAsStateWithLifecycle()
    val systemCallerNumber by CallManager.callerNumber.collectAsStateWithLifecycle()
    val systemCallerCnapName by CallManager.callerCnapName.collectAsStateWithLifecycle()
    val isInCallUiVisible by CallManager.isInCallUiVisible.collectAsStateWithLifecycle()

    var toneGenerator by remember { mutableStateOf<ToneGenerator?>(null) }
    DisposableEffect(Unit) {
        try {
            toneGenerator = ToneGenerator(AudioManager.STREAM_DTMF, 80)
        } catch (_: Exception) {
            try {
                toneGenerator = ToneGenerator(AudioManager.STREAM_MUSIC, 80)
            } catch (_: Exception) {}
        }
        onDispose {
            try { toneGenerator?.release() } catch (_: Exception) {}
            toneGenerator = null
        }
    }

    fun playDtmf(key: String) = playMainDialpadDtmf(toneGenerator, key)

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val contactsGranted = permissions[Manifest.permission.READ_CONTACTS] ?: false
        val callLogGranted = permissions[Manifest.permission.READ_CALL_LOG] ?: false
        hasContactsPermission = contactsGranted
        hasCallLogPermission = callLogGranted
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasNotificationPermission = permissions[Manifest.permission.POST_NOTIFICATIONS] ?: false
        }
        isLoadingPermissions = false
        if (contactsGranted || callLogGranted) {
            viewModel.startDataSyncAndObservation()
        }
    }

    LaunchedEffect(Unit) {
        val contactsGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        val callLogGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED

        hasContactsPermission = contactsGranted
        hasCallLogPermission = callLogGranted
        hasNotificationPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        isLoadingPermissions = false

        if (contactsGranted || callLogGranted) {
            viewModel.startDataSyncAndObservation()
        }

        if (!contactsGranted || !callLogGranted) {
            showProminentDisclosure = true
        }
    }

    LaunchedEffect(systemActiveCall, systemCallState, systemCallerNumber, systemCallerCnapName, isCallActive) {
        if (systemActiveCall != null) {
            isCallActive = true
            if (systemCallState == android.telecom.Call.STATE_RINGING) {
                isCallMinimized = false
            }
            if (systemCallerNumber.isNotEmpty()) {
                callingContactNumber = systemCallerNumber
                val contactName = getContactNameFromNumber(context, systemCallerNumber)
                if (contactName != null) {
                    callingContactName = contactName
                } else if (systemCallerCnapName.isNotEmpty()) {
                    callingContactName = systemCallerCnapName
                } else {
                    val savedCnap = getSavedCnapName(context, systemCallerNumber)
                    callingContactName = savedCnap ?: systemCallerNumber
                }
                CallManager.setCallerName(callingContactName)
            }
        } else if (isCallActive) {
            if (CallManager.hasPendingOutgoingCancel()) {
                isCallActive = false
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
                    isCallActive = false
                }
            } else {
                delay(400)
                isCallActive = false
                // Auto-switch to Recents tab so the user immediately sees the latest completed call
                viewModel.selectTabBySlotKey("RECENTS")
                // Staggered sync to guarantee newly written OS baseband call log entry is captured
                viewModel.syncData(force = true)
                delay(500)
                viewModel.syncData(force = true)
                delay(1200)
                viewModel.syncData(force = true)
            }
        }
    }

    var showSimSelectDialog by remember { mutableStateOf(false) }
    var pendingCallNumber by remember { mutableStateOf("") }
    var pendingCallName by remember { mutableStateOf("") }

    fun initiateCall(name: String, number: String, label: String = "Mobile", simChoice: String? = null) {
        initiateMainScreenCall(
            context = context,
            coroutineScope = coroutineScope,
            focusManager = focusManager,
            keyboardController = keyboardController,
            name = name,
            number = number,
            preferredSim = preferredSim,
            simChoice = simChoice,
            blockedNumbers = blockedNumbers,
            onHideDialpad = { isDialpadVisible = false },
            onShowSimSelect = { resolvedName, num ->
                pendingCallName = resolvedName
                pendingCallNumber = num
                showSimSelectDialog = true
            },
            onUpdatePendingCallName = { pendingCallName = it },
            onActivateCallUi = { resolvedName, num ->
                callingContactName = resolvedName
                callingContactNumber = num
                isCallActive = true
            },
            onUpdateActiveCallName = { callingContactName = it }
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { paddingValues ->
        val tabSlotLeft by viewModel.tabSlotLeft
        val tabSlotMiddle by viewModel.tabSlotMiddle
        val tabSlotRight by viewModel.tabSlotRight
        val tabSlots = remember(tabSlotLeft, tabSlotMiddle, tabSlotRight) {
            listOf(tabSlotLeft, tabSlotMiddle, tabSlotRight)
        }
        val currentSlotKey = tabSlots.getOrElse(selectedTab) { "RECENTS" }

        LaunchedEffect(currentSlotKey) {
            if (currentSlotKey == "RECENTS") {
                com.example.util.MissedCallNotificationReceiver.clearMissedCallNotifications(context)
            }
        }

        val defaultTabIndex = remember(tabSlots, viewModel.defaultStartupTabKey.value) {
            tabSlots.indexOf(viewModel.defaultStartupTabKey.value).coerceAtLeast(0)
        }

        val hasActiveChildBackHandler = isSettingsVisible || (currentSlotKey == "RECENTS" && isCallHistoryDetailsOpen)
        BackHandler(
            enabled = !hasActiveChildBackHandler &&
                (isDialpadVisible || searchQuery.isNotEmpty() || selectedTab != defaultTabIndex || showProminentDisclosure)
        ) {
            when {
                showProminentDisclosure -> showProminentDisclosure = false
                isDialpadVisible -> isDialpadVisible = false
                searchQuery.isNotEmpty() -> viewModel.searchQuery.value = ""
                selectedTab != defaultTabIndex -> selectedTab = defaultTabIndex
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .consumeWindowInsets(paddingValues)
        ) {
            val density = LocalDensity.current
            val fontScale = density.fontScale
            val isKeyboardOpen = WindowInsets.ime.getBottom(density) > 0
            val adaptiveMetrics = remember(maxWidth, maxHeight, fontScale) {
                computeAdaptiveLayoutMetrics(
                    maxWidth = maxWidth,
                    maxHeight = maxHeight,
                    fontScale = fontScale
                )
            }
            CompositionLocalProvider(LocalAdaptiveLayout provides adaptiveMetrics) {
                Box(modifier = Modifier.fillMaxSize()) {
            if (showProminentDisclosure) {
                AlertDialog(
                    onDismissRequest = { showProminentDisclosure = false },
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
                                showProminentDisclosure = false
                                com.example.util.BiometricReLockGuard.beginExternalFlow()
                                permissionLauncher.launch(buildOnboardingPermissionsList())
                            },
                            shape = AppShapes.Button
                        ) {
                            Text(stringResource(R.string.btn_continue))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showProminentDisclosure = false }, shape = AppShapes.Button) {
                            Text(stringResource(R.string.btn_not_now))
                        }
                    },
                    shape = AppShapes.Dialog
                )
            }

            if (showSimSelectDialog) {
                SimSelectDialog(
                    context = context,
                    viewModel = viewModel,
                    pendingCallNumber = pendingCallNumber,
                    onDismiss = { showSimSelectDialog = false },
                    onSimSelected = { simLabel ->
                        showSimSelectDialog = false
                        initiateCall(pendingCallName, pendingCallNumber, simChoice = simLabel)
                    }
                )
            }

            val isRowSwipeEnabled by viewModel.isRowSwipeEnabled
            val pagerState = rememberPagerState(initialPage = selectedTab.coerceIn(0, tabSlots.size - 1)) { tabSlots.size }

            LaunchedEffect(selectedTab) {
                if (pagerState.currentPage != selectedTab) {
                    pagerState.animateScrollToPage(selectedTab)
                }
            }

            LaunchedEffect(pagerState.settledPage) {
                if (selectedTab != pagerState.settledPage) {
                    selectedTab = pagerState.settledPage
                }
            }

            Row(modifier = Modifier.fillMaxSize()) {
                if (adaptiveMetrics.useNavigationRail) {
                    AppNavigationRail(
                        selectedTab = selectedTab,
                        onTabSelected = { targetTab ->
                            if (viewModel.isCallHistoryDetailsOpen.value) {
                                viewModel.isCallHistoryDetailsOpen.value = false
                            }
                            selectedTab = targetTab
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(targetTab)
                            }
                        },
                        tabSlots = tabSlots,
                        onSettingsClick = { isSettingsVisible = true }
                    )
                }

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Box(
                        modifier = Modifier
                            .widthIn(max = adaptiveMetrics.contentMaxWidth)
                            .align(Alignment.CenterHorizontally)
                    ) {
                        CallSystemPermissionsCard(viewModel = viewModel)
                    }

                    // Anchor search bar visibility to selectedTab target to prevent height changes mid-animation
                    val currentPagerSlot = tabSlots.getOrElse(selectedTab) { "RECENTS" }
                    val isSearchVisible = remember(currentSlotKey, currentPagerSlot, isCallHistoryDetailsOpen) {
                        if (currentSlotKey == "CONTACTS" || currentPagerSlot == "CONTACTS") {
                            true
                        } else if (currentSlotKey == "RECENTS" && currentPagerSlot == "RECENTS") {
                            !isCallHistoryDetailsOpen
                        } else if (currentSlotKey != "DIALPAD" && currentPagerSlot != "DIALPAD") {
                            true
                        } else {
                            false
                        }
                    }

                    AnimatedVisibility(
                        visible = isSearchVisible,
                        enter = expandVertically(
                            animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = Spring.DampingRatioNoBouncy)
                        ) + fadeIn(animationSpec = tween(120)),
                        exit = shrinkVertically(
                            animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = Spring.DampingRatioNoBouncy)
                        ) + fadeOut(animationSpec = tween(120))
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            HeaderSearchBar(
                                searchQuery = searchQuery,
                                onQueryChange = { viewModel.onSearchQueryChange(it) },
                                onSettingsClick = { isSettingsVisible = true },
                                modifier = Modifier.widthIn(max = adaptiveMetrics.contentMaxWidth)
                            )
                        }
                    }

                    Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                        val currentSlot = tabSlots.getOrElse(pagerState.currentPage) { "RECENTS" }
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxSize(),
                            beyondViewportPageCount = 1,
                            userScrollEnabled = !isRowSwipeEnabled || currentSlot != "RECENTS"
                        ) { page ->
                        when (tabSlots.getOrElse(page) { "RECENTS" }) {
                            "RECENTS" -> {
                                val allCallHistory by viewModel.allCallHistoryFlow.collectAsStateWithLifecycle()
                                RecentsTabContent(
                                    viewModel = viewModel,
                                    callRecords = allCallHistory,
                                    onCallClick = { initiateCall(it.name, it.number, it.label) },
                                    onDeleteRecord = { id -> viewModel.deleteCallLog(id) },
                                    hasPermission = hasCallLogPermission,
                                    isLoading = isLoadingPermissions,
                                    onRequestPermission = { showProminentDisclosure = true },
                                    isTabActive = (currentSlotKey == "RECENTS" && currentPagerSlot == "RECENTS")
                                )
                            }
                            "CONTACTS" -> {
                                val contactsPaged = viewModel.contactsPaged.collectAsLazyPagingItems()
                                val favoriteContacts by viewModel.favoriteContacts.collectAsStateWithLifecycle()
                                ContactsTabContent(
                                    viewModel = viewModel,
                                    contactsPaged = contactsPaged,
                                    favoriteContacts = favoriteContacts,
                                    onCallClick = { initiateCall(it.name, it.number, it.label) },
                                    onAddContactClick = { isAddContactDialogVisible = true },
                                    onToggleFavorite = { contact -> viewModel.toggleFavorite(contact, !contact.favorite) },
                                    hasPermission = hasContactsPermission,
                                    isLoading = isLoadingPermissions,
                                    onRequestPermission = { showProminentDisclosure = true },
                                    onEditContact = {
                                        oldContactToEdit = it
                                        editContactName = it.name
                                        editContactNumber = it.number
                                        editContactLabel = it.label
                                        isEditContactDialogVisible = true
                                    },
                                    onDeleteContact = { contact ->
                                        viewModel.deleteContact(contact) { deleted ->
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.toast_deleted_contacts, deleted),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                )
                            }
                            "DIALPAD" -> {
                                val dialpadTonesEnabled by viewModel.dialpadTonesEnabled
                                val voicemailNumber by viewModel.voicemailNumber
                                val speedDialEntities by viewModel.speedDialFlow.collectAsStateWithLifecycle()
                                val speedDialMap = remember(speedDialEntities) { speedDialEntities.associate { it.key to it.number } }
                                val dialpadMatches by viewModel.dialpadMatches.collectAsStateWithLifecycle()

                                DialpadTabContent(
                                    inputValue = dialpadInput,
                                    onValueChange = {
                                        if (it.length > dialpadInput.length) {
                                            if (dialpadTonesEnabled) playDtmf(it.last().toString())
                                        }
                                        viewModel.onDialpadInputChange(it)
                                    },
                                    onCallClick = {
                                        if (it.isNotEmpty()) {
                                            initiateCall("Unknown", it)
                                            viewModel.onDialpadInputChange("")
                                        }
                                    },
                                    onCallWithSim = { num, sim ->
                                        if (num.isNotEmpty()) {
                                            initiateCall("Unknown", num, simChoice = sim)
                                            viewModel.onDialpadInputChange("")
                                        }
                                    },
                                    onSpeedDialCall = { initiateCall("Speed Dial", it) },
                                    voicemailNumber = voicemailNumber,
                                    speedDialMap = speedDialMap,
                                    dialpadMatches = dialpadMatches,
                                    onCollapseClick = {},
                                    viewModel = viewModel,
                                    onPlayDtmf = ::playDtmf
                                )
                            }
                        }
                    }
                }

                    if (isCallActive && isCallMinimized) {
                        val isDynamicIsland = viewModel.isDynamicIslandEnabled.value
                        val speakerOnly = viewModel.isDynamicIslandSpeakerOnly.value
                        val isSpeakerOn = systemAudioState?.route == android.telecom.CallAudioState.ROUTE_SPEAKER

                        if (!isDynamicIsland || (speakerOnly && !isSpeakerOn)) {
                            Box(
                                modifier = Modifier
                                    .widthIn(max = 640.dp)
                                    .align(Alignment.CenterHorizontally)
                            ) {
                                MinimizedCallBanner(
                                    contactName = callingContactName,
                                    contactNumber = callingContactNumber,
                                    callState = systemCallState,
                                    onExpand = { isCallMinimized = false },
                                    onHangUp = {
                                        CallManager.disconnect()
                                        if (CallManager.currentCall.value == null && CallManager.calls.value.isEmpty()) {
                                            isCallActive = false
                                        }
                                    }
                                )
                            }
                        }
                    }

                    if (!adaptiveMetrics.useNavigationRail && !isKeyboardOpen) {
                        BottomNavBar(
                            selectedTab = selectedTab,
                            onTabSelected = { targetTab ->
                                if (viewModel.isCallHistoryDetailsOpen.value) {
                                    viewModel.isCallHistoryDetailsOpen.value = false
                                }
                                selectedTab = targetTab
                                coroutineScope.launch {
                                    pagerState.animateScrollToPage(targetTab)
                                }
                            },
                            tabSlots = tabSlots
                        )
                    }
                }
            }

            MainScreenDynamicIslandAndSettingsOverlays(
                context = context,
                viewModel = viewModel,
                isCallActive = isCallActive,
                isCallMinimized = isCallMinimized,
                isInCallUiVisible = isInCallUiVisible,
                isSettingsVisible = isSettingsVisible,
                callingContactName = callingContactName,
                callingContactNumber = callingContactNumber,
                preferredSim = preferredSim,
                systemCallState = systemCallState,
                systemAudioState = systemAudioState,
                onExpandCall = { isCallMinimized = false },
                onMinimizeCall = { isCallMinimized = true },
                onClearCallActive = { isCallActive = false },
                onCloseSettings = { isSettingsVisible = false }
            )

            MainScreenContactDialogs(viewModel = viewModel)

            MainScreenModalOverlaysAndDialpad(
                context = context,
                viewModel = viewModel,
                adaptiveMetrics = adaptiveMetrics,
                dialpadInput = dialpadInput,
                isDialpadVisible = isDialpadVisible,
                isCallActive = isCallActive,
                postCallData = postCallData,
                ussdDialogData = ussdDialogData,
                onPlayDtmf = ::playDtmf,
                onHideDialpad = { isDialpadVisible = false },
                onInitiateCall = { nm, num, sim -> initiateCall(nm, num, simChoice = sim) }
            )
                }
            }
        }
    }
}