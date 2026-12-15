/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioDeviceInfo
import android.os.Build
import android.telecom.CallAudioState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.DialpadMatch
import io.github.securephoneapps.securedialer.ui.buildOnboardingPermissionsList
import io.github.securephoneapps.securedialer.ui.components.AppearanceSettings
import io.github.securephoneapps.securedialer.ui.components.ContactsTabContent
import io.github.securephoneapps.securedialer.ui.components.DialpadOverlay
import io.github.securephoneapps.securedialer.ui.theme.LocalAdaptiveLayout
import io.github.securephoneapps.securedialer.ui.theme.MyApplicationTheme
import io.github.securephoneapps.securedialer.ui.theme.ThemeMode
import io.github.securephoneapps.securedialer.ui.theme.computeAdaptiveLayoutMetrics
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.CallAudioRouteCoordinator
import io.github.securephoneapps.securedialer.util.CallScreenPermissionHelper
import io.github.securephoneapps.securedialer.util.DynamicIslandOverlayManager
import io.github.securephoneapps.securedialer.util.IncomingCallDisplayMode
import io.github.securephoneapps.securedialer.util.LocaleHelper
import io.github.securephoneapps.securedialer.util.LockScreenCallPolicy
import io.github.securephoneapps.securedialer.util.OemFamily
import io.github.securephoneapps.securedialer.util.VaultBiometricAuthHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSettings
import java.io.File

