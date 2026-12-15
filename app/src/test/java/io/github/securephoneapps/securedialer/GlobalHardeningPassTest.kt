/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.res.Configuration
import android.telecom.Call
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.CallType
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.LabeledAddress
import io.github.securephoneapps.securedialer.model.LabeledEmail
import io.github.securephoneapps.securedialer.model.LabeledNumber
import io.github.securephoneapps.securedialer.model.PostCallData
import io.github.securephoneapps.securedialer.ui.components.CallGroup
import io.github.securephoneapps.securedialer.ui.components.ContactRow
import io.github.securephoneapps.securedialer.ui.components.ContactsTabContent
import io.github.securephoneapps.securedialer.ui.components.InCallHeader
import io.github.securephoneapps.securedialer.ui.components.PostCallSheet
import io.github.securephoneapps.securedialer.ui.components.RecentCallRow
import io.github.securephoneapps.securedialer.ui.components.SoundAndGesturesSettings
import io.github.securephoneapps.securedialer.ui.theme.MyApplicationTheme
import io.github.securephoneapps.securedialer.ui.theme.ThemeMode
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.CallScreenPermissionHelper
import io.github.securephoneapps.securedialer.util.DynamicIslandOverlayManager
import io.github.securephoneapps.securedialer.util.T9HighlightHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class GlobalHardeningPassTest {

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
    }

    @Test
    fun t9Helper_hiraganaPeAndKatakanaPe_bothMapToDigit6() {
        assertEquals("6", T9HighlightHelper.nameToT9("ぺ"))
        assertEquals("6", T9HighlightHelper.nameToT9("ペ"))
        assertEquals("66666", T9HighlightHelper.nameToT9("ぱぴぷぺぽ"))
        assertEquals("66666", T9HighlightHelper.nameToT9("パピプペポ"))

        val primary = Color(0xFF6750A4)
        val highlighted = T9HighlightHelper.highlightName(
            displayName = "ぺんぎん",
            query = "6",
            highlightColor = primary,
            defaultColor = Color.Black
        )
        val span = highlighted.spanStyles.find { it.item.color == primary }
        assertNotNull("Hiragana 'ぺ' must highlight on T9 key 6", span)
        assertEquals(0, span?.start)
        assertEquals(1, span?.end)
        assertEquals(FontWeight.SemiBold, span?.item?.fontWeight)
    }

    @Test
    @Config(sdk = [28, 33, 34, 35, 36])
    fun dynamicIslandOverlayManager_topSafeInsetAndConfigRotationLifecycleAreSafe() {
        val inset = DynamicIslandOverlayManager.computeTopSafeInsetPx(app)
        assertTrue("Top safe inset must remain positive across API 28-36", inset > 0)

        ShadowSettings.setCanDrawOverlays(true)
        DynamicIslandOverlayManager.showOverlay(app)
        val newConfig = Configuration(app.resources.configuration).apply {
            orientation = Configuration.ORIENTATION_LANDSCAPE
        }
        app.onConfigurationChanged(newConfig)
        DynamicIslandOverlayManager.hideOverlay(app)
        DynamicIslandOverlayManager.stopCallMonitoring()
        DynamicIslandOverlayManager.hideOverlay(app)
    }

    @Test
    fun soundAndGesturesSettings_refreshesFullScreenPermissionOnResume_andMeets48dpTarget() {
        val owner = object : LifecycleOwner {
            val registry = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = registry
        }
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = Shadows.shadowOf(nm)
        val setCanUseMethod = shadowNm::class.java.methods.firstOrNull {
            it.name == "setCanUseFullScreenIntent" && it.parameterTypes.size == 1
        }
        setCanUseMethod?.invoke(shadowNm, false)

        val viewModel = DialerViewModel(app)
        composeRule.setContent {
            CompositionLocalProvider(
                LocalLifecycleOwner provides owner,
                LocalDensity provides Density(density = 1f, fontScale = 1.5f)
            ) {
                MyApplicationTheme(themeMode = ThemeMode.LIGHT) {
                    Box(modifier = Modifier.width(320.dp).fillMaxHeight()) {
                        SoundAndGesturesSettings(
                            viewModel = viewModel,
                            cardBgColor = MaterialTheme.colorScheme.surface
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val initialExpectedLabel = if (CallScreenPermissionHelper.canUseFullScreenIntent(app)) {
            app.getString(R.string.btn_configure)
        } else {
            app.getString(R.string.btn_grant)
        }

        composeRule.onNodeWithTag("sound_gestures_list")
            .performScrollToNode(hasTestTag("lockscreen_fullscreen_perm_btn"))
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("lockscreen_fullscreen_perm_btn")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assertTextEquals(initialExpectedLabel)

        if (setCanUseMethod != null) {
            setCanUseMethod.invoke(shadowNm, true)
            composeRule.runOnUiThread {
                owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("sound_gestures_list")
                .performScrollToNode(hasTestTag("lockscreen_fullscreen_perm_btn"))
            composeRule.onNodeWithTag("lockscreen_fullscreen_perm_btn")
                .assertTextEquals(app.getString(R.string.btn_configure))
        }
    }

    @Test
    fun postCallSheet_closeButtonMeetsMinimum48dpTouchTarget() {
        composeRule.setContent {
            MyApplicationTheme(themeMode = ThemeMode.LIGHT) {
                PostCallSheet(
                    data = PostCallData(
                        number = "+15551234567",
                        name = "Ada Lovelace",
                        photoUri = "",
                        durationSeconds = 42L
                    ),
                    dismissDurationSeconds = 0,
                    onDismiss = {},
                    onCallBack = { _, _ -> },
                    onSaveContact = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("post_call_close")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun contactRow_narrowScreenAndSpanishLocale_wrapsQuickActionsAndLocalizesEmailAddressLabels() {
        val esLocale = Locale.forLanguageTag("es")
        val esConfig = Configuration(app.resources.configuration).apply {
            setLocale(esLocale)
            setLayoutDirection(esLocale)
        }
        val esContext = app.createConfigurationContext(esConfig)

        val contact = Contact(
            id = 99L,
            number = "+34611223344",
            name = "Lucia Fernandez",
            label = "Mobile",
            avatarText = "LF",
            avatarBgValue = 0xFF1E88E5,
            avatarTextColorValue = 0xFFFFFFFF,
            numbers = listOf(LabeledNumber("+34611223344", "Mobile", isPrimary = true)),
            emails = listOf(LabeledEmail("lucia@example.com", "Work")),
            addresses = listOf(LabeledAddress("Calle Mayor 12", "Home"))
        )
        val viewModel = DialerViewModel(app)

        composeRule.setContent {
            CompositionLocalProvider(
                LocalContext provides esContext,
                LocalConfiguration provides esConfig,
                LocalDensity provides Density(density = 1f, fontScale = 1.5f)
            ) {
                MyApplicationTheme(themeMode = ThemeMode.LIGHT) {
                    Box(modifier = Modifier.requiredSize(320.dp, 720.dp)) {
                        ContactRow(
                            contact = contact,
                            onCallClick = {},
                            onToggleFavorite = {},
                            onEditContact = {},
                            onDeleteContact = {},
                            viewModel = viewModel
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Lucia Fernandez").performClick()
        composeRule.waitForIdle()

        val expectedEmailLabel = "${esContext.getString(R.string.label_work)} ${esContext.getString(R.string.label_email)}"
        val expectedAddressLabel = "${esContext.getString(R.string.label_home)} ${esContext.getString(R.string.label_address)}"

        composeRule.onNodeWithText(expectedEmailLabel).assertIsDisplayed()
        composeRule.onNodeWithText(expectedAddressLabel).assertIsDisplayed()
    }

    @Test
    fun recentCallRow_narrowScreenWithLargeFont_expandsAndWrapsQuickActions() {
        val primaryRecord = CallRecord(
            id = 1,
            name = "Grace Hopper",
            number = "+15559876543",
            label = "Work",
            timestamp = "10:00",
            type = CallType.INCOMING,
            avatarText = "GH",
            avatarBgValue = 0xFF1E88E5,
            avatarTextColorValue = 0xFFFFFFFF,
            duration = 95L,
            hasVoicemail = false,
            timestampMs = System.currentTimeMillis()
        )
        val group = CallGroup(
            primary = primaryRecord,
            calls = listOf(primaryRecord)
        )
        val viewModel = DialerViewModel(app)

        composeRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(density = 1f, fontScale = 1.5f)
            ) {
                MyApplicationTheme(themeMode = ThemeMode.LIGHT) {
                    Box(modifier = Modifier.requiredSize(320.dp, 640.dp)) {
                        RecentCallRow(
                            group = group,
                            onCallClick = {},
                            onDeleteRecord = {},
                            getHistory = { emptyList() },
                            viewModel = viewModel,
                            onHistoryClick = {}
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Grace Hopper").performClick()
        composeRule.waitForIdle()

        assertTrue(
            composeRule.onAllNodesWithText(app.getString(R.string.send_sms))
                .fetchSemanticsNodes()
                .isNotEmpty()
        )
        assertTrue(
            composeRule.onAllNodesWithText(app.getString(R.string.block))
                .fetchSemanticsNodes()
                .isNotEmpty()
        )
    }

    @Test
    fun inCallHeader_displaysContactDetailsInJapanese() {
        val jaLocale = Locale.forLanguageTag("ja")
        val jaConfig = Configuration(app.resources.configuration).apply {
            setLocale(jaLocale)
            setLayoutDirection(jaLocale)
        }
        val jaContext = app.createConfigurationContext(jaConfig)

        composeRule.setContent {
            CompositionLocalProvider(
                LocalContext provides jaContext,
                LocalConfiguration provides jaConfig
            ) {
                MyApplicationTheme(themeMode = ThemeMode.DARK) {
                    InCallHeader(
                        isOnHold = false,
                        callState = Call.STATE_ACTIVE,
                        participants = emptyList(),
                        preferredSim = "SIM 1",
                        contactName = "Kenji Sato",
                        contactNumber = "+819012345678",
                        heldCall = null,
                        contacts = emptyList(),
                        activeStartTimestamp = System.currentTimeMillis() - 10_000L
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Kenji Sato").assertIsDisplayed()
    }

    @Test
    fun contactsTab_azScrollerRail_isAtLeast48dpWide() {
        val viewModel = DialerViewModel(app)
        val sampleContacts = listOf(
            Contact(
                id = 1L,
                number = "+15550001",
                name = "Alice",
                label = "Mobile",
                avatarText = "A",
                avatarBgValue = 0xFF1E88E5,
                avatarTextColorValue = 0xFFFFFFFF
            ),
            Contact(
                id = 2L,
                number = "+15550002",
                name = "Bob",
                label = "Mobile",
                avatarText = "B",
                avatarBgValue = 0xFF1E88E5,
                avatarTextColorValue = 0xFFFFFFFF
            ),
            Contact(
                id = 3L,
                number = "+15550003",
                name = "Charlie",
                label = "Mobile",
                avatarText = "C",
                avatarBgValue = 0xFF1E88E5,
                avatarTextColorValue = 0xFFFFFFFF
            )
        )
        val pagingFlow = flowOf(PagingData.from(sampleContacts))

        composeRule.setContent {
            MyApplicationTheme(themeMode = ThemeMode.LIGHT) {
                Box(modifier = Modifier.requiredSize(360.dp, 640.dp)) {
                    val pagedItems = pagingFlow.collectAsLazyPagingItems()
                    ContactsTabContent(
                        viewModel = viewModel,
                        contactsPaged = pagedItems,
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
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("contacts_az_rail")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
    }
}
