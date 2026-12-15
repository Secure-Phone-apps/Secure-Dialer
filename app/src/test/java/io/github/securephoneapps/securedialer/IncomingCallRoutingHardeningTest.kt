/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.Manifest
import android.app.Application
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.os.PowerManager
import android.telecom.Call
import android.telecom.TelecomManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.model.BlockedNumber
import io.github.securephoneapps.securedialer.ui.components.DefaultDialerGuideDialog
import io.github.securephoneapps.securedialer.ui.theme.MyApplicationTheme
import io.github.securephoneapps.securedialer.ui.theme.ThemeMode
import io.github.securephoneapps.securedialer.util.CallScreenPermissionHelper
import io.github.securephoneapps.securedialer.util.InCallNotificationCoordinator
import io.github.securephoneapps.securedialer.util.IncomingCallDisplayMode
import io.github.securephoneapps.securedialer.util.IncomingCallPresentationDecision
import io.github.securephoneapps.securedialer.util.LockScreenCallPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowRoleManager
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IncomingCallRoutingHardeningTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application

    @Implements(Call.Details::class)
    class ShadowCallDetails {
        var fakeHandle: Uri? = null
        var fakeCallerDisplayName: String? = null
        var fakeDirection: Int = Call.Details.DIRECTION_INCOMING
        var fakeState: Int = Call.STATE_RINGING
        var fakePresentation: Int = TelecomManager.PRESENTATION_ALLOWED

        @Implementation
        fun getHandle(): Uri? = fakeHandle

        @Implementation
        fun getCallerDisplayName(): String? = fakeCallerDisplayName

        @Implementation
        fun getCallDirection(): Int = fakeDirection

        @Implementation
        fun getState(): Int = fakeState

        @Implementation
        fun getHandlePresentation(): Int = fakePresentation
    }

    @Implements(Call::class)
    class ShadowTelecomCall {
        var fakeState: Int = Call.STATE_NEW
        var fakeDetails: Call.Details? = null
        var rejectedCount: Int = 0
        var disconnectedCount: Int = 0
        private val callbacks = CopyOnWriteArrayList<Call.Callback>()

        @Implementation
        fun getState(): Int = fakeState

        @Implementation
        fun getDetails(): Call.Details? = fakeDetails

        @Implementation
        fun getChildren(): List<Call> = emptyList()

        @Implementation
        fun getParent(): Call? = null

        @Implementation
        fun registerCallback(callback: Call.Callback) {
            if (!callbacks.contains(callback)) callbacks.add(callback)
        }

        @Implementation
        fun unregisterCallback(callback: Call.Callback) {
            callbacks.remove(callback)
        }

        @Implementation
        fun reject(rejectWithMessage: Boolean, textMessage: String?) {
            rejectedCount++
            fakeState = Call.STATE_DISCONNECTED
            (fakeDetails?.let { Shadow.extract<ShadowCallDetails>(it) })?.fakeState = Call.STATE_DISCONNECTED
        }

        @Implementation
        fun disconnect() {
            disconnectedCount++
            fakeState = Call.STATE_DISCONNECTED
            (fakeDetails?.let { Shadow.extract<ShadowCallDetails>(it) })?.fakeState = Call.STATE_DISCONNECTED
        }

        fun dispatchStateChanged(call: Call, newState: Int) {
            fakeState = newState
            (fakeDetails?.let { Shadow.extract<ShadowCallDetails>(it) })?.fakeState = newState
            for (cb in callbacks.toList()) {
                cb.onStateChanged(call, newState)
            }
        }
    }

    private fun drainMainLooperUntil(timeoutMs: Long = 2_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(20L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun buildShadowedCall(
        initialState: Int,
        number: String,
        direction: Int = Call.Details.DIRECTION_INCOMING,
        callerDisplayName: String? = null
    ): Pair<Call, ShadowTelecomCall> {
        val details = Shadow.newInstanceOf(Call.Details::class.java)
        val shadowDetails = Shadow.extract<ShadowCallDetails>(details)
        shadowDetails.fakeHandle = if (number.isNotEmpty()) Uri.fromParts("tel", number, null) else null
        shadowDetails.fakeCallerDisplayName = callerDisplayName
        shadowDetails.fakeDirection = direction
        shadowDetails.fakeState = initialState
        shadowDetails.fakePresentation = TelecomManager.PRESENTATION_ALLOWED

        val call = Shadow.newInstanceOf(Call::class.java)
        val shadowCall = Shadow.extract<ShadowTelecomCall>(call)
        shadowCall.fakeState = initialState
        shadowCall.fakeDetails = details
        return call to shadowCall
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        CallManager.disconnectCoordinator.reset()
        CallManager.calls.value.forEach { CallManager.removeCall(it) }
        CallManager.updateCall(null)
        app.getSharedPreferences(LockScreenCallPolicy.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        runBlocking(Dispatchers.IO) {
            AppDatabase.getDatabase(app).clearAllTables()
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun tearDown() {
        composeRule.mainClock.autoAdvance = true
        CallManager.calls.value.forEach { CallManager.removeCall(it) }
        CallManager.updateCall(null)
        app.getSharedPreferences(LockScreenCallPolicy.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        runBlocking(Dispatchers.IO) {
            AppDatabase.getDatabase(app).clearAllTables()
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    @Config(shadows = [ShadowTelecomCall::class, ShadowCallDetails::class])
    fun `stateNew incoming call transitioning to stateRinging promotes foreground incoming UI cleanly`() {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        val km = app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        @Suppress("DEPRECATION")
        Shadows.shadowOf(pm).setIsInteractive(false)
        Shadows.shadowOf(km).setKeyguardLocked(true)
        LockScreenCallPolicy.setIncomingDisplayModeScreenOff(app, IncomingCallDisplayMode.FULL_SCREEN)

        val controller = Robolectric.buildService(MyInCallService::class.java).create()
        val service = controller.get()
        try {
            val (call, shadowCall) = buildShadowedCall(
                initialState = Call.STATE_NEW,
                number = "+15550142",
                direction = Call.Details.DIRECTION_INCOMING,
                callerDisplayName = "VoLTE Caller"
            )

            // 1. Call attaches in STATE_NEW (common VoLTE/IMS behavior): must NOT post "Ongoing call" yet
            service.onCallAdded(call)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val activeWhilePreRinging = Shadows.shadowOf(nm).getNotification(MyInCallService.NOTIFICATION_ID_ACTIVE)
            assertEquals("Incoming STATE_NEW must not prematurely show active call notification", null, activeWhilePreRinging)

            // 2. Telecom moves the call to STATE_RINGING -> must trigger incoming notification + FGS + InCallActivity
            shadowCall.dispatchStateChanged(call, Call.STATE_RINGING)
            val shadowService = Shadows.shadowOf(service)
            drainMainLooperUntil { shadowService.lastForegroundNotification != null }

            val fgsNotif = shadowService.lastForegroundNotification
            assertNotNull("Ringing incoming call must promote service to foreground", fgsNotif)
            assertEquals(MyInCallService.NOTIFICATION_ID_INCOMING, shadowService.lastForegroundNotificationId)
            assertNotNull("Full-screen locked incoming call must attach fullScreenIntent", fgsNotif.fullScreenIntent)
            assertEquals(MyInCallService.CHANNEL_INCOMING_SHADE, fgsNotif.channelId)

            val started = Shadows.shadowOf(app).nextStartedActivity
            assertNotNull("Locked full-screen incoming call should launch InCallActivity", started)
            assertEquals(InCallActivity::class.java.name, started.component?.className)
        } finally {
            controller.destroy()
        }
    }

    @Test
    @Config(shadows = [ShadowTelecomCall::class, ShadowCallDetails::class])
    fun `ringing incoming call launches InCallActivity fallback when notifications are disabled`() {
        val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        val km = app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        @Suppress("DEPRECATION")
        Shadows.shadowOf(pm).setIsInteractive(true)
        Shadows.shadowOf(km).setKeyguardLocked(false)
        // User selected banner-only mode while unlocked, BUT notifications are blocked by OS
        LockScreenCallPolicy.setIncomingDisplayModeScreenOn(app, IncomingCallDisplayMode.NOTIFICATION)
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        Shadows.shadowOf(nm).setNotificationsEnabled(false)

        val controller = Robolectric.buildService(MyInCallService::class.java).create()
        val service = controller.get()
        try {
            val (call, _) = buildShadowedCall(
                initialState = Call.STATE_RINGING,
                number = "+15550177",
                direction = Call.Details.DIRECTION_INCOMING
            )

            service.onCallAdded(call)
            drainMainLooperUntil { Shadows.shadowOf(app).peekNextStartedActivity() != null }

            val started = Shadows.shadowOf(app).nextStartedActivity
            assertNotNull(
                "When OS notifications are disabled, ringing must launch InCallActivity instead of dropping silently",
                started
            )
            assertEquals(InCallActivity::class.java.name, started.component?.className)
        } finally {
            controller.destroy()
        }
    }

    @Test
    @Config(shadows = [ShadowTelecomCall::class, ShadowCallDetails::class])
    fun `blank or whitespace caller numbers never crash CallStyle notification builders`() {
        val controller = Robolectric.buildService(MyInCallService::class.java).create()
        val service = controller.get()
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            val (call, _) = buildShadowedCall(
                initialState = Call.STATE_RINGING,
                number = "   ",
                direction = Call.Details.DIRECTION_INCOMING,
                callerDisplayName = null
            )

            val incomingNotif = InCallNotificationCoordinator.buildIncomingCallNotification(
                service = service,
                call = call,
                isCallWaiting = false,
                decision = IncomingCallPresentationDecision(
                    launchFullScreenUi = true,
                    wakeScreen = true,
                    attachFullScreenIntent = true,
                    useSilentShadeNotification = true
                )
            )
            assertNotNull(incomingNotif)
            assertEquals(Notification.CATEGORY_CALL, incomingNotif.category)
            assertNotNull(incomingNotif.fullScreenIntent)

            val posted = InCallNotificationCoordinator.showIncomingCallNotification(
                service = service,
                nm = nm,
                call = call
            )
            assertTrue(posted)

            val activeNotif = InCallNotificationCoordinator.buildActiveCallNotification(service, call)
            assertNotNull(activeNotif)
            assertEquals(Notification.CATEGORY_CALL, activeNotif.category)
        } finally {
            controller.destroy()
        }
    }

    @Test
    @Config(shadows = [ShadowTelecomCall::class, ShadowCallDetails::class])
    fun `blocked incoming call is rejected cleanly without ringing or posting notification`() {
        runBlocking(Dispatchers.IO) {
            AppDatabase.getDatabase(app).dialerDao().insertBlockedNumber(BlockedNumber(number = "+15559990"))
        }

        val controller = Robolectric.buildService(MyInCallService::class.java).create()
        val service = controller.get()
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            val (call, shadowCall) = buildShadowedCall(
                initialState = Call.STATE_RINGING,
                number = "+1 (555) 9990",
                direction = Call.Details.DIRECTION_INCOMING
            )

            service.onCallAdded(call)
            drainMainLooperUntil { shadowCall.rejectedCount > 0 }

            assertEquals(1, shadowCall.rejectedCount)
            assertEquals(null, Shadows.shadowOf(nm).getNotification(MyInCallService.NOTIFICATION_ID_INCOMING))
        } finally {
            controller.destroy()
        }
    }

    @Suppress("DEPRECATION")
    @Test
    fun `isDefaultDialer detects mismatch between RoleManager and TelecomManager package`() {
        Shadows.shadowOf(app.getSystemService(Context.ROLE_SERVICE) as RoleManager)
        ShadowRoleManager.addRoleHolder(
            RoleManager.ROLE_DIALER,
            app.packageName,
            android.os.Process.myUserHandle()
        )
        val tm = app.getSystemService(Context.TELECOM_SERVICE) as TelecomManager

        // Telecom agrees (or returns null in Robolectric default) -> true
        Shadows.shadowOf(tm).setDefaultDialer(app.packageName)
        assertTrue(CallScreenPermissionHelper.isDefaultDialer(app))

        // Telecom routes calls to Google Dialer despite stale role -> false!
        Shadows.shadowOf(tm).setDefaultDialer("com.google.android.dialer")
        assertFalse(CallScreenPermissionHelper.isDefaultDialer(app))
        assertEquals("com.google.android.dialer", CallScreenPermissionHelper.getCurrentDefaultDialerPackage(app))
    }

    @Suppress("DEPRECATION")
    @Test
    fun `defaultDialerGuideDialog exposes Caller ID & Spam role step and mismatch warning`() {
        val tm = app.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        Shadows.shadowOf(tm).setDefaultDialer("com.google.android.dialer")

        composeRule.setContent {
            MyApplicationTheme(themeMode = ThemeMode.LIGHT) {
                DefaultDialerGuideDialog(onDismiss = {})
            }
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("guide_step3_call_screening_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("guide_set_call_screening_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(
            app.getString(R.string.default_dialer_system_mismatch_note, "com.google.android.dialer")
        ).performScrollTo().assertIsDisplayed()
    }
}