/**
 * Comprehensive verification matrix covering Android 15-17 (API 35-37), Robolectric multi-SDK
 * runtime checks (API 28, 33, 34, 35, 36), hardware audio/OEM profiles, and P2 UI adaptations.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class Api35To37VerificationMatrixTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        runBlocking(Dispatchers.IO) {
            AppDatabase.getDatabase(app).clearAllTables()
        }
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.WRITE_CONTACTS,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.WRITE_CALL_LOG,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_PHONE_STATE
        )
        DynamicIslandOverlayManager.stopCallMonitoring()
        CallAudioRouteCoordinator.clearUserIntent()
    }

    // -------------------------------------------------------------------------
    // 1. Robolectric Multi-SDK Runtime Matrix (API 28, 33, 34, 35, 36)
    // -------------------------------------------------------------------------

    @Test
    @Config(sdk = [28, 33, 34, 35, 36])
    fun permissionsAndIntents_executeSafelyAcrossApi28To36Matrix() {
        assertNotNull(CallScreenPermissionHelper.isDefaultDialer(app))
        assertNotNull(CallScreenPermissionHelper.canDrawOverlays(app))
        assertNotNull(CallScreenPermissionHelper.canUseFullScreenIntent(app))
        assertNotNull(CallScreenPermissionHelper.isIgnoringBatteryOptimizations(app))
        assertNotNull(CallScreenPermissionHelper.getDefaultDialerIntent(app))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Ensure RoleManager call-screening query does not throw on Android 10-16
            CallScreenPermissionHelper.isCallScreeningRoleHeld(app)
            CallScreenPermissionHelper.getCallScreeningRoleIntent(app)
        }

        CallScreenPermissionHelper.requestDefaultDialer(app)
        CallScreenPermissionHelper.requestOverlayPermission(app)
        CallScreenPermissionHelper.requestFullScreenIntentPermission(app)
        CallScreenPermissionHelper.openChannelNotificationSettings(app)
        CallScreenPermissionHelper.openAppDetailsSettings(app)
    }

    @Test
    @Config(sdk = [28, 33, 34, 35, 36])
    fun dynamicIslandAndLockScreenPolicy_operateSafelyAcrossApi28To36Matrix() {
        val inset = DynamicIslandOverlayManager.computeTopSafeInsetPx(app)
        assertTrue("Top safe inset must remain positive on API ${Build.VERSION.SDK_INT}", inset > 0)

        ShadowSettings.setCanDrawOverlays(true)
        DynamicIslandOverlayManager.showOverlay(app)
        val rotated = Configuration(app.resources.configuration).apply {
            orientation = Configuration.ORIENTATION_LANDSCAPE
        }
        app.onConfigurationChanged(rotated)
        DynamicIslandOverlayManager.hideOverlay(app)
        DynamicIslandOverlayManager.stopCallMonitoring()

        val screenOffDecision = LockScreenCallPolicy.resolveIncomingCallPresentation(
            isScreenInteractive = false,
            isKeyguardLocked = true,
            screenOnMode = IncomingCallDisplayMode.NOTIFICATION,
            screenOffMode = IncomingCallDisplayMode.FULL_SCREEN
        )
        assertTrue(screenOffDecision.launchFullScreenUi)
        assertTrue(screenOffDecision.wakeScreen)
        assertTrue(screenOffDecision.attachFullScreenIntent)

        assertTrue(AppDatabase.isDeviceUserUnlocked(app))
        assertTrue("SDK must be within supported API 28..36 matrix", Build.VERSION.SDK_INT in 28..36)
    }

    @Test
    @Config(sdk = [33, 34, 35, 36])
    fun localeHelperAndClir_workCleanlyAcrossApi33To36() {
        LocaleHelper.setPersistedLanguageTag(app, "fr")
        val frContext = LocaleHelper.applyLocale(app)
        assertEquals("fr", LocaleHelper.getPersistedLanguageTag(app))
        assertTrue(frContext.getString(R.string.no_contacts_title).isNotBlank())
        LocaleHelper.setPersistedLanguageTag(app, "")

        assertEquals("18409012345678", CallManager.formatOutgoingNumberWithClir("09012345678", true, "184"))
        assertEquals("*675551234", CallManager.formatOutgoingNumberWithClir("5551234", true, "*67"))
    }

    // -------------------------------------------------------------------------
    // 2. API 35-37 Policy & Hardware Compatibility Verification Matrix
    // -------------------------------------------------------------------------

    @Test
    fun api35To37_sdkPolicyGatesAndBuildCompatibility_areFutureProofed() {
        for (sdkInt in listOf(35, 36, 37)) {
            val onboardingPerms = buildOnboardingPermissionsList(sdkInt).toSet()
            assertTrue("API $sdkInt missing READ_PHONE_STATE", Manifest.permission.READ_PHONE_STATE in onboardingPerms)
            assertTrue("API $sdkInt missing BLUETOOTH_CONNECT", Manifest.permission.BLUETOOTH_CONNECT in onboardingPerms)
            assertTrue("API $sdkInt missing POST_NOTIFICATIONS", Manifest.permission.POST_NOTIFICATIONS in onboardingPerms)

            assertTrue(
                "API $sdkInt must retain restricted-settings unlock guidance",
                CallScreenPermissionHelper.needsRestrictedSettingsUnlockStep(sdkInt)
            )
            assertEquals(
                "API $sdkInt must use modern BiometricPrompt R+ auth path",
                VaultBiometricAuthHelper.AuthPath.BIOMETRIC_PROMPT_R_PLUS,
                VaultBiometricAuthHelper.selectAuthPath(sdkInt)
            )
        }

        // Verify Android 15-17+ 16 KB page alignment packaging flag and zero-INTERNET invariant
        val buildGradle = File("build.gradle.kts").readText()
        assertTrue(
            "app/build.gradle.kts must keep useLegacyPackaging = false for 16 KB ELF page alignment (Android 15-17)",
            buildGradle.contains("useLegacyPackaging = false")
        )
        val requestedPerms = app.packageManager
            .getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions
            ?.toSet()
            ?: emptySet()
        assertFalse("INTERNET permission is strictly forbidden", Manifest.permission.INTERNET in requestedPerms)
    }

    @Test
    fun hardwareMatrix_audioEndpointsAndRecoveryProfiles_coverPhonesHeadsetsAndTablets() {
        // Endpoint <-> Route bijective mapping (AOSP / Android 14-17 CallEndpoint)
        assertEquals(
            CallAudioState.ROUTE_BLUETOOTH,
            CallAudioRouteCoordinator.mapEndpointTypeToRoute(CallAudioRouteCoordinator.ENDPOINT_TYPE_BLUETOOTH)
        )
        assertEquals(
            CallAudioState.ROUTE_WIRED_HEADSET,
            CallAudioRouteCoordinator.mapEndpointTypeToRoute(CallAudioRouteCoordinator.ENDPOINT_TYPE_WIRED_HEADSET)
        )
        assertEquals(
            CallAudioState.ROUTE_SPEAKER,
            CallAudioRouteCoordinator.mapEndpointTypeToRoute(CallAudioRouteCoordinator.ENDPOINT_TYPE_SPEAKER)
        )
        assertEquals(
            CallAudioState.ROUTE_EARPIECE,
            CallAudioRouteCoordinator.mapEndpointTypeToRoute(CallAudioRouteCoordinator.ENDPOINT_TYPE_EARPIECE)
        )

        // BLE Audio, Classic SCO, and Hearing Aids recognized as BT communication devices
        assertTrue(CallAudioRouteCoordinator.isCommunicationBluetoothDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        assertTrue(CallAudioRouteCoordinator.isCommunicationBluetoothDevice(26)) // TYPE_BLE_HEADSET
        assertTrue(CallAudioRouteCoordinator.isCommunicationBluetoothDevice(27)) // TYPE_BLE_SPEAKER
        assertTrue(CallAudioRouteCoordinator.isCommunicationBluetoothDevice(AudioDeviceInfo.TYPE_HEARING_AID))

        // USB-C & 3.5mm wired hardware recognized
        assertTrue(CallAudioRouteCoordinator.isWiredHeadsetDevice(AudioDeviceInfo.TYPE_WIRED_HEADSET))
        assertTrue(CallAudioRouteCoordinator.isWiredHeadsetDevice(AudioDeviceInfo.TYPE_USB_HEADSET))

        // Handset BT drop with wired headset connected -> falls back to Wired Headset
        assertEquals(
            CallAudioState.ROUTE_WIRED_HEADSET,
            CallAudioRouteCoordinator.selectRecoveryRoute(
                previousRoute = CallAudioState.ROUTE_BLUETOOTH,
                currentRoute = CallAudioState.ROUTE_SPEAKER,
                supportedRouteMask = CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER or CallAudioState.ROUTE_WIRED_HEADSET,
                userRequestedRoute = null,
                userRequestAgeMs = 10_000L
            )
        )

        // Tablet without earpiece -> BT SCO drop recovers to Speaker cleanly
        val tabletMask = CallAudioRouteCoordinator.computeSupportedRouteMask(
            listOf(
                CallAudioRouteCoordinator.ENDPOINT_TYPE_BLUETOOTH,
                CallAudioRouteCoordinator.ENDPOINT_TYPE_SPEAKER
            )
        )
        assertEquals(
            CallAudioState.ROUTE_SPEAKER,
            CallAudioRouteCoordinator.selectScoDropRecoveryRoute(
                currentRoute = CallAudioState.ROUTE_EARPIECE,
                supportedRouteMask = tabletMask
            )
        )

        // Explicit user Speaker switch must never be overridden on BT drop
        assertNull(
            CallAudioRouteCoordinator.selectRecoveryRoute(
                previousRoute = CallAudioState.ROUTE_BLUETOOTH,
                currentRoute = CallAudioState.ROUTE_SPEAKER,
                supportedRouteMask = CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER,
                userRequestedRoute = CallAudioState.ROUTE_SPEAKER,
                userRequestAgeMs = 200L
            )
        )
    }

    @Test
    fun hardwareMatrix_oemFamiliesAndBackgroundCandidates_coverMajorHardwareVendors() {
        val deviceMatrix = listOf(
             Triple("Xiaomi", "Redmi", OemFamily.XIAOMI_HYPEROS),
             Triple("samsung", "samsung", OemFamily.SAMSUNG_ONEUI),
             Triple("OnePlus", "OnePlus", OemFamily.OPPO_REALME_ONEPLUS),
             Triple("vivo", "iQOO", OemFamily.VIVO_IQOO),
             Triple("HONOR", "HONOR", OemFamily.HUAWEI_HONOR),
             Triple("TECNO", "TECNO", OemFamily.TRANSSION),
             Triple("asus", "asus", OemFamily.ASUS),
             Triple("LENOVO", "Lenovo", OemFamily.LENOVO),
             Triple("motorola", "motorola", OemFamily.MOTOROLA),
             Triple("Nothing", "Nothing", OemFamily.NOTHING),
             Triple("Google", "google", OemFamily.GENERIC_AOSP)
        )
        for ((manufacturer, brand, expectedFamily) in deviceMatrix) {
            val detected = CallScreenPermissionHelper.detectOemFamily(manufacturer, brand)
            assertEquals(expectedFamily, detected)
            assertTrue(CallScreenPermissionHelper.getOemDisplayName(detected).isNotBlank())
            val candidates = CallScreenPermissionHelper.getOemBackgroundIntentCandidates(app, detected)
            assertTrue("OEM $detected must provide non-empty fallback intents", candidates.isNotEmpty())
        }
    }

    // -------------------------------------------------------------------------
    // 3. P2 UI Adaptation Tests (ContactsTab, AppearanceSettings, DialpadOverlay)
    // -------------------------------------------------------------------------

    @Test
    @Config(qualifiers = "w320dp-h640dp-port-hdpi", sdk = [36])
    fun contactsTab_narrowWithItems_has48dpScrollerAndNoVisualOverflow() {
        val viewModel = DialerViewModel(app)
        val contacts = listOf(
            Contact(
                id = 1L,
                number = "+15550101",
                name = "Alice Morgan",
                label = "Mobile",
                avatarText = "AM",
                avatarBgValue = 0xFF1E88E5,
                avatarTextColorValue = 0xFFFFFFFF
            ),
            Contact(
                id = 2L,
                number = "+15550102",
                name = "Brian Taylor",
                label = "Work",
                avatarText = "BT",
                avatarBgValue = 0xFF43A047,
                avatarTextColorValue = 0xFFFFFFFF
            )
        )
        val pagingFlow = flowOf(PagingData.from(contacts))

        composeRule.setContent {
            MyApplicationTheme(themeMode = ThemeMode.LIGHT) {
                Box(modifier = Modifier.requiredSize(320.dp, 640.dp)) {
                    val adaptive = computeAdaptiveLayoutMetrics(320.dp, 640.dp, 1.0f)
                    CompositionLocalProvider(LocalAdaptiveLayout provides adaptive) {
                        ContactsTabContent(
                            viewModel = viewModel,
                            contactsPaged = pagingFlow.collectAsLazyPagingItems(),
                            favoriteContacts = emptyList(),
                            onCallClick = {},
                            onAddContactClick = {},
                            onToggleFavorite = {},
                            hasPermission = true,
                            isLoading = false
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("contacts_lazy_column").assertIsDisplayed()
        composeRule.onNodeWithTag("contacts_az_rail")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
        assertNoTextEllipsisOrClip()
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-port-hdpi", sdk = [36])
    fun contactsTab_emptyState_hidesScrollerRailAndReclaimsFullWidth() {
        val viewModel = DialerViewModel(app)
        val emptyPagingFlow = flowOf(
            PagingData.empty<Contact>(
                sourceLoadStates = LoadStates(
                    refresh = LoadState.NotLoading(endOfPaginationReached = true),
                    prepend = LoadState.NotLoading(endOfPaginationReached = true),
                    append = LoadState.NotLoading(endOfPaginationReached = true)
                )
            )
        )

        composeRule.setContent {
            MyApplicationTheme(themeMode = ThemeMode.LIGHT) {
                Box(modifier = Modifier.requiredSize(320.dp, 640.dp)) {
                    val adaptive = computeAdaptiveLayoutMetrics(320.dp, 640.dp, 1.0f)
                    CompositionLocalProvider(LocalAdaptiveLayout provides adaptive) {
                        ContactsTabContent(
                            viewModel = viewModel,
                            contactsPaged = emptyPagingFlow.collectAsLazyPagingItems(),
                            favoriteContacts = emptyList(),
                            onCallClick = {},
                            onAddContactClick = {},
                            onToggleFavorite = {},
                            hasPermission = true,
                            isLoading = false
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("contacts_az_rail").assertDoesNotExist()
        composeRule.onNodeWithText(app.getString(R.string.no_contacts_title)).assertIsDisplayed()
        assertNoTextEllipsisOrClip()
    }

    @Test
    @Config(qualifiers = "w320dp-h1800dp-port-mdpi", sdk = [36])
    fun appearanceSettings_dynamicIslandPermissionRow_stacksOnCompactLargeFont_andRowsOnTablet() {
        ShadowSettings.setCanDrawOverlays(false)
        val viewModel = DialerViewModel(app)

        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = density.density, fontScale = 1.5f)
            ) {
                MyApplicationTheme(themeMode = ThemeMode.LIGHT) {
                    Box(modifier = Modifier.requiredSize(320.dp, 1800.dp)) {
                        AppearanceSettings(
                            viewModel = viewModel,
                            cardBgColor = MaterialTheme.colorScheme.surfaceContainerLow
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val textBounds = composeRule.onNodeWithTag("dynamic_island_overlay_permission_text")
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .boundsInRoot
        val grantBounds = composeRule.onNodeWithTag("dynamic_island_overlay_grant_button")
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .boundsInRoot

        assertTrue(
            "Grant button must stack below text block on 320dp @ 1.5x (grantTop=${grantBounds.top}, textBottom=${textBounds.bottom})",
            grantBounds.top >= textBounds.bottom - 1f
        )
        assertNoTextEllipsisOrClip()
    }

    @Test
    @Config(qualifiers = "w600dp-h1800dp-port-mdpi", sdk = [36])
    fun appearanceSettings_dynamicIslandPermissionRow_placesBadgeInlineOnWideLayout() {
        ShadowSettings.setCanDrawOverlays(true)
        val viewModel = DialerViewModel(app)

        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = density.density, fontScale = 1.0f)
            ) {
                MyApplicationTheme(themeMode = ThemeMode.LIGHT) {
                    Box(modifier = Modifier.requiredSize(600.dp, 1800.dp)) {
                        AppearanceSettings(
                            viewModel = viewModel,
                            cardBgColor = MaterialTheme.colorScheme.surfaceContainerLow
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val textBounds = composeRule.onNodeWithTag("dynamic_island_overlay_permission_text")
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .boundsInRoot
        val badgeBounds = composeRule.onNodeWithTag("dynamic_island_overlay_granted_badge")
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .boundsInRoot

        assertTrue(
            "Granted badge must sit side-by-side to the right on wide 600dp @ 1.0x (badgeLeft=${badgeBounds.left}, textRight=${textBounds.right})",
            badgeBounds.left >= textBounds.right - 2f
        )
        assertNoTextEllipsisOrClip()
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-port-hdpi", sdk = [36])
    fun dialpadOverlay_displaysLiveT9MatchesAndTriggersCallOnTap() {
        val sampleMatch = DialpadMatch(
            number = "+155525423",
            name = "Alice Cooper",
            label = "Mobile",
            avatarText = "AC",
            avatarBgValue = 0xFF1E88E5,
            avatarTextColorValue = 0xFFFFFFFF,
            isFromContacts = true,
            isFromRecents = false
        )
        var calledNumber: String? = null

        composeRule.setContent {
            MyApplicationTheme(themeMode = ThemeMode.LIGHT) {
                Box(modifier = Modifier.requiredSize(320.dp, 640.dp)) {
                    DialpadOverlay(
                        inputValue = "254",
                        onValueChange = {},
                        onClose = {},
                        onCallClick = { calledNumber = it },
                        onSpeedDialCall = {},
                        speedDialMap = emptyMap(),
                        voicemailNumber = "",
                        dialpadMatches = listOf(sampleMatch)
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("dialpad_overlay_t9_matches").assertIsDisplayed()
        composeRule.onNodeWithTag("dialpad_match_card_+155525423")
            .assertIsDisplayed()
            .performClick()
        assertEquals("+155525423", calledNumber)
        composeRule.onNodeWithTag("dialpad_call_button").performScrollTo().assertIsDisplayed()
        assertNoTextEllipsisOrClip()
    }

    private fun assertNoTextEllipsisOrClip() {
        val nodes = composeRule.onAllNodes(
            SemanticsMatcher("HasTextLayout") { SemanticsActions.GetTextLayoutResult in it.config },
            useUnmergedTree = true
        ).fetchSemanticsNodes(atLeastOneRootRequired = false)

        for (node in nodes) {
            val text = if (SemanticsProperties.Text in node.config) {
                node.config[SemanticsProperties.Text].joinToString(" ") { it.text }
            } else ""
            if (text.isBlank()) continue
            val results = mutableListOf<TextLayoutResult>()
            val ok = node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results) == true
            if (ok) {
                for (layout in results) {
                    val ellipsized = (0 until layout.lineCount).any { layout.isLineEllipsized(it) }
                    assertFalse("Text '$text' ellipsized unexpectedly", ellipsized)
                    assertFalse("Text '$text' exceeded maxLines", layout.multiParagraph.didExceedMaxLines)
                }
            }
        }
    }
}
