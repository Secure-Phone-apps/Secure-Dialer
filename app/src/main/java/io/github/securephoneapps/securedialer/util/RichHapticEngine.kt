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

package io.github.securephoneapps.securedialer.util

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.telecom.Call

/**
 * Rich, low-latency tactile haptic feedback engine for physical keypad response,
 * gesture threshold detents, button presses, and call alerts.
 * Uses Android 11+ VibrationEffect.Composition primitives where supported,
 * Android 12+ VibratorManager, priority-aware cooldown throttling, and safe
 * OneShot fallbacks for ERM motors on budget hardware.
 */
object RichHapticEngine {

    enum class HapticStyle {
        KEY_TICK,         // Lightweight key tap & gesture threshold detent
        CLICK,            // Standard button click / toggle
        HEAVY_CLICK,      // Long press / firm key action
        SUCCESS,          // Positive action confirmation (call answer / place / save)
        WARNING,          // Destructive action / call end / mute / hold
        DOUBLE_TICK       // Notification or state change
    }

    internal const val MIN_KEY_TICK_INTERVAL_MS = 18L
    internal const val MIN_CLICK_INTERVAL_MS = 28L
    internal const val MIN_PRIORITY_INTERVAL_MS = 35L

    @Volatile
    private var cachedVibrator: Vibrator? = null

    @Volatile
    private var isVibrationGloballyEnabled: Boolean? = null

    @Volatile
    private var lastKeyTickMs: Long = -1000L

    @Volatile
    private var lastClickMs: Long = -1000L

    @Volatile
    private var lastHighPriorityMs: Long = -1000L

    @Volatile
    private var lastHighPriorityStyle: HapticStyle? = null

    fun setHapticsEnabled(enabled: Boolean) {
        isVibrationGloballyEnabled = enabled
    }

    fun isHapticsEnabled(context: Context): Boolean {
        isVibrationGloballyEnabled?.let { return it }
        val prefs = DirectBootPrefs.getPrefs(context.applicationContext, "dialer_prefs")
        val enabled = prefs.getBoolean("vibrate_on_click_enabled", true)
        isVibrationGloballyEnabled = enabled
        return enabled
    }

    internal fun resetCooldownsForTesting() {
        lastKeyTickMs = -1000L
        lastClickMs = -1000L
        lastHighPriorityMs = -1000L
        lastHighPriorityStyle = null
    }

    internal fun shouldThrottle(style: HapticStyle, nowMs: Long): Boolean {
        return when (style) {
            HapticStyle.KEY_TICK -> {
                val latestAny = maxOf(lastKeyTickMs, lastClickMs, lastHighPriorityMs)
                (nowMs - latestAny) in 0 until MIN_KEY_TICK_INTERVAL_MS
            }
            HapticStyle.CLICK -> {
                val latestAction = maxOf(lastClickMs, lastHighPriorityMs)
                (nowMs - latestAction) in 0 until MIN_CLICK_INTERVAL_MS
            }
            HapticStyle.HEAVY_CLICK,
            HapticStyle.SUCCESS,
            HapticStyle.WARNING,
            HapticStyle.DOUBLE_TICK -> {
                lastHighPriorityStyle == style &&
                    (nowMs - lastHighPriorityMs) in 0 until MIN_PRIORITY_INTERVAL_MS
            }
        }
    }

    private fun recordFired(style: HapticStyle, nowMs: Long) {
        when (style) {
            HapticStyle.KEY_TICK -> lastKeyTickMs = nowMs
            HapticStyle.CLICK -> lastClickMs = nowMs
            HapticStyle.HEAVY_CLICK,
            HapticStyle.SUCCESS,
            HapticStyle.WARNING,
            HapticStyle.DOUBLE_TICK -> {
                lastHighPriorityMs = nowMs
                lastHighPriorityStyle = style
            }
        }
    }

