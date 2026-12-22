package io.github.securephoneapps.securedialer

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import android.os.UserManager
import android.provider.CallLog
import android.telecom.TelecomManager
import androidx.compose.ui.graphics.Color
import androidx.core.app.NotificationCompat
import androidx.lifecycle.ViewModelProvider
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.CallType
import io.github.securephoneapps.securedialer.ui.components.CallDateBucket
import io.github.securephoneapps.securedialer.ui.components.RecentsFilter
import io.github.securephoneapps.securedialer.ui.components.groupCallRecords
import io.github.securephoneapps.securedialer.ui.components.groupCallRecordsByDate
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.MissedCallNotificationReceiver
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.util.Calendar
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TaskerScreeningAndMissedCallTest {

    private lateinit var context: Application
    private lateinit var fakeCallLogProvider: FakeCallLogProvider

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        shadowOf(context).grantPermissions(
            Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.WRITE_CALL_LOG
        )
        fakeCallLogProvider = FakeCallLogProvider()
        ShadowContentResolver.registerProviderInternal(CallLog.AUTHORITY, fakeCallLogProvider)
        context.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSystemService(UserManager::class.java)?.let { um ->
            shadowOf(um).setUserUnlocked(true)
        }
    }

    @After
    fun tearDown() {
        fakeCallLogProvider.reset()
        context.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSystemService(UserManager::class.java)?.let { um ->
            shadowOf(um).setUserUnlocked(true)
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(MyInCallService.NOTIFICATION_ID_MISSED)
    }

    private data class FakeCallLogRow(
        val type: Int,
        val number: String,
        val presentation: Int = CallLog.Calls.PRESENTATION_ALLOWED,
        val dateMs: Long,
        var newFlag: Int,
        var isRead: Int?
    )

    private class FakeCallLogProvider : ContentProvider() {
        val rows = mutableListOf<FakeCallLogRow>()
        val queryCount = AtomicInteger(0)
        val updateCount = AtomicInteger(0)
        @Volatile
        var lastQuerySelection: String? = null
        @Volatile
        var lastQuerySortOrder: String? = null
        @Volatile
        var returnNullCursor: Boolean = false

        fun reset() {
            synchronized(rows) { rows.clear() }
            queryCount.set(0)
            updateCount.set(0)
            lastQuerySelection = null
            lastQuerySortOrder = null
            returnNullCursor = false
        }

        fun seed(vararg items: FakeCallLogRow) {
            synchronized(rows) {
                rows.addAll(items)
            }
        }

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor? {
            lastQuerySelection = selection
            lastQuerySortOrder = sortOrder
            if (returnNullCursor) {
                queryCount.incrementAndGet()
                return null
            }
            queryCount.incrementAndGet()
            val cols = projection ?: arrayOf(
                CallLog.Calls.NUMBER,
                CallLog.Calls.NUMBER_PRESENTATION,
                CallLog.Calls.DATE
            )
            val cursor = MatrixCursor(cols)
            val targetType = selectionArgs?.firstOrNull()?.toIntOrNull()
            val matches = synchronized(rows) {
                rows.filter { row ->
                    val typeOk = targetType == null || row.type == targetType
                    val newOk = selection?.contains("${CallLog.Calls.NEW} = 1") != true || row.newFlag == 1
                    val readOk = selection?.contains(CallLog.Calls.IS_READ) != true ||
                        row.isRead == null || row.isRead == 0
                    typeOk && newOk && readOk
                }.sortedByDescending { it.dateMs }
            }
            for (row in matches) {
                val values = arrayOfNulls<Any?>(cols.size)
                for (i in cols.indices) {
                    values[i] = when (cols[i]) {
                        CallLog.Calls.NUMBER -> row.number
                        CallLog.Calls.NUMBER_PRESENTATION -> row.presentation
                        CallLog.Calls.DATE -> row.dateMs
                        CallLog.Calls.TYPE -> row.type
                        CallLog.Calls.NEW -> row.newFlag
                        CallLog.Calls.IS_READ -> row.isRead
                        else -> null
                    }
                }
                cursor.addRow(values)
            }
            return cursor
        }

        override fun getType(uri: Uri): String = CallLog.Calls.CONTENT_TYPE

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?
        ): Int {
            val targetType = selectionArgs?.firstOrNull()?.toIntOrNull()
            val newVal = values?.getAsInteger(CallLog.Calls.NEW)
            val isReadVal = values?.getAsInteger(CallLog.Calls.IS_READ)
            var updated = 0
            synchronized(rows) {
                for (row in rows) {
                    val typeOk = targetType == null || row.type == targetType
                    val unreadOk = row.newFlag == 1 || row.isRead == null || row.isRead == 0
                    if (typeOk && unreadOk) {
                        if (newVal != null) row.newFlag = newVal
                        if (isReadVal != null) row.isRead = isReadVal
                        updated++
                    }
                }
            }
            updateCount.incrementAndGet()
            return updated
        }
    }

    private fun awaitCondition(timeoutMs: Long = 2_000L, condition: () -> Boolean): Boolean {
        val deadlineMs = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadlineMs) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return true
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
        return condition()
    }

    private fun postStaleMissedNotification(nm: NotificationManager) {
        MissedCallNotificationReceiver.ensureMissedCallChannel(context, nm)
        val stale = NotificationCompat.Builder(context, MyInCallService.CHANNEL_MISSED)
            .setSmallIcon(android.R.drawable.sym_call_missed)
            .setContentTitle("Stale")
            .build()
        nm.notify(MyInCallService.NOTIFICATION_ID_MISSED, stale)
    }

    private fun makeRecord(
        id: Int,
        number: String,
        name: String = number.ifEmpty { "Unknown" },
        type: CallType = CallType.INCOMING,
        timestampMs: Long = 1_700_000_000_000L + id * 1000L,
        numberPresentation: Int = CallLog.Calls.PRESENTATION_ALLOWED,
        blockReason: Int = 0,
        callScreeningAppName: String = ""
    ) = CallRecord(
        id = id,
        name = name,
        number = number,
        label = "Mobile",
        timestamp = "12:00",
        type = type,
        avatarText = "T",
        avatarBgValue = Color.Gray.value.toLong(),
        avatarTextColorValue = Color.White.value.toLong(),
        duration = 0L,
        hasVoicemail = false,
        timestampMs = timestampMs,
        numberPresentation = numberPresentation,
        blockReason = blockReason,
        callScreeningAppName = callScreeningAppName
    )

    @Test
    fun verifySystemCallTypeMappingIncludesRejectedAndBlocked() {
        assertEquals(CallType.REJECTED, mapSystemCallType(CallLog.Calls.REJECTED_TYPE))
        assertEquals(CallType.BLOCKED, mapSystemCallType(CallLog.Calls.BLOCKED_TYPE))
        assertEquals(CallType.MISSED, mapSystemCallType(CallLog.Calls.MISSED_TYPE))
        assertEquals(CallType.OUTGOING, mapSystemCallType(CallLog.Calls.OUTGOING_TYPE))
        assertEquals(CallType.INCOMING, mapSystemCallType(CallLog.Calls.INCOMING_TYPE))
    }

    @Test
    fun verifyConsecutiveGroupingAndUnknownNonCollapse() {
        // Unknown / Tasker-screened blank numbers must NEVER collapse into a single "Unknown (N)" group
        val records = listOf(
            makeRecord(1, "", "Unknown", CallType.REJECTED, timestampMs = 5000L, numberPresentation = CallLog.Calls.PRESENTATION_RESTRICTED, callScreeningAppName = "Tasker"),
            makeRecord(2, "-1", "Unknown", CallType.REJECTED, timestampMs = 4000L, numberPresentation = CallLog.Calls.PRESENTATION_UNKNOWN, callScreeningAppName = "Tasker"),
            makeRecord(3, "", "Unknown", CallType.BLOCKED, timestampMs = 3000L, callScreeningAppName = "Tasker"),
            makeRecord(4, "-2", "Unknown", CallType.MISSED, timestampMs = 2000L)
        )

        val groupedAll = groupCallRecords(records, RecentsFilter.ALL, "")
        assertEquals(4, groupedAll.size)
        groupedAll.forEach { group ->
            assertEquals(1, group.calls.size)
        }

        val groupedBlocked = groupCallRecords(records, RecentsFilter.BLOCKED, "")
        assertEquals(1, groupedBlocked.size)
        assertEquals(CallType.BLOCKED, groupedBlocked[0].primary.type)

        val groupedRejected = groupCallRecords(records, RecentsFilter.REJECTED, "")
        assertEquals(2, groupedRejected.size)
        assertTrue(groupedRejected.all { it.primary.type == CallType.REJECTED })

        val groupedReceived = groupCallRecords(records, RecentsFilter.RECEIVED, "")
        assertTrue(groupedReceived.isEmpty())

        val searchedByScreener = groupCallRecords(records, RecentsFilter.ALL, "Tasker")
        assertEquals(3, searchedByScreener.size)
    }

    @Test
    fun verifyDateBucketingSplitsTodayYesterdayAndEarlierAcrossMidnight() {
        val nowCal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 13, 14, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val todayStartCal = (nowCal.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
        }
        val todayCallMs = todayStartCal.timeInMillis + 5 * 60_000L // 00:05 today
        val yesterdayCallMs = todayStartCal.timeInMillis - 5 * 60_000L // 23:55 yesterday
        val earlierCallMs = todayStartCal.timeInMillis - 48 * 3_600_000L // 2 days ago

        val records = listOf(
            makeRecord(1, "+15551112222", "Alice", CallType.INCOMING, timestampMs = todayCallMs),
            makeRecord(2, "+15551112222", "Alice", CallType.INCOMING, timestampMs = yesterdayCallMs),
            makeRecord(3, "+15553334444", "Bob", CallType.MISSED, timestampMs = earlierCallMs)
        )

        val sections = groupCallRecordsByDate(records, RecentsFilter.ALL, "", nowMs = nowCal.timeInMillis)
        assertEquals(3, sections.size)
        assertEquals(CallDateBucket.TODAY, sections[0].bucket)
        assertEquals(1, sections[0].groups.size)
        assertEquals(CallDateBucket.YESTERDAY, sections[1].bucket)
        assertEquals(1, sections[1].groups.size)
        assertEquals(CallDateBucket.EARLIER, sections[2].bucket)
        assertEquals(1, sections[2].groups.size)
    }

    @Test
    fun verifyConsecutiveSameNumberSameTypeMergesButInterleavedSplits() {
        val records = listOf(
            // Newest: two consecutive REJECTED calls from +15551234567 (different formatting)
            makeRecord(10, "+15551234567", "Spammer", CallType.REJECTED, timestampMs = 5000L),
            makeRecord(11, "555-123-4567", "Spammer", CallType.REJECTED, timestampMs = 4000L),
            // Same number but INCOMING earlier -> must NOT merge with REJECTED
            makeRecord(12, "+15551234567", "Spammer", CallType.INCOMING, timestampMs = 3000L),
            // Interleaved outgoing call to Bob
            makeRecord(13, "+15559990000", "Bob", CallType.OUTGOING, timestampMs = 2000L),
            // Earlier REJECTED call from Spammer separated by Bob & Incoming -> must NOT merge
            makeRecord(14, "+15551234567", "Spammer", CallType.REJECTED, timestampMs = 1000L)
        )

        val grouped = groupCallRecords(records, RecentsFilter.ALL, "")
        assertEquals(4, grouped.size)
        assertEquals(2, grouped[0].calls.size)
        assertEquals(CallType.REJECTED, grouped[0].primary.type)
        assertEquals(1, grouped[1].calls.size)
        assertEquals(CallType.INCOMING, grouped[1].primary.type)
        assertEquals(1, grouped[2].calls.size)
        assertEquals("Bob", grouped[2].primary.name)
        assertEquals(1, grouped[3].calls.size)
        assertEquals(CallType.REJECTED, grouped[3].primary.type)
    }

    @Test
    fun verifyMissedCallNotificationReceiverPostsAndCancelsCorrectly() {
        fakeCallLogProvider.seed(
            FakeCallLogRow(
                type = CallLog.Calls.MISSED_TYPE,
                number = "5550100",
                dateMs = 1_000L,
                newFlag = 1,
                isRead = 0
            ),
            FakeCallLogRow(
                type = CallLog.Calls.MISSED_TYPE,
                number = "5550199",
                dateMs = 2_000L,
                newFlag = 1,
                isRead = 0
            )
        )

        val receiver = MissedCallNotificationReceiver()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = shadowOf(nm)

        // Send inflated/wrong broadcast extras; receiver must trust only verified CallLog.Calls rows
        val showIntent = Intent(TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION).apply {
            putExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 12)
            putExtra(TelecomManager.EXTRA_NOTIFICATION_PHONE_NUMBER, "5559999")
        }
        receiver.onReceive(context, showIntent)
        val postedReady = awaitCondition {
            shadowNm.getNotification(MyInCallService.NOTIFICATION_ID_MISSED) != null
        }
        assertTrue("Expected missed call notification to be posted", postedReady)
        val posted = shadowNm.getNotification(MyInCallService.NOTIFICATION_ID_MISSED)
        assertNotNull("Expected missed call notification to be posted", posted)
        assertEquals("Notification count must come from CallLog.Calls, not inflated broadcast extra", 2, posted.number)

        val contentText = posted.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        assertTrue("Expected newest CallLog number 5550199 in text: $contentText", contentText.contains("5550199"))
        assertFalse("Must ignore broadcast extra number 5559999: $contentText", contentText.contains("5559999"))

        val contentIntent = shadowOf(posted.contentIntent).savedIntent
        assertEquals(Intent.ACTION_VIEW, contentIntent.action)
        assertEquals(CallLog.Calls.CONTENT_TYPE, contentIntent.type)
        assertTrue(contentIntent.getBooleanExtra("SHOW_CALL_LOG", false))

        val prefs = context.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE)
        assertTrue(prefs.getLong(MissedCallNotificationReceiver.PREF_LAST_TELECOM_MISSED_BROADCAST_MS, 0L) > 0L)

        // Receiving count = 0 must cancel notification cleanly
        val clearIntent = Intent(TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION).apply {
            putExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 0)
        }
        receiver.onReceive(context, clearIntent)
        assertNull(
            "Expected missed call notification to be cancelled when count=0",
            shadowNm.getNotification(MyInCallService.NOTIFICATION_ID_MISSED)
        )
    }

    @Test
    fun verifyPhantomRebootMissedCallBroadcastIsSuppressedWhenCallLogEmpty() {
        fakeCallLogProvider.seed(
            FakeCallLogRow(
                type = CallLog.Calls.INCOMING_TYPE,
                number = "5551111",
                dateMs = 3_000L,
                newFlag = 1,
                isRead = 0
            ),
            FakeCallLogRow(
                type = CallLog.Calls.OUTGOING_TYPE,
                number = "5552222",
                dateMs = 4_000L,
                newFlag = 0,
                isRead = 1
            ),
            FakeCallLogRow(
                type = CallLog.Calls.MISSED_TYPE,
                number = "5553333",
                dateMs = 5_000L,
                newFlag = 0,
                isRead = 0
            )
        )

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = shadowOf(nm)
        postStaleMissedNotification(nm)
        assertNotNull(shadowNm.getNotification(MyInCallService.NOTIFICATION_ID_MISSED))

        val receiver = MissedCallNotificationReceiver()
        val phantomIntent = Intent(TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION).apply {
            putExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 12)
            putExtra(TelecomManager.EXTRA_NOTIFICATION_PHONE_NUMBER, "5559999")
        }
        receiver.onReceive(context, phantomIntent)

        val cleared = awaitCondition {
            shadowNm.getNotification(MyInCallService.NOTIFICATION_ID_MISSED) == null
        }
        assertTrue("Expected phantom broadcast to cancel stale notification ID 2", cleared)
        assertEquals(1, fakeCallLogProvider.queryCount.get())
        assertTrue(fakeCallLogProvider.lastQuerySortOrder?.contains("DESC") == true)

        val prefs = context.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE)
        assertEquals(
            "Suppressed phantom broadcast must not stamp last Telecom broadcast time",
            0L,
            prefs.getLong(MissedCallNotificationReceiver.PREF_LAST_TELECOM_MISSED_BROADCAST_MS, 0L)
        )
    }

    @Test
    fun verifyMissedCallBroadcastSuppressedWhileDeviceLockedInDirectBoot() {
        fakeCallLogProvider.seed(
            FakeCallLogRow(
                type = CallLog.Calls.MISSED_TYPE,
                number = "5554444",
                dateMs = 6_000L,
                newFlag = 1,
                isRead = 0
            )
        )
        val userManager = context.getSystemService(UserManager::class.java)
        assertNotNull(userManager)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = shadowOf(nm)

        shadowOf(userManager).setUserUnlocked(false)
        try {
            val receiver = MissedCallNotificationReceiver()
            val bootIntent = Intent(TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION).apply {
                putExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 12)
                putExtra(TelecomManager.EXTRA_NOTIFICATION_PHONE_NUMBER, "5554444")
            }
            receiver.onReceive(context, bootIntent)

            assertEquals("Must not query CallLog while device is locked", 0, fakeCallLogProvider.queryCount.get())
            assertNull(shadowNm.getNotification(MyInCallService.NOTIFICATION_ID_MISSED))
            val prefs = context.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE)
            assertEquals(0L, prefs.getLong(MissedCallNotificationReceiver.PREF_LAST_TELECOM_MISSED_BROADCAST_MS, 0L))
        } finally {
            shadowOf(userManager).setUserUnlocked(true)
        }
    }

    @Test
    fun verifyPostUnlockSecondMissedCallBroadcastSuppressesWhenZeroUnreadMissed() {
        fakeCallLogProvider.seed(
            FakeCallLogRow(
                type = CallLog.Calls.INCOMING_TYPE,
                number = "5551111",
                dateMs = 3_000L,
                newFlag = 1,
                isRead = 0
            ),
            FakeCallLogRow(
                type = CallLog.Calls.MISSED_TYPE,
                number = "5553333",
                dateMs = 4_000L,
                newFlag = 0,
                isRead = 0
            )
        )
        val userManager = context.getSystemService(UserManager::class.java)
        assertNotNull(userManager)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = shadowOf(nm)
        val prefs = context.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE)
        val receiver = MissedCallNotificationReceiver()

        // Stage 1: Telecom fires broadcast #1 while locked in Direct Boot
        shadowOf(userManager).setUserUnlocked(false)
        try {
            val lockedIntent = Intent(TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION).apply {
                putExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 12)
                putExtra(TelecomManager.EXTRA_NOTIFICATION_PHONE_NUMBER, "5559999")
            }
            receiver.onReceive(context, lockedIntent)

            assertEquals("Locked broadcast must not query CallLog", 0, fakeCallLogProvider.queryCount.get())
            assertNull(shadowNm.getNotification(MyInCallService.NOTIFICATION_ID_MISSED))
            assertEquals(0L, prefs.getLong(MissedCallNotificationReceiver.PREF_LAST_TELECOM_MISSED_BROADCAST_MS, 0L))
        } finally {
            shadowOf(userManager).setUserUnlocked(true)
        }

        // Stage 2: User unlocks and Telecom fires a second phantom broadcast immediately after unlock
        postStaleMissedNotification(nm)
        val postUnlockIntent = Intent(TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION).apply {
            putExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 12)
            putExtra(TelecomManager.EXTRA_NOTIFICATION_PHONE_NUMBER, "5559999")
        }
        receiver.onReceive(context, postUnlockIntent)

        val cleared = awaitCondition {
            shadowNm.getNotification(MyInCallService.NOTIFICATION_ID_MISSED) == null
        }
        assertTrue("Second post-unlock phantom broadcast must clear stale notification ID 2", cleared)
        assertEquals(1, fakeCallLogProvider.queryCount.get())
        assertEquals(
            "Suppressed post-unlock broadcast must not stamp last Telecom broadcast time",
            0L,
            prefs.getLong(MissedCallNotificationReceiver.PREF_LAST_TELECOM_MISSED_BROADCAST_MS, 0L)
        )
    }

    @Test
    fun verifyPostUnlockNullCursorFailsClosedWithoutPosting() {
        fakeCallLogProvider.returnNullCursor = true
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = shadowOf(nm)
        val prefs = context.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE)
        val receiver = MissedCallNotificationReceiver()

        val postUnlockIntent = Intent(TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION).apply {
            putExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 8)
            putExtra(TelecomManager.EXTRA_NOTIFICATION_PHONE_NUMBER, "5557777")
        }
        receiver.onReceive(context, postUnlockIntent)

        val queried = awaitCondition { fakeCallLogProvider.queryCount.get() == 1 }
        assertTrue("Expected CallLog query attempt after unlock", queried)
        assertNull("Null CallLog cursor must fail closed without posting", shadowNm.getNotification(MyInCallService.NOTIFICATION_ID_MISSED))
        assertEquals(0L, prefs.getLong(MissedCallNotificationReceiver.PREF_LAST_TELECOM_MISSED_BROADCAST_MS, 0L))
    }

    @Test
    fun verifyMissedCallBroadcastSuppressedWhenReadCallLogDenied() {
        fakeCallLogProvider.seed(
            FakeCallLogRow(
                type = CallLog.Calls.MISSED_TYPE,
                number = "5556666",
                dateMs = 9_000L,
                newFlag = 1,
                isRead = 0
            )
        )
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = shadowOf(nm)
        val prefs = context.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE)

        shadowOf(context).denyPermissions(Manifest.permission.READ_CALL_LOG)
        try {
            val receiver = MissedCallNotificationReceiver()
            val intent = Intent(TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION).apply {
                putExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 2)
                putExtra(TelecomManager.EXTRA_NOTIFICATION_PHONE_NUMBER, "5556666")
            }
            receiver.onReceive(context, intent)

            assertEquals("Must not query CallLog without READ_CALL_LOG", 0, fakeCallLogProvider.queryCount.get())
            assertNull(shadowNm.getNotification(MyInCallService.NOTIFICATION_ID_MISSED))
            assertEquals(0L, prefs.getLong(MissedCallNotificationReceiver.PREF_LAST_TELECOM_MISSED_BROADCAST_MS, 0L))
        } finally {
            shadowOf(context).grantPermissions(Manifest.permission.READ_CALL_LOG)
        }
    }

    @Test
    fun verifyPostUnlockGenuineMissedCallIgnoresInflatedBroadcastCount() {
        fakeCallLogProvider.seed(
            FakeCallLogRow(
                type = CallLog.Calls.MISSED_TYPE,
                number = "5552468",
                dateMs = 10_000L,
                newFlag = 1,
                isRead = 0
            )
        )
        val userManager = context.getSystemService(UserManager::class.java)
        assertNotNull(userManager)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = shadowOf(nm)
        val prefs = context.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE)
        val receiver = MissedCallNotificationReceiver()

        // Locked broadcast #1 suppressed without stamping timestamp
        shadowOf(userManager).setUserUnlocked(false)
        try {
            receiver.onReceive(
                context,
                Intent(TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION).apply {
                    putExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 12)
                    putExtra(TelecomManager.EXTRA_NOTIFICATION_PHONE_NUMBER, "5559999")
                }
            )
            assertEquals(0L, prefs.getLong(MissedCallNotificationReceiver.PREF_LAST_TELECOM_MISSED_BROADCAST_MS, 0L))
        } finally {
            shadowOf(userManager).setUserUnlocked(true)
        }

        // Post-unlock broadcast #2 carries inflated count & wrong caller; DB has 1 real missed call
        receiver.onReceive(
            context,
            Intent(TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION).apply {
                putExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 12)
                putExtra(TelecomManager.EXTRA_NOTIFICATION_PHONE_NUMBER, "5559999")
            }
        )

        val postedReady = awaitCondition {
            shadowNm.getNotification(MyInCallService.NOTIFICATION_ID_MISSED) != null
        }
        assertTrue("Expected verified post-unlock missed call notification", postedReady)
        val posted = shadowNm.getNotification(MyInCallService.NOTIFICATION_ID_MISSED)
        assertNotNull(posted)
        assertEquals(1, posted.number)
        val contentText = posted.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        assertTrue("Expected verified caller 5552468 in text: $contentText", contentText.contains("5552468"))
        assertFalse("Must ignore stale extra 5559999: $contentText", contentText.contains("5559999"))
        assertTrue(prefs.getLong(MissedCallNotificationReceiver.PREF_LAST_TELECOM_MISSED_BROADCAST_MS, 0L) > 0L)
    }

    @Test
    fun verifyBroadcastCountZeroWhileLockedDoesNotStampTimestamp() {
        val userManager = context.getSystemService(UserManager::class.java)
        assertNotNull(userManager)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = shadowOf(nm)
        val prefs = context.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE)
        postStaleMissedNotification(nm)

        shadowOf(userManager).setUserUnlocked(false)
        try {
            MissedCallNotificationReceiver().onReceive(
                context,
                Intent(TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION).apply {
                    putExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 0)
                }
            )
            assertNull(shadowNm.getNotification(MyInCallService.NOTIFICATION_ID_MISSED))
            assertEquals(
                "Locked count=0 broadcast must not stamp last Telecom broadcast timestamp",
                0L,
                prefs.getLong(MissedCallNotificationReceiver.PREF_LAST_TELECOM_MISSED_BROADCAST_MS, 0L)
            )
        } finally {
            shadowOf(userManager).setUserUnlocked(true)
        }
    }

    @Test
    fun verifyPostMissedCallNotificationHidesCallbackForUnknownAndAnonymousValues() {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = shadowOf(nm)
        val hiddenInputs = listOf("private", "restricted", "anonymous", "p", "0", "-1", "Unknown", "")

        for (raw in hiddenInputs) {
            MissedCallNotificationReceiver.postMissedCallNotification(
                context = context,
                nm = nm,
                count = 1,
                rawNumber = raw,
                displayName = context.getString(R.string.unknown)
            )
            val posted = shadowNm.getNotification(MyInCallService.NOTIFICATION_ID_MISSED)
            assertNotNull("Expected notification for input '$raw'", posted)
            assertTrue(
                "Hidden/anonymous value '$raw' must not attach a Call Back action",
                posted.actions.isNullOrEmpty()
            )
        }

        MissedCallNotificationReceiver.postMissedCallNotification(
            context = context,
            nm = nm,
            count = 1,
            rawNumber = "5551234",
            displayName = context.getString(R.string.unknown),
            numberPresentation = CallLog.Calls.PRESENTATION_RESTRICTED
        )
        val restricted = shadowNm.getNotification(MyInCallService.NOTIFICATION_ID_MISSED)
        assertNotNull(restricted)
        assertTrue(
            "PRESENTATION_RESTRICTED must not attach a Call Back action even when raw string is non-empty",
            restricted.actions.isNullOrEmpty()
        )
    }

    @Test
    fun verifyClearMissedCallNotificationsMarksUnreadMissedRowsRead() {
        val unreadMissed = FakeCallLogRow(
            type = CallLog.Calls.MISSED_TYPE,
            number = "5551001",
            dateMs = 7_000L,
            newFlag = 1,
            isRead = 0
        )
        val halfClearedMissed = FakeCallLogRow(
            type = CallLog.Calls.MISSED_TYPE,
            number = "5551002",
            dateMs = 6_500L,
            newFlag = 0,
            isRead = 0
        )
        val incomingRow = FakeCallLogRow(
            type = CallLog.Calls.INCOMING_TYPE,
            number = "5551003",
            dateMs = 6_000L,
            newFlag = 1,
            isRead = 0
        )
        fakeCallLogProvider.seed(unreadMissed, halfClearedMissed, incomingRow)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = shadowOf(nm)
        postStaleMissedNotification(nm)

        MissedCallNotificationReceiver.clearMissedCallNotifications(context)
        assertNull(
            "Notification ID 2 must cancel immediately",
            shadowNm.getNotification(MyInCallService.NOTIFICATION_ID_MISSED)
        )

        val updated = awaitCondition { fakeCallLogProvider.updateCount.get() > 0 }
        assertTrue("Expected CallLog.Calls.update to run asynchronously", updated)
        assertEquals(0, unreadMissed.newFlag)
        assertEquals(1, unreadMissed.isRead)
        assertEquals(0, halfClearedMissed.newFlag)
        assertEquals(1, halfClearedMissed.isRead)
        assertEquals("Non-missed row must remain untouched", 1, incomingRow.newFlag)
        assertEquals("Non-missed row must remain untouched", 0, incomingRow.isRead)
    }

    @Test
    fun verifyMissedCallBroadcastUsesUnknownForRestrictedPresentation() {
        fakeCallLogProvider.seed(
            FakeCallLogRow(
                type = CallLog.Calls.MISSED_TYPE,
                number = "-1",
                presentation = CallLog.Calls.PRESENTATION_RESTRICTED,
                dateMs = 8_000L,
                newFlag = 1,
                isRead = 0
            )
        )

        val receiver = MissedCallNotificationReceiver()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = shadowOf(nm)

        val intent = Intent(TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION).apply {
            putExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 1)
            putExtra(TelecomManager.EXTRA_NOTIFICATION_PHONE_NUMBER, "5558888")
        }
        receiver.onReceive(context, intent)

        val postedReady = awaitCondition {
            shadowNm.getNotification(MyInCallService.NOTIFICATION_ID_MISSED) != null
        }
        assertTrue("Expected notification for verified restricted missed call", postedReady)
        val posted = shadowNm.getNotification(MyInCallService.NOTIFICATION_ID_MISSED)
        assertNotNull(posted)
        assertEquals(1, posted.number)

        val unknownLabel = context.getString(R.string.unknown)
        val contentText = posted.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        assertTrue("Expected '$unknownLabel' in text: $contentText", contentText.contains(unknownLabel))
        assertFalse("Must ignore broadcast extra 5558888: $contentText", contentText.contains("5558888"))
        assertTrue("Restricted missed call must not show a Call Back action", posted.actions.isNullOrEmpty())
    }

    @Test
    fun verifyManifestResolvesCallLogViewIntentAndTelecomBroadcast() {
        val pm = context.packageManager

        val viewDirIntent = Intent(Intent.ACTION_VIEW).apply {
            type = CallLog.Calls.CONTENT_TYPE
        }
        val activities = pm.queryIntentActivities(viewDirIntent, 0)
        assertTrue(
            "MainActivity must resolve ACTION_VIEW vnd.android.cursor.dir/calls",
            activities.any { it.activityInfo.name == MainActivity::class.java.name }
        )

        val missedBroadcastIntent = Intent(TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION)
        val receivers = pm.queryBroadcastReceivers(missedBroadcastIntent, 0)
        assertTrue(
            "MissedCallNotificationReceiver must resolve ACTION_SHOW_MISSED_CALLS_NOTIFICATION",
            receivers.any { it.activityInfo.name == MissedCallNotificationReceiver::class.java.name }
        )
    }

    @Test
    fun verifyMainActivityOpensRecentsTabForActionViewCallLog() {
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            type = CallLog.Calls.CONTENT_TYPE
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java, launchIntent).setup()
        val activity = controller.get()
        shadowOf(Looper.getMainLooper()).idle()

        val vm = ViewModelProvider(activity)[DialerViewModel::class.java]
        val recentsTabIndex = listOf(
            vm.tabSlotLeft.value,
            vm.tabSlotMiddle.value,
            vm.tabSlotRight.value
        ).indexOf("RECENTS").coerceAtLeast(0)

        assertEquals(recentsTabIndex, vm.selectedTab.value)
        controller.pause().stop().destroy()
    }

    @Test
    fun verifyDatabaseMigration10To11AddsScreeningColumnsSafely() {
        val helperFactory = FrameworkSQLiteOpenHelperFactory()
        val callback = object : SupportSQLiteOpenHelper.Callback(10) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS call_history (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        number TEXT NOT NULL,
                        label TEXT NOT NULL,
                        timestamp TEXT NOT NULL,
                        type TEXT NOT NULL,
                        avatarText TEXT NOT NULL,
                        avatarBgValue INTEGER NOT NULL,
                        avatarTextColorValue INTEGER NOT NULL,
                        duration INTEGER NOT NULL,
                        hasVoicemail INTEGER NOT NULL,
                        photoUri TEXT NOT NULL,
                        timestampMs INTEGER NOT NULL,
                        isVerified INTEGER NOT NULL,
                        simSlot INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO call_history (name, number, label, timestamp, type, avatarText, avatarBgValue, avatarTextColorValue, duration, hasVoicemail, photoUri, timestampMs, isVerified, simSlot)
                    VALUES ('Alice', '5551234', 'Mobile', '10:00', 'MISSED', 'A', 1, 2, 0, 0, '', 1700000000000, 0, 1)
                    """.trimIndent()
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
        }

        val helper = helperFactory.create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null) // in-memory SQLite DB
                .callback(callback)
                .build()
        )
        val db = helper.writableDatabase
        AppDatabase.MIGRATION_10_11.migrate(db)

        db.query("SELECT numberPresentation, blockReason, callScreeningAppName FROM call_history WHERE name = 'Alice'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
            assertEquals(0, cursor.getInt(1))
            assertEquals("", cursor.getString(2))
        }
        helper.close()
    }
}
