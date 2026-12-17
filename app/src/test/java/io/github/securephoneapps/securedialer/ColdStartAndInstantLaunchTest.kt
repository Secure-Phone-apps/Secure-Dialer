/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.app.Application
import android.content.res.Configuration
import android.util.TypedValue
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.CallType
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.MultiSimManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ColdStartAndInstantLaunchTest {

    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        CallLogCache.resetForTesting()
        AppDatabase.resetForTesting()
    }

    @After
    fun tearDown() {
        CallLogCache.resetForTesting()
        AppDatabase.resetForTesting()
    }

    private fun sampleRecord(id: Int, name: String = "Caller $id"): CallRecord = CallRecord(
        id = id,
        name = name,
        number = "+1555000100$id",
        label = "Mobile",
        timestamp = "12:00 PM",
        type = CallType.INCOMING,
        avatarText = "C$id",
        avatarBgValue = 0xFF4CAF50,
        avatarTextColorValue = 0xFFFFFFFF,
        duration = 30L,
        hasVoicemail = false,
        timestampMs = 1_700_000_000_000L + id * 1_000L
    )

    @Test
    fun `splash and window themes avoid transparent splash background and suppress center logo`() {
        val emptySplashDrawable = ContextCompat.getDrawable(context, R.drawable.ic_splash_empty)
        assertNotNull("ic_splash_empty drawable must resolve cleanly", emptySplashDrawable)

        val lightBg = ContextCompat.getColor(context, R.color.startup_window_bg)
        assertNotEquals("Light startup_window_bg must be opaque", 0, lightBg ushr 24)

        val nightConfig = Configuration(context.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
        }
        val nightContext = context.createConfigurationContext(nightConfig)
        val darkBg = ContextCompat.getColor(nightContext, R.color.startup_window_bg)
        assertNotEquals("Dark startup_window_bg must be opaque", 0, darkBg ushr 24)
        assertNotEquals("Light and dark startup window colors must adapt properly", lightBg, darkBg)

        // Check resolved theme attribute on API 31+
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val tv = TypedValue()
        assertTrue(activity.theme.resolveAttribute(android.R.attr.windowSplashScreenBackground, tv, true))
        assertNotEquals(
            "windowSplashScreenBackground must never coerce to transparent",
            android.R.color.transparent,
            tv.resourceId
        )
        assertTrue(activity.theme.resolveAttribute(android.R.attr.windowSplashScreenAnimatedIcon, tv, true))
        assertEquals(R.drawable.ic_splash_empty, tv.resourceId)
    }

    @Test
    fun `readyDatabaseFlow emits active database cleanly without throwing`() = runBlocking {
        val db = AppDatabase.readyDatabaseFlow(context).first()
        assertNotNull(db)
        assertNotNull(AppDatabase.peekDatabaseOrNull())
    }

    @Test
    fun `CallLogCache awaitDiskLoad coordinates background initialization and updates state`() = runBlocking {
        val rec = sampleRecord(77, "Fast Disk Caller")
        CallLogCache.update(listOf(rec), context)
        CallLogCache.awaitDiskPersistenceForTesting()

        CallLogCache.resetForTesting()
        assertFalse(CallLogCache.diskLoadFinishedFlow.value)
        assertTrue(CallLogCache.getSnapshot().isEmpty())

        val job = launch(Dispatchers.IO) {
            CallLogCache.init(context)
        }
        CallLogCache.awaitDiskLoad(context)
        job.join()

        assertTrue(CallLogCache.diskLoadFinishedFlow.value)
        assertEquals(1, CallLogCache.getSnapshot().size)
        assertEquals("Fast Disk Caller", CallLogCache.getSnapshot()[0].name)
    }

    @Test
    fun `DialerViewModel exposes cached call logs immediately and keeps load state consistent`() = runBlocking {
        val rec = sampleRecord(88, "Zero Frame Caller")
        CallLogCache.update(listOf(rec), context)

        val vm = DialerViewModel(context)
        assertEquals(1, vm.allCallHistoryFlow.value.size)
        assertEquals("Zero Frame Caller", vm.allCallHistoryFlow.value[0].name)
        assertTrue(vm.isCallLogInitialLoadComplete.value)
    }

    @Test
    fun `MultiSimManager caches physical SIM count after lookup`() {
        val count = MultiSimManager.getPhysicalSimCount(context)
        assertTrue(count >= 1)
        assertEquals(count, MultiSimManager.getCachedPhysicalSimCountOrDefault(1))
    }

    @Test
    fun `MainActivity launches cleanly on cold start without throwing`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        assertNotNull(activity)
        assertFalse(activity.isFinishing)
    }
}
