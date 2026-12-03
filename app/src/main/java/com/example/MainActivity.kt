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

package com.example

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.data.AppDatabase
import com.example.data.DatabaseIntegrityStatus
import com.example.ui.MainScreen
import com.example.ui.components.MainActivityBiometricLockScreen
import com.example.ui.components.MainActivityIntegrityDialogs
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.DialerViewModel
import com.example.util.BiometricReLockGuard
import com.example.util.VaultBiometricAuthHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: DialerViewModel by viewModels()
    private val isAppAuthenticated = mutableStateOf(false)
    private var isAuthenticating = false
    private var suppressAutoAuthUntilStop = false
    private var isAppStopped = false
    private var isLaunchedForCall = false
    private var activeLocaleTag: String = ""
    private var activeLayoutDirection: Int = android.view.View.LAYOUT_DIRECTION_LTR


    override fun attachBaseContext(newBase: Context) {
        val wrapped = com.example.util.LocaleHelper.applyLocale(newBase)
        super.attachBaseContext(wrapped)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initialLocale = com.example.util.LocaleHelper.getActiveLocale(this)
        activeLocaleTag = initialLocale.toLanguageTag()
        activeLayoutDirection = if (com.example.util.LocaleHelper.isRtlLocale(initialLocale)) {
            android.view.View.LAYOUT_DIRECTION_RTL
        } else {
            android.view.View.LAYOUT_DIRECTION_LTR
        }
        CallManager.appContext = applicationContext
        volumeControlStream = AudioManager.STREAM_VOICE_CALL

        // Protect PII from OS switcher task snapshots
        if (!BuildConfig.DEBUG) {
            window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        }

        // FIXED: Do not restore authentication across process recreation if biometric lock is enabled
        if (savedInstanceState != null && !viewModel.isBiometricLockEnabled.value) {
            isAppAuthenticated.value = savedInstanceState.getBoolean("is_authenticated", false)
        } else {
            isAppAuthenticated.value = !viewModel.isBiometricLockEnabled.value
        }

        enableEdgeToEdge()

        if (viewModel.isFakeCallActive.value || intent?.getBooleanExtra("TRIGGER_FAKE_CALL", false) == true) {
            setLockScreenVisibility(true)
        }

        try {
            handleIntent(intent)
        } catch (_: Exception) {}

        setContent {
            val context = LocalContext.current
            var showRestrictedSettingsDialog by remember { mutableStateOf(false) }
            val isDarkTheme by viewModel.isDarkTheme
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
                        updateDefaultDialerStatus(context)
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

            LaunchedEffect(Unit) {
                updateDefaultDialerStatus(context)
            }

            LaunchedEffect(isAppAuthenticated.value) {
                if (isAppAuthenticated.value) {
                    viewModel.flushPendingExternalNumber()
                }
            }

            val dbIntegrityStatus by AppDatabase.integrityStatus.collectAsStateWithLifecycle()

            val currentThemeColor by viewModel.themeColor
            val customColorHex by viewModel.customColorHex
            val isAmoledMode by viewModel.isAmoledMode
            val isM3Expressive by viewModel.isM3Expressive
            val useDynamicColor by viewModel.useDynamicColor

            MyApplicationTheme(
                darkTheme = isDarkTheme,
                dynamicColor = useDynamicColor,
                themeColor = currentThemeColor,
                customColorHex = customColorHex,
                isAmoledMode = isAmoledMode,
                isM3Expressive = isM3Expressive
            ) {
                if (showRestrictedSettingsDialog) {
                    com.example.ui.components.DefaultDialerGuideDialog(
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
    }

    override fun onResume() {
        super.onResume()
        volumeControlStream = AudioManager.STREAM_VOICE_CALL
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
        volumeControlStream = AudioManager.STREAM_VOICE_CALL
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
                isAppAuthenticated.value = false
            }
            finishAndRemoveTask()
        }
    }

    private fun setLockScreenVisibility(show: Boolean) {
        val turnScreenOn = if (show) {
            val pm = getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
            com.example.util.LockScreenCallPolicy.resolveIncomingCallPresentation(
                context = this,
                isScreenInteractive = pm?.isInteractive ?: true,
                isKeyguardLocked = com.example.util.LockScreenCallPolicy.isDeviceLocked(this)
            ).wakeScreen
        } else {
            false
        }
        com.example.util.LockScreenCallPolicy.applyLockScreenWindowFlags(
            activity = this,
            showWhenLocked = show,
            keepScreenOn = show,
            turnScreenOn = turnScreenOn
        )
    }

    private fun updateDefaultDialerStatus(context: Context) {
        viewModel.isDefaultDialer.value = com.example.util.CallScreenPermissionHelper.isDefaultDialer(context)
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

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val targetLocale = com.example.util.LocaleHelper.resolveEffectiveLocale(this, newConfig)
        val newTag = targetLocale.toLanguageTag()
        val newDirection = if (com.example.util.LocaleHelper.isRtlLocale(targetLocale)) {
            android.view.View.LAYOUT_DIRECTION_RTL
        } else {
            android.view.View.LAYOUT_DIRECTION_LTR
        }
        if (!newTag.equals(activeLocaleTag, ignoreCase = true) || newDirection != activeLayoutDirection) {
            activeLocaleTag = newTag
            activeLayoutDirection = newDirection
            if (!isFinishing && !isDestroyed) {
                recreate()
            }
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