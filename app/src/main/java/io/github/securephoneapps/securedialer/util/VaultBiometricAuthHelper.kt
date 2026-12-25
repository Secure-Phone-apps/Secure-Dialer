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

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.securephoneapps.securedialer.R
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Native Biometric & Device Credential helper for the Private Contacts Vault and App Lock.
 * - API 30+ (Android 11-17+): BiometricPrompt with BIOMETRIC_WEAK or DEVICE_CREDENTIAL,
 *   verified via BiometricManager.canAuthenticate before prompting.
 * - API 29 (Android 10): BiometricPrompt with setDeviceCredentialAllowed(true).
 * - API 24-28 (Android 7-9): KeyguardManager.createConfirmDeviceCredentialIntent with real
 *   ActivityResult confirmation (prevents API 28 NoSuchMethodError and API 24-28 instant bypass).
 */
object VaultBiometricAuthHelper {

    private const val TAG = "VaultBiometricAuth"
    private const val KEYGUARD_CONFIRM_REGISTRY_KEY = "vault_device_credential_confirm"

    @Volatile
    private var activeCancellationSignal: CancellationSignal? = null

    @Volatile
    private var activeKeyguardLauncher: ActivityResultLauncher<Intent>? = null

    internal enum class AuthPath {
        BIOMETRIC_PROMPT_R_PLUS,
        BIOMETRIC_PROMPT_Q,
        KEYGUARD_CREDENTIAL_CONFIRM
    }

    internal fun selectAuthPath(sdkInt: Int = Build.VERSION.SDK_INT): AuthPath {
        return when {
            sdkInt >= Build.VERSION_CODES.R -> AuthPath.BIOMETRIC_PROMPT_R_PLUS
            sdkInt == Build.VERSION_CODES.Q -> AuthPath.BIOMETRIC_PROMPT_Q
            else -> AuthPath.KEYGUARD_CREDENTIAL_CONFIRM
        }
    }

    fun authenticate(
        activity: Activity,
        title: String? = null,
        subtitle: String? = null,
        onSuccess: () -> Unit,
        onError: (String) -> Unit = {}
    ) {
        if (activity.isFinishing || activity.isDestroyed) {
            onError(activity.getString(R.string.vault_auth_no_activity))
            return
        }
        val resolvedTitle = title?.takeIf { it.isNotBlank() } ?: activity.getString(R.string.vault_auth_title)
        val resolvedSubtitle = subtitle?.takeIf { it.isNotBlank() } ?: activity.getString(R.string.vault_auth_subtitle)
        val keyguardManager = activity.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (keyguardManager == null) {
            onError(activity.getString(R.string.vault_auth_unavailable))
            return
        }
        val isDeviceSecure = keyguardManager.isDeviceSecure

        if (!isDeviceSecure) {
            // No lockscreen PIN/pattern/fingerprint configured on the device
            onSuccess()
            return
        }

        val completed = AtomicBoolean(false)
        var cleanupPromptCancellation: () -> Unit = {}
        val finishSuccess = {
            if (completed.compareAndSet(false, true)) {
                cleanupPromptCancellation()
                onSuccess()
            }
        }
        val finishError: (String) -> Unit = { message ->
            if (completed.compareAndSet(false, true)) {
                cleanupPromptCancellation()
                onError(message)
            }
        }

        when (selectAuthPath()) {
            AuthPath.BIOMETRIC_PROMPT_R_PLUS -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val authenticators = resolveApi30Authenticators(activity)
                    if (authenticators != null) {
                        val cancellationSignal = CancellationSignal()
                        cleanupPromptCancellation = bindCancellationSignal(
                            activity = activity,
                            cancellationSignal = cancellationSignal,
                            onDestroyed = { finishError(activity.getString(R.string.vault_auth_no_activity)) }
                        )
                        try {
                            val executor = ContextCompat.getMainExecutor(activity)
                            val prompt = BiometricPrompt.Builder(activity)
                                .setTitle(resolvedTitle)
                                .setSubtitle(resolvedSubtitle)
                                .setAllowedAuthenticators(authenticators)
                                .build()

                            prompt.authenticate(
                                cancellationSignal,
                                executor,
                                createBiometricCallback(activity, finishSuccess, finishError)
                            )
                            return
                        } catch (t: Throwable) {
                            DebugLog.w(TAG, "BiometricPrompt R+ failed; falling back to Keyguard", t)
                            cancelSignalQuietly(cancellationSignal)
                            cleanupPromptCancellation()
                            cleanupPromptCancellation = {}
                        }
                    }
                }
                confirmDeviceCredentialViaKeyguard(
                    activity = activity,
                    keyguardManager = keyguardManager,
                    title = resolvedTitle,
                    subtitle = resolvedSubtitle,
                    onSuccess = finishSuccess,
                    onError = finishError
                )
            }