    fun performHaptic(context: Context, style: HapticStyle) {
        if (!isHapticsEnabled(context)) return
        val nowMs = SystemClock.elapsedRealtime()
        if (shouldThrottle(style, nowMs)) return

        try {
            val vibrator = getCachedVibrator(context) ?: return
            if (!vibrator.hasVibrator()) return
            recordFired(style, nowMs)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val primitiveEffect = buildPrimitiveEffectOrNull(vibrator, style)
                if (primitiveEffect != null) {
                    vibrateWithTouchAttributes(vibrator, primitiveEffect)
                    return
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val predefinedId = when (style) {
                    HapticStyle.KEY_TICK -> VibrationEffect.EFFECT_TICK
                    HapticStyle.CLICK -> VibrationEffect.EFFECT_CLICK
                    HapticStyle.HEAVY_CLICK -> VibrationEffect.EFFECT_HEAVY_CLICK
                    HapticStyle.SUCCESS -> VibrationEffect.EFFECT_CLICK
                    HapticStyle.WARNING -> VibrationEffect.EFFECT_DOUBLE_CLICK
                    HapticStyle.DOUBLE_TICK -> VibrationEffect.EFFECT_DOUBLE_CLICK
                }

                try {
                    val effect = VibrationEffect.createPredefined(predefinedId)
                    vibrateWithTouchAttributes(vibrator, effect)
                } catch (_: Exception) {
                    // Fallback to calibrated multi-pulse waveform / OneShot for ERM motors
                    val fallbackEffect = buildFallbackEffect(style)
                    vibrateWithTouchAttributesOrLegacy(vibrator, fallbackEffect)
                }
            } else {
                val effect = buildFallbackEffect(style)
                vibrateWithTouchAttributesOrLegacy(vibrator, effect)
            }
        } catch (_: Exception) {}
    }

