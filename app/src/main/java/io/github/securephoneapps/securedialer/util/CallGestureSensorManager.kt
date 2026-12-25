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

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Hardware Sensor Manager for Call Gestures:
 * - Proximity detection (Ear-close screen dimming across physical & ultrasound sensors)
 * - Flip-Face-Down to Mute incoming ringer
 * - Shake gesture detection
 */
class CallGestureSensorManager(
    context: Context,
    private val onProximityChanged: (Boolean) -> Unit,
    private val onFlipFaceDown: () -> Unit = {},
    private val onShake: () -> Unit = {}
) : SensorEventListener {

    companion object {
        private const val TAG = "CallGestureSensorManager"
    }

    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val proximitySensor = sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    private val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val prefs = DirectBootPrefs.getPrefs(appContext, "dialer_prefs")

    private var isListening = false
    private var lastShakeTime = 0L
    private var wasFaceUp = false
    private var faceDownStartTime = 0L
    private var hasFlippedThisCall = false
    private var isFlipEnabled = false
    private var isShakeEnabled = false

    fun startListening(
        enableProximity: Boolean = true,
        enableFlipToSilence: Boolean? = null,
        enableShake: Boolean = false
    ) {
        if (sensorManager == null) return
        if (isListening) {
            stopListening()
        }
        wasFaceUp = false
        faceDownStartTime = 0L
        hasFlippedThisCall = false

        isFlipEnabled = enableFlipToSilence ?: prefs.getBoolean("flip_to_silence_enabled", false)
        isShakeEnabled = enableShake

        var registeredAny = false
        if (enableProximity) {
            proximitySensor?.let { sensor ->
                try {
                    if (sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)) {
                        registeredAny = true
                    }
                } catch (e: Exception) {
                    DebugLog.w(TAG, "Failed to register proximity sensor listener", e)
                }
            }
        }

        // Only register accelerometer when flip-to-silence or shake is actively requested
        if (isFlipEnabled || isShakeEnabled) {
            accelerometer?.let { sensor ->
                try {
                    if (sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)) {
                        registeredAny = true
                    }
                } catch (e: Exception) {
                    DebugLog.w(TAG, "Failed to register accelerometer sensor listener", e)
                }
            }
        }
        isListening = registeredAny
    }

    fun stopListening() {
        if (!isListening || sensorManager == null) return
        try {
            sensorManager.unregisterListener(this)
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed to unregister sensor listener", e)
        }
        isListening = false
        isFlipEnabled = false
        isShakeEnabled = false
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return

        when (event.sensor.type) {
            Sensor.TYPE_PROXIMITY -> {
                val distance = event.values.getOrNull(0) ?: return
                val maxRange = proximitySensor?.maximumRange ?: 5f
                // FIXED: Accurate proximity detection for physical, binary, and virtual ultrasound sensors
                val isNear = distance == 0f || (distance < maxRange && distance < 5f)
                onProximityChanged(isNear)
            }
            Sensor.TYPE_ACCELEROMETER -> {
                if (!isFlipEnabled && !isShakeEnabled) return
                val x = event.values.getOrNull(0) ?: 0f
                val y = event.values.getOrNull(1) ?: 0f
                val z = event.values.getOrNull(2) ?: 0f

                // 1. Check Flip Face Down (requires phone was face-up first, then turned face-down and held for 500ms)
                if (isFlipEnabled && !hasFlippedThisCall) {
                    if (z > 3.0f) {
                        wasFaceUp = true
                        faceDownStartTime = 0L
                    } else if (wasFaceUp && z < -7.5f && abs(x) < 4.0f && abs(y) < 4.0f) {
                        val now = SystemClock.elapsedRealtime()
                        if (faceDownStartTime == 0L) {
                            faceDownStartTime = now
                        } else if (now - faceDownStartTime >= 500L) {
                            hasFlippedThisCall = true
                            faceDownStartTime = 0L
                            onFlipFaceDown()
                        }
                    } else {
                        faceDownStartTime = 0L
                    }
                }

                // 2. Check Shake only when explicitly enabled
                if (isShakeEnabled) {
                    val gForce = sqrt((x * x + y * y + z * z).toDouble()).toFloat() / SensorManager.GRAVITY_EARTH
                    if (gForce > 2.7f) {
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastShakeTime > 1500) {
                            lastShakeTime = now
                            onShake()
                        }
                    }
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}