/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.data.DialerDao
import io.github.securephoneapps.securedialer.model.AppSetting
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Batch3TelephonyAudioAndRecordingTest {

    private lateinit var context: Application
    private lateinit var memoryDb: AppDatabase
    private lateinit var dao: DialerDao

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        CallManager.releaseToneGenerator()
        memoryDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = memoryDb.dialerDao()
    }

    @After
    fun tearDown() {
        CallManager.releaseToneGenerator()
        memoryDb.close()
    }

    @Test
    fun `upsertCnapSettingCapped caps cnap rows at 200 without deleting non-cnap or underscore-like keys`() = runBlocking {
        dao.insertSetting(AppSetting("theme_preference", "amoled"))
        dao.insertSetting(AppSetting("is_auto_export_recordings_enabled", "true"))
        dao.insertSetting(AppSetting("cnapX_unrelated", "must_survive_like_escape"))

        // Insert 225 CNAP rows (1..225)
        for (i in 1..225) {
            dao.upsertCnapSettingCapped(
                key = "cnap_${1000 + i}",
                value = "Caller $i"
            )
        }

        val allSettings = dao.getAllSettingsList()
        val cnapRows = allSettings.filter { it.key.startsWith("cnap_") }

        assertEquals(DialerDao.MAX_CACHED_CNAP_ENTRIES, cnapRows.size)
        assertNull("Oldest CNAP #1 should be pruned", dao.getSetting("cnap_1001"))
        assertNull("Oldest CNAP #25 should be pruned", dao.getSetting("cnap_1025"))
        assertEquals("Caller 26", dao.getSetting("cnap_1026"))
        assertEquals("Caller 225", dao.getSetting("cnap_1225"))

        // Non-CNAP settings including `cnapX_unrelated` must never be pruned
        assertEquals("amoled", dao.getSetting("theme_preference"))
        assertEquals("true", dao.getSetting("is_auto_export_recordings_enabled"))
        assertEquals("must_survive_like_escape", dao.getSetting("cnapX_unrelated"))

        // Refresh cnap_1026 so its rowid becomes newest, then insert one more entry
        dao.upsertCnapSettingCapped("cnap_1026", "Caller 26 Refreshed")
        dao.upsertCnapSettingCapped("cnap_9999", "Newest Caller")

        assertEquals("Caller 26 Refreshed", dao.getSetting("cnap_1026"))
        assertNull("Now-oldest CNAP #27 should be evicted instead of refreshed #26", dao.getSetting("cnap_1027"))
        assertEquals("Newest Caller", dao.getSetting("cnap_9999"))
    }

    @Test
    fun `CallManager releases local ToneGenerator cleanly on updateCall null and onInCallServiceUnbound`() {
        val controller = Robolectric.buildService(MyInCallService::class.java).create()
        val service = controller.get()
        try {
            CallManager.inCallService = service

            // Ensure releaseToneGenerator & updateCall(null) cleanly tear down ToneGenerator without throwing
            CallManager.updateCall(null)
            assertFalse(CallManager.hasActiveToneGeneratorForTest())

            CallManager.onInCallServiceUnbound(service)
            assertFalse(CallManager.hasActiveToneGeneratorForTest())
        } finally {
            controller.destroy()
        }
    }
}
