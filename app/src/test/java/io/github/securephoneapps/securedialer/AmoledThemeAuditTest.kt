package io.github.securephoneapps.securedialer

import android.app.Application
import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.model.ThemeMode
import io.github.securephoneapps.securedialer.ui.theme.getColorSchemeForTheme
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.DirectBootPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AmoledThemeAuditTest {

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
        DirectBootPrefs.getPrefs(app, "dialer_prefs").edit().clear().commit()
        runBlocking(Dispatchers.IO) {
            AppDatabase.getDatabase(app).clearAllTables()
        }
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        DialerRepository.resetForTesting()
        runBlocking(Dispatchers.IO) {
            AppDatabase.getDatabase(app).clearAllTables()
        }
        AppDatabase.resetForTesting()
    }

    @Test
    fun `verify amoled mode state updates and persists in ViewModel`() {
        val viewModel = createManagedViewModel()

        // Set AMOLED mode to true
        viewModel.updateAmoledMode(true)
        assertTrue(viewModel.isAmoledMode.value)

        // Verify persistence in SharedPreferences
        val prefs = app.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE)
        assertTrue(prefs.getBoolean("is_amoled_mode", false))

        // Toggle back to false
        viewModel.updateAmoledMode(false)
        assertFalse(viewModel.isAmoledMode.value)
        assertFalse(prefs.getBoolean("is_amoled_mode", true))
    }

    @Ignore("Obsolete: AMOLED mode no longer forces dark theme activation")
    @Test
    fun `verify enabling amoled mode auto-activates dark theme if disabled`() {
        val viewModel = createManagedViewModel()

        // Force dark theme to false
        viewModel.updateDarkTheme(false)
        assertFalse(viewModel.isDarkTheme.value)

        // Old behavior forced dark theme
        viewModel.updateAmoledMode(true)
        assertTrue(viewModel.isAmoledMode.value)
        assertTrue(viewModel.isDarkTheme.value)
    }

    @Test
    fun `verify enabling amoled mode preserves current theme mode without forcing dark theme`() {
        val viewModel = createManagedViewModel()
        val prefs = app.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE)

        // Force light theme
        viewModel.updateThemeMode(ThemeMode.LIGHT)
        assertFalse(viewModel.isDarkTheme.value)

        // Enabling AMOLED mode must preserve LIGHT mode without forcing DARK
        viewModel.updateAmoledMode(true)
        assertTrue(viewModel.isAmoledMode.value)
        assertEquals(ThemeMode.LIGHT, viewModel.themeMode.value)
        assertFalse(viewModel.isDarkTheme.value)
        assertTrue(prefs.getBoolean("is_amoled_mode", false))
        assertFalse(prefs.getBoolean("is_dark_theme", true))
        assertEquals("LIGHT", prefs.getString("theme_mode", null))

        // System mode is also preserved when toggling AMOLED
        viewModel.updateThemeMode(ThemeMode.SYSTEM, isSystemDark = false)
        viewModel.updateAmoledMode(false)
        viewModel.updateAmoledMode(true)
        assertEquals(ThemeMode.SYSTEM, viewModel.themeMode.value)
        assertEquals("SYSTEM", prefs.getString("theme_mode", null))
    }

    @Test
    fun `verify true black oled color values conform to pure black specifications`() {
        val pureBlack = Color(0xFF000000)
        assertEquals(0f, pureBlack.red, 0.001f)
        assertEquals(0f, pureBlack.green, 0.001f)
        assertEquals(0f, pureBlack.blue, 0.001f)
        assertEquals(1f, pureBlack.alpha, 0.001f)
    }

    @Test
    fun `verify getColorSchemeForTheme produces valid theme schemes`() {
        val darkScheme = getColorSchemeForTheme("ocean_blue", darkTheme = true)
        assertEquals(Color(0xFF000000), darkScheme.background)

        val lightScheme = getColorSchemeForTheme("ocean_blue", darkTheme = false)
        assertEquals(Color(0xFFFFFFFF), lightScheme.background)
    }
}
