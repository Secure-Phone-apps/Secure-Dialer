/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.Manifest
import android.app.Application
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.telecom.TelecomManager
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.model.BlockedNumber
import io.github.securephoneapps.securedialer.model.SpamNumber
import io.github.securephoneapps.securedialer.util.BlockedNumberContractManager
import io.github.securephoneapps.securedialer.util.FakeCallReceiver
import io.github.securephoneapps.securedialer.util.IncomingCallDisplayMode
import io.github.securephoneapps.securedialer.util.LockScreenCallPolicy
import io.github.securephoneapps.securedialer.util.OutgoingCallDisconnectCoordinator
import io.github.securephoneapps.securedialer.util.OutgoingCallPlacementCoordinator
import io.github.securephoneapps.securedialer.util.UssdManager
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Option1TelephonyHardeningTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        BlockedNumberContractManager.invalidateCaches()
        UssdManager.dismissDialog()
    }

    @After
    fun tearDown() {
        BlockedNumberContractManager.invalidateCaches()
        UssdManager.dismissDialog()
    }

    @Test
    fun fakeCallReceiver_usesHighImportanceShadeChannelAndDeletesLegacyDefaultChannel() {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                "incoming_calls_channel_shade",
                "Legacy Shade",
                NotificationManager.IMPORTANCE_DEFAULT
            )
        )

        val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        val km = app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        @Suppress("DEPRECATION")
        Shadows.shadowOf(pm).setIsInteractive(false)
        Shadows.shadowOf(km).setKeyguardLocked(true)
        LockScreenCallPolicy.setIncomingDisplayModeScreenOff(app, IncomingCallDisplayMode.FULL_SCREEN)

        val intent = Intent(app, FakeCallReceiver::class.java).apply {
            putExtra("caller_name", "Mom")
            putExtra("caller_number", "+15550199")
        }
        FakeCallReceiver().onReceive(app, intent)

        assertNull(
            "Legacy IMPORTANCE_DEFAULT shade channel must be removed",
            nm.getNotificationChannel("incoming_calls_channel_shade")
        )
        val v2Channel = nm.getNotificationChannel("incoming_calls_channel_shade_v2")
        assertNotNull(v2Channel)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, v2Channel?.importance)

        val posted = Shadows.shadowOf(nm).getNotification(FakeCallReceiver.NOTIFICATION_ID)
        assertNotNull(posted)
        assertEquals("incoming_calls_channel_shade_v2", posted.channelId)
        assertNotNull("Full-screen intent must attach cleanly on IMPORTANCE_HIGH channel", posted.fullScreenIntent)
        @Suppress("DEPRECATION")
        assertEquals(NotificationCompat.PRIORITY_MAX, posted.priority)
    }

    @Test
    fun blockedAndSpamCandidateSql_handlesLargeListsAndWildcardsWithinBudget() = runBlocking {
        val db = AppDatabase.getDatabase(app)
        val dao = db.dialerDao()

        val bulkSpam = (1..1500).map { idx ->
            SpamNumber(number = "+1900555%04d".format(idx), label = "Spam")
        }
        dao.insertSpamNumbers(bulkSpam)
        dao.insertSpamNumber(SpamNumber(number = "*888777*", label = "Wildcard"))
        dao.insertBlockedNumber(BlockedNumber(number = "+44 20 7946 0958"))

        assertTrue(BlockedNumberContractManager.shouldBlockIncomingCall(app, "02079460958", dao))
        assertTrue(BlockedNumberContractManager.shouldBlockIncomingCall(app, "+1 (900) 555-1499", dao))
        assertTrue(BlockedNumberContractManager.shouldBlockIncomingCall(app, "+1-888-777-0199", dao))
        assertFalse(BlockedNumberContractManager.shouldBlockIncomingCall(app, "+15550001234", dao))
        assertFalse(BlockedNumberContractManager.shouldBlockIncomingCall(app, "911", dao))
        assertFalse(BlockedNumberContractManager.shouldBlockIncomingCall(app, "112", dao))
    }

    @Test
    fun ussdManager_handlesCode06WithoutCrashingAndFallsBackCleanlyWhenMmiUnsupported() {
        val tm = app.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        // Default Robolectric TelecomManager does not claim support for handleMmi -> falls back cleanly
        val handled = UssdManager.handleUssdOrMmi(app, "*#06#")
        assertTrue(handled)
        assertNotNull(tm)
        assertNotNull(UssdManager.ussdDialogData.value)
    }

    @Test
    fun outgoingCallPlacement_clearsPlacementWindowOnTotalFailure() {
        val disconnectCoordinator = OutgoingCallDisconnectCoordinator()
        // Without CALL_PHONE permission or Telecom handler in unprivileged Robolectric, placeCall/ACTION_CALL both fail
        OutgoingCallPlacementCoordinator.placeCall(
            context = app,
            number = "+15550123456",
            preferredSim = "Ask",
            currentCall = null,
            disconnectCoordinator = disconnectCoordinator,
            onSimSlotResolved = {},
            preResolvedActiveSims = emptyList()
        )
        assertFalse(disconnectCoordinator.isInPreAttachPlacementWindow())
    }
}
