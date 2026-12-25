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
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.net.toUri
import io.github.securephoneapps.securedialer.R
import java.util.Locale

enum class OemFamily {
    XIAOMI_HYPEROS,
    SAMSUNG_ONEUI,
    OPPO_REALME_ONEPLUS,
    VIVO_IQOO,
    HUAWEI_HONOR,
    TRANSSION,
    ASUS,
    LENOVO,
    MOTOROLA,
    NOTHING,
    GENERIC_AOSP
}

internal object OemBackgroundSettingsHelper {

    private const val TAG = "OemBackgroundSettings"

    fun detectOemFamily(
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        brand: String = Build.BRAND.orEmpty()
    ): OemFamily {
        val signature = "$manufacturer $brand".lowercase(Locale.ROOT)
        return when {
            "xiaomi" in signature || "redmi" in signature || "poco" in signature || "blackshark" in signature ->
                OemFamily.XIAOMI_HYPEROS
            "samsung" in signature ->
                OemFamily.SAMSUNG_ONEUI
            "oppo" in signature || "realme" in signature || "oneplus" in signature || "oplus" in signature ->
                OemFamily.OPPO_REALME_ONEPLUS
            "vivo" in signature || "iqoo" in signature ->
                OemFamily.VIVO_IQOO
            "huawei" in signature || "honor" in signature ->
                OemFamily.HUAWEI_HONOR
            "tecno" in signature || "infinix" in signature || "itel" in signature || "transsion" in signature ->
                OemFamily.TRANSSION
            "asus" in signature || "rog" in signature ->
                OemFamily.ASUS
            "lenovo" in signature ->
                OemFamily.LENOVO
            "motorola" in signature || "moto" in signature ->
                OemFamily.MOTOROLA
            "nothing" in signature ->
                OemFamily.NOTHING
            else -> OemFamily.GENERIC_AOSP
        }
    }

    fun getOemDisplayName(oemFamily: OemFamily): String {
        return when (oemFamily) {
            OemFamily.XIAOMI_HYPEROS -> "Xiaomi / HyperOS / MIUI"
            OemFamily.SAMSUNG_ONEUI -> "Samsung One UI"
            OemFamily.OPPO_REALME_ONEPLUS -> "Oppo / Realme / OnePlus"
            OemFamily.VIVO_IQOO -> "Vivo / iQOO"
            OemFamily.HUAWEI_HONOR -> "Huawei / Honor"
            OemFamily.TRANSSION -> "Tecno / Infinix / itel"
            OemFamily.ASUS -> "ASUS"
            OemFamily.LENOVO -> "Lenovo"
            OemFamily.MOTOROLA -> "Motorola"
            OemFamily.NOTHING -> "Nothing OS"
            OemFamily.GENERIC_AOSP -> "Android System"
        }
    }

    fun requiresAggressiveOemWhitelist(oemFamily: OemFamily): Boolean {
        return when (oemFamily) {
            OemFamily.XIAOMI_HYPEROS,
            OemFamily.SAMSUNG_ONEUI,
            OemFamily.OPPO_REALME_ONEPLUS,
            OemFamily.VIVO_IQOO,
            OemFamily.HUAWEI_HONOR,
            OemFamily.TRANSSION,
            OemFamily.ASUS,
            OemFamily.LENOVO -> true
            OemFamily.MOTOROLA,
            OemFamily.NOTHING,
            OemFamily.GENERIC_AOSP -> false
        }
    }

    @SuppressLint("BatteryLife")
    fun getOemBackgroundIntentCandidates(
        context: Context,
        oemFamily: OemFamily
    ): List<Intent> {
        val pkg = context.packageName
        val appLabel = try {
            context.applicationInfo.loadLabel(context.packageManager)
                .toString()
                .ifBlank { context.getString(R.string.app_name) }
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed to load application label; falling back to app_name string", e)
            context.getString(R.string.app_name)
        }

        val candidates = mutableListOf<Intent>()

        fun componentIntent(pkgName: String, clsName: String, extras: Intent.() -> Unit = {}): Intent {
            return Intent().apply {
                setClassName(pkgName, clsName)
                extras()
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
        }

        when (oemFamily) {
            OemFamily.XIAOMI_HYPEROS -> {
                candidates += componentIntent(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )
                candidates += componentIntent(
                    "com.miui.powerkeeper",
                    "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"
                ) {
                    putExtra("package_name", pkg)
                    putExtra("package_label", appLabel)
                }
                candidates += Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                    setClassName(
                        "com.miui.securitycenter",
                        "com.miui.permcenter.permissions.PermissionsEditorActivity"
                    )
                    putExtra("extra_pkgname", pkg)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
            }

            OemFamily.SAMSUNG_ONEUI -> {
                candidates += componentIntent(
                    "com.samsung.android.lool",
                    "com.samsung.android.sm.battery.ui.BatteryActivity"
                )
                candidates += componentIntent(
                    "com.samsung.android.lool",
                    "com.samsung.android.sm.ui.battery.BatteryActivity"
                )
                candidates += componentIntent(
                    "com.samsung.android.sm",
                    "com.samsung.android.sm.ui.battery.BatteryActivity"
                )
            }

            OemFamily.OPPO_REALME_ONEPLUS -> {
                candidates += componentIntent(
                    "com.coloros.safecenter",
                    "com.coloros.safecenter.permission.startup.StartupAppListActivity"
                )
                candidates += componentIntent(
                    "com.coloros.safecenter",
                    "com.coloros.safecenter.startupapp.StartupAppListActivity"
                )
                candidates += componentIntent(
                    "com.oplus.battery",
                    "com.oplus.powermanager.fuelgaue.PowerControlActivity"
                )
                candidates += componentIntent(
                    "com.coloros.oppoguardelf",
                    "com.coloros.powermanager.fuelgaue.PowerUsageModelActivity"
                )
                candidates += componentIntent(
                    "com.oneplus.security",
                    "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"
                )
            }

            OemFamily.VIVO_IQOO -> {
                candidates += componentIntent(
                    "com.iqoo.secure",
                    "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"
                )
                candidates += componentIntent(
                    "com.iqoo.secure",
                    "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"
                )
                candidates += componentIntent(
                    "com.vivo.permissionmanager",
                    "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"
                )
                candidates += componentIntent(
                    "com.vivo.permissionmanager",
                    "com.vivo.permissionmanager.activity.PurviewTabActivity"
                ) {
                    putExtra("packagename", pkg)
                }
            }

            OemFamily.HUAWEI_HONOR -> {
                candidates += componentIntent(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
                )
                candidates += componentIntent(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"
                )
                candidates += componentIntent(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.optimize.process.ProtectActivity"
                )
                candidates += componentIntent(
                    "com.hihonor.systemmanager",
                    "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
                )
            }

            OemFamily.TRANSSION -> {
                candidates += componentIntent(
                    "com.transsion.phonemaster",
                    "com.cyin.himgr.autostart.AutoStartActivity"
                )
                candidates += componentIntent(
                    "com.itel.autobootmanager",
                    "com.itel.autobootmanager.activity.AutoBootMgrActivity"
                )
            }

            OemFamily.ASUS -> {
                candidates += componentIntent(
                    "com.asus.mobilemanager",
                    "com.asus.mobilemanager.autostart.AutoStartActivity"
                )
                candidates += componentIntent(
                    "com.asus.mobilemanager",
                    "com.asus.mobilemanager.entry.FunctionActivity"
                )
            }

            OemFamily.LENOVO -> {
                candidates += componentIntent(
                    "com.lenovo.powersetting",
                    "com.lenovo.powersetting.ui.Settings\$HighPowerApplicationsActivity"
                )
            }

            OemFamily.MOTOROLA,
            OemFamily.NOTHING,
            OemFamily.GENERIC_AOSP -> Unit
        }

        // Standard Android Doze & Battery Optimization screens.
        // Play Policy note (see AndroidManifest.xml REQUEST_IGNORE_BATTERY_OPTIMIZATIONS):
        // Permitted strictly for the core Default Phone/Dialer role so MyInCallService and
        // SecureCallScreeningService survive Doze/OEM kills; only offered via explicit user action.
        if (!CallScreenPermissionHelper.isIgnoringBatteryOptimizations(context)) {
            candidates += Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = "package:$pkg".toUri()
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
        }
        candidates += Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        candidates += Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", pkg, null)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }

        return candidates
    }

    fun openOemBackgroundSettings(
        context: Context,
        oemFamily: OemFamily
    ): Boolean {
        val pm = context.packageManager
        val candidates = getOemBackgroundIntentCandidates(context, oemFamily)
        for (intent in candidates) {
            try {
                val resolved = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                    ?: pm.resolveActivity(intent, 0)
                if (resolved != null) {
                    BiometricReLockGuard.beginExternalFlow()
                    context.startActivity(intent)
                    return true
                }
            } catch (e: SecurityException) {
                // Non-exported OEM component on newer Android release; try next candidate
                DebugLog.w(TAG, "OEM background settings component inaccessible; trying next candidate", e)
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed to launch OEM background settings candidate; trying next candidate", e)
            }
        }
        CallScreenPermissionHelper.openAppDetailsSettings(context)
        return false
    }
}
