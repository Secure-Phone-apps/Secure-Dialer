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

package io.github.securephoneapps.securedialer.util

import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.telecom.CallAudioState
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.securephoneapps.securedialer.BuildConfig
import io.github.securephoneapps.securedialer.CallManager
import io.github.securephoneapps.securedialer.FakeCallOverlayAction
import io.github.securephoneapps.securedialer.FakeCallOverlayState
import io.github.securephoneapps.securedialer.InCallActivity
import io.github.securephoneapps.securedialer.MainActivity
import io.github.securephoneapps.securedialer.ui.components.DynamicIslandPill
import io.github.securephoneapps.securedialer.ui.theme.MyApplicationTheme
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.hypot

object DynamicIslandOverlayManager {
    private const val TAG = "DynamicIslandOverlay"
    private var overlayComposeViewRef: WeakReference<ComposeView>? = null
    private var overlayComposeView: ComposeView?
        get() = overlayComposeViewRef?.get()
        set(value) {
            overlayComposeViewRef = value?.let(::WeakReference)
        }
    private var overlayLifecycleOwner: OverlayLifecycleOwner? = null
    private var overlayComponentCallbacks: ComponentCallbacks? = null
    private var overlayCallbackContextRef: WeakReference<Context>? = null
    private var overlayCallbackContext: Context?
        get() = overlayCallbackContextRef?.get()
        set(value) {
            overlayCallbackContextRef = value?.let(::WeakReference)
        }
    private var monitorJob: Job? = null
    private val monitorLock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    internal fun computeTopSafeInsetPx(
        context: Context,
        wm: WindowManager? = null,
        windowInsets: WindowInsets? = null
    ): Int {
        val windowManager = wm ?: (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
        val density = context.resources.displayMetrics.density
        var statusBarHeight = (36 * density).toInt().coerceAtLeast(1)

        if (windowInsets != null) {
            try {
                val insetCutout = windowInsets.displayCutout
                if (insetCutout != null) {
                    val cutoutBottom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        insetCutout.safeInsetTop.coerceAtLeast(insetCutout.boundingRectTop.bottom)
                    } else {
                        insetCutout.safeInsetTop
                    }
                    if (cutoutBottom > statusBarHeight) {
                        statusBarHeight = cutoutBottom
                    }
                }
            } catch (t: Throwable) {
                DebugLog.w(TAG, "Failed reading windowInsets displayCutout", t)
            }
        }

        if (windowManager == null) return statusBarHeight

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val windowMetrics = windowManager.currentWindowMetrics
                val insets = windowMetrics.windowInsets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()
                )
                if (insets.top > statusBarHeight) {
                    statusBarHeight = insets.top
                }
                val cutout = windowMetrics.windowInsets.displayCutout
                if (cutout != null) {
                    val cutoutBottom = cutout.safeInsetTop.coerceAtLeast(cutout.boundingRectTop.bottom)
                    if (cutoutBottom > statusBarHeight) {
                        statusBarHeight = cutoutBottom
                    }
                }
            } catch (t: Throwable) {
                DebugLog.w(TAG, "Failed reading WindowMetrics safe insets", t)
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Display.getCutout() was introduced in Android 10 (API 29), not API 28
            try {
                @Suppress("DEPRECATION")
                val cutout = windowManager.defaultDisplay.cutout
                if (cutout != null) {
                    val cutoutBottom = cutout.safeInsetTop.coerceAtLeast(cutout.boundingRectTop.bottom)
                    if (cutoutBottom > statusBarHeight) {
                        statusBarHeight = cutoutBottom
                    }
                }
            } catch (t: Throwable) {
                DebugLog.w(TAG, "Failed reading legacy display cutout", t)
            }
        }
        return statusBarHeight
    }

    private fun computeOverlayYOffsetPx(
        context: Context,
        wm: WindowManager? = null,
        windowInsets: WindowInsets? = null
    ): Int {
        val density = context.resources.displayMetrics.density
        val marginBelowCutout = (6 * density).toInt()
        return computeTopSafeInsetPx(context, wm, windowInsets) + marginBelowCutout
    }

    private data class RealOverlaySnapshot(
        val call: android.telecom.Call?,
        val callState: Int,
        val inForeground: Boolean,
        val inAppPillVisible: Boolean,
        val audioRoute: Int?
    )

    private data class MonitorState(
        val call: android.telecom.Call?,
        val callState: Int,
        val inForeground: Boolean,
        val inAppPillVisible: Boolean,
        val audioRoute: Int?,
        val fakeCall: FakeCallOverlayState
    )

    private data class OverlayThemePrefs(
        val themeMode: io.github.securephoneapps.securedialer.model.ThemeMode,
        val isDarkTheme: Boolean,
        val useDynamicColor: Boolean,
        val themeColor: String,
        val customColorHex: String,
        val isAmoledMode: Boolean,
        val isM3Expressive: Boolean
    )

    private fun readOverlayThemePrefs(prefs: SharedPreferences): OverlayThemePrefs {
        val themeModeStr = prefs.getString("theme_mode", null)
        val themeMode = if (themeModeStr != null) {
            io.github.securephoneapps.securedialer.model.ThemeMode.fromString(themeModeStr)
        } else if (prefs.contains("is_dark_theme")) {
            if (prefs.getBoolean("is_dark_theme", true)) io.github.securephoneapps.securedialer.model.ThemeMode.DARK else io.github.securephoneapps.securedialer.model.ThemeMode.LIGHT
        } else {
            io.github.securephoneapps.securedialer.model.ThemeMode.SYSTEM
        }
        return OverlayThemePrefs(
            themeMode = themeMode,
            isDarkTheme = prefs.getBoolean("is_dark_theme", true),
            useDynamicColor = prefs.getBoolean("use_dynamic_color", Build.VERSION.SDK_INT >= Build.VERSION_CODES.S),
            themeColor = prefs.getString("theme_color", "expressive_lime") ?: "expressive_lime",
            customColorHex = prefs.getString("custom_color_hex", "#68A500") ?: "#68A500",
            isAmoledMode = prefs.getBoolean("is_amoled_mode", false),
            isM3Expressive = prefs.getBoolean("is_m3_expressive", true)
        )
    }

    internal fun computeOverlayWindowFlags(isDebug: Boolean = BuildConfig.DEBUG): Int {
        val baseFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        return if (isDebug) {
            baseFlags
        } else {
            baseFlags or WindowManager.LayoutParams.FLAG_SECURE
        }
    }

    internal fun isDeviceOverlaySupported(context: Context): Boolean {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        return am?.isLowRamDevice != true
    }

    internal fun shouldShowOverlayWindow(
        isRealCallActive: Boolean,
        realCallState: Int,
        isFakeCallActive: Boolean,
        fakeCallState: String,
        inForeground: Boolean,
        inAppPillVisible: Boolean,
        isEnabled: Boolean,
        speakerOnly: Boolean,
        audioRoute: Int?,
        canDraw: Boolean,
        isKeyguardLocked: Boolean,
        isDeviceSupported: Boolean
    ): Boolean {
        if (!isDeviceSupported || !isEnabled || !canDraw || inForeground || inAppPillVisible || isKeyguardLocked) {
            return false
        }
        val isSpeaker = audioRoute == CallAudioState.ROUTE_SPEAKER
        if (isRealCallActive) {
            val isCallPlacedOrAnswered = realCallState == android.telecom.Call.STATE_RINGING ||
                realCallState == android.telecom.Call.STATE_ACTIVE ||
                realCallState == android.telecom.Call.STATE_DIALING ||
                realCallState == android.telecom.Call.STATE_CONNECTING ||
                realCallState == android.telecom.Call.STATE_NEW ||
                realCallState == android.telecom.Call.STATE_SELECT_PHONE_ACCOUNT ||
                realCallState == android.telecom.Call.STATE_DISCONNECTING ||
                realCallState == android.telecom.Call.STATE_HOLDING
            if (isCallPlacedOrAnswered) {
                val isRinging = realCallState == android.telecom.Call.STATE_RINGING
                return isRinging || !speakerOnly || isSpeaker
            }
        }
        if (isFakeCallActive && (fakeCallState == "RINGING" || fakeCallState == "ACTIVE")) {
            val isRinging = fakeCallState == "RINGING"
            return isRinging || !speakerOnly || isSpeaker
        }
        return false
    }

    fun canDrawOverlay(context: Context): Boolean {
        return isDeviceOverlaySupported(context) && Settings.canDrawOverlays(context)
    }

    fun startCallMonitoring(context: Context) {
        val appContext = context.applicationContext ?: context
        synchronized(monitorLock) {
            monitorJob?.cancel()
            monitorJob = scope.launch {
                combine(
                    combine(
                        CallManager.currentCall,
                        CallManager.callState,
                        CallManager.isAppInForeground,
                        CallManager.isInAppPillVisible,
                        CallManager.audioState
                    ) { call, state, inForeground, inAppPillVisible, audio ->
                        RealOverlaySnapshot(call, state, inForeground, inAppPillVisible, audio?.route)
                    },
                    CallManager.fakeCallOverlayState
                ) { real, fake ->
                    MonitorState(
                        call = real.call,
                        callState = real.callState,
                        inForeground = real.inForeground,
                        inAppPillVisible = real.inAppPillVisible,
                        audioRoute = real.audioRoute,
                        fakeCall = fake
                    )
                }.collectLatest { state ->
                    if (state.call == null && !state.fakeCall.isActive) {
                        if (overlayComposeView != null) {
                            withContext(Dispatchers.Main.immediate) {
                                hideOverlay(appContext)
                            }
                        }
                        return@collectLatest
                    }

                    val isSupported = isDeviceOverlaySupported(appContext)
                    val prefs = DirectBootPrefs.getReadOnlyPrefs(appContext, "dialer_prefs")
                    val isEnabled = prefs.getBoolean("is_dynamic_island_enabled", true)
                    val speakerOnly = prefs.getBoolean("is_dynamic_island_speaker_only", false)

                    // PRIVACY FIX: Do not float caller PII over a locked device keyguard
                    val km = appContext.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                    val isLocked = km?.isKeyguardLocked == true

                    val shouldShow = shouldShowOverlayWindow(
                        isRealCallActive = state.call != null,
                        realCallState = state.callState,
                        isFakeCallActive = state.fakeCall.isActive,
                        fakeCallState = state.fakeCall.fakeState,
                        inForeground = state.inForeground,
                        inAppPillVisible = state.inAppPillVisible,
                        isEnabled = isEnabled,
                        speakerOnly = speakerOnly,
                        audioRoute = state.audioRoute,
                        canDraw = canDrawOverlay(appContext),
                        isKeyguardLocked = isLocked,
                        isDeviceSupported = isSupported
                    )

                    withContext(Dispatchers.Main.immediate) {
                        if (shouldShow) {
                            showOverlay(appContext)
                        } else if (overlayComposeView != null) {
                            hideOverlay(appContext)
                        }
                    }
                }
            }
        }
    }

    fun stopCallMonitoring() {
        synchronized(monitorLock) {
            monitorJob?.cancel()
            monitorJob = null
        }
        hideOverlay()
    }

    fun showOverlay(context: Context) {
        if (overlayComposeView != null || !isDeviceOverlaySupported(context) || !canDrawOverlay(context)) return

        try {
            val rawAppCtx = context.applicationContext ?: context
            val appCtx = LocaleHelper.applyLocale(rawAppCtx)
            val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
            var currentY = computeOverlayYOffsetPx(appCtx, wm)
            var isCurrentlyExpanded = false

            val layoutParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                computeOverlayWindowFlags(),
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = currentY
            }

            val lifecycleOwner = OverlayLifecycleOwner().apply {
                onCreate()
                onResume()
            }
            overlayLifecycleOwner = lifecycleOwner

            val refreshOverlayGeometry: (View?, WindowInsets?) -> Unit = { targetView, latestInsets ->
                val activeView = targetView ?: overlayComposeView
                val activeWm = appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                if (activeView != null && activeWm != null) {
                    val effectiveInsets = latestInsets ?: activeView.rootWindowInsets
                    val updatedY = computeOverlayYOffsetPx(appCtx, activeWm, effectiveInsets)
                    val targetWidth = if (isCurrentlyExpanded) {
                        WindowManager.LayoutParams.MATCH_PARENT
                    } else {
                        WindowManager.LayoutParams.WRAP_CONTENT
                    }
                    if (layoutParams.y != updatedY || layoutParams.width != targetWidth) {
                        layoutParams.y = updatedY
                        layoutParams.width = targetWidth
                        layoutParams.x = 0
                        currentY = updatedY
                        try {
                            activeWm.updateViewLayout(activeView, layoutParams)
                        } catch (e: Exception) {
                            DebugLog.w(TAG, "Failed updating Dynamic Island overlay layout", e)
                        }
                    }
                }
            }

            val systemNightModeState = mutableStateOf(
                when (appCtx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) {
                    Configuration.UI_MODE_NIGHT_YES -> true
                    Configuration.UI_MODE_NIGHT_NO -> false
                    else -> null
                }
            )

            val callbacks = object : ComponentCallbacks {
                override fun onConfigurationChanged(newConfig: Configuration) {
                    when (newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK) {
                        Configuration.UI_MODE_NIGHT_YES -> systemNightModeState.value = true
                        Configuration.UI_MODE_NIGHT_NO -> systemNightModeState.value = false
                    }
                    refreshOverlayGeometry(overlayComposeView, null)
                }

                override fun onLowMemory() {}
            }
            overlayComponentCallbacks?.let { prev ->
                try {
                    overlayCallbackContext?.unregisterComponentCallbacks(prev)
                } catch (e: Exception) {
                    DebugLog.w(TAG, "Failed unregistering previous overlay component callbacks", e)
                }
            }
            appCtx.registerComponentCallbacks(callbacks)
            overlayComponentCallbacks = callbacks
            overlayCallbackContext = appCtx

            val composeView = ComposeView(appCtx).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setViewTreeLifecycleOwner(lifecycleOwner)
                setViewTreeSavedStateRegistryOwner(lifecycleOwner)
                setViewTreeViewModelStoreOwner(lifecycleOwner)
                setOnApplyWindowInsetsListener { v, insets ->
                    refreshOverlayGeometry(v, insets)
                    insets
                }

                setContent {
                    val prefs = remember(context) {
                        DirectBootPrefs.getPrefs(context.applicationContext, "dialer_prefs")
                    }
                    var themePrefs by remember(prefs) { mutableStateOf(readOverlayThemePrefs(prefs)) }
                    val systemNightOverride by remember { systemNightModeState }
                    DisposableEffect(prefs) {
                        val listener = SharedPreferences.OnSharedPreferenceChangeListener { sp, _ ->
                            themePrefs = readOverlayThemePrefs(sp)
                        }
                        prefs.registerOnSharedPreferenceChangeListener(listener)
                        onDispose {
                            prefs.unregisterOnSharedPreferenceChangeListener(listener)
                        }
                    }

                    val effectiveDark = when (themePrefs.themeMode) {
                        io.github.securephoneapps.securedialer.model.ThemeMode.LIGHT -> false
                        io.github.securephoneapps.securedialer.model.ThemeMode.DARK -> true
                        io.github.securephoneapps.securedialer.model.ThemeMode.SYSTEM -> systemNightOverride ?: isSystemInDarkTheme()
                    }

                    MyApplicationTheme(
                        themeMode = themePrefs.themeMode,
                        darkTheme = effectiveDark,
                        dynamicColor = themePrefs.useDynamicColor,
                        themeColor = themePrefs.themeColor,
                        customColorHex = themePrefs.customColorHex,
                        isAmoledMode = themePrefs.isAmoledMode,
                        isM3Expressive = themePrefs.isM3Expressive
                    ) {
                        val currentCall by CallManager.currentCall.collectAsStateWithLifecycle()
                        val callerName by CallManager.callerName.collectAsStateWithLifecycle()
                        val callerNumber by CallManager.callerNumber.collectAsStateWithLifecycle()
                        val callerPhotoUri by CallManager.callerPhotoUri.collectAsStateWithLifecycle()
                        val callerLabel by CallManager.callerLabel.collectAsStateWithLifecycle()
                        val callState by CallManager.callState.collectAsStateWithLifecycle()
                        val audioState by CallManager.audioState.collectAsStateWithLifecycle()
                        val currentSimSlot by CallManager.currentSimSlot.collectAsStateWithLifecycle()
                        val fakeCall by CallManager.fakeCallOverlayState.collectAsStateWithLifecycle()

                        val isServingFakeCall = currentCall == null && fakeCall.isActive
                        val resolvedCallerName = if (isServingFakeCall) fakeCall.callerName else callerName
                        val resolvedCallerNumber = if (isServingFakeCall) fakeCall.callerNumber else callerNumber
                        val resolvedCallState = if (isServingFakeCall) {
                            if (fakeCall.fakeState == "ACTIVE") android.telecom.Call.STATE_ACTIVE else android.telecom.Call.STATE_RINGING
                        } else {
                            callState
                        }

                        DynamicIslandPill(
                            callerName = resolvedCallerName,
                            callerNumber = resolvedCallerNumber,
                            callState = resolvedCallState,
                            audioState = audioState,
                            photoUri = if (isServingFakeCall) "" else callerPhotoUri,
                            callerLabel = if (isServingFakeCall) "" else callerLabel,
                            simSlot = if (isServingFakeCall) 1 else currentSimSlot,
                            startTimestampOverrideMs = if (isServingFakeCall) fakeCall.startTimestampMs else null,
                            onExpandedChange = { expanded ->
                                isCurrentlyExpanded = expanded
                                refreshOverlayGeometry(this@apply, null)
                            },
                            onMinimizedChange = { _ ->
                                isCurrentlyExpanded = false
                                refreshOverlayGeometry(overlayComposeView ?: this@apply, null)
                            },
                            onExpandToFullScreen = {
                                val intent = if (isServingFakeCall) {
                                    Intent(appCtx, MainActivity::class.java).apply {
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                        putExtra("RESUME_FAKE_CALL", true)
                                    }
                                } else {
                                    Intent(appCtx, InCallActivity::class.java).apply {
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                                        putExtra("SHOW_CALL_SCREEN", true)
                                        putExtra("EXTRA_NAVIGATE_TO_INCALL", true)
                                    }
                                }
                                appCtx.startActivity(intent)
                                hideOverlay(appCtx)
                            },
                            onAnswer = {
                                if (isServingFakeCall) {
                                    CallManager.dispatchFakeCallOverlayAction(FakeCallOverlayAction.ANSWER)
                                } else {
                                    CallManager.answer()
                                }
                            },
                            onHangUp = {
                                if (isServingFakeCall) {
                                    CallManager.dispatchFakeCallOverlayAction(FakeCallOverlayAction.HANG_UP)
                                } else {
                                    CallManager.disconnect()
                                }
                                hideOverlay(appCtx)
                            }
                        )
                    }
                }
            }

            overlayComposeView = composeView
            wm.addView(composeView, layoutParams)
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed to show Dynamic Island overlay", e)
            overlayComponentCallbacks?.let { cb ->
                try {
                    overlayCallbackContext?.unregisterComponentCallbacks(cb)
                } catch (unregEx: Exception) {
                    DebugLog.w(TAG, "Failed unregistering overlay callbacks after show failure", unregEx)
                }
            }
            overlayComponentCallbacks = null
            overlayCallbackContext = null
            overlayLifecycleOwner?.onDestroy()
            overlayLifecycleOwner = null
            overlayComposeView = null
        }
    }

    fun hideOverlay(context: Context? = null) {
        try {
            overlayComposeView?.let { view ->
                val wm = context?.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                    ?: view.context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                wm?.removeView(view)
            }
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed removing Dynamic Island overlay view", e)
        } finally {
            overlayComponentCallbacks?.let { cb ->
                try {
                    overlayCallbackContext?.unregisterComponentCallbacks(cb)
                } catch (e: Exception) {
                    DebugLog.w(TAG, "Failed unregistering overlay callbacks on hide", e)
                }
            }
            overlayComponentCallbacks = null
            overlayCallbackContext = null
            overlayLifecycleOwner?.onDestroy()
            overlayLifecycleOwner = null
            overlayComposeView = null
        }
    }
}

class OverlayLifecycleOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = store

    fun onCreate() {
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    fun onResume() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun onDestroy() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()
    }
}