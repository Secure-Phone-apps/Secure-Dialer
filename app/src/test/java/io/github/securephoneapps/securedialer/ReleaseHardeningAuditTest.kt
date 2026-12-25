/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.app.Application
import android.content.Context
import android.provider.Settings
import android.telecom.TelecomManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.CallType
import io.github.securephoneapps.securedialer.ui.components.UssdResponseDialog
import io.github.securephoneapps.securedialer.ui.theme.getCustomSeedColorScheme
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.BlockedNumberContractManager
import io.github.securephoneapps.securedialer.util.DateTimeFormatHelper
import io.github.securephoneapps.securedialer.util.UssdDialogData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReleaseHardeningAuditTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private val viewModelStore = ViewModelStore()

    private fun createManagedViewModel(): DialerViewModel {
        val factory = ViewModelProvider.AndroidViewModelFactory.getInstance(app)
        return ViewModelProvider(viewModelStore, factory)[DialerViewModel::class.java]
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        DialerRepository.resetForTesting()
        app.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        runBlocking(Dispatchers.IO) {
            AppDatabase.getDatabase(app).clearAllTables()
        }
    }

    @After
    fun tearDown() {
        composeRule.mainClock.autoAdvance = true
        viewModelStore.clear()
        DialerRepository.resetForTesting()
    }

    @Test
    fun `private and restricted callers are blocked only when setting is enabled while emergency stays exempt`() = runBlocking {
        val dao = AppDatabase.getDatabase(app).dialerDao()
        val prefs = app.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE)

        // Disabled by default -> do not block unknown/restricted presentations
        prefs.edit().putBoolean(BlockedNumberContractManager.PREF_BLOCK_UNKNOWN_PRIVATE, false).commit()
        assertFalse(
            BlockedNumberContractManager.shouldBlockIncomingCall(
                context = app,
                number = "",
                dao = dao,
                presentation = TelecomManager.PRESENTATION_RESTRICTED
            )
        )

        // Enabled -> blocks empty, restricted, unknown, and payphone presentations
        prefs.edit().putBoolean(BlockedNumberContractManager.PREF_BLOCK_UNKNOWN_PRIVATE, true).commit()
        assertTrue(
            BlockedNumberContractManager.shouldBlockIncomingCall(
                context = app,
                number = "",
                dao = dao,
                presentation = TelecomManager.PRESENTATION_RESTRICTED
            )
        )
        assertTrue(
            BlockedNumberContractManager.shouldBlockIncomingCall(
                context = app,
                number = "Private number",
                dao = dao,
                presentation = TelecomManager.PRESENTATION_UNKNOWN
            )
        )
        assertTrue(
            BlockedNumberContractManager.shouldBlockIncomingCall(
                context = app,
                number = "",
                dao = dao,
                presentation = TelecomManager.PRESENTATION_PAYPHONE
            )
        )

        // Normal caller allowed; emergency never blocked
        assertFalse(
            BlockedNumberContractManager.shouldBlockIncomingCall(
                context = app,
                number = "+15551234567",
                dao = dao,
                presentation = TelecomManager.PRESENTATION_ALLOWED
            )
        )
        assertFalse(
            BlockedNumberContractManager.shouldBlockIncomingCall(
                context = app,
                number = "911",
                dao = dao,
                presentation = TelecomManager.PRESENTATION_ALLOWED
            )
        )
    }

    @Test
    fun `clearSystemCallLogs preserves negative local manual call records`() = runBlocking {
        val dao = AppDatabase.getDatabase(app).dialerDao()
        dao.insertCallLogs(
            listOf(
                CallRecord(
                    id = 101,
                    name = "System Caller",
                    number = "+15550001",
                    label = "Mobile",
                    timestamp = "10:00",
                    type = CallType.INCOMING,
                    avatarText = "SC",
                    avatarBgValue = 0xFF1E88E5,
                    avatarTextColorValue = 0xFFFFFFFF,
                    duration = 30L,
                    hasVoicemail = false,
                    timestampMs = 1000L
                ),
                CallRecord(
                    id = -1,
                    name = "Manual Caller",
                    number = "+15550002",
                    label = "Mobile",
                    timestamp = "10:05",
                    type = CallType.OUTGOING,
                    avatarText = "MC",
                    avatarBgValue = 0xFF1E88E5,
                    avatarTextColorValue = 0xFFFFFFFF,
                    duration = 45L,
                    hasVoicemail = false,
                    timestampMs = 2000L
                )
            )
        )

        dao.clearSystemCallLogs()
        val remaining = dao.getAllCallLogsList()
        assertEquals(1, remaining.size)
        assertEquals(-1, remaining.first().id)
        assertEquals("Manual Caller", remaining.first().name)
        assertEquals(-1, dao.getMinCallLogId())
    }

    @Test
    fun `custom seed theme computes high-contrast onPrimary for both light and dark seeds`() {
        val brightScheme = getCustomSeedColorScheme("#FFF59D", darkTheme = true)
        assertTrue("Light seed color should select dark onPrimary text", brightScheme.onPrimary.luminance() < 0.2f)

        val deepScheme = getCustomSeedColorScheme("#1A237E", darkTheme = false)
        assertTrue("Dark seed color should select white onPrimary text", deepScheme.onPrimary.luminance() > 0.8f)
    }

    @Test
    fun `call audio time formatter honors system 24h vs 12h clock setting`() {
        val fixedCal = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.MAY, 15, 21, 5, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val fixedMs = fixedCal.timeInMillis

        Settings.System.putString(app.contentResolver, Settings.System.TIME_12_24, "24")
        val time24 = DateTimeFormatHelper.formatTimeOnly(app, fixedMs)
        assertTrue("Expected 24-hour clock output (21:05) but got: $time24", time24.contains("21"))

        Settings.System.putString(app.contentResolver, Settings.System.TIME_12_24, "12")
        val time12 = DateTimeFormatHelper.formatTimeOnly(app, fixedMs)
        assertFalse("12-hour format should not emit 21:05: $time12", time12.contains("21"))
    }

    @Test
    fun `ussd dialog uses structured isLoading flag independent of locale text`() {
        composeRule.setContent {
            MaterialTheme {
                UssdResponseDialog(
                    data = UssdDialogData(
                        title = "Netzabfrage",
                        message = "USSD-Code wird ausgeführt...",
                        code = "*100#",
                        isLoading = true
                    ),
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()
        // When loading in non-English text, Copy button stays hidden until result returns
        composeRule.onNodeWithTag("ussd_dismiss_button").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("ussd_copy_button")).fetchSemanticsNodes().size)
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-port-hdpi")
    fun `privacy and backup tabs render safely on narrow 320dp viewport at 1_5x font scale`() {
        val viewModel = createManagedViewModel()
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                CompositionLocalProvider(LocalDensity provides Density(density = LocalDensity.current.density, fontScale = 1.5f)) {
                    io.github.securephoneapps.securedialer.ui.theme.MyApplicationTheme {
                        Box(modifier = Modifier.width(320.dp).fillMaxHeight()) {
                            io.github.securephoneapps.securedialer.ui.components.PrivacySecurityAboutSettings(
                                viewModel = viewModel,
                                cardBgColor = Color.DarkGray,
                                onShowAbout = {},
                                onShowPrivacy = {}
                            )
                        }
                    }
                }
            }
            composeRule.mainClock.advanceTimeByFrame()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            composeRule.onRoot().assertExists()
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun `manifest and device-transfer rules enforce security hardening`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(
            "MissedCallNotificationReceiver must require MODIFY_PHONE_STATE",
            manifest.contains("""android:permission="android.permission.MODIFY_PHONE_STATE"""")
        )

        val rules = File("src/main/res/xml/data_extraction_rules.xml").readText()
        assertTrue(rules.contains("<device-transfer>"))
        assertTrue(rules.contains("dialer_database-wal"))
        assertTrue(rules.contains("dialer_prefs.xml"))
    }

    @Test
    fun `manifest audit confirms RECORD_AUDIO is strictly absent`() {
        val packageInfo = app.packageManager.getPackageInfo(
            app.packageName,
            android.content.pm.PackageManager.GET_PERMISSIONS
        )
        val requestedPermissions = packageInfo.requestedPermissions?.toList().orEmpty()
        assertFalse(
            "RECORD_AUDIO must not be declared in AndroidManifest",
            requestedPermissions.contains(android.Manifest.permission.RECORD_AUDIO)
        )
    }

    @Test
    fun `inCallServiceAudioCoordinator handles monitor registration and teardown safely`() {
        val controller = org.robolectric.Robolectric.buildService(MyInCallService::class.java).create()
        val service = controller.get()
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main)
        val coordinator = io.github.securephoneapps.securedialer.util.InCallServiceAudioCoordinator(
            inCallService = service,
            mainHandler = android.os.Handler(android.os.Looper.getMainLooper()),
            scope = scope
        )

        try {
            coordinator.registerActiveCallAudioMonitors()
            coordinator.registerActiveCallAudioMonitors() // idempotent
            coordinator.acquireScreenWakeLock()
            coordinator.acquireCpuWakeLock()
            coordinator.stopRinging()
            coordinator.releaseAllWakeLocks()
            coordinator.unregisterActiveCallAudioMonitors()
            coordinator.unregisterActiveCallAudioMonitors() // idempotent
        } finally {
            scope.cancel()
            controller.destroy()
        }
    }

    @Test
    fun `dialerViewModel decomposed match engine and simulation coordinator preserve exact behavior`() {
        val viewModel = createManagedViewModel()
        viewModel.updateTabSlotLeft("DIALPAD")
        assertEquals("DIALPAD", viewModel.tabSlotLeft.value)
        assertEquals("RECENTS", viewModel.tabSlotRight.value)

        viewModel.isFakeCallActive.value = true
        viewModel.fakeCallerName.value = "Primary Caller"
        viewModel.fakeCallerNumber.value = "+15551110000"
        viewModel.simulatedWaitingCallName.value = "Waiting Caller"
        viewModel.simulatedWaitingCallNumber.value = "+15552220000"

        viewModel.answerSimulatedWaitingCall(holdCurrent = true)
        assertEquals("Waiting Caller", viewModel.fakeCallerName.value)
        assertEquals("Primary Caller", viewModel.simulatedHeldCallName.value)

        viewModel.swapSimulatedCalls()
        assertEquals("Primary Caller", viewModel.fakeCallerName.value)
        assertEquals("Waiting Caller", viewModel.simulatedHeldCallName.value)

        viewModel.mergeSimulatedCalls()
        assertEquals(null, viewModel.simulatedHeldCallName.value)

        viewModel.clearSimulatedMultiCallState()
        assertEquals(null, viewModel.simulatedWaitingCallName.value)

        val contact = io.github.securephoneapps.securedialer.model.Contact(
            id = 1L,
            number = "+15553334444",
            name = "Élodie Vance",
            label = "Mobile",
            favorite = false,
            avatarText = "EV",
            avatarBgValue = 0xFF1E88E5,
            avatarTextColorValue = 0xFFFFFFFF,
            t9Mapping = "35634382623"
        )
        val matches = io.github.securephoneapps.securedialer.ui.viewmodel.DialerDialpadMatchEngine.computeMatches(
            contacts = listOf(contact),
            recents = emptyList(),
            query = "elod",
            nameFormat = ContactNameFormat.FIRST_NAME_FIRST
        )
        assertEquals(1, matches.size)
        assertEquals("+15553334444", matches.first().number)
    }

    @Test
    fun `build configuration enforces reproducible builds and supply-chain hardening`() {
        val appBuild = File("build.gradle.kts").readText()
        assertTrue("dependenciesInfo.includeInApk must be false", appBuild.contains("includeInApk = false"))
        assertTrue("dependenciesInfo.includeInBundle must be false", appBuild.contains("includeInBundle = false"))
        assertTrue("vcsInfo.include must be false for F-Droid RB", appBuild.contains("vcsInfo") && appBuild.contains("include = false"))
        assertFalse("Baseline Profile (ArtProfile) tasks must remain enabled for AOT startup optimization", appBuild.contains("ArtProfile"))
        assertTrue("Curated startup baseline-prof.txt must exist", File("src/main/baseline-prof.txt").isFile)
        assertTrue("Uncompressed 16KB-aligned jniLibs packaging must be enabled", appBuild.contains("useLegacyPackaging = false"))

        val wrapperProps = File("../gradle/wrapper/gradle-wrapper.properties").readText()
        assertTrue("Gradle wrapper must pin distributionSha256Sum", wrapperProps.contains("distributionSha256Sum="))

        val gradleProps = File("../gradle.properties").readText()
        assertFalse("Unused googleServices passthrough flag must be absent", gradleProps.contains("googleServices"))

        val settingsGradle = File("../settings.gradle.kts").readText()
        assertFalse("settings.gradle.kts must not use mavenLocal()", settingsGradle.contains("mavenLocal()"))
        assertFalse("settings.gradle.kts must not hardcode custom mirror URLs", settingsGradle.contains("storage-download.googleapis.com"))

        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertFalse("Manifest must not use android.permission.INTERNET", manifest.contains("android.permission.INTERNET"))
        assertTrue(
            "app/build.gradle.kts namespace must match io.github.securephoneapps.securedialer",
            appBuild.contains("namespace = \"io.github.securephoneapps.securedialer\"")
        )
        assertFalse("InCallActivity taskAffinity must not hardcode legacy template package", manifest.contains("com." + "example.incall"))
        assertTrue("InCallActivity taskAffinity must scope to applicationId", manifest.contains("\${applicationId}.incall"))
    }

    @Test
    fun `fastlane store metadata covers all 11 locales within strict limits`() {
        val fastlaneRoot = File("../fastlane/metadata/android")
        val expectedLocales = listOf(
            "en-US", "ar", "de-DE", "es-ES", "fr-FR",
            "hi-IN", "ja-JP", "pl-PL", "pt-BR", "tr-TR", "zh-CN"
        )
        val versionCodeStr = BuildConfig.VERSION_CODE.toString()

        expectedLocales.forEach { locale ->
            val dir = File(fastlaneRoot, locale)
            assertTrue("Missing Fastlane locale directory: $locale", dir.isDirectory)

            val title = File(dir, "title.txt").readText().trimEnd('\r', '\n')
            assertTrue("$locale title.txt length=${title.length}", title.length in 1..30)

            val shortDesc = File(dir, "short_description.txt").readText().trimEnd('\r', '\n')
            assertTrue("$locale short_description.txt length=${shortDesc.length}", shortDesc.length in 1..80)
            assertFalse("$locale short_description.txt should not end with punctuation", shortDesc.endsWith(".") || shortDesc.endsWith("。"))

            val fullDesc = File(dir, "full_description.txt").readText().trimEnd('\r', '\n')
            assertTrue("$locale full_description.txt length=${fullDesc.length}", fullDesc.length in 1..4000)

            val changelog = File(dir, "changelogs/$versionCodeStr.txt").readText().trimEnd('\r', '\n')
            assertTrue("$locale changelogs/$versionCodeStr.txt length=${changelog.length}", changelog.length in 1..500)
        }
    }
}