    private fun vibrateWithTouchAttributesOrLegacy(vibrator: Vibrator, effect: VibrationEffect) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val attrs = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)
            vibrator.vibrate(effect, attrs)
        } else {
            vibrator.vibrate(effect)
        }
    }

    private fun buildFallbackEffect(style: HapticStyle): VibrationEffect {
        val waveform = getWaveformTiming(style)
        return if (waveform != null) {
            try {
                VibrationEffect.createWaveform(waveform.first, waveform.second, -1)
            } catch (_: Exception) {
                VibrationEffect.createOneShot(getFallbackDuration(style), getFallbackAmplitude(style))
            }
        } else {
            VibrationEffect.createOneShot(getFallbackDuration(style), getFallbackAmplitude(style))
        }
    }

    private fun vibrateWithTouchAttributes(vibrator: Vibrator, effect: VibrationEffect) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val attrs = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)
            vibrator.vibrate(effect, attrs)
        } else {
            vibrator.vibrate(effect)
        }
    }

    private fun buildPrimitiveEffectOrNull(vibrator: Vibrator, style: HapticStyle): VibrationEffect? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return try {
            when (style) {
                HapticStyle.KEY_TICK -> {
                    if (!vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK)) return null
                    VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.55f)
                        .compose()
                }
                HapticStyle.CLICK -> {
                    if (!vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)) return null
                    VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.75f)
                        .compose()
                }
                HapticStyle.HEAVY_CLICK -> {
                    if (!vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)) return null
                    VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1.0f)
                        .compose()
                }
                HapticStyle.SUCCESS -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        vibrator.areAllPrimitivesSupported(
                            VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
                            VibrationEffect.Composition.PRIMITIVE_CLICK
                        )
                    ) {
                        VibrationEffect.startComposition()
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.48f)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.92f, 40)
                            .compose()
                    } else if (vibrator.areAllPrimitivesSupported(
                            VibrationEffect.Composition.PRIMITIVE_TICK,
                            VibrationEffect.Composition.PRIMITIVE_CLICK
                        )
                    ) {
                        VibrationEffect.startComposition()
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.48f)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.92f, 40)
                            .compose()
                    } else {
                        null
                    }
                }
                HapticStyle.WARNING -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        vibrator.areAllPrimitivesSupported(
                            VibrationEffect.Composition.PRIMITIVE_CLICK,
                            VibrationEffect.Composition.PRIMITIVE_THUD
                        )
                    ) {
                        VibrationEffect.startComposition()
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.82f)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 1.0f, 52)
                            .compose()
                    } else if (vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)) {
                        VibrationEffect.startComposition()
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.82f)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.95f, 50)
                            .compose()
                    } else {
                        null
                    }
                }
                HapticStyle.DOUBLE_TICK -> {
                    if (!vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK)) return null
                    VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.58f)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.78f, 38)
                        .compose()
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Maps automatic Telecom call-state transitions (`Dialing/Connecting/Ringing -> Active`,
     * or `Active/Dialing/Holding -> Disconnected`) to crisp tactile feedback styles.
     * Returns null when no state-change buzz is appropriate.
     */
    fun resolveCallStateTransitionHaptic(previousState: Int, newState: Int): HapticStyle? {
        if (previousState == newState) return null
        val wasPreActive = previousState == Call.STATE_DIALING ||
            previousState == Call.STATE_CONNECTING ||
            previousState == Call.STATE_NEW ||
            previousState == Call.STATE_SELECT_PHONE_ACCOUNT ||
            previousState == Call.STATE_RINGING
        if (wasPreActive && newState == Call.STATE_ACTIVE) {
            return HapticStyle.SUCCESS
        }
        val wasInCall = previousState == Call.STATE_ACTIVE ||
            previousState == Call.STATE_HOLDING ||
            previousState == Call.STATE_DIALING ||
            previousState == Call.STATE_CONNECTING
        if (wasInCall && newState == Call.STATE_DISCONNECTED) {
            return HapticStyle.WARNING
        }
        return null
    }

    /**
     * Calibrated dual-pulse timing/amplitude envelopes (API 26+) so mid-range ERM motors produce
     * distinct ascending/descending signatures for multi-beat haptic styles.
     */
    internal fun getWaveformTiming(style: HapticStyle): Pair<LongArray, IntArray>? {
        return when (style) {
            HapticStyle.SUCCESS -> longArrayOf(0L, 12L, 38L, 20L) to intArrayOf(0, 105, 0, 195)
            HapticStyle.WARNING -> longArrayOf(0L, 16L, 48L, 28L) to intArrayOf(0, 175, 0, 225)
            HapticStyle.DOUBLE_TICK -> longArrayOf(0L, 10L, 36L, 12L) to intArrayOf(0, 110, 0, 155)
            HapticStyle.KEY_TICK,
            HapticStyle.CLICK,
            HapticStyle.HEAVY_CLICK -> null
        }
    }

    internal fun getFallbackDuration(style: HapticStyle): Long {
        return when (style) {
            HapticStyle.KEY_TICK -> 10L
            HapticStyle.CLICK -> 18L
            HapticStyle.DOUBLE_TICK -> 20L
            HapticStyle.SUCCESS -> 24L
            HapticStyle.HEAVY_CLICK -> 34L
            HapticStyle.WARNING -> 48L
        }
    }

    internal fun getFallbackAmplitude(style: HapticStyle): Int {
        return when (style) {
            HapticStyle.KEY_TICK -> 55
            HapticStyle.DOUBLE_TICK -> 130
            HapticStyle.CLICK -> 140
            HapticStyle.SUCCESS -> 175
            HapticStyle.HEAVY_CLICK -> 200
            HapticStyle.WARNING -> 215
        }
    }

    private fun getCachedVibrator(context: Context): Vibrator? {
        return cachedVibrator ?: synchronized(this) {
            cachedVibrator ?: run {
                val appContext = context.applicationContext
                val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                    vm?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
                cachedVibrator = v
                v
            }
        }
    }
}