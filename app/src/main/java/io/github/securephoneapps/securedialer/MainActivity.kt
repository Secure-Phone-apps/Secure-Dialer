/*
 * Copyright (C) 2026 MovStore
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

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.data.DatabaseIntegrityStatus
import io.github.securephoneapps.securedialer.data.DatabaseKeyManager
import io.github.securephoneapps.securedialer.model.ThemeMode
import io.github.securephoneapps.securedialer.ui.MainScreen
import io.github.securephoneapps.securedialer.ui.components.MainActivityBiometricLockScreen
import io.github.securephoneapps.securedialer.ui.components.MainActivityIntegrityDialogs
import io.github.securephoneapps.securedialer.ui.theme.MyApplicationTheme
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.BiometricReLockGuard
import io.github.securephoneapps.securedialer.util.DirectBootPrefs
import io.github.securephoneapps.securedialer.util.VaultBiometricAuthHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : BaseDialerActivity() {

    companion object {
        @Volatile
        private var lastAppliedNightMode: Int? = null

        /**
         * Syncs the user's in-app [ThemeMode] with Android 12+ per-app night mode so the OS
         * starting window always matches the chosen theme instead of flashing white.
         */
        fun applyAppNightMode(context: Context, mode: ThemeMode) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
            val targetMode = when (mode) {
                ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
                ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
                ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
            }
            if (lastAppliedNightMode == targetMode) return
            try {
                val uiModeManager = context.getSystemService(UiModeManager::class.java) ?: return
                uiModeManager.setApplicationNightMode(targetMode)
                lastAppliedNightMode = targetMode
            } catch (_: Throwable) {}
        }

        private fun readSavedThemeMode(context: Context): ThemeMode {
            val prefs = DirectBootPrefs.getPrefs(context, "dialer_prefs")
            val savedModeStr = prefs.getString("theme_mode", null)
            return when {
                savedModeStr != null -> ThemeMode.fromString(savedModeStr)
                prefs.contains("is_dark_theme") -> {
                    if (prefs.getBoolean("is_dark_theme", true)) ThemeMode.DARK else ThemeMode.LIGHT
                }
                else -> ThemeMode.SYSTEM
            }
        }
    }

    private val viewModel: DialerViewModel by viewModels()
    private val isAppAuthenticated = mutableStateOf(false)
    private val systemNightModeState = mutableStateOf<Boolean?>(null)
    private var isAuthenticating = false
    private var suppressAutoAuthUntilStop = false
    private var isAppStopped = false
    private var isLaunchedForCall = false

    private fun readIsNightMode(config: Configuration): Boolean? =
        when (config.uiMode and Configuration.UI_MODE_NIGHT_MASK) {
            Configuration.UI_MODE_NIGHT_YES -> true
            Configuration.UI_MODE_NIGHT_NO -> false
            else -> null
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashStartUptimeMs = SystemClock.uptimeMillis()
        val androidxSplash = installSplashScreen()
        androidxSplash.setKeepOnScreenCondition {
            !AppDatabase.isRobolectricEnvironment() &&
                !CallLogCache.diskLoadFinishedFlow.value &&
                (SystemClock.uptimeMillis() - splashStartUptimeMs) < 100L
        }
        super.onCreate(savedInstanceState)
        CallManager.appContext = applicationContext

        // Lightweight pre-Frame-1 preference reads (avoids constructing DialerViewModel early)
        val savedThemeMode = readSavedThemeMode(this)
        applyAppNightMode(this, savedThemeMode)
        val initialNightMode = readIsNightMode(resources.configuration)
        if (initialNightMode != null) {
            systemNightModeState.value = initialNightMode
        }

        val isBiometricEnabled = DirectBootPrefs.getPrefs(this, "dialer_prefs")
            .getBoolean("is_biometric_lock_enabled", false)
        // FIXED: Do not restore authentication across process recreation if biometric lock is enabled
        if (savedInstanceState != null && !isBiometricEnabled) {
            isAppAuthenticated.value = savedInstanceState.getBoolean("is_authenticated", false)
        } else {
            isAppAuthenticated.value = !isBiometricEnabled
        }

        enableEdgeToEdge()

        // NATIVE ANDROID 12+ INSTANT SPLASH DISMISSAL:
        // By default on API 31+, Android WindowManager and OEM ROMs (MIUI, One UI, ColorOS)
        // hold the logo splash screen for 1-3 seconds. Setting an exit animation listener
        // and calling remove() immediately dismisses the splash screen on first frame draw.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { splashScreenView ->
                try {
                    splashScreenView.remove()
                } catch (_: Throwable) {}
            }
        }

        if (intent?.getBooleanExtra("TRIGGER_FAKE_CALL", false) == true) {
            setLockScreenVisibility(true)
        }

        try {
            handleIntent(intent)
        } catch (_: Exception) {}

        setContent {
            val context = LocalContext.current
            LaunchedEffect(Unit) {
                withFrameNanos { }
                try {
                    reportFullyDrawn()
                } catch (_: Throwable) {}
                initialNightMode?.let { isNight ->
                    viewModel.syncSystemNightMode(isNight)
                }
            }
            var showRestrictedSettingsDialog by remember { mutableStateOf(false) }
            val isCallActive by viewModel.isCallActive

            // FIXED: Prevent lock screen back-gesture from revealing private contacts or recents
            val keyguardManager = remember { context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager }
            BackHandler(enabled = keyguardManager?.isKeyguardLocked == true) {
                if (isCallActive) {
                    moveTaskToBack(true)
                } else {
                    dismissCallUiAndExit()
                }
            }

            LaunchedEffect(viewModel.isFakeCallActive.value, isCallActive) {
                try {
                    val isFake = viewModel.isFakeCallActive.value
                    setLockScreenVisibility(isFake)
                    if (!isCallActive && isLaunchedForCall && CallManager.calls.value.isEmpty() && !isFake) {
                        dismissCallUiAndExit()
                    }
                } catch (_: Exception) {}
            }

            val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                    if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                        val isFake = viewModel.isFakeCallActive.value
                        if (isFake) {
                            isAppAuthenticated.value = true
                            setLockScreenVisibility(true)
                        } else if (viewModel.isBiometricLockEnabled.value) {
                            if (!isAuthenticating && !isAppAuthenticated.value && !suppressAutoAuthUntilStop) {
                                window.decorView.post {
                                    if (!isFinishing && !isDestroyed && viewModel.isBiometricLockEnabled.value && !isAppAuthenticated.value && !suppressAutoAuthUntilStop) {
                                        triggerDeviceAuthentication()
                                    }
                                }
                            }
                        } else {
                            isAppAuthenticated.value = true
                        }
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            LaunchedEffect(isAppAuthenticated.value) {
                if (isAppAuthenticated.value) {
                    viewModel.flushPendingExternalNumber()
                }
            }

            val dbIntegrityStatus by AppDatabase.integrityStatus.collectAsStateWithLifecycle()

            val currentThemeMode by viewModel.themeMode
            val systemNightOverride by systemNightModeState
            val effectiveDark = when (currentThemeMode) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> systemNightOverride ?: isSystemInDarkTheme()
            }
            LaunchedEffect(effectiveDark) {
                val barStyle = if (effectiveDark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle
                )
            }

            val currentThemeColor by viewModel.themeColor
            val customColorHex by viewModel.customColorHex
            val isAmoledMode by viewModel.isAmoledMode
            val isM3Expressive by viewModel.isM3Expressive
            val useDynamicColor by viewModel.useDynamicColor

            MyApplicationTheme(
                themeMode = currentThemeMode,
                darkTheme = effectiveDark,
                dynamicColor = useDynamicColor,
                themeColor = currentThemeColor,
                customColorHex = customColorHex,
                isAmoledMode = isAmoledMode,
                isM3Expressive = isM3Expressive
            ) {
                if (showRestrictedSettingsDialog) {
                    io.github.securephoneapps.securedialer.ui.components.DefaultDialerGuideDialog(
                        viewModel = viewModel,
                        onDismiss = { showRestrictedSettingsDialog = false }
                    )
                }

                MainActivityIntegrityDialogs(
                    integrityStatus = dbIntegrityStatus,
                    onRetryRecovery = {
                        lifecycleScope.launch(Dispatchers.IO) {
                            AppDatabase.retryOpenOnTransientRecovery(applicationContext, force = true)
                        }
                    },
                    onDismissQuarantine = { AppDatabase.dismissIntegrityWarning() }
                )

                if (isAppAuthenticated.value) {
                    MainScreen(
                        viewModel = viewModel,
                        onShowRestrictedSettings = { showRestrictedSettingsDialog = true },
                        isDefaultDialer = viewModel.isDefaultDialer.value
                    )
                } else {
                    MainActivityBiometricLockScreen(
                        onUnlockClick = {
                            suppressAutoAuthUntilStop = false
                            isAuthenticating = false
                            triggerDeviceAuthentication()
                        }
                    )
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // Only preserve authentication in state if biometric lock is turned off
        if (!viewModel.isBiometricLockEnabled.value) {
            outState.putBoolean("is_authenticated", isAppAuthenticated.value)
        }
    }

    override fun onPause() {
        super.onPause()
        CallManager.setAppInForeground(false)
        BiometricReLockGuard.onActivityPause()
    }

    override fun onStop() {
        super.onStop()
        CallManager.setAppInForeground(false)
        isAppStopped = true
        suppressAutoAuthUntilStop = false
        if (viewModel.isBiometricLockEnabled.value &&
            !viewModel.isFakeCallActive.value &&
            !BiometricReLockGuard.isExternalFlowPendingForTesting()
        ) {
            DatabaseKeyManager.wipeInMemoryKey()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        readIsNightMode(newConfig)?.let { isNight ->
            systemNightModeState.value = isNight
            viewModel.syncSystemNightMode(isNight)
        }
    }

    override fun onResume() {
        super.onResume()
        readIsNightMode(resources.configuration)?.let { isNight ->
            systemNightModeState.value = isNight
            viewModel.syncSystemNightMode(isNight)
        }
        CallManager.setAppInForeground(true)
        BiometricReLockGuard.onActivityResume()
        updateDefaultDialerStatus(this)
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.READ_CALL_LOG) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            viewModel.syncData(force = false)
        }
        if (AppDatabase.integrityStatus.value is DatabaseIntegrityStatus.TransientKeystoreError ||
            AppDatabase.integrityStatus.value is DatabaseIntegrityStatus.NativeCryptoLoadError
        ) {
            lifecycleScope.launch(Dispatchers.IO) {
                AppDatabase.retryOpenOnTransientRecoveryIfUnlocked(applicationContext, force = true)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        CallManager.setMainActivityInForeground(true)
        val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isDeviceLocked = keyguardManager?.isKeyguardLocked == true
        if (viewModel.isFakeCallActive.value) {
            BiometricReLockGuard.clear()
            isAppAuthenticated.value = true
            setLockScreenVisibility(true)
        } else {
            val wasStopped = isAppStopped
            isAppStopped = false
            if (BiometricReLockGuard.shouldRequireReAuthOnStart(
                    isBiometricEnabled = viewModel.isBiometricLockEnabled.value,
                    isFakeCallActive = false,
                    wasAppStopped = wasStopped,
                    isKeyguardLocked = isDeviceLocked
                )
            ) {
                DatabaseKeyManager.wipeInMemoryKey()
                isAppAuthenticated.value = false
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (viewModel.isFakeCallActive.value) {
            setLockScreenVisibility(true)
        }
    }

    private fun triggerDeviceAuthentication() {
        if (isAuthenticating) return
        val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (keyguardManager?.isDeviceSecure != true) {
            isAppAuthenticated.value = true
            return
        }

        isAuthenticating = true
        VaultBiometricAuthHelper.authenticate(
            activity = this,
            title = getString(R.string.device_auth_title),
            subtitle = getString(R.string.device_auth_subtitle),
            onSuccess = {
                isAuthenticating = false
                suppressAutoAuthUntilStop = false
                isAppAuthenticated.value = true
            },
            onError = { _ ->
                isAuthenticating = false
                suppressAutoAuthUntilStop = true
                isAppAuthenticated.value = false
            }
        )
    }

    private fun dismissCallUiAndExit() {
        setLockScreenVisibility(false)
        if (isLaunchedForCall) {
            isLaunchedForCall = false
            viewModel.isLaunchedForCall.value = false
            if (viewModel.isBiometricLockEnabled.value) {
                DatabaseKeyManager.wipeInMemoryKey()
                isAppAuthenticated.value = false
            }
            finishAndRemoveTask()
        }
    }

    private fun setLockScreenVisibility(show: Boolean) {
        val turnScreenOn = if (show) {
            val pm = getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
            io.github.securephoneapps.securedialer.util.LockScreenCallPolicy.resolveIncomingCallPresentation(
                context = this,
                isScreenInteractive = pm?.isInteractive ?: true,
                isKeyguardLocked = io.github.securephoneapps.securedialer.util.LockScreenCallPolicy.isDeviceLocked(this)
            ).wakeScreen
        } else {
            false
        }
        io.github.securephoneapps.securedialer.util.LockScreenCallPolicy.applyLockScreenWindowFlags(
            activity = this,
            showWhenLocked = show,
            keepScreenOn = show,
            turnScreenOn = turnScreenOn
        )
    }

    private fun updateDefaultDialerStatus(context: Context) {
        viewModel.isDefaultDialer.value = io.github.securephoneapps.securedialer.util.CallScreenPermissionHelper.isDefaultDialer(context)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        MainActivityIntentHelper.handleIntent(
            activity = this,
            intent = intent,
            viewModel = viewModel,
            onFakeCallLaunched = {
                isAppAuthenticated.value = true
                setLockScreenVisibility(true)
            },
            onLaunchedForCall = {
                isLaunchedForCall = true
            }
        )
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (MainActivityIntentHelper.handleHardwareKeyEvent(this, event, viewModel)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}