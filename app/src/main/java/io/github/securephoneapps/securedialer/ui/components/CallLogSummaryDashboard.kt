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

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.CallDashboardStats
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.CallType
import io.github.securephoneapps.securedialer.ui.icons.AppIcons
import io.github.securephoneapps.securedialer.ui.icons.AppTelephonyIcons
import io.github.securephoneapps.securedialer.ui.theme.AmoledCardBorderSubtle
import io.github.securephoneapps.securedialer.ui.theme.AmoledOutlineVariant
import io.github.securephoneapps.securedialer.ui.theme.AmoledSurfaceContainer
import io.github.securephoneapps.securedialer.ui.theme.AmoledSurfaceElevated
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.LocalAmoledMode
import io.github.securephoneapps.securedialer.ui.theme.LocalM3Expressive
import io.github.securephoneapps.securedialer.ui.theme.getBlockedCallColor
import io.github.securephoneapps.securedialer.ui.theme.getDialedCallColor
import io.github.securephoneapps.securedialer.ui.theme.getMissedCallColor
import io.github.securephoneapps.securedialer.ui.theme.getReceivedCallColor
import io.github.securephoneapps.securedialer.ui.theme.getRejectedCallColor
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.DateTimeFormatHelper
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.*

enum class SummaryTimeRange {
    TODAY, WEEK, MONTH, YEAR, ALL
}

@Composable
fun SummaryTimeRange.getLabel(): String {
    return when (this) {
        SummaryTimeRange.TODAY -> stringResource(R.string.summary_range_today)
        SummaryTimeRange.WEEK -> stringResource(R.string.summary_range_week_tab)
        SummaryTimeRange.MONTH -> stringResource(R.string.summary_range_month_tab)
        SummaryTimeRange.YEAR -> stringResource(R.string.summary_range_year_tab)
        SummaryTimeRange.ALL -> stringResource(R.string.summary_range_all_tab)
    }
}

@Composable
fun CallLogSummaryDashboard(
    callRecords: List<CallRecord> = emptyList(),
    viewModel: DialerViewModel? = null,
    dashboardMode: String = "FULL",
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var isExpanded by remember { mutableStateOf(true) }
    var selectedRange by remember { mutableStateOf(SummaryTimeRange.TODAY) }

    val now = remember { System.currentTimeMillis() }
    val startOfWeek = remember(now) { now - 7L * 24 * 60 * 60 * 1000 }
    val startOfMonth = remember(now) { now - 30L * 24 * 60 * 60 * 1000 }
    val startOfYear = remember(now) { now - 365L * 24 * 60 * 60 * 1000 }

    val activeRange = if (dashboardMode == "FULL") selectedRange else SummaryTimeRange.ALL

    val sinceMs = remember(activeRange, startOfWeek, startOfMonth, startOfYear) {
        when (activeRange) {
            SummaryTimeRange.TODAY -> {
                val calToday = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                calToday.timeInMillis
            }
            SummaryTimeRange.WEEK -> startOfWeek
            SummaryTimeRange.MONTH -> startOfMonth
            SummaryTimeRange.YEAR -> startOfYear
            SummaryTimeRange.ALL -> 0L
        }
    }

    val dbReactiveStats by produceState<CallDashboardStats?>(
        initialValue = null,
        viewModel,
        sinceMs
    ) {
        if (viewModel != null) {
            viewModel.getCallDashboardStatsFlow(sinceMs).collect {
                value = it
            }
        }
    }

    val isLargeLog = callRecords.size > 150
    val firstId = callRecords.firstOrNull()?.id
    val lastId = callRecords.lastOrNull()?.id

    val syncStats = remember(
        viewModel,
        isLargeLog,
        callRecords.size,
        firstId,
        lastId,
        activeRange,
        startOfWeek,
        startOfMonth,
        startOfYear,
        context
    ) {
        if (viewModel == null && !isLargeLog) {
            computeDashboardStats(
                callRecords = callRecords,
                activeRange = activeRange,
                locale = getCurrentLocale(context),
                startOfWeek = startOfWeek,
                startOfMonth = startOfMonth,
                startOfYear = startOfYear
            )
        } else {
            null
        }
    }
    val asyncStats by produceState<CallDashboardStats?>(
        initialValue = null,
        viewModel,
        isLargeLog,
        callRecords.size,
        firstId,
        lastId,
        activeRange,
        startOfWeek,
        startOfMonth,
        startOfYear,
        context
    ) {
        if (viewModel == null && isLargeLog) {
            val locale = getCurrentLocale(context)
            value = withContext(Dispatchers.Default) {
                computeDashboardStats(
                    callRecords = callRecords,
                    activeRange = activeRange,
                    locale = locale,
                    startOfWeek = startOfWeek,
                    startOfMonth = startOfMonth,
                    startOfYear = startOfYear
                )
            }
        }
    }
    val stats = dbReactiveStats ?: syncStats ?: asyncStats ?: CallDashboardStats()

    val totalCallsCount = stats.totalCallsCount
    val missedCallsCount = stats.missedCallsCount
    val outgoingCallsCount = stats.outgoingCallsCount
    val receivedCallsCount = stats.receivedCallsCount
    val blockedCallsCount = stats.blockedCallsCount
    val rejectedCallsCount = stats.rejectedCallsCount
    val totalDurationSeconds = stats.totalDurationSeconds

    val hrs = totalDurationSeconds / 3600
    val mins = (totalDurationSeconds % 3600) / 60
    val secs = totalDurationSeconds % 60
    val formattedTotalDuration = when {
        hrs > 0 -> stringResource(R.string.duration_hm, hrs, mins)
        mins > 0 -> stringResource(R.string.duration_m, mins)
        else -> stringResource(R.string.duration_s, secs)
    }

    val isExpressive = LocalM3Expressive.current
    val isAmoled = LocalAmoledMode.current
    val cardColor = when {
        isAmoled -> AmoledSurfaceContainer
        isExpressive -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.15f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = cardColor),
        border = if (isAmoled) BorderStroke(1.dp, AmoledCardBorderSubtle) else null,
        shape = AppShapes.Card
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                        isExpanded = !isExpanded
                    },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = AppIcons.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    val headerTitle = when {
                        dashboardMode == "COMPACT_FILTERS" -> stringResource(R.string.call_summary_compact)
                        activeRange == SummaryTimeRange.ALL -> stringResource(R.string.call_summary_all)
                        activeRange == SummaryTimeRange.TODAY -> stringResource(R.string.today_call_summary)
                        else -> stringResource(R.string.call_summary_prefix, activeRange.getLabel())
                    }

                    Text(
                        text = headerTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!isExpanded) {
                        Text(
                            text = pluralStringResource(R.plurals.summary_missed_and_time, missedCallsCount, missedCallsCount, formattedTotalDuration),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 6.dp)
                        )
                    }
                    Icon(
                        imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = stringResource(if (isExpanded) R.string.desc_collapse else R.string.desc_expand),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column {
                    Spacer(modifier = Modifier.height(4.dp))

                    if (dashboardMode == "FULL") {
                        val dashFontScale = LocalDensity.current.fontScale
                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            val scrollTabs = maxWidth < 340.dp || dashFontScale >= 1.3f
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(AppShapes.Chip)
                                    .background(
                                        if (isAmoled) AmoledSurfaceElevated
                                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                    )
                                    .then(if (scrollTabs) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
                                    .padding(2.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                SummaryTimeRange.entries.forEach { range ->
                                    val isSelected = selectedRange == range
                                    Box(
                                        modifier = Modifier
                                            .then(if (scrollTabs) Modifier else Modifier.weight(1f))
                                            .heightIn(min = 32.dp)
                                            .clip(AppShapes.Small)
                                            .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent)
                                            .clickable {
                                                RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
                                                selectedRange = range
                                            }
                                            .padding(horizontal = if (scrollTabs) 10.dp else 2.dp, vertical = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = range.getLabel(),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        SummaryBox(
                            value = totalCallsCount.toString(),
                            label = stringResource(R.string.filter_all),
                            icon = Icons.Default.Call,
                            iconColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )

                        SummaryBox(
                            value = missedCallsCount.toString(),
                            label = stringResource(R.string.filter_missed),
                            icon = AppIcons.CallMissed,
                            iconColor = getMissedCallColor(),
                            modifier = Modifier.weight(1f)
                        )

                        SummaryBox(
                            value = outgoingCallsCount.toString(),
                            label = stringResource(R.string.filter_dialed),
                            icon = AppIcons.CallMade,
                            iconColor = getDialedCallColor(),
                            modifier = Modifier.weight(1f)
                        )

                        SummaryBox(
                            value = receivedCallsCount.toString(),
                            label = stringResource(R.string.filter_received),
                            icon = AppIcons.CallReceived,
                            iconColor = getReceivedCallColor(),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (blockedCallsCount > 0) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(AppShapes.Small)
                                .background(getBlockedCallColor().copy(alpha = 0.12f))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = AppIcons.Block,
                                    contentDescription = null,
                                    tint = getBlockedCallColor(),
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.filter_blocked),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = getBlockedCallColor(),
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Text(
                                text = blockedCallsCount.toString(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (rejectedCallsCount > 0) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(AppShapes.Small)
                                .background(getRejectedCallColor().copy(alpha = 0.12f))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = AppIcons.PhoneDisabled,
                                    contentDescription = null,
                                    tint = getRejectedCallColor(),
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.filter_rejected),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = getRejectedCallColor(),
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Text(
                                text = rejectedCallsCount.toString(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (dashboardMode == "FULL") {
                        Spacer(modifier = Modifier.height(4.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(AppShapes.Small)
                                .background(
                                    if (isAmoled) AmoledSurfaceElevated
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = AppTelephonyIcons.Schedule,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.total_talk_time),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Text(
                                text = formattedTotalDuration,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun computeDashboardStats(
    callRecords: List<CallRecord>,
    activeRange: SummaryTimeRange,
    locale: Locale,
    startOfWeek: Long,
    startOfMonth: Long,
    startOfYear: Long
): CallDashboardStats {
    if (callRecords.isEmpty()) return CallDashboardStats()

    val filtered = when (activeRange) {
        SummaryTimeRange.TODAY -> {
            val todayPrefix = DateTimeFormatHelper.getThreadFormatterForPattern(locale, "MMM d").format(Date())
            val calToday = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val todayStartMs = calToday.timeInMillis
            callRecords.filter { record ->
                if (record.timestampMs != 0L) record.timestampMs >= todayStartMs else record.timestamp.startsWith(todayPrefix)
            }
        }
        SummaryTimeRange.WEEK -> filterByThreshold(callRecords, startOfWeek, locale)
        SummaryTimeRange.MONTH -> filterByThreshold(callRecords, startOfMonth, locale)
        SummaryTimeRange.YEAR -> filterByThreshold(callRecords, startOfYear, locale)
        SummaryTimeRange.ALL -> callRecords
    }

    var missed = 0
    var outgoing = 0
    var incoming = 0
    var blocked = 0
    var rejected = 0
    var durationSum = 0L
    for (i in filtered.indices) {
        val r = filtered[i]
        durationSum += r.duration
        when (r.type) {
            CallType.MISSED -> missed++
            CallType.OUTGOING -> outgoing++
            CallType.INCOMING -> incoming++
            CallType.BLOCKED -> blocked++
            CallType.REJECTED -> rejected++
        }
    }
    return CallDashboardStats(
        totalCallsCount = filtered.size,
        missedCallsCount = missed,
        outgoingCallsCount = outgoing,
        receivedCallsCount = incoming,
        blockedCallsCount = blocked,
        rejectedCallsCount = rejected,
        totalDurationSeconds = durationSum
    )
}

// PERF FIX: Consolidated threshold filtering reuses DateTimeFormatHelper cached thread-local formatters
private fun filterByThreshold(records: List<CallRecord>, thresholdMs: Long, locale: Locale): List<CallRecord> {
    val formatters by lazy {
        listOf(
            DateTimeFormatHelper.getCachedPattern(locale, "MMM d, HH:mm"),
            DateTimeFormatHelper.getCachedPattern(locale, "MMM d, h:mm a"),
            "MMM d, HH:mm",
            "MMM d, h:mm a"
        ).distinct().map { pattern -> DateTimeFormatHelper.getThreadFormatterForPattern(locale, pattern) }
    }
    val currentYear by lazy { Calendar.getInstance().get(Calendar.YEAR) }

    return records.filter { record ->
        if (record.timestampMs != 0L) {
            record.timestampMs >= thresholdMs
        } else {
            val parsed = formatters.firstNotNullOfOrNull { sdf ->
                try {
                    sdf.parse(record.timestamp)
                } catch (_: Exception) {
                    null
                }
            }
            if (parsed != null) {
                val cal = Calendar.getInstance().apply {
                    time = parsed
                    set(Calendar.YEAR, currentYear)
                }
                if (cal.timeInMillis > System.currentTimeMillis()) {
                    cal.add(Calendar.YEAR, -1)
                }
                cal.timeInMillis >= thresholdMs
            } else {
                false
            }
        }
    }
}

@Composable
fun SummaryBox(
    value: String,
    label: String,
    icon: ImageVector,
    iconColor: Color,
    modifier: Modifier = Modifier
) {
    val isExpressive = LocalM3Expressive.current
    val isAmoled = LocalAmoledMode.current
    val bgColor = when {
        isAmoled -> AmoledSurfaceElevated
        isExpressive -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)
    }

    Column(
        modifier = modifier
            .clip(AppShapes.Small)
            .background(bgColor)
            .then(if (isAmoled) Modifier.border(0.5.dp, AmoledOutlineVariant, AppShapes.Small) else Modifier)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, lineHeight = 20.sp),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(2.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(11.dp)
            )
            Spacer(modifier = Modifier.width(3.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 10.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}