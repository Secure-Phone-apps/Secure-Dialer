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

import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationManager
import android.app.role.RoleManager
import androidx.annotation.VisibleForTesting
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.telecom.TelecomManager
import androidx.activity.result.ActivityResultLauncher
import androidx.core.net.toUri
import io.github.securephoneapps.securedialer.MyInCallService
import io.github.securephoneapps.securedialer.util.DebugLog

object CallScreenPermissionHelper {

    fun findActivity(context: Context): Activity? {
        var ctx = context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }

    fun detectOemFamily(
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        brand: String = Build.BRAND.orEmpty()
    ): OemFamily = OemBackgroundSettingsHelper.detectOemFamily(manufacturer, brand)

    fun getOemDisplayName(oemFamily: OemFamily): String =
        OemBackgroundSettingsHelper.getOemDisplayName(oemFamily)

    fun requiresAggressiveOemWhitelist(oemFamily: OemFamily): Boolean =
        OemBackgroundSettingsHelper.requiresAggressiveOemWhitelist(oemFamily)

    fun isDefaultDialer(context: Context): Boolean {
        return try {
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            val telecomDefaultPkg = tm?.defaultDialerPackage
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val rm = context.getSystemService(Context.ROLE_SERVICE) as? RoleManager
                val roleHeld = rm?.isRoleHeld(RoleManager.ROLE_DIALER) == true
                if (roleHeld) {
                    telecomDefaultPkg == null || telecomDefaultPkg == context.packageName
                } else {
                    telecomDefaultPkg == context.packageName
                }
            } else {
                telecomDefaultPkg == context.packageName
            }
        } catch (e: Exception) {
            DebugLog.w("CallScreenPermissionHelper", "Failed checking default dialer status", e)
            false
        }
    }

    fun getCurrentDefaultDialerPackage(context: Context): String? {
        return try {
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            tm?.defaultDialerPackage
        } catch (e: Exception) {
            DebugLog.w("CallScreenPermissionHelper", "Failed getting current default dialer package", e)
            null
        }
    }

    fun areNotificationsEnabled(context: Context): Boolean {
        return try {
            androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()
        } catch (e: Exception) {
            DebugLog.w("CallScreenPermissionHelper", "Failed checking notification enablement", e)
            true
        }
    }

    fun canDrawOverlays(context: Context): Boolean {
        return Settings.canDrawOverlays(context)
    }

    @VisibleForTesting
    var canUseFullScreenIntentOverrideForTesting: Boolean? = null

    fun canUseFullScreenIntent(context: Context): Boolean {
        canUseFullScreenIntentOverrideForTesting?.let { return it }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.canUseFullScreenIntent() ?: true
        } else {
            true
        }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
    }

    private inline fun tryLaunchSettingsIntent(
        context: Context,
        alwaysNewTask: Boolean = false,
        intentBuilder: () -> Intent
    ): Boolean {
        BiometricReLockGuard.beginExternalFlow()
        return try {
            val intent = intentBuilder().apply {
                if (alwaysNewTask || findActivity(context) == null) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            DebugLog.w("CallScreenPermissionHelper", "Failed launching settings intent", e)
            false
        }
    }

    private fun launchRoleOrDefaultApps(
        context: Context,
        intent: Intent?,
        launcher: ActivityResultLauncher<Intent>?
    ) {
        if (intent != null) {
            BiometricReLockGuard.beginExternalFlow()
            try {
                if (launcher != null) {
                    launcher.launch(intent)
                    return
                }
                val activity = findActivity(context)
                if (activity != null) {
                    activity.startActivity(intent)
                } else {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                }
                return
            } catch (e: Exception) {
                DebugLog.w("CallScreenPermissionHelper", "Failed launching role or default app intent", e)
            }
        }
        // Fallback for restricted OEMs (HyperOS, ColorOS, Nothing OS): open Default Apps system settings
        openDefaultAppsSettings(context)
    }

    @SuppressLint("BatteryLife")
    fun requestIgnoreBatteryOptimizations(context: Context) {
        if (tryLaunchSettingsIntent(context) {
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = "package:${context.packageName}".toUri()
                }
            }) return
        if (tryLaunchSettingsIntent(context) { Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) }) return
        openAppDetailsSettings(context)
    }

    fun getDefaultDialerIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = context.getSystemService(Context.ROLE_SERVICE) as? RoleManager
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                return rm.createRequestRoleIntent(RoleManager.ROLE_DIALER)
            }
        }
        @Suppress("DEPRECATION")
        return Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).apply {
            putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, context.packageName)
        }
    }

    fun needsRestrictedSettingsUnlockStep(sdkInt: Int = Build.VERSION.SDK_INT): Boolean {
        return sdkInt >= Build.VERSION_CODES.TIRAMISU
    }

    fun openDefaultAppsSettings(context: Context): Boolean {
        val launched = tryLaunchSettingsIntent(context) {
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
        }
        if (!launched) openAppDetailsSettings(context)
        return launched
    }

    fun requestDefaultDialer(context: Context, launcher: ActivityResultLauncher<Intent>? = null) {
        launchRoleOrDefaultApps(context, getDefaultDialerIntent(context), launcher)
    }

    fun isCallScreeningRoleHeld(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return isDefaultDialer(context)
        }
        return try {
            val rm = context.getSystemService(Context.ROLE_SERVICE) as? RoleManager
            rm?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true
        } catch (e: Exception) {
            DebugLog.w("CallScreenPermissionHelper", "Failed checking call screening role", e)
            false
        }
    }

    fun getCallScreeningRoleIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = context.getSystemService(Context.ROLE_SERVICE) as? RoleManager
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
                return rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)
            }
        }
        return null
    }

    fun requestCallScreeningRole(context: Context, launcher: ActivityResultLauncher<Intent>? = null) {
        launchRoleOrDefaultApps(context, getCallScreeningRoleIntent(context), launcher)
    }

    fun requestOverlayPermission(context: Context) {
        if (tryLaunchSettingsIntent(context, alwaysNewTask = true) {
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri())
            }) return
        if (tryLaunchSettingsIntent(context, alwaysNewTask = true) {
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
            }) return
        openAppDetailsSettings(context)
    }

    fun requestFullScreenIntentPermission(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            tryLaunchSettingsIntent(context, alwaysNewTask = true) {
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, "package:${context.packageName}".toUri())
            }
        ) return
        openChannelNotificationSettings(context)
    }

    fun openChannelNotificationSettings(context: Context) {
        if (tryLaunchSettingsIntent(context, alwaysNewTask = true) {
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    putExtra(Settings.EXTRA_CHANNEL_ID, MyInCallService.CHANNEL_INCOMING)
                }
            }) return
        if (tryLaunchSettingsIntent(context, alwaysNewTask = true) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                }
            }) return
        openAppDetailsSettings(context)
    }

    fun openAppDetailsSettings(context: Context) {
        tryLaunchSettingsIntent(context, alwaysNewTask = true) {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
            }
        }
    }

    /**
     * Builds an ordered list of OEM-specific autostart, sleeping-app, and background battery settings
     * [Intent]s for the given [OemFamily], ending with standard AOSP battery & app-details fallbacks.
     */
    fun getOemBackgroundIntentCandidates(
        context: Context,
        oemFamily: OemFamily = detectOemFamily()
    ): List<Intent> = OemBackgroundSettingsHelper.getOemBackgroundIntentCandidates(context, oemFamily)

    /**
     * Launches the highest-priority resolvable & exported OEM autostart/battery survivability screen,
     * catching SecurityException cleanly across Android 9–17 ROM variants.
     */
    fun openOemBackgroundSettings(
        context: Context,
        oemFamily: OemFamily = detectOemFamily()
    ): Boolean = OemBackgroundSettingsHelper.openOemBackgroundSettings(context, oemFamily)

    fun openOemPermissionSettings(context: Context): Boolean {
        // 1. Xiaomi / HyperOS / MIUI Permission Editor (for popup/lock-screen/restricted permissions)
        try {
            val miuiIntent = Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                setClassName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.permissions.PermissionsEditorActivity"
                )
                putExtra("extra_pkgname", context.packageName)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            if (context.packageManager.resolveActivity(miuiIntent, 0) != null) {
                BiometricReLockGuard.beginExternalFlow()
                context.startActivity(miuiIntent)
                return true
            }
        } catch (e: Exception) {
            DebugLog.d("CallScreenPermissionHelper", "MIUI permission editor intent skipped: ${e.message}")
        }

        try {
            val miuiIntentAlt = Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                putExtra("extra_pkgname", context.packageName)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            if (context.packageManager.resolveActivity(miuiIntentAlt, 0) != null) {
                BiometricReLockGuard.beginExternalFlow()
                context.startActivity(miuiIntentAlt)
                return true
            }
        } catch (e: Exception) {
            DebugLog.d("CallScreenPermissionHelper", "MIUI alt permission editor intent skipped: ${e.message}")
        }

        // 2. Delegate across Vivo / Oppo / OnePlus / Samsung / Huawei / Transsion / ASUS / AOSP
        return openOemBackgroundSettings(context)
    }
}
