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

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import io.github.securephoneapps.securedialer.CallLogCache
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.ui.theme.LocalAdaptiveLayout
import io.github.securephoneapps.securedialer.ui.theme.MotionTokens
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.DebugLog
import io.github.securephoneapps.securedialer.util.MultiSimManager
import io.github.securephoneapps.securedialer.util.StartupTracer
import kotlinx.coroutines.flow.distinctUntilChanged
import java.util.Calendar

private const val RECENTS_TAB_TAG = "RecentsTab"

@Composable
fun RecentsTabContent(
    viewModel: DialerViewModel,
    callRecords: List<CallRecord> = emptyList(),
    callHistoryPaged: LazyPagingItems<CallRecord>? = null,
    onCallClick: (CallRecord) -> Unit,
    onDeleteRecord: (Int) -> Unit,
    hasPermission: Boolean = true,
    isLoading: Boolean = false,
    onRequestPermission: () -> Unit = {},
    isTabActive: Boolean = true,
    isInitialLoadComplete: Boolean = true,
    onMeaningfulContentReady: (String) -> Unit = {}
) {
    val context = LocalContext.current
    var currentFilter by remember { mutableStateOf(RecentsFilter.ALL) }
    var selectedHistoryNumber by remember { mutableStateOf<String?>(null) }

    // Intercept Android back gesture only when Recents tab is actively focused
    BackHandler(enabled = isTabActive && selectedHistoryNumber != null) {
        selectedHistoryNumber = null
        viewModel.isCallHistoryDetailsOpen.value = false
    }

    LaunchedEffect(selectedHistoryNumber) {
        viewModel.isCallHistoryDetailsOpen.value = (selectedHistoryNumber != null)
    }

    // Cleanly exit individual history view when user navigates away from Recents tab
    LaunchedEffect(isTabActive, viewModel.isCallHistoryDetailsOpen.value) {
        if ((!isTabActive || !viewModel.isCallHistoryDetailsOpen.value) && selectedHistoryNumber != null) {
            selectedHistoryNumber = null
            viewModel.isCallHistoryDetailsOpen.value = false
        }
    }

    val adaptive = LocalAdaptiveLayout.current
    val activeHistoryNumber = selectedHistoryNumber

    val detailsPaneContent: @Composable (Modifier) -> Unit = { paneModifier ->
        if (activeHistoryNumber != null) {
            val isSingleUnknownRecord = activeHistoryNumber.startsWith(RECORD_HISTORY_PREFIX)
            val targetRecordId = if (isSingleUnknownRecord) {
                activeHistoryNumber.removePrefix(RECORD_HISTORY_PREFIX).toIntOrNull()
            } else null
            val pagedCountSnapshot = callHistoryPaged?.itemCount ?: 0
            val detailLogs by produceState<List<CallRecord>>(
                initialValue = if (callRecords.isNotEmpty()) {
                    if (targetRecordId != null) callRecords.filter { it.id == targetRecordId }
                    else callRecords.filter { it.number == activeHistoryNumber }
                } else emptyList(),
                activeHistoryNumber,
                targetRecordId,
                callRecords.size,
                pagedCountSnapshot
            ) {
                val resolved = if (targetRecordId != null) {
                    listOfNotNull(viewModel.getCallRecordById(targetRecordId))
                } else {
                    viewModel.getCallHistoryByNumber(activeHistoryNumber)
                }
                value = resolved
                if (resolved.isEmpty() && selectedHistoryNumber == activeHistoryNumber) {
                    selectedHistoryNumber = null
                    viewModel.isCallHistoryDetailsOpen.value = false
                }
            }
            Box(modifier = paneModifier) {
                CallHistoryDetailsScreen(
                    number = if (isSingleUnknownRecord) "" else activeHistoryNumber,
                    logs = detailLogs,
                    viewModel = viewModel,
                    onCallClick = onCallClick,
                    enableBackHandler = false,
                    onBack = {
                        selectedHistoryNumber = null
                        viewModel.isCallHistoryDetailsOpen.value = false
                    }
                )
            }
        } else {
            RecentsDetailsPlaceholder(modifier = paneModifier)
        }
    }

    val recentsListContent: @Composable (Modifier) -> Unit = { listModifier ->
        Box(
            modifier = listModifier,
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = if (adaptive.useTwoPaneRecents) androidx.compose.ui.unit.Dp.Unspecified else adaptive.contentMaxWidth)
                    .fillMaxSize()
                    .padding(horizontal = if (adaptive.isVeryNarrowWidth) 8.dp else 12.dp)
            ) {
                if (isLoading) {
                    if (!hasPermission) {
                        RecentsPermissionRequiredCard(onRequestPermission = onRequestPermission)
                    }
                    RecentsSkeleton()
                } else {
                    val isDashboardEnabled by viewModel.isCallLogDashboardEnabled
                    val isFiltersEnabled by viewModel.isCallLogFiltersEnabled
                    val query by viewModel.searchQuery
                    val effectiveFilter = if (callHistoryPaged != null) viewModel.recentsFilter.value else currentFilter

                    var dayBoundaryVersion by remember { mutableIntStateOf(0) }
                    val (todayStartMs, _) = remember(dayBoundaryVersion) {
                        getTodayAndYesterdayStartMs()
                    }
                    val currentTodayStartMs by rememberUpdatedState(todayStartMs)
                    val lifecycleOwner = LocalLifecycleOwner.current
                    DisposableEffect(context, lifecycleOwner) {
                        val observer = LifecycleEventObserver { _, event ->
                            if (event == Lifecycle.Event.ON_RESUME &&
                                getTodayAndYesterdayStartMs().first != currentTodayStartMs
                            ) {
                                dayBoundaryVersion++
                            }
                        }
                        lifecycleOwner.lifecycle.addObserver(observer)
                        val timeReceiver = object : BroadcastReceiver() {
                            override fun onReceive(ctx: Context?, intent: Intent?) {
                                if (getTodayAndYesterdayStartMs().first != currentTodayStartMs) {
                                    dayBoundaryVersion++
                                }
                            }
                        }
                        val filter = IntentFilter().apply {
                            addAction(Intent.ACTION_DATE_CHANGED)
                            addAction(Intent.ACTION_TIME_CHANGED)
                            addAction(Intent.ACTION_TIMEZONE_CHANGED)
                        }
                        ContextCompat.registerReceiver(
                            context,
                            timeReceiver,
                            filter,
                            ContextCompat.RECEIVER_NOT_EXPORTED
                        )
                        onDispose {
                            lifecycleOwner.lifecycle.removeObserver(observer)
                            try {
                                context.unregisterReceiver(timeReceiver)
                            } catch (e: IllegalArgumentException) {
                                DebugLog.w(RECENTS_TAB_TAG, "Time receiver already unregistered", e)
                            }
                        }
                    }
                    LaunchedEffect(todayStartMs) {
                        val nextMidnightCal = Calendar.getInstance().apply {
                            timeInMillis = todayStartMs
                            add(Calendar.DAY_OF_YEAR, 1)
                        }
                        val waitMs = (nextMidnightCal.timeInMillis - System.currentTimeMillis()).coerceAtLeast(1000L)
                        kotlinx.coroutines.delay(waitMs)
                        dayBoundaryVersion++
                    }

                    val cachedDefaultSections by CallLogCache.defaultDateSectionsFlow.collectAsStateWithLifecycle()
                    val pagedCountForTrace = callHistoryPaged?.itemCount ?: 0
                    val hasPagingItems = pagedCountForTrace > 0
                    val pagedItems = if (hasPagingItems) {
                        callHistoryPaged!!.itemSnapshotList.items
                    } else {
                        emptyList()
                    }
                    val isPagingLoading = callHistoryPaged != null && (
                        callHistoryPaged.loadState.refresh is LoadState.Loading ||
                            callHistoryPaged.loadState.source.refresh is LoadState.Loading
                        )
                    val useSnapshotFallback = callHistoryPaged != null &&
                        !hasPagingItems &&
                        callRecords.isNotEmpty() &&
                        (isPagingLoading || !isInitialLoadComplete)
                    val renderFromList = callHistoryPaged == null || useSnapshotFallback

                    val targetRecords = when {
                        hasPagingItems -> pagedItems
                        renderFromList -> callRecords
                        else -> emptyList()
                    }
                    val isDefaultUnfiltered = effectiveFilter == RecentsFilter.ALL && query.isEmpty()
                    val firstId = targetRecords.firstOrNull()?.id
                    val firstTs = targetRecords.firstOrNull()?.timestampMs
                    val lastId = targetRecords.lastOrNull()?.id

                    val precomputedMatch = remember(
                        isDefaultUnfiltered,
                        cachedDefaultSections,
                        targetRecords.size,
                        firstId,
                        firstTs,
                        lastId,
                        todayStartMs
                    ) {
                        if (isDefaultUnfiltered && targetRecords.isNotEmpty()) {
                            CallLogCache.getCachedDefaultSectionsIfMatching(targetRecords, todayStartMs)
                        } else {
                            null
                        }
                    }

                    val isRobolectricInlineEligible = remember(targetRecords.size) {
                        AppDatabase.isRobolectricEnvironment() && targetRecords.size <= 120
                    }
                    val inlineSectionsForTest = remember(
                        precomputedMatch,
                        isRobolectricInlineEligible,
                        targetRecords.size,
                        firstId,
                        firstTs,
                        lastId,
                        effectiveFilter,
                        query,
                        todayStartMs
                    ) {
                        if (precomputedMatch != null || targetRecords.isEmpty() || !isRobolectricInlineEligible) {
                            null
                        } else {
                            groupCallRecordsByDate(targetRecords, effectiveFilter, query, nowMs = todayStartMs)
                        }
                    }

                    val currentTargetKey = remember(
                        hasPagingItems,
                        targetRecords.size,
                        firstId,
                        firstTs,
                        lastId,
                        effectiveFilter,
                        query,
                        todayStartMs
                    ) {
                        listOf(
                            hasPagingItems,
                            targetRecords.size,
                            firstId,
                            firstTs,
                            lastId,
                            effectiveFilter,
                            query,
                            todayStartMs
                        )
                    }

                    val asyncSectionsState by produceState<Pair<List<Any?>, List<CallDateSection>>?>(
                        initialValue = null,
                        precomputedMatch,
                        inlineSectionsForTest,
                        currentTargetKey
                    ) {
                        if (precomputedMatch != null || inlineSectionsForTest != null || targetRecords.isEmpty()) {
                            value = null
                            return@produceState
                        }
                        val computed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            groupCallRecordsByDate(targetRecords, effectiveFilter, query, nowMs = todayStartMs)
                        }
                        value = currentTargetKey to computed
                    }

                    val asyncSectionsForCurrentTarget = asyncSectionsState
                        ?.takeIf { it.first == currentTargetKey }
                        ?.second

                    val resolvedCurrentSections = when {
                        targetRecords.isEmpty() -> emptyList()
                        precomputedMatch != null -> precomputedMatch
                        inlineSectionsForTest != null -> inlineSectionsForTest
                        else -> asyncSectionsForCurrentTarget
                    }

                    // Retain last rendered sections across snapshot -> paging handoff while
                    // Dispatchers.Default finishes grouping page 1 so there is zero blank flash.
                    var retainedSections by remember { mutableStateOf<List<CallDateSection>>(emptyList()) }
                    var retainedFilter by remember { mutableStateOf(effectiveFilter) }
                    var retainedQuery by remember { mutableStateOf(query) }
                    if (retainedFilter != effectiveFilter || retainedQuery != query) {
                        retainedFilter = effectiveFilter
                        retainedQuery = query
                        if (targetRecords.isEmpty()) {
                            retainedSections = emptyList()
                        }
                    }
                    if (resolvedCurrentSections != null) {
                        retainedSections = resolvedCurrentSections
                    }

                    val isGroupingPending = targetRecords.isNotEmpty() && resolvedCurrentSections == null
                    val dateSections = resolvedCurrentSections
                        ?: if (isGroupingPending) retainedSections else emptyList()

                    val listState = rememberLazyListState()
                    val latestCallId = dateSections.firstOrNull()?.groups?.firstOrNull()?.primary?.id
                    var previousLatestCallId by remember { mutableStateOf<Int?>(null) }

                    LaunchedEffect(latestCallId) {
                        if (previousLatestCallId != null && latestCallId != null && latestCallId != previousLatestCallId) {
                            listState.animateScrollToItem(0)
                        }
                        previousLatestCallId = latestCallId
                    }

                    // Hint Paging 3 when scrolling near the end of currently loaded grouped rows
                    // so multi-page histories load subsequent pages seamlessly.
                    if (callHistoryPaged != null && hasPagingItems) {
                        LaunchedEffect(listState, pagedCountForTrace) {
                            snapshotFlow {
                                val layoutInfo = listState.layoutInfo
                                val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                                lastVisible to layoutInfo.totalItemsCount
                            }
                                .distinctUntilChanged()
                                .collect { (lastVisible, total) ->
                                    val count = callHistoryPaged.itemCount
                                    if (count > 0 && total > 0 && lastVisible >= (total - 10).coerceAtLeast(0)) {
                                        callHistoryPaged[count - 1]
                                    }
                                }
                        }
                    }

                    val blockedNumbersEntities by viewModel.blockedNumbersFlow.collectAsStateWithLifecycle()
                    val blockedNumbers = remember(blockedNumbersEntities) {
                        blockedNumbersEntities.mapTo(HashSet(blockedNumbersEntities.size)) { it.number }
                    }
                    val physicalSimCount by produceState(
                        initialValue = MultiSimManager.getCachedPhysicalSimCountOrDefault(1),
                        context
                    ) {
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            MultiSimManager.getPhysicalSimCount(context)
                        }
                    }

                    val isListCurrentlyEmpty = !hasPagingItems && callRecords.isEmpty()
                    val showInitialSkeleton = isListCurrentlyEmpty && !isInitialLoadComplete && hasPermission
                    var isFirstFrameSettled by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) {
                        withFrameNanos { }
                        isFirstFrameSettled = true
                    }

                    val hasPagedSectionsReady = hasPagingItems && resolvedCurrentSections != null && dateSections.isNotEmpty()
                    val hasSnapshotItems = useSnapshotFallback && dateSections.isNotEmpty()
                    val hasNonPagedItems = callHistoryPaged == null && dateSections.isNotEmpty()
                    val isPermissionPromptReady = !hasPermission && dateSections.isEmpty() && !hasPagingItems
                    val isLegitimateEmpty = !showInitialSkeleton &&
                        !isGroupingPending &&
                        !isPagingLoading &&
                        dateSections.isEmpty() &&
                        !hasPagingItems

                    LaunchedEffect(hasSnapshotItems, dateSections.size) {
                        if (hasSnapshotItems) {
                            withFrameNanos { }
                            StartupTracer.markCallLogCacheVisible(
                                groupedRows = dateSections.sumOf { it.groups.size },
                                snapshotRecords = callRecords.size
                            )
                        }
                    }
                    LaunchedEffect(hasPagedSectionsReady, pagedCountForTrace) {
                        if (hasPagedSectionsReady) {
                            withFrameNanos { }
                            StartupTracer.markCallLogPagingPage1Visible(pagedCountForTrace)
                        }
                    }
                    val recentsReadyReason = when {
                        !isTabActive -> null
                        hasPagedSectionsReady -> "recents_paging_page1"
                        hasSnapshotItems -> "recents_cache_snapshot"
                        hasNonPagedItems -> "recents_list"
                        isPermissionPromptReady -> "recents_permission_prompt"
                        isLegitimateEmpty -> "recents_empty_state"
                        else -> null
                    }
                    LaunchedEffect(recentsReadyReason) {
                        if (recentsReadyReason != null) {
                            withFrameNanos { }
                            onMeaningfulContentReady(recentsReadyReason)
                        }
                    }

                    LazyColumn(
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = 2.dp)
                    ) {
                        if (!hasPermission) {
                            item(key = "recents_permission_card", contentType = "permission_card") {
                                RecentsPermissionRequiredCard(onRequestPermission = onRequestPermission)
                            }
                        }

                        if (isDashboardEnabled) {
                            item(key = "recents_summary_dashboard", contentType = "summary_dashboard") {
                                CallLogSummaryDashboard(
                                    callRecords = callRecords,
                                    viewModel = if (isFirstFrameSettled) viewModel else null,
                                    modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
                                )
                            }
                        }

                        if (isFiltersEnabled) {
                            item(key = "recents_filter_bar", contentType = "filter_bar") {
                                RecentsFilterAndClearBar(
                                    currentFilter = effectiveFilter,
                                    onFilterSelected = {
                                        currentFilter = it
                                        if (callHistoryPaged != null) {
                                            viewModel.onRecentsFilterChange(it)
                                        }
                                    },
                                    onClearAllLogs = { viewModel.clearAllCallLogs() },
                                    hasRecords = hasPagingItems || callRecords.isNotEmpty()
                                )
                            }
                        }

                        if (dateSections.isNotEmpty()) {
                            dateSections.forEach { section ->
                                item(
                                    key = "recents_date_header_${section.bucket.name}",
                                    contentType = "date_header"
                                ) {
                                    RecentsDateSectionHeader(bucket = section.bucket)
                                }
                                items(
                                    items = section.groups,
                                    key = { group ->
                                        val primary = group.primary
                                        if (primary.id != 0) {
                                            "recents_group_${section.bucket.name}_${primary.id}"
                                        } else {
                                            "recents_group_${section.bucket.name}_0_${primary.timestampMs}"
                                        }
                                    },
                                    contentType = { "recent_call_group" }
                                ) { group ->
                                    RecentCallRow(
                                        group = group,
                                        onCallClick = { onCallClick(group.primary) },
                                        onDeleteRecord = { id -> onDeleteRecord(id) },
                                        getHistory = { viewModel.getCallHistoryByNumber(it) },
                                        viewModel = viewModel,
                                        onHistoryClick = { selectedHistoryNumber = it },
                                        onCallRecord = onCallClick,
                                        blockedNumbers = blockedNumbers,
                                        physicalSimCount = physicalSimCount
                                    )
                                }
                            }
                            if (callHistoryPaged != null && hasPagingItems && callHistoryPaged.loadState.append is LoadState.Loading) {
                                item(key = "recents_paged_append_loading") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                    }
                                }
                            }
                        } else if (isPagingLoading || isGroupingPending || showInitialSkeleton) {
                            if (hasPermission) {
                                item(key = "recents_loading_skeleton", contentType = "skeleton") {
                                    RecentsSkeleton()
                                }
                            }
                        } else if (query.isNotEmpty()) {
                            item(key = "recents_empty_search", contentType = "empty_state") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 24.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    EmptyStateIllustration(
                                        title = stringResource(R.string.no_results_title),
                                        subtitle = stringResource(R.string.no_matching_calls_for, query)
                                    )
                                }
                            }
                        } else if (effectiveFilter != RecentsFilter.ALL) {
                            item(key = "recents_empty_filter_${effectiveFilter.name}", contentType = "empty_state") {
                                val emptyTitleRes = when (effectiveFilter) {
                                    RecentsFilter.ALL -> R.string.no_call_log_title
                                    RecentsFilter.MISSED -> R.string.empty_missed_title
                                    RecentsFilter.DIALED -> R.string.empty_dialed_title
                                    RecentsFilter.RECEIVED -> R.string.empty_received_title
                                    RecentsFilter.BLOCKED -> R.string.empty_blocked_title
                                    RecentsFilter.REJECTED -> R.string.empty_rejected_title
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 24.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    EmptyStateIllustration(
                                        title = stringResource(emptyTitleRes),
                                        subtitle = stringResource(R.string.empty_filtered_subtitle)
                                    )
                                }
                            }
                        } else {
                            item(key = "recents_empty_log", contentType = "empty_state") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 24.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    EmptyStateIllustration(
                                        title = stringResource(R.string.no_call_log_title),
                                        subtitle = stringResource(R.string.no_call_log_subtitle)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (adaptive.useTwoPaneRecents) {
        Row(modifier = Modifier.fillMaxSize()) {
            recentsListContent(
                Modifier
                    .weight(0.44f)
                    .fillMaxHeight()
            )
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(1.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            )
            detailsPaneContent(
                Modifier
                    .weight(0.56f)
                    .fillMaxHeight()
            )
        }
    } else {
        AnimatedContent(
            targetState = activeHistoryNumber,
            transitionSpec = {
                if (targetState != null) {
                    (slideInHorizontally(animationSpec = MotionTokens.horizontalNavOffsetSpring()) { width -> width } +
                        fadeIn(animationSpec = tween(MotionTokens.FADE_ENTER_MS)))
                        .togetherWith(
                            slideOutHorizontally(animationSpec = MotionTokens.horizontalNavOffsetSpring()) { width -> -width / 4 } +
                                fadeOut(animationSpec = tween(MotionTokens.FADE_EXIT_MS))
                        )
                } else {
                    (slideInHorizontally(animationSpec = MotionTokens.horizontalNavOffsetSpring()) { width -> -width / 4 } +
                        fadeIn(animationSpec = tween(MotionTokens.FADE_ENTER_MS)))
                        .togetherWith(
                            slideOutHorizontally(animationSpec = MotionTokens.horizontalNavOffsetSpring()) { width -> width } +
                                fadeOut(animationSpec = tween(MotionTokens.FADE_EXIT_MS))
                        )
                }
            },
            label = "recents_details_transition",
            modifier = Modifier.fillMaxSize()
        ) { targetHistoryNumber ->
            if (targetHistoryNumber != null) {
                detailsPaneContent(Modifier.fillMaxSize())
            } else {
                recentsListContent(Modifier.fillMaxSize())
            }
        }
    }
}