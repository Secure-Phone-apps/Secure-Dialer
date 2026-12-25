/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.util

import android.os.SystemClock
import androidx.activity.result.ActivityResultLauncher

/**
 * Coordinates temporary bypass of app biometric re-locking when launching
 * system-managed external flows (SAF file pickers, permission dialogs,
 * RoleManager prompts, or Android settings screens) from within an already
 * unlocked session, while still requiring re-authentication if the device
 * keyguard locks or the user leaves the app normally.
 */
object BiometricReLockGuard {

    internal const val MAX_EXTERNAL_FLOW_MS = 5 * 60 * 1000L

    @Volatile
    private var externalFlowPending = false

    @Volatile
    private var pausedWhileExternalFlowPending = false

    @Volatile
    private var externalFlowStartedAtMs = 0L

    fun beginExternalFlow(nowMs: Long = SystemClock.elapsedRealtime()) {
        externalFlowPending = true
        pausedWhileExternalFlowPending = false
        externalFlowStartedAtMs = nowMs
    }

    fun onActivityPause() {
        if (externalFlowPending) {
            pausedWhileExternalFlowPending = true
        }
    }

    fun onActivityResume() {
        // Runtime permission dialogs often pause -> resume without stopping the Activity.
        // Clear pending flags once resumed so they cannot leak into a future backgrounding.
        if (externalFlowPending && pausedWhileExternalFlowPending) {
            clear()
        }
    }

    fun consumeBypassIfEligibleOnStart(
        isKeyguardLocked: Boolean,
        nowMs: Long = SystemClock.elapsedRealtime()
    ): Boolean {
        val wasPending = externalFlowPending
        val elapsed = nowMs - externalFlowStartedAtMs
        clear()
        if (isKeyguardLocked) return false
        return wasPending && elapsed in 0L..MAX_EXTERNAL_FLOW_MS
    }

    fun shouldRequireReAuthOnStart(
        isBiometricEnabled: Boolean,
        isFakeCallActive: Boolean,
        wasAppStopped: Boolean,
        isKeyguardLocked: Boolean,
        nowMs: Long = SystemClock.elapsedRealtime()
    ): Boolean {
        if (isFakeCallActive) {
            clear()
            return false
        }
        if (!wasAppStopped || !isBiometricEnabled) {
            return false
        }
        return !consumeBypassIfEligibleOnStart(isKeyguardLocked = isKeyguardLocked, nowMs = nowMs)
    }

    fun isExternalFlowPendingForTesting(): Boolean = externalFlowPending

    fun clear() {
        externalFlowPending = false
        pausedWhileExternalFlowPending = false
        externalFlowStartedAtMs = 0L
    }
}

fun <I> ActivityResultLauncher<I>.launchWithReLockBypass(input: I) {
    BiometricReLockGuard.beginExternalFlow()
    launch(input)
}
