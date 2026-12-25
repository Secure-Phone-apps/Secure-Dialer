/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.CallType
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CallLogCacheAndInstantRecentsTest {

    private lateinit var context: Application

    private fun createTestRecord(id: Int, number: String = "+1234567890", name: String = "Test Contact"): CallRecord {
        return CallRecord(
            id = id,
            name = name,
            number = number,
            label = "Mobile",
            timestamp = "Just now",
            type = CallType.INCOMING,
            avatarText = "TC",
            avatarBgValue = 0xFF4CAF50,
            avatarTextColorValue = 0xFFFFFFFF,
            duration = 45L,
            hasVoicemail = false,
            timestampMs = System.currentTimeMillis() - id * 1000L
        )
    }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        CallLogCache.resetForTesting()
    }

    @Test
    fun `CallLogCache starts empty and updates correctly`() {
        assertTrue(CallLogCache.getSnapshot().isEmpty())
        val records = listOf(createTestRecord(1), createTestRecord(2))
        CallLogCache.update(records, context)
        assertEquals(2, CallLogCache.getSnapshot().size)
        assertEquals(1, CallLogCache.getSnapshot()[0].id)
    }

    @Test
    fun `CallLogCache prependRecord adds record to the front immediately`() {
        val r1 = createTestRecord(1, name = "First")
        val r2 = createTestRecord(2, name = "Second")
        CallLogCache.update(listOf(r1), context)

        CallLogCache.prependRecord(r2, context)
        val snapshot = CallLogCache.getSnapshot()
        assertEquals(2, snapshot.size)
        assertEquals(2, snapshot[0].id)
        assertEquals("Second", snapshot[0].name)
    }

    @Test
    fun `CallLogCache removeRecord removes targeted record immediately`() {
        val r1 = createTestRecord(101)
        val r2 = createTestRecord(102)
        CallLogCache.update(listOf(r1, r2), context)

        CallLogCache.removeRecord(101, context)
        val snapshot = CallLogCache.getSnapshot()
        assertEquals(1, snapshot.size)
        assertEquals(102, snapshot[0].id)
    }

    @Test
    fun `CallLogCache persists and recovers across re-initialization`() {
        val r1 = createTestRecord(501, name = "Persisted Contact")
        CallLogCache.update(listOf(r1), context)

        // Reset memory state but keep disk file
        val diskRecord = CallLogCache.getSnapshot()[0]
        assertEquals("Persisted Contact", diskRecord.name)

        CallLogCache.resetForTesting()
        assertTrue(CallLogCache.getSnapshot().isEmpty())

        CallLogCache.init(context)
        assertEquals(1, CallLogCache.getSnapshot().size)
        assertEquals("Persisted Contact", CallLogCache.getSnapshot()[0].name)
    }

    @Test
    fun `DialerViewModel starts with CallLogCache snapshot immediately on frame zero`() {
        val sample = listOf(createTestRecord(99, name = "Instant Contact"))
        CallLogCache.update(sample, context)

        val vm = DialerViewModel(context)
        assertEquals(1, vm.allCallHistoryFlow.value.size)
        assertEquals("Instant Contact", vm.allCallHistoryFlow.value[0].name)
        assertFalse("isLoadingPermissions must be false on startup when evaluated", vm.isLoadingPermissions.value)
        assertTrue("isCallLogInitialLoadComplete must be true when cache is populated", vm.isCallLogInitialLoadComplete.value)
    }

    @Test
    fun `CallLogCache update emptyList clears memory and disk cache`() {
        val records = listOf(createTestRecord(701, name = "Stale One"), createTestRecord(702, name = "Stale Two"))
        CallLogCache.update(records, context)
        CallLogCache.awaitDiskPersistenceForTesting()
        assertEquals(2, CallLogCache.getSnapshot().size)

        CallLogCache.update(emptyList(), context)
        assertTrue("In-memory cache must be cleared immediately", CallLogCache.getSnapshot().isEmpty())
        CallLogCache.awaitDiskPersistenceForTesting()

        CallLogCache.resetForTesting()
        CallLogCache.init(context)
        assertTrue("Disk cache must remain empty after re-init", CallLogCache.getSnapshot().isEmpty())
    }

    @Test
    fun `CallLogCache clear removes memory and disk cache`() {
        CallLogCache.update(listOf(createTestRecord(801, name = "Cleared Contact")), context)
        CallLogCache.awaitDiskPersistenceForTesting()
        assertEquals(1, CallLogCache.getSnapshot().size)

        CallLogCache.clear(context)
        assertTrue("In-memory cache must be empty after clear()", CallLogCache.getSnapshot().isEmpty())
        CallLogCache.awaitDiskPersistenceForTesting()

        CallLogCache.resetForTesting()
        CallLogCache.init(context)
        assertTrue("Disk cache must be empty after clear() and re-init", CallLogCache.getSnapshot().isEmpty())
    }
}
