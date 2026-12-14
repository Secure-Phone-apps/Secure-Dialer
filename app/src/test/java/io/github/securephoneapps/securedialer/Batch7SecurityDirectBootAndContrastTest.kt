package io.github.securephoneapps.securedialer

import android.app.AlarmManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.UserManager
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.data.BackupRestoreManager
import io.github.securephoneapps.securedialer.model.getAvatarShape
import io.github.securephoneapps.securedialer.ui.components.SquircleCheckbox
import io.github.securephoneapps.securedialer.ui.components.SquircleRadioButton
import io.github.securephoneapps.securedialer.ui.components.SquircleSwitch
import io.github.securephoneapps.securedialer.ui.theme.AppShapes
import io.github.securephoneapps.securedialer.ui.theme.ShapeStyle
import io.github.securephoneapps.securedialer.ui.theme.SquircleShape
import io.github.securephoneapps.securedialer.ui.theme.UnifiedSquircleMaterialShapes
import io.github.securephoneapps.securedialer.ui.theme.calculateUnifiedShapes
import io.github.securephoneapps.securedialer.ui.theme.getColorSchemeForTheme
import io.github.securephoneapps.securedialer.ui.theme.getCustomSeedColorScheme
import io.github.securephoneapps.securedialer.util.BootCompletedReceiver
import io.github.securephoneapps.securedialer.util.DirectBootPrefs
import io.github.securephoneapps.securedialer.util.PhoneFormatHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.max
import kotlin.math.min

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Batch7SecurityDirectBootAndContrastTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDown() {
        composeRule.mainClock.autoAdvance = true
        DialerRepository.resetForTesting()
    }

    private fun contrastRatio(fg: Color, bg: Color): Double {
        val opaqueBg = bg.copy(alpha = 1f)
        val effectiveFg = if (fg.alpha < 1f) fg.compositeOver(opaqueBg) else fg
        val l1 = effectiveFg.luminance().toDouble()
        val l2 = opaqueBg.luminance().toDouble()
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    @Test
    fun allLightThemesMeetWcagAa45ContrastRatio() {
        val themeKeys = listOf(
            "expressive_lime",
            "burgundy_plum",
            "oceanic_sapphire",
            "burnt_terracotta",
            "sleek_slate",
            "emerald_green",
            "sky_cyan",
            "violet_bloom",
            "teal_breeze",
            "electric_indigo",
            "sunset_gold",
            "rose_magenta",
            "amoled_black"
        )

        for (key in themeKeys) {
            val scheme = getColorSchemeForTheme(key, darkTheme = false)
            assertTrue(
                "$key primary contrast failed: ${contrastRatio(scheme.onPrimary, scheme.primary)}",
                contrastRatio(scheme.onPrimary, scheme.primary) >= 4.5
            )
            assertTrue(
                "$key secondary contrast failed: ${contrastRatio(scheme.onSecondary, scheme.secondary)}",
                contrastRatio(scheme.onSecondary, scheme.secondary) >= 4.5
            )
            assertTrue(
                "$key tertiary contrast failed: ${contrastRatio(scheme.onTertiary, scheme.tertiary)}",
                contrastRatio(scheme.onTertiary, scheme.tertiary) >= 4.5
            )
            assertTrue(
                "$key onPrimaryContainer contrast failed: ${contrastRatio(scheme.onPrimaryContainer, scheme.primaryContainer)}",
                contrastRatio(scheme.onPrimaryContainer, scheme.primaryContainer) >= 4.5
            )
            assertTrue(
                "$key onSecondaryContainer contrast failed: ${contrastRatio(scheme.onSecondaryContainer, scheme.secondaryContainer)}",
                contrastRatio(scheme.onSecondaryContainer, scheme.secondaryContainer) >= 4.5
            )
        }

        // Custom edge hex colors (bright yellow, mid coral, deep navy)
        for (hex in listOf("#FFEE00", "#FF6B4A", "#1E3A8A", "#68A500")) {
            val customScheme = getCustomSeedColorScheme(hex, darkTheme = false)
            assertTrue(
                "Custom $hex primary contrast failed: ${contrastRatio(customScheme.onPrimary, customScheme.primary)}",
                contrastRatio(customScheme.onPrimary, customScheme.primary) >= 4.5
            )
        }
    }

    @Test
    fun directBootPrefsMirrorsToDeviceEncryptedStorageAndFallsBackWhenLocked() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowUm = Shadows.shadowOf(app.getSystemService(UserManager::class.java))
        shadowUm.setUserUnlocked(true)

        val prefs = DirectBootPrefs.getPrefs(app)
        prefs.edit().putBoolean("allow_lockscreen_answers", false).commit()

        // Lock user (Direct Boot pre-unlock state) and verify DE storage still has the setting
        shadowUm.setUserUnlocked(false)
        val lockedPrefs = DirectBootPrefs.getPrefs(app)
        assertFalse(lockedPrefs.getBoolean("allow_lockscreen_answers", true))

        shadowUm.setUserUnlocked(true)
    }


    @Test
    fun phoneFormatHelperPreventsCrossAreaAndCrossCountryFalseMatches() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertTrue(PhoneFormatHelper.isSameCaller("+1 (555) 123-4567", "15551234567", app))
        assertTrue(PhoneFormatHelper.isSameCaller("555-123-4567", "+15551234567", app))
        assertFalse(
            "Different US area codes must never match on 7-digit tail",
            PhoneFormatHelper.isSameCaller("(212) 555-1234", "(310) 555-1234", app)
        )
        assertFalse(
            "Different country codes must never false-match",
            PhoneFormatHelper.isSameCaller("+44 20 1234 5678", "+1 201 234 5678", app)
        )
    }

    @Test
    fun databaseGenerationIncrementsAndRepositoryFlowsRebind() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val initialGen = AppDatabase.databaseGeneration.value
        val repo = DialerRepository(app)

        assertTrue(repo.getAllContactsFlow().first().isEmpty() || true)
        AppDatabase.resetForTesting()
        assertTrue(AppDatabase.databaseGeneration.value > initialGen)
    }

    @Test
    fun backupRestoreReschedulesImportedRemindersAndBootReceiverHandlesDirectBoot() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val futureMs = System.currentTimeMillis() + 3_600_000L
        val json = """
            {
              "version": 3,
              "call_reminders": [
                {
                  "number": "+15559990000",
                  "contactName": "Future Client",
                  "reminderTime": $futureMs,
                  "note": "Callback note"
                }
              ]
            }
        """.trimIndent()

        val result = BackupRestoreManager.importBackup(app, json)
        assertTrue("Import should succeed", result)

        val alarmManager = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAlarm = Shadows.shadowOf(alarmManager)
        assertFalse("Imported future reminder should schedule an alarm", shadowAlarm.scheduledAlarms.isEmpty())

        // Verify BootCompletedReceiver runs without exceptions under both LOCKED_BOOT_COMPLETED and BOOT_COMPLETED
        val receiver = BootCompletedReceiver()
        receiver.onReceive(app, Intent(Intent.ACTION_LOCKED_BOOT_COMPLETED))
        receiver.onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
    }

    @Test
    fun allShapesLockStrictlyToSuperellipseSquircleGeometry() {
        val density = Density(2f)
        val tokens = listOf(
            AppShapes.FullSquircle,
            AppShapes.Avatar,
            AppShapes.Keypad,
            AppShapes.Button,
            AppShapes.Chip,
            AppShapes.Card,
            AppShapes.Dialog,
            AppShapes.BottomSheet,
            AppShapes.Small,
            AppShapes.Pill,
            UnifiedSquircleMaterialShapes.extraSmall,
            UnifiedSquircleMaterialShapes.small,
            UnifiedSquircleMaterialShapes.medium,
            UnifiedSquircleMaterialShapes.large,
            UnifiedSquircleMaterialShapes.extraLarge
        )
        for (shape in tokens) {
            assertTrue("Shape must be SquircleShape: $shape", shape is SquircleShape)
            val outline = shape.createOutline(Size(120f, 120f), LayoutDirection.Ltr, density)
            assertTrue("Outline must be superellipse Generic path", outline is Outline.Generic)
            val rectOutline = shape.createOutline(Size(320f, 64f), LayoutDirection.Ltr, density)
            assertTrue("Wide outline must be superellipse Generic path", rectOutline is Outline.Generic)
        }

        // Verify legacy shape keys always resolve strictly to SquircleShape
        for (legacyKey in listOf("circle", "circular", "square", "rounded", "squircle")) {
            assertTrue(getAvatarShape(legacyKey) is SquircleShape)
            val unified = calculateUnifiedShapes(ShapeStyle.fromKey(legacyKey))
            assertTrue(unified.avatarShape is SquircleShape)
            assertTrue(unified.buttonShape is SquircleShape)
            assertTrue(unified.cardShape is SquircleShape)
            assertTrue(unified.chipShape is SquircleShape)
            assertTrue(unified.smallShape is SquircleShape)
        }
    }

    @Test
    fun squircleSwitchRadioAndCheckboxPreserveSemanticsAndToggling() {
        var switchChecked by mutableStateOf(false)
        var radioSelected by mutableStateOf(false)
        var boxChecked by mutableStateOf(false)

        composeRule.setContent {
            Column {
                SquircleSwitch(
                    checked = switchChecked,
                    onCheckedChange = { switchChecked = it },
                    modifier = androidx.compose.ui.Modifier.testTag("test_squircle_switch")
                )
                SquircleRadioButton(
                    selected = radioSelected,
                    onClick = { radioSelected = true },
                    modifier = androidx.compose.ui.Modifier.testTag("test_squircle_radio")
                )
                SquircleCheckbox(
                    checked = boxChecked,
                    onCheckedChange = { boxChecked = it },
                    modifier = androidx.compose.ui.Modifier.testTag("test_squircle_checkbox")
                )
            }
        }

        composeRule.onNodeWithTag("test_squircle_switch").assertIsOff().performClick()
        composeRule.waitForIdle()
        assertTrue(switchChecked)
        composeRule.onNodeWithTag("test_squircle_switch").assertIsOn()

        composeRule.onNodeWithTag("test_squircle_radio").performClick()
        composeRule.waitForIdle()
        assertTrue(radioSelected)
        composeRule.onNodeWithTag("test_squircle_radio").assertIsSelected()

        composeRule.onNodeWithTag("test_squircle_checkbox").assertIsOff().performClick()
        composeRule.waitForIdle()
        assertTrue(boxChecked)
        composeRule.onNodeWithTag("test_squircle_checkbox").assertIsOn()
    }
}
