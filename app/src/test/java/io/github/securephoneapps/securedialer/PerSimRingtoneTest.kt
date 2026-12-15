/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.telecom.PhoneAccountHandle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.ui.components.CallingAccountsSettings
import io.github.securephoneapps.securedialer.ui.components.SoundAndGesturesSettings
import io.github.securephoneapps.securedialer.ui.theme.MyApplicationTheme
import io.github.securephoneapps.securedialer.ui.theme.ThemeMode
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.DirectBootPrefs
import io.github.securephoneapps.securedialer.util.InCallServiceAudioCoordinator
import io.github.securephoneapps.securedialer.util.ResolvedRingtone
import io.github.securephoneapps.securedialer.util.RingtoneResolver
import io.github.securephoneapps.securedialer.util.SimAccountInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PerSimRingtoneTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private val viewModelStore = ViewModelStore()

    private fun createManagedViewModel(key: String = "vm_${System.nanoTime()}"): DialerViewModel {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return DialerViewModel(app) as T
            }
        }
        return ViewModelProvider(viewModelStore, factory)[key, DialerViewModel::class.java]
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        DialerRepository.resetForTesting()
        DirectBootPrefs.getPrefs(app, "dialer_prefs").edit().clear().commit()
        RingtoneResolver.deleteCustomRingtoneFileForSlot(app, 1)
        RingtoneResolver.deleteCustomRingtoneFileForSlot(app, 2)
        runBlocking(Dispatchers.IO) {
            AppDatabase.getDatabase(app).clearAllTables()
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        RingtoneResolver.deleteCustomRingtoneFileForSlot(app, 1)
        RingtoneResolver.deleteCustomRingtoneFileForSlot(app, 2)
        DialerRepository.resetForTesting()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `resolveSlotFromHandleId resolves subscription ids, ICCID tokens, 0-based and 1-based handles`() {
        val component = ComponentName("com.android.phone", "com.android.services.telephony.TelephonyConnectionService")
        val handle0 = PhoneAccountHandle(component, "0")
        val handle1 = PhoneAccountHandle(component, "1")

        val simAccounts = listOf(
            SimAccountInfo(
                slotIndex = 0,
                subscriptionId = 11,
                displayName = "Work",
                carrierName = "Carrier A",
                number = "+15550001",
                accountHandle = handle0
            ),
            SimAccountInfo(
                slotIndex = 1,
                subscriptionId = 24,
                displayName = "Personal",
                carrierName = "Carrier B",
                number = "+15550002",
                accountHandle = handle1
            )
        )

        // Exact & token subscription ID match
        assertEquals(1, RingtoneResolver.resolveSlotFromHandleId("11", simAccounts))
        assertEquals(2, RingtoneResolver.resolveSlotFromHandleId("24", simAccounts))
        assertEquals(2, RingtoneResolver.resolveSlotFromHandleId("sub_24_telephony", simAccounts))

        // Zero-based handles ("0" / "1") when handle list contains 0-based ID
        assertEquals(1, RingtoneResolver.resolveSlotFromHandleId("0", simAccounts, listOf(handle0, handle1)))
        assertEquals(2, RingtoneResolver.resolveSlotFromHandleId("1", simAccounts, listOf(handle0, handle1)))
        assertEquals(2, RingtoneResolver.resolveSlotFromHandleId("sim_1", emptyList(), listOf(PhoneAccountHandle(component, "sim_0"))))

        // One-based handles ("sim_1" / "sim_2") without 0-based indicator
        assertEquals(1, RingtoneResolver.resolveSlotFromHandleId("sim_1", emptyList(), emptyList()))
        assertEquals(2, RingtoneResolver.resolveSlotFromHandleId("sim_2", emptyList(), emptyList()))

        // Long ICCID-style subscription ID substring match
        val iccidAccounts = listOf(
            SimAccountInfo(0, 890126, "SIM 1", "A", "", null),
            SimAccountInfo(1, 890141, "SIM 2", "B", "", null)
        )
        assertEquals(2, RingtoneResolver.resolveSlotFromHandleId("89014100001234", iccidAccounts))
    }

    @Test
    fun `resolveSystemRingtoneUriForSlot probes OEM-specific keys across OnePlus, Samsung, Xiaomi, Huawei, and handles SecurityException`() {
        val sim1Uri = Uri.parse("content://media/internal/audio/media/101")
        val onePlusSim2Uri = Uri.parse("content://media/internal/audio/media/202")
        val samsungSim2Uri = Uri.parse("content://media/internal/audio/media/303")
        val xiaomiSim2Uri = Uri.parse("content://media/internal/audio/media/404")
        val huaweiSim2Uri = Uri.parse("content://media/internal/audio/media/505")

        // OnePlus / OxygenOS / ColorOS (OnePlus Nord N30 SE case)
        val resolvedOnePlusSim2 = RingtoneResolver.resolveSystemRingtoneUriForSlot(
            context = app,
            simSlot = 2,
            subscriptionId = 2,
            manufacturer = "OnePlus",
            brand = "OnePlus",
            systemSettingReader = { key ->
                when (key) {
                    "ringtone_sim2" -> onePlusSim2Uri.toString()
                    else -> null
                }
            },
            ringtoneManagerUriReader = { sim1Uri }
        )
        assertEquals(onePlusSim2Uri, resolvedOnePlusSim2)

        // Samsung OneUI via OEM RingtoneManager type 128 when Settings key is absent
        val resolvedSamsungSim2 = RingtoneResolver.resolveSystemRingtoneUriForSlot(
            context = app,
            simSlot = 2,
            subscriptionId = 2,
            manufacturer = "samsung",
            brand = "samsung",
            systemSettingReader = { null },
            ringtoneManagerUriReader = { type ->
                when (type) {
                    128 -> samsungSim2Uri
                    else -> sim1Uri
                }
            }
        )
        assertEquals(samsungSim2Uri, resolvedSamsungSim2)

        // Xiaomi / Redmi / POCO
        val resolvedXiaomiSim2 = RingtoneResolver.resolveSystemRingtoneUriForSlot(
            context = app,
            simSlot = 2,
            subscriptionId = 2,
            manufacturer = "Xiaomi",
            brand = "Redmi",
            systemSettingReader = { key ->
                if (key == "ringtone_sound_slot_2") xiaomiSim2Uri.toString() else null
            },
            ringtoneManagerUriReader = { sim1Uri }
        )
        assertEquals(xiaomiSim2Uri, resolvedXiaomiSim2)

        // Huawei / Honor
        val resolvedHuaweiSim2 = RingtoneResolver.resolveSystemRingtoneUriForSlot(
            context = app,
            simSlot = 2,
            subscriptionId = 2,
            manufacturer = "HUAWEI",
            brand = "HONOR",
            systemSettingReader = { key ->
                if (key == "ringtone2") huaweiSim2Uri.toString() else null
            },
            ringtoneManagerUriReader = { sim1Uri }
        )
        assertEquals(huaweiSim2Uri, resolvedHuaweiSim2)

        // Android 12-15 @Readable SecurityException on OEM Settings key -> falls back cleanly to OEM RingtoneManager type or primary
        val resolvedFallback = RingtoneResolver.resolveSystemRingtoneUriForSlot(
            context = app,
            simSlot = 2,
            subscriptionId = 2,
            manufacturer = "OnePlus",
            brand = "OnePlus",
            systemSettingReader = { key ->
                try {
                    if (key == "ringtone_sim2") throw SecurityException("Blocked by SettingsProvider @Readable")
                    null
                } catch (_: SecurityException) {
                    null
                }
            },
            ringtoneManagerUriReader = { type ->
                if (type == android.media.RingtoneManager.TYPE_RINGTONE) sim1Uri else null
            }
        )
        assertEquals(sim1Uri, resolvedFallback)
    }

    @Test
    fun `resolveRingtoneForSlot keeps SIM 1 and SIM 2 independent including custom URIs, Silent, and local audio files`() {
        val uri1 = "content://media/internal/audio/media/11"
        val uri2 = "content://media/internal/audio/media/22"

        DirectBootPrefs.getPrefs(app, "dialer_prefs").edit()
            .putString(RingtoneResolver.PREF_SIM1_RINGTONE_URI, uri1)
            .putString(RingtoneResolver.PREF_SIM2_RINGTONE_URI, uri2)
            .commit()

        val res1 = RingtoneResolver.resolveRingtoneForSlot(app, simSlot = 1)
        val res2 = RingtoneResolver.resolveRingtoneForSlot(app, simSlot = 2)

        assertTrue(res1 is ResolvedRingtone.UriTarget)
        assertTrue(res2 is ResolvedRingtone.UriTarget)
        assertEquals(Uri.parse(uri1), (res1 as ResolvedRingtone.UriTarget).uri)
        assertEquals(Uri.parse(uri2), (res2 as ResolvedRingtone.UriTarget).uri)

        // Setting SIM 2 to SILENT must leave SIM 1 active
        DirectBootPrefs.getPrefs(app, "dialer_prefs").edit()
            .putString(RingtoneResolver.PREF_SIM2_RINGTONE_URI, RingtoneResolver.RINGTONE_SILENT_SENTINEL)
            .commit()

        assertTrue(RingtoneResolver.resolveRingtoneForSlot(app, simSlot = 1) is ResolvedRingtone.UriTarget)
        assertEquals(ResolvedRingtone.Silent, RingtoneResolver.resolveRingtoneForSlot(app, simSlot = 2))

        // Importing a custom audio file for SIM 2 copies to DE storage and resolves LocalFileTarget
        val tempAudio = File(app.cacheDir, "custom_sim2_tone.mp3").apply {
            writeBytes(byteArrayOf(0x49, 0x44, 0x33, 0x03, 0x00, 0x01, 0x02, 0x03))
        }
        try {
            val imported = RingtoneResolver.importCustomRingtoneAudio(app, simSlot = 2, Uri.fromFile(tempAudio))
            assertNotNull(imported)
            assertTrue(imported!!.prefValue.startsWith(RingtoneResolver.RINGTONE_LOCAL_FILE_PREFIX))

            DirectBootPrefs.getPrefs(app, "dialer_prefs").edit()
                .putString(RingtoneResolver.PREF_SIM2_RINGTONE_URI, imported.prefValue)
                .putString(RingtoneResolver.PREF_SIM2_RINGTONE_TITLE, imported.title)
                .commit()

            val localRes = RingtoneResolver.resolveRingtoneForSlot(app, simSlot = 2)
            assertTrue(localRes is ResolvedRingtone.LocalFileTarget)
            assertTrue(File((localRes as ResolvedRingtone.LocalFileTarget).filePath).exists())

            // Cleanup removes file and missing file falls back gracefully to UriTarget (or Silent if no system ringtone)
            RingtoneResolver.deleteCustomRingtoneFileForSlot(app, 2)
            assertFalse(File(localRes.filePath).exists())
            val afterDelete = RingtoneResolver.resolveRingtoneForSlot(app, simSlot = 2)
            assertFalse(afterDelete is ResolvedRingtone.LocalFileTarget)
        } finally {
            tempAudio.delete()
        }
    }

    @Test
    fun `viewModel persists SIM 1 and SIM 2 ringtones to SharedPreferences and Room across reload`() = runBlocking {
        val vm = createManagedViewModel("vm_ringtone_init")
        val sim1Uri = Uri.parse("content://media/internal/audio/media/41")
        val sim2Uri = Uri.parse("content://media/internal/audio/media/82")

        vm.updateSimRingtone(1, sim1Uri.toString(), "Nebula")
        vm.updateSimRingtone(2, RingtoneResolver.RINGTONE_SILENT_SENTINEL, "")
        delay(250)

        assertEquals(sim1Uri.toString(), vm.sim1RingtoneUri.value)
        assertEquals("Nebula", vm.sim1RingtoneTitle.value)
        assertEquals(RingtoneResolver.RINGTONE_SILENT_SENTINEL, vm.sim2RingtoneUri.value)

        val dao = AppDatabase.getDatabase(app).dialerDao()
        assertEquals(sim1Uri.toString(), dao.getSetting(RingtoneResolver.PREF_SIM1_RINGTONE_URI))
        assertEquals("Nebula", dao.getSetting(RingtoneResolver.PREF_SIM1_RINGTONE_TITLE))
        assertEquals(RingtoneResolver.RINGTONE_SILENT_SENTINEL, dao.getSetting(RingtoneResolver.PREF_SIM2_RINGTONE_URI))

        // Update SIM 2 to explicit URI, then verify fresh ViewModel hydration preserves both
        vm.updateSimRingtone(2, sim2Uri.toString(), "Orion")
        delay(250)

        val reloadedVm = createManagedViewModel("vm_ringtone_reload")
        delay(150)
        assertEquals(sim1Uri.toString(), reloadedVm.sim1RingtoneUri.value)
        assertEquals("Nebula", reloadedVm.sim1RingtoneTitle.value)
        assertEquals(sim2Uri.toString(), reloadedVm.sim2RingtoneUri.value)
        assertEquals("Orion", reloadedVm.sim2RingtoneTitle.value)

        // Setting DEFAULT_RINGTONE_URI resets back to system default
        reloadedVm.setSimSystemRingtoneUri(2, Settings.System.DEFAULT_RINGTONE_URI)
        delay(100)
        assertEquals("", reloadedVm.sim2RingtoneUri.value)
    }

    @Test
    fun `inCallServiceAudioCoordinator handles startRinging and stopRinging safely`() {
        val controller = Robolectric.buildService(MyInCallService::class.java).create()
        val service = controller.get()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val coordinator = InCallServiceAudioCoordinator(
            inCallService = service,
            mainHandler = Handler(Looper.getMainLooper()),
            scope = scope
        )

        try {
            DirectBootPrefs.getPrefs(app, "dialer_prefs").edit()
                .putString(RingtoneResolver.PREF_SIM1_RINGTONE_URI, RingtoneResolver.RINGTONE_SILENT_SENTINEL)
                .commit()

            coordinator.startRinging(null)
            coordinator.stopRinging()
        } finally {
            scope.cancel()
            controller.destroy()
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-port-xhdpi", sdk = [36])
    fun `ringtone settings UI displays single and dual SIM rows, opens options dialog, and resets cleanly on narrow viewport`() {
        val vm = createManagedViewModel("vm_ringtone_ui")
        vm.updateSimRingtone(2, "content://media/internal/audio/media/99", "Orion")
        composeRule.mainClock.autoAdvance = true

        composeRule.setContent {
            MyApplicationTheme(themeMode = ThemeMode.DARK) {
                CompositionLocalProvider(
                    LocalDensity provides Density(density = 2.0f, fontScale = 1.5f)
                ) {
                    Box(modifier = Modifier.requiredSize(width = 320.dp, height = 640.dp)) {
                        SoundAndGesturesSettings(
                            viewModel = vm,
                            cardBgColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }
            }
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()

        // Both SIM 1 and SIM 2 rows visible
        composeRule.onNodeWithTag("sound_gestures_list").performScrollToNode(hasTestTag("ringtone_sim_1_row"))
        composeRule.onNodeWithTag("ringtone_sim_1_row").assertIsDisplayed()
        composeRule.onNodeWithTag("ringtone_sim_2_row").assertIsDisplayed()
        composeRule.onNodeWithTag("ringtone_sim_2_reset_btn").assertIsDisplayed()

        // Tapping SIM 1 row opens RingtoneSelectionDialog with all 4 options
        composeRule.onNodeWithTag("ringtone_sim_1_row").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ringtone_option_follow_system").assertIsDisplayed()
        composeRule.onNodeWithTag("ringtone_option_choose_system").assertIsDisplayed()
        composeRule.onNodeWithTag("ringtone_option_choose_file").assertIsDisplayed()
        composeRule.onNodeWithTag("ringtone_option_silent").assertIsDisplayed()

        // Choosing Silent updates ViewModel and shows SIM 1 reset button
        composeRule.onNodeWithTag("ringtone_option_silent").performClick()
        composeRule.waitForIdle()
        assertEquals(RingtoneResolver.RINGTONE_SILENT_SENTINEL, vm.sim1RingtoneUri.value)
        composeRule.onNodeWithTag("ringtone_sim_1_reset_btn").assertIsDisplayed()

        // Clicking SIM 1 reset clears back to system default
        composeRule.onNodeWithTag("ringtone_sim_1_reset_btn").performClick()
        composeRule.waitForIdle()
        assertEquals("", vm.sim1RingtoneUri.value)
        assertEquals(0, composeRule.onAllNodesWithTag("ringtone_sim_1_reset_btn").fetchSemanticsNodes().size)
    }

    @Test
    fun `callingAccountsSettings displays SIM Ringtones shortcut and triggers navigation`() {
        val vm = createManagedViewModel("vm_calling_accounts_ui")
        var openedRingtones = false

        composeRule.setContent {
            MyApplicationTheme(themeMode = ThemeMode.LIGHT) {
                CallingAccountsSettings(
                    viewModel = vm,
                    cardBgColor = MaterialTheme.colorScheme.surfaceVariant,
                    onOpenRingtoneSettings = { openedRingtones = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("calling_accounts_list")
            .performScrollToNode(hasTestTag("calling_accounts_sim_ringtones_nav"))
        composeRule.onNodeWithTag("calling_accounts_sim_ringtones_nav").performClick()
        assertTrue(openedRingtones)
    }
}
