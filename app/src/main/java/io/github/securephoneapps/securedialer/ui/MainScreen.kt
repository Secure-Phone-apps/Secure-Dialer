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
import android.media.ToneGenerator
import android.os.Build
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
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.securephoneapps.securedialer.CallManager
import io.github.securephoneapps.securedialer.ui.components.*
import io.github.securephoneapps.securedialer.ui.theme.LocalAdaptiveLayout
import io.github.securephoneapps.securedialer.ui.theme.computeAdaptiveLayoutMetrics
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun MainScreen(
    viewModel: DialerViewModel,
    onShowRestrictedSettings: () -> Unit,
    isDefaultDialer: Boolean,
    onMeaningfulContentReady: (String) -> Unit = {}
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
    val ussdDialogData by io.github.securephoneapps.securedialer.util.UssdManager.ussdDialogData.collectAsStateWithLifecycle()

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

    MainScreenLifecycleEffects(
        context = context,
        viewModel = viewModel,
        focusManager = focusManager,
        keyboardController = keyboardController,
        selectedTab = selectedTab,
        isSettingsVisible = isSettingsVisible,
        onHideSettings = { isSettingsVisible = false },
        isCallActive = isCallActive,
        onSetCallActive = { isCallActive = it },
        onResetCallMinimized = { isCallMinimized = false },
        systemActiveCall = systemActiveCall,
        systemCallState = systemCallState,
        systemCallerNumber = systemCallerNumber,
        systemCallerCnapName = systemCallerCnapName,
        onUpdateCallingContact = { resolvedName, resolvedNumber ->
            callingContactName = resolvedName
            callingContactNumber = resolvedNumber
        },
        onToneGeneratorChanged = { toneGenerator = it },
        onInitialPermissionsEvaluated = { contactsGranted, callLogGranted, notificationsGranted ->
            hasContactsPermission = contactsGranted
            hasCallLogPermission = callLogGranted
            hasNotificationPermission = notificationsGranted
            isLoadingPermissions = false
            if (!contactsGranted || !callLogGranted) {
                showProminentDisclosure = true
            }
        }
    )

    var showSimSelectDialog by remember { mutableStateOf(false) }
    var pendingCallNumber by remember { mutableStateOf("") }
    var pendingCallName by remember { mutableStateOf("") }
    var showDefaultDialerGuide by remember { mutableStateOf(false) }
    var pendingDefaultDialerCall by remember { mutableStateOf<Triple<String, String, String?>?>(null) }

    val effectiveIsDefaultDialer = isDefaultDialer || viewModel.isDefaultDialer.value

    fun initiateCall(
        name: String,
        number: String,
        label: String = "Mobile",
        simChoice: String? = null,
        bypassDefaultDialerWarning: Boolean = false
    ) {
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
            onUpdateActiveCallName = { callingContactName = it },
            isDefaultDialer = effectiveIsDefaultDialer,
            bypassDefaultDialerWarning = bypassDefaultDialerWarning,
            onWarnNotDefaultDialer = { resolvedName, num, resolvedSim ->
                pendingDefaultDialerCall = Triple(resolvedName, num, resolvedSim)
                showDefaultDialerGuide = true
            },
            speedDialList = viewModel.speedDialFlow.value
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

        val isFakeCallActive = viewModel.isFakeCallActive.value
        val isStartupCallUiActive = isCallActive || isFakeCallActive
        LaunchedEffect(isStartupCallUiActive) {
            if (isStartupCallUiActive) {
                withFrameNanos { }
                onMeaningfulContentReady("active_call_ui")
            }
        }
        val isRecentsVisible = currentSlotKey == "RECENTS" &&
            !isSettingsVisible &&
            !isCallActive &&
            !isFakeCallActive &&
            !isDialpadVisible
        val latestIsRecentsVisible by rememberUpdatedState(isRecentsVisible)
        val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        LaunchedEffect(isRecentsVisible) {
            if (isRecentsVisible) {
                io.github.securephoneapps.securedialer.util.MissedCallNotificationReceiver.clearMissedCallNotifications(context)
            }
        }
        DisposableEffect(lifecycleOwner, context) {
            var wasPaused = false
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                when (event) {
                    androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> wasPaused = true
                    androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                        if (wasPaused) {
                            wasPaused = false
                            if (latestIsRecentsVisible) {
                                io.github.securephoneapps.securedialer.util.MissedCallNotificationReceiver.clearMissedCallNotifications(context)
                            }
                        }
                    }
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        val defaultTabIndex = remember(tabSlots, viewModel.defaultStartupTabKey.value) {
            tabSlots.indexOf(viewModel.defaultStartupTabKey.value).coerceAtLeast(0)
        }

        val hasActiveChildBackHandler = isSettingsVisible || (currentSlotKey == "RECENTS" && isCallHistoryDetailsOpen)
        BackHandler(
            enabled = !hasActiveChildBackHandler &&
                (showDefaultDialerGuide || isDialpadVisible || searchQuery.isNotEmpty() || selectedTab != defaultTabIndex || showProminentDisclosure)
        ) {
            when {
                showDefaultDialerGuide -> {
                    showDefaultDialerGuide = false
                    pendingDefaultDialerCall = null
                }
                showProminentDisclosure -> showProminentDisclosure = false
                isDialpadVisible -> isDialpadVisible = false
                searchQuery.isNotEmpty() -> viewModel.onSearchQueryChange("")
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
                MainScreenProminentDisclosureDialog(
                    onDismiss = { showProminentDisclosure = false },
                    onContinue = {
                        showProminentDisclosure = false
                        permissionLauncher.launch(buildOnboardingPermissionsList())
                    }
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

            if (showDefaultDialerGuide) {
                val pending = pendingDefaultDialerCall
                DefaultDialerGuideDialog(
                    viewModel = viewModel,
                    pendingOutgoingNumber = pending?.second,
                    onDismiss = {
                        showDefaultDialerGuide = false
                        pendingDefaultDialerCall = null
                    },
                    onProceedSystemDialerCall = if (pending != null) {
                        {
                            initiateCall(
                                name = pending.first,
                                number = pending.second,
                                simChoice = pending.third,
                                bypassDefaultDialerWarning = true
                            )
                        }
                    } else {
                        null
                    },
                    onBecameDefaultDialer = if (pending != null) {
                        {
                            viewModel.isDefaultDialer.value = true
                            initiateCall(
                                name = pending.first,
                                number = pending.second,
                                simChoice = pending.third
                            )
                        }
                    } else {
                        null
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
                        CallSystemPermissionsCard(
                            viewModel = viewModel,
                            onOpenDefaultDialerGuide = {
                                pendingDefaultDialerCall = null
                                showDefaultDialerGuide = true
                            }
                        )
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
                        enter = io.github.securephoneapps.securedialer.ui.theme.MotionTokens.searchBarEnter(),
                        exit = io.github.securephoneapps.securedialer.ui.theme.MotionTokens.searchBarExit()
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

                    MainScreenTabContentPager(
                        context = context,
                        viewModel = viewModel,
                        pagerState = pagerState,
                        tabSlots = tabSlots,
                        currentSlotKey = currentSlotKey,
                        currentPagerSlot = currentPagerSlot,
                        isRowSwipeEnabled = isRowSwipeEnabled,
                        hasCallLogPermission = hasCallLogPermission,
                        hasContactsPermission = hasContactsPermission,
                        isLoadingPermissions = isLoadingPermissions,
                        dialpadInput = dialpadInput,
                        onPlayDtmf = ::playDtmf,
                        onRequestPermission = { showProminentDisclosure = true },
                        onInitiateCall = { name, number, label, sim ->
                            initiateCall(name, number, label = label, simChoice = sim)
                        },
                        onAddContactClick = { isAddContactDialogVisible = true },
                        onEditContact = {
                            oldContactToEdit = it
                            editContactName = it.name
                            editContactNumber = it.number
                            editContactLabel = it.label
                            isEditContactDialogVisible = true
                        },
                        onMeaningfulContentReady = onMeaningfulContentReady,
                        modifier = Modifier.fillMaxWidth().weight(1f)
                    )

                    if (isCallActive && isCallMinimized) {
                        MainScreenMinimizedCallBanner(
                            viewModel = viewModel,
                            callingContactName = callingContactName,
                            callingContactNumber = callingContactNumber,
                            systemCallState = systemCallState,
                            systemAudioState = systemAudioState,
                            onExpand = { isCallMinimized = false },
                            onHangUpClearActive = { isCallActive = false },
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        )
                    }

                    if (!adaptiveMetrics.useNavigationRail && !isKeyboardOpen) {
                        BottomNavBar(
                            selectedTab = selectedTab,
                            onTabSelected = { targetTab ->
                                if (viewModel.isCallHistoryDetailsOpen.value) {
                                    viewModel.isCallHistoryDetailsOpen.value = false
                                }
                                selectedTab = targetTab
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