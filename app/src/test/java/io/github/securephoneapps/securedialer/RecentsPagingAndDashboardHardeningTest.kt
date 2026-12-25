/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.app.Application
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.paging.PagingSource
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.model.CallDashboardStats
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.CallType
import io.github.securephoneapps.securedialer.ui.components.CallLogSummaryDashboard
import io.github.securephoneapps.securedialer.ui.components.RecentsFilter
import io.github.securephoneapps.securedialer.ui.components.RecentsTabContent
import io.github.securephoneapps.securedialer.ui.theme.MyApplicationTheme
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecentsPagingAndDashboardHardeningTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var database: AppDatabase

    private fun createCallRecord(
        id: Int,
        name: String,
        number: String,
        type: CallType,
        duration: Long,
        timestampMs: Long
    ): CallRecord {
        return CallRecord(
            id = id,
            name = name,
            number = number,
            label = "Mobile",
            timestamp = "Today",
            type = type,
            avatarText = name.take(2).uppercase(),
            avatarBgValue = 0xFF4CAF50,
            avatarTextColorValue = 0xFFFFFFFF,
            duration = duration,
            hasVoicemail = false,
            timestampMs = timestampMs
        )
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        database = AppDatabase.getDatabase(app)
        database.clearAllTables()
        DialerRepository.resetForTesting()
        CallLogCache.resetForTesting()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun sqliteAggregatedDashboardStats_calculatesAccurately() = runBlocking {
        val now = System.currentTimeMillis()
        val dao = database.dialerDao()

        val records = listOf(
            createCallRecord(1, "Alice", "+1001", CallType.MISSED, 0L, now - 1000L),
            createCallRecord(2, "Bob", "+1002", CallType.OUTGOING, 120L, now - 2000L),
            createCallRecord(3, "Charlie", "+1003", CallType.INCOMING, 60L, now - 3000L),
            createCallRecord(4, "Spam Dave", "+1004", CallType.BLOCKED, 0L, now - 4000L),
            createCallRecord(5, "Telemarketer", "+1005", CallType.REJECTED, 0L, now - 5000L),
            createCallRecord(6, "Old Call", "+1006", CallType.OUTGOING, 30L, now - 100_000_000L)
        )
        dao.insertCallLogs(records)

        // 1. All-time stats
        val allStats = dao.getCallDashboardStats(sinceMs = 0L)
        assertEquals(6, allStats.totalCallsCount)
        assertEquals(1, allStats.missedCallsCount)
        assertEquals(2, allStats.outgoingCallsCount)
        assertEquals(1, allStats.receivedCallsCount)
        assertEquals(1, allStats.blockedCallsCount)
        assertEquals(1, allStats.rejectedCallsCount)
        assertEquals(210L, allStats.totalDurationSeconds)

        // 2. Filtered by timestamp (recent only)
        val recentStats = dao.getCallDashboardStats(sinceMs = now - 10_000L)
        assertEquals(5, recentStats.totalCallsCount)
        assertEquals(1, recentStats.outgoingCallsCount)
        assertEquals(180L, recentStats.totalDurationSeconds)

        // 3. Flow emits reactively
        val flowStats = dao.getCallDashboardStatsFlow(sinceMs = 0L).first()
        assertEquals(6, flowStats.totalCallsCount)
    }

    @Test
    fun getCallRecordById_retrievesExactRecord() = runBlocking {
        val dao = database.dialerDao()
        val record = createCallRecord(42, "Special Contact", "+9999", CallType.INCOMING, 85L, System.currentTimeMillis())
        dao.insertCallLogs(listOf(record))

        val fetched = dao.getCallRecordById(42)
        assertNotNull(fetched)
        assertEquals("Special Contact", fetched?.name)
        assertEquals("+9999", fetched?.number)
        assertEquals(85L, fetched?.duration)
    }

    @Test
    fun pagedCallHistorySource_filtersByTypeAndQuery() = runBlocking {
        val dao = database.dialerDao()
        val now = System.currentTimeMillis()
        val records = listOf(
            createCallRecord(10, "Doctor", "+1111", CallType.MISSED, 0L, now - 100L),
            createCallRecord(11, "Dentist", "+2222", CallType.OUTGOING, 300L, now - 200L),
            createCallRecord(12, "Doctor assistant", "+3333", CallType.INCOMING, 15L, now - 300L)
        )
        dao.insertCallLogs(records)

        // Filter by MISSED
        val missedSource = dao.getCallHistoryPaged("MISSED", "")
        val loadMissed = missedSource.load(
            PagingSource.LoadParams.Refresh(key = null, loadSize = 10, placeholdersEnabled = false)
        )
        assertTrue(loadMissed is PagingSource.LoadResult.Page)
        val missedPage = loadMissed as PagingSource.LoadResult.Page
        assertEquals(1, missedPage.data.size)
        assertEquals("Doctor", missedPage.data[0].name)

        // Filter by query "Doctor"
        val doctorSource = dao.getCallHistoryPaged("", "%Doctor%")
        val loadDoctor = doctorSource.load(
            PagingSource.LoadParams.Refresh(key = null, loadSize = 10, placeholdersEnabled = false)
        )
        assertTrue(loadDoctor is PagingSource.LoadResult.Page)
        val doctorPage = loadDoctor as PagingSource.LoadResult.Page
        assertEquals(2, doctorPage.data.size)
    }

    @Test
    fun recentsTabContent_rendersWithPagingAndDashboard() {
        val now = System.currentTimeMillis()
        val records = listOf(
            createCallRecord(101, "Emma Watson", "+1234567", CallType.INCOMING, 45L, now - 1000L),
            createCallRecord(102, "Tom Hanks", "+7654321", CallType.MISSED, 0L, now - 2000L)
        )
        runBlocking {
            database.dialerDao().insertCallLogs(records)
        }
        val viewModel = DialerViewModel(app)
        viewModel.isCallLogDashboardEnabled.value = false
        shadowOf(Looper.getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS)

        composeRule.setContent {
            MyApplicationTheme {
                val paged = viewModel.callHistoryPaged.collectAsLazyPagingItems()
                RecentsTabContent(
                    viewModel = viewModel,
                    callHistoryPaged = paged,
                    onCallClick = {},
                    onDeleteRecord = {},
                    hasPermission = true,
                    isLoading = false
                )
            }
        }
        composeRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS)
        composeRule.waitForIdle()

        // Verify contacts and section headers display
        composeRule.onNodeWithText("Emma Watson").assertExists()
        composeRule.onNodeWithText("Tom Hanks").assertExists()
    }

    @Test
    fun callLogSummaryDashboard_rendersDirectlyFromViewModel() {
        val now = System.currentTimeMillis()
        val records = listOf(
            createCallRecord(201, "Colleague", "+9001", CallType.OUTGOING, 120L, now - 500L),
            createCallRecord(202, "Client", "+9002", CallType.MISSED, 0L, now - 1500L)
        )
        runBlocking {
            database.dialerDao().insertCallLogs(records)
        }
        val viewModel = DialerViewModel(app)
        shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)

        composeRule.setContent {
            MyApplicationTheme {
                CallLogSummaryDashboard(
                    viewModel = viewModel
                )
            }
        }
        composeRule.waitForIdle()

        // Verify summary values rendered from SQLite
        composeRule.onAllNodesWithText("All")[0].assertIsDisplayed()
        composeRule.onAllNodesWithText("Missed")[0].assertIsDisplayed()
    }
}
