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

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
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
import androidx.core.content.edit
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
import io.github.securephoneapps.securedialer.util.StartupTracer
import io.github.securephoneapps.securedialer.util.VaultBiometricAuthHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : BaseDialerActivity() {

    companion object {
        private const val PREF_APPLIED_APP_NIGHT_MODE = "applied_app_night_mode"

        @Volatile
        private var lastAppliedNightMode: Int? = null

        /**
         * Syncs the user's in-app [ThemeMode] with Android 12+ per-app night mode so the OS
         * starting window always matches the chosen theme instead of flashing white.
         * Persists the last applied mode in [DirectBootPrefs] so cold starts never repeat
         * unnecessary [UiModeManager] Binder IPC when the mode has not changed.
         */
        fun applyAppNightMode(context: Context, mode: ThemeMode) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
            val targetMode = when (mode) {
                ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
                ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
                ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
            }
            if (lastAppliedNightMode == targetMode) return
            val prefs = DirectBootPrefs.getPrefs(context, "dialer_prefs")
            if (prefs.getInt(PREF_APPLIED_APP_NIGHT_MODE, Int.MIN_VALUE) == targetMode) {
                lastAppliedNightMode = targetMode
                return
            }
            try {
                val uiModeManager = context.getSystemService(UiModeManager::class.java) ?: return
                uiModeManager.setApplicationNightMode(targetMode)
                lastAppliedNightMode = targetMode
                prefs.edit { putInt(PREF_APPLIED_APP_NIGHT_MODE, targetMode) }
            } catch (_: Throwable) {}
        }

        private fun readSavedThemeMode(prefs: SharedPreferences): ThemeMode {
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
    private var lastAppliedEdgeToEdgeDark: Boolean? = null
    private var isAuthenticating = false
    private var suppressAutoAuthUntilStop = false
    private var isAppStopped = false
    private var isLaunchedForCall = false
    private var hasCompletedInitialResume = false
    private val fullDrawnReported = AtomicBoolean(false)

    private fun applyEdgeToEdge(isDark: Boolean) {
        if (lastAppliedEdgeToEdgeDark == isDark) return
        lastAppliedEdgeToEdgeDark = isDark
        val barStyle = if (isDark) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(
            statusBarStyle = barStyle,
            navigationBarStyle = barStyle
        )
    }

    private fun reportMeaningfulContentDrawn(reason: String) {
        if (fullDrawnReported.compareAndSet(false, true)) {
            try {
                reportFullyDrawn()
            } catch (_: Throwable) {}
            StartupTracer.markFullyDrawn(reason)
        }
    }

    private fun readIsNightMode(config: Configuration): Boolean? =
        when (config.uiMode and Configuration.UI_MODE_NIGHT_MASK) {
            Configuration.UI_MODE_NIGHT_YES -> true
            Configuration.UI_MODE_NIGHT_NO -> false
            else -> null
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        val onCreateStartMs = StartupTracer.onMainActivityCreateStart(hasSavedState = savedInstanceState != null)
        try {
        val splashStartUptimeMs = SystemClock.uptimeMillis()
        val androidxSplash = installSplashScreen()
        StartupTracer.markSplashKeepStart()
        androidxSplash.setKeepOnScreenCondition {
            val cacheReady = CallLogCache.diskLoadFinishedFlow.value
            val elapsedUptime = SystemClock.uptimeMillis() - splashStartUptimeMs
            val isRobo = AppDatabase.isRobolectricEnvironment()
            val keep = !isRobo && !cacheReady && elapsedUptime < 100L
            if (!keep) {
                StartupTracer.markSplashKeepReleased(
                    cacheReady = cacheReady,
                    timedOut = !isRobo && !cacheReady && elapsedUptime >= 100L
                )
            }
            keep
        }
        androidxSplash.setOnExitAnimationListener { splashScreenViewProvider ->
            try {
                splashScreenViewProvider.remove()
            } catch (_: Throwable) {}
        }
        super.onCreate(savedInstanceState)
        CallManager.appContext = applicationContext

        // Lightweight read-only pre-Frame-1 preference reads (no DualSync mirroring or ViewModel creation)
        val dialerPrefs = DirectBootPrefs.getReadOnlyPrefs(this, "dialer_prefs")
        val savedThemeMode = readSavedThemeMode(dialerPrefs)
        val initialNightMode = readIsNightMode(resources.configuration)
        if (initialNightMode != null) {
            systemNightModeState.value = initialNightMode
        }

        val isBiometricEnabled = dialerPrefs.getBoolean("is_biometric_lock_enabled", false)
        // FIXED: Do not restore authentication across process recreation if biometric lock is enabled
        if (savedInstanceState != null && !isBiometricEnabled) {
            isAppAuthenticated.value = savedInstanceState.getBoolean("is_authenticated", false)
        } else {
            isAppAuthenticated.value = !isBiometricEnabled
        }

        val initialEffectiveDark = when (savedThemeMode) {
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
            ThemeMode.SYSTEM -> initialNightMode ?: false
        }
        applyEdgeToEdge(initialEffectiveDark)

        val launchIntent = intent
        if (launchIntent?.getBooleanExtra("TRIGGER_FAKE_CALL", false) == true) {
            setLockScreenVisibility(true)
        }

        val handledIntentInOnCreate = MainActivityIntentHelper.requiresImmediateIntentHandling(launchIntent)
        if (handledIntentInOnCreate) {
            try {
                handleIntent(launchIntent)
            } catch (_: Exception) {}
        }

        setContent {
            val context = LocalContext.current
            LaunchedEffect(Unit) {
                withFrameNanos { }
                StartupTracer.markComposeFrame1Committed()
                if (!handledIntentInOnCreate) {
                    try {
                        handleIntent(launchIntent)
                    } catch (_: Exception) {}
                }
                applyAppNightMode(applicationContext, savedThemeMode)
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
                applyEdgeToEdge(effectiveDark)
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
                        isDefaultDialer = viewModel.isDefaultDialer.value,
                        onMeaningfulContentReady = ::reportMeaningfulContentDrawn
                    )
                } else {
                    LaunchedEffect(Unit) {
                        withFrameNanos { }
                        reportMeaningfulContentDrawn("biometric_lock_screen")
                    }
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
        } finally {
            StartupTracer.onMainActivityCreateEnd(onCreateStartMs)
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
        if (hasCompletedInitialResume) {
            if (isAppAuthenticated.value) {
                val hasCallLogPerm = ContextCompat.checkSelfPermission(
                    this, android.Manifest.permission.READ_CALL_LOG
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                val hasContactsPerm = ContextCompat.checkSelfPermission(
                    this, android.Manifest.permission.READ_CONTACTS
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                if (hasCallLogPerm && hasContactsPerm) {
                    viewModel.syncData(force = false)
                } else if (hasCallLogPerm) {
                    viewModel.syncCallLogs(force = false)
                } else if (hasContactsPerm) {
                    viewModel.syncContacts(force = false)
                }
            }
        } else {
            // Cold-start sync & ContentObserver registration are owned by MainScreenLifecycleEffects.
            hasCompletedInitialResume = true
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
        if (AppDatabase.isRobolectricEnvironment()) {
            viewModel.isDefaultDialer.value = io.github.securephoneapps.securedialer.util.CallScreenPermissionHelper.isDefaultDialer(context)
            return
        }
        val appCtx = context.applicationContext ?: context
        lifecycleScope.launch(Dispatchers.IO) {
            val isDefault = io.github.securephoneapps.securedialer.util.CallScreenPermissionHelper.isDefaultDialer(appCtx)
            kotlinx.coroutines.withContext(Dispatchers.Main.immediate) {
                if (!isDestroyed && !isFinishing) {
                    viewModel.isDefaultDialer.value = isDefault
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val intentStartMs = StartupTracer.beginHandleIntent()
        try {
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
        } finally {
            StartupTracer.endHandleIntent(intentStartMs, intent?.action)
        }
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (MainActivityIntentHelper.handleHardwareKeyEvent(this, event, viewModel)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}