            AuthPath.BIOMETRIC_PROMPT_Q -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val cancellationSignal = CancellationSignal()
                    cleanupPromptCancellation = bindCancellationSignal(
                        activity = activity,
                        cancellationSignal = cancellationSignal,
                        onDestroyed = { finishError(activity.getString(R.string.vault_auth_no_activity)) }
                    )
                    try {
                        val executor = ContextCompat.getMainExecutor(activity)
                        @Suppress("DEPRECATION")
                        val prompt = BiometricPrompt.Builder(activity)
                            .setTitle(resolvedTitle)
                            .setSubtitle(resolvedSubtitle)
                            .setDeviceCredentialAllowed(true)
                            .build()

                        prompt.authenticate(
                            cancellationSignal,
                            executor,
                            createBiometricCallback(activity, finishSuccess, finishError)
                        )
                        return
                    } catch (t: Throwable) {
                        DebugLog.w(TAG, "BiometricPrompt Q failed; falling back to Keyguard", t)
                        cancelSignalQuietly(cancellationSignal)
                        cleanupPromptCancellation()
                        cleanupPromptCancellation = {}
                    }
                }
                confirmDeviceCredentialViaKeyguard(
                    activity = activity,
                    keyguardManager = keyguardManager,
                    title = resolvedTitle,
                    subtitle = resolvedSubtitle,
                    onSuccess = finishSuccess,
                    onError = finishError
                )
            }

            AuthPath.KEYGUARD_CREDENTIAL_CONFIRM -> {
                // API 24-28 (Android 7.0-9.0): BiometricPrompt.setDeviceCredentialAllowed does not exist on API 28
                confirmDeviceCredentialViaKeyguard(
                    activity = activity,
                    keyguardManager = keyguardManager,
                    title = resolvedTitle,
                    subtitle = resolvedSubtitle,
                    onSuccess = finishSuccess,
                    onError = finishError
                )
            }
        }
    }

    private fun resolveApi30Authenticators(context: Context): Int? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return try {
            val biometricManager = context.getSystemService(BiometricManager::class.java) ?: return null
            val weakOrCredential = BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
            when {
                biometricManager.canAuthenticate(weakOrCredential) == BiometricManager.BIOMETRIC_SUCCESS ->
                    weakOrCredential
                biometricManager.canAuthenticate(BiometricManager.Authenticators.DEVICE_CREDENTIAL) ==
                    BiometricManager.BIOMETRIC_SUCCESS ->
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
                else -> null
            }
        } catch (t: Throwable) {
            DebugLog.w(TAG, "BiometricManager.canAuthenticate failed", t)
            null
        }
    }

    private fun bindCancellationSignal(
        activity: Activity,
        cancellationSignal: CancellationSignal,
        onDestroyed: () -> Unit
    ): () -> Unit {
        val previous = activeCancellationSignal
        if (previous != null && previous !== cancellationSignal) {
            cancelSignalQuietly(previous)
        }
        activeCancellationSignal = cancellationSignal

        if (activity !is ComponentActivity) {
            return {
                if (activeCancellationSignal === cancellationSignal) {
                    activeCancellationSignal = null
                }
            }
        }

        var observer: LifecycleEventObserver? = null
        val removeObserver = {
            observer?.let { obs ->
                try {
                    activity.lifecycle.removeObserver(obs)
                } catch (_: Throwable) {}
            }
            observer = null
            if (activeCancellationSignal === cancellationSignal) {
                activeCancellationSignal = null
            }
        }

        observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_DESTROY) {
                cancelSignalQuietly(cancellationSignal)
                removeObserver()
                onDestroyed()
            }
        }
        observer?.let { activity.lifecycle.addObserver(it) }
        return removeObserver
    }

    private fun cancelSignalQuietly(signal: CancellationSignal) {
        try {
            if (!signal.isCanceled) {
                signal.cancel()
            }
        } catch (_: Throwable) {}
    }

    private fun createBiometricCallback(
        context: Context,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ): BiometricPrompt.AuthenticationCallback {
        return object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                super.onAuthenticationSucceeded(result)
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                super.onAuthenticationError(errorCode, errString)
                val message = errString?.toString()?.takeIf { it.isNotBlank() }
                    ?: context.getString(R.string.vault_auth_cancelled)
                onError(message)
            }

            override fun onAuthenticationFailed() {
                super.onAuthenticationFailed()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun confirmDeviceCredentialViaKeyguard(
        activity: Activity,
        keyguardManager: KeyguardManager?,
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed) {
            onError(activity.getString(R.string.vault_auth_no_activity))
            return
        }
        if (keyguardManager == null) {
            onError(activity.getString(R.string.vault_auth_unavailable))
            return
        }
        val intent = try {
            keyguardManager.createConfirmDeviceCredentialIntent(title, subtitle)
        } catch (t: Throwable) {
            onError(t.localizedMessage ?: activity.getString(R.string.vault_auth_unavailable))
            return
        }

        if (intent == null) {
            onError(activity.getString(R.string.vault_auth_unavailable))
            return
        }

        if (activity !is ComponentActivity) {
            onError(activity.getString(R.string.vault_auth_no_activity))
            return
        }

        var launcher: ActivityResultLauncher<Intent>? = null
        var destroyObserver: LifecycleEventObserver? = null

        val unregisterLauncher = {
            try {
                launcher?.unregister()
            } catch (_: Throwable) {}
            if (activeKeyguardLauncher === launcher) {
                activeKeyguardLauncher = null
            }
        }

        val cleanupObserver = {
            destroyObserver?.let { obs ->
                try {
                    activity.lifecycle.removeObserver(obs)
                } catch (_: Throwable) {}
            }
            destroyObserver = null
        }

        try {
            activeKeyguardLauncher?.let { previous ->
                try {
                    previous.unregister()
                } catch (_: Throwable) {}
                activeKeyguardLauncher = null
            }

            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_DESTROY) {
                    unregisterLauncher()
                    cleanupObserver()
                }
            }
            destroyObserver = observer
            activity.lifecycle.addObserver(observer)

            launcher = activity.activityResultRegistry.register(
                KEYGUARD_CONFIRM_REGISTRY_KEY,
                ActivityResultContracts.StartActivityForResult()
            ) { result ->
                unregisterLauncher()
                cleanupObserver()
                if (activity.isDestroyed) {
                    onError(activity.getString(R.string.vault_auth_no_activity))
                } else if (result.resultCode == Activity.RESULT_OK) {
                    onSuccess()
                } else {
                    onError(activity.getString(R.string.vault_auth_cancelled))
                }
            }
            activeKeyguardLauncher = launcher
            launcher.launchWithReLockBypass(intent)
        } catch (t: Throwable) {
            BiometricReLockGuard.clear()
            unregisterLauncher()
            cleanupObserver()
            onError(t.localizedMessage ?: activity.getString(R.string.vault_auth_failed))
        }
    }
}