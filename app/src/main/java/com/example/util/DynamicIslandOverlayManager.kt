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

package com.example.util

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
import com.example.CallManager
import com.example.InCallActivity
import com.example.ui.components.DynamicIslandPill
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.hypot

object DynamicIslandOverlayManager {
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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    internal fun computeTopSafeInsetPx(
        context: Context,
        wm: WindowManager? = null,
        windowInsets: WindowInsets? = null
    ): Int {
        val windowManager = wm ?: (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
        val density = context.resources.displayMetrics.density
        val resourceId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        var statusBarHeight = if (resourceId > 0) {
            context.resources.getDimensionPixelSize(resourceId)
        } else {
            (36 * density).toInt()
        }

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
            } catch (_: Throwable) {}
        }

        if (windowManager == null) return statusBarHeight

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val windowMetrics = windowManager.currentWindowMetrics
                val insets = windowMetrics.windowInsets.getInsets(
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
            } catch (_: Throwable) {}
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
            } catch (_: Throwable) {}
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

    private data class MonitorState(
        val call: android.telecom.Call?,
        val callState: Int,
        val inForeground: Boolean,
        val audioRoute: Int?
    )

    private data class OverlayThemePrefs(
        val isDarkTheme: Boolean,
        val useDynamicColor: Boolean,
        val themeColor: String,
        val customColorHex: String,
        val isAmoledMode: Boolean,
        val isM3Expressive: Boolean
    )

    private fun readOverlayThemePrefs(prefs: SharedPreferences): OverlayThemePrefs {
        return OverlayThemePrefs(
            isDarkTheme = prefs.getBoolean("is_dark_theme", true),
            useDynamicColor = prefs.getBoolean("use_dynamic_color", Build.VERSION.SDK_INT >= Build.VERSION_CODES.S),
            themeColor = prefs.getString("theme_color", "expressive_lime") ?: "expressive_lime",
            customColorHex = prefs.getString("custom_color_hex", "#68A500") ?: "#68A500",
            isAmoledMode = prefs.getBoolean("is_amoled_mode", false),
            isM3Expressive = prefs.getBoolean("is_m3_expressive", true)
        )
    }

    fun canDrawOverlay(context: Context): Boolean {
        return Settings.canDrawOverlays(context)
    }

    fun startCallMonitoring(context: Context) {
        monitorJob?.cancel()
        monitorJob = scope.launch {
            combine(
                CallManager.currentCall,
                CallManager.callState,
                CallManager.isAppInForeground,
                CallManager.audioState
            ) { call, state, inForeground, audio ->
                MonitorState(call, state, inForeground, audio?.route)
            }.collectLatest { state ->
                val call = state.call
                val callState = state.callState
                val inForeground = state.inForeground

                val isCallPlacedOrAnswered = call != null && (
                    callState == android.telecom.Call.STATE_RINGING ||
                    callState == android.telecom.Call.STATE_ACTIVE ||
                    callState == android.telecom.Call.STATE_DIALING ||
                    callState == android.telecom.Call.STATE_CONNECTING ||
                    callState == android.telecom.Call.STATE_NEW ||
                    callState == android.telecom.Call.STATE_SELECT_PHONE_ACCOUNT ||
                    callState == android.telecom.Call.STATE_DISCONNECTING ||
                    callState == android.telecom.Call.STATE_HOLDING
                )

                if (isCallPlacedOrAnswered) {
                    val appContext = context.applicationContext
                    val prefs = DirectBootPrefs.getPrefs(appContext, "dialer_prefs")
                    val isEnabled = prefs.getBoolean("is_dynamic_island_enabled", true)
                    val speakerOnly = prefs.getBoolean("is_dynamic_island_speaker_only", false)

                    // PRIVACY FIX: Do not float caller PII over a locked device keyguard
                    val km = appContext.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                    val isLocked = km?.isKeyguardLocked == true

                    if (isEnabled && canDrawOverlay(appContext) && !inForeground && !isLocked) {
                        val isRinging = callState == android.telecom.Call.STATE_RINGING
                        val isSpeaker = state.audioRoute == CallAudioState.ROUTE_SPEAKER
                        if (isRinging || !speakerOnly || isSpeaker) {
                            showOverlay(appContext)
                        } else {
                            hideOverlay(appContext)
                        }
                    } else {
                        hideOverlay(appContext)
                    }
                } else {
                    hideOverlay(context.applicationContext)
                }
            }
        }
    }

    fun stopCallMonitoring() {
        monitorJob?.cancel()
        monitorJob = null
        hideOverlay()
    }

    fun showOverlay(context: Context) {
        if (overlayComposeView != null || !canDrawOverlay(context)) return

        try {
            val appCtx = context.applicationContext ?: context
            val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
            var currentY = computeOverlayYOffsetPx(appCtx, wm)
            var isCurrentlyExpanded = false

            val layoutParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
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
                        } catch (_: Exception) {}
                    }
                }
            }

            val callbacks = object : ComponentCallbacks {
                override fun onConfigurationChanged(newConfig: Configuration) {
                    refreshOverlayGeometry(overlayComposeView, null)
                }

                override fun onLowMemory() {}
            }
            overlayComponentCallbacks?.let { prev ->
                try {
                    overlayCallbackContext?.unregisterComponentCallbacks(prev)
                } catch (_: Exception) {}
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
                    DisposableEffect(prefs) {
                        val listener = SharedPreferences.OnSharedPreferenceChangeListener { sp, _ ->
                            themePrefs = readOverlayThemePrefs(sp)
                        }
                        prefs.registerOnSharedPreferenceChangeListener(listener)
                        onDispose {
                            prefs.unregisterOnSharedPreferenceChangeListener(listener)
                        }
                    }

                    MyApplicationTheme(
                        darkTheme = themePrefs.isDarkTheme,
                        dynamicColor = themePrefs.useDynamicColor,
                        themeColor = themePrefs.themeColor,
                        customColorHex = themePrefs.customColorHex,
                        isAmoledMode = themePrefs.isAmoledMode,
                        isM3Expressive = themePrefs.isM3Expressive
                    ) {
                        val callerName by CallManager.callerName.collectAsStateWithLifecycle()
                        val callerNumber by CallManager.callerNumber.collectAsStateWithLifecycle()
                        val callerPhotoUri by CallManager.callerPhotoUri.collectAsStateWithLifecycle()
                        val callerLabel by CallManager.callerLabel.collectAsStateWithLifecycle()
                        val callState by CallManager.callState.collectAsStateWithLifecycle()
                        val audioState by CallManager.audioState.collectAsStateWithLifecycle()
                        val currentSimSlot by CallManager.currentSimSlot.collectAsStateWithLifecycle()

                        DynamicIslandPill(
                            callerName = callerName,
                            callerNumber = callerNumber,
                            callState = callState,
                            audioState = audioState,
                            photoUri = callerPhotoUri,
                            callerLabel = callerLabel,
                            simSlot = currentSimSlot,
                            onExpandedChange = { expanded ->
                                isCurrentlyExpanded = expanded
                                refreshOverlayGeometry(this@apply, null)
                            },
                            onMinimizedChange = { _ ->
                                isCurrentlyExpanded = false
                                refreshOverlayGeometry(overlayComposeView ?: this@apply, null)
                            },
                            onExpandToFullScreen = {
                                val intent = Intent(context, InCallActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                                    putExtra("SHOW_CALL_SCREEN", true)
                                    putExtra("EXTRA_NAVIGATE_TO_INCALL", true)
                                }
                                context.startActivity(intent)
                                hideOverlay(context)
                            },
                            onAnswer = {
                                CallManager.answer()
                            },
                            onHangUp = {
                                CallManager.disconnect()
                                hideOverlay(context)
                            }
                        )
                    }
                }
            }

            overlayComposeView = composeView
            wm.addView(composeView, layoutParams)
        } catch (_: Exception) {
            overlayComponentCallbacks?.let { cb ->
                try {
                    overlayCallbackContext?.unregisterComponentCallbacks(cb)
                } catch (_: Exception) {}
            }
            overlayComponentCallbacks = null
            overlayCallbackContext = null
            overlayComposeView = null
            overlayLifecycleOwner = null
        }
    }

    fun hideOverlay(context: Context? = null) {
        try {
            overlayComposeView?.let { view ->
                val wm = context?.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                    ?: view.context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                wm?.removeView(view)
            }
        } catch (_: Exception) {
        } finally {
            overlayComponentCallbacks?.let { cb ->
                try {
                    overlayCallbackContext?.unregisterComponentCallbacks(cb)
                } catch (_: Exception) {}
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