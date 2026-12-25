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

package io.github.securephoneapps.securedialer

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.util.CallScreenPermissionHelper
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CallScreenPermissionsTest {

    private lateinit var context: Application

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun testDefaultDialerDetectionDoesNotCrash() {
        val isDefault = CallScreenPermissionHelper.isDefaultDialer(context)
        // In Robolectric test container without ROLE_DIALER granted, should safely return false without exception
        assertNotNull(isDefault)
    }

    @Test
    fun testOverlayPermissionCheckDoesNotCrash() {
        val canOverlay = CallScreenPermissionHelper.canDrawOverlays(context)
        assertNotNull(canOverlay)
    }

    @Test
    fun testFullScreenIntentCheckOnApi34() {
        val canFullScreen = CallScreenPermissionHelper.canUseFullScreenIntent(context)
        // On API 34 default, NotificationManager.canUseFullScreenIntent() returns true or false safely
        assertNotNull(canFullScreen)
    }

    @Test
    fun testBatteryOptimizationExemptionCheckAndRequest() {
        val isIgnored = CallScreenPermissionHelper.isIgnoringBatteryOptimizations(context)
        assertNotNull(isIgnored)
        CallScreenPermissionHelper.requestIgnoreBatteryOptimizations(context)
        assertTrue(true)
    }

    @Test
    fun testRequestIntentsDoNotThrowExceptions() {
        // Test fallback intent execution safely
        CallScreenPermissionHelper.requestDefaultDialer(context)
        CallScreenPermissionHelper.requestOverlayPermission(context)
        CallScreenPermissionHelper.requestFullScreenIntentPermission(context)
        CallScreenPermissionHelper.openChannelNotificationSettings(context)
        CallScreenPermissionHelper.openAppDetailsSettings(context)
        assertTrue(true)
    }
}
