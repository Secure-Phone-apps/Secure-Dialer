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

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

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
        DOUBLE_TICK,      // Notification or state change
        RECORDING_START,  // Crisp, tactile confirmation pulse when recording begins
        RECORDING_STOP    // Soft release tap when recording stops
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
        val prefs = context.applicationContext.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE)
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
            HapticStyle.DOUBLE_TICK,
            HapticStyle.RECORDING_START,
            HapticStyle.RECORDING_STOP -> {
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
            HapticStyle.DOUBLE_TICK,
            HapticStyle.RECORDING_START,
            HapticStyle.RECORDING_STOP -> {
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
                    HapticStyle.RECORDING_START -> VibrationEffect.EFFECT_HEAVY_CLICK
                    HapticStyle.RECORDING_STOP -> VibrationEffect.EFFECT_TICK
                }

                try {
                    val effect = VibrationEffect.createPredefined(predefinedId)
                    vibrateWithTouchAttributes(vibrator, effect)
                } catch (_: Exception) {
                    // Fallback to calibrated OneShot for budget devices with ERM motors that reject predefined effects
                    val fallbackEffect = VibrationEffect.createOneShot(
                        getFallbackDuration(style),
                        getFallbackAmplitude(style)
                    )
                    vibrator.vibrate(fallbackEffect)
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = VibrationEffect.createOneShot(
                    getFallbackDuration(style),
                    getFallbackAmplitude(style)
                )
                vibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(getFallbackDuration(style))
            }
        } catch (_: Exception) {}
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
                    if (!vibrator.areAllPrimitivesSupported(
                            VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
                            VibrationEffect.Composition.PRIMITIVE_CLICK
                        )
                    ) return null
                    VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.5f)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.9f, 35)
                        .compose()
                }
                HapticStyle.WARNING -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        vibrator.areAllPrimitivesSupported(
                            VibrationEffect.Composition.PRIMITIVE_CLICK,
                            VibrationEffect.Composition.PRIMITIVE_THUD
                        )
                    ) {
                        VibrationEffect.startComposition()
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.85f)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 1.0f, 45)
                            .compose()
                    } else if (vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)) {
                        VibrationEffect.startComposition()
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.85f)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1.0f, 45)
                            .compose()
                    } else {
                        null
                    }
                }
                HapticStyle.DOUBLE_TICK -> {
                    if (!vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK)) return null
                    VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.6f)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.75f, 40)
                        .compose()
                }
                HapticStyle.RECORDING_START -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE)
                    ) {
                        VibrationEffect.startComposition()
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.85f)
                            .compose()
                    } else if (vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)) {
                        VibrationEffect.startComposition()
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.95f)
                            .compose()
                    } else {
                        null
                    }
                }
                HapticStyle.RECORDING_STOP -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL)
                    ) {
                        VibrationEffect.startComposition()
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL, 0.65f)
                            .compose()
                    } else if (vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK)) {
                        VibrationEffect.startComposition()
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.6f)
                            .compose()
                    } else {
                        null
                    }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun getFallbackDuration(style: HapticStyle): Long {
        return when (style) {
            HapticStyle.KEY_TICK -> 10L
            HapticStyle.RECORDING_STOP -> 12L
            HapticStyle.CLICK -> 18L
            HapticStyle.DOUBLE_TICK -> 20L
            HapticStyle.SUCCESS -> 24L
            HapticStyle.RECORDING_START -> 30L
            HapticStyle.HEAVY_CLICK -> 34L
            HapticStyle.WARNING -> 48L
        }
    }

    internal fun getFallbackAmplitude(style: HapticStyle): Int {
        return when (style) {
            HapticStyle.KEY_TICK -> 55
            HapticStyle.RECORDING_STOP -> 65
            HapticStyle.DOUBLE_TICK -> 130
            HapticStyle.CLICK -> 140
            HapticStyle.SUCCESS -> 175
            HapticStyle.RECORDING_START -> 190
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
                    vm?.defaultVibrator ?: (appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)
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