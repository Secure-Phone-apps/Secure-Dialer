/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.viewmodel

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import io.github.securephoneapps.securedialer.ContactNameFormat
import io.github.securephoneapps.securedialer.DialerRepository
import io.github.securephoneapps.securedialer.getPreferredSim
import io.github.securephoneapps.securedialer.getVoicemailNumber
import io.github.securephoneapps.securedialer.model.AppSetting
import io.github.securephoneapps.securedialer.util.BlockedNumberContractManager
import io.github.securephoneapps.securedialer.util.IncomingCallDisplayMode
import io.github.securephoneapps.securedialer.util.LockScreenCallPolicy
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import io.github.securephoneapps.securedialer.util.WhatsAppHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object DialerSettingsHydrator {

    suspend fun hydrateFromRoom(
        vm: DialerViewModel,
        repository: DialerRepository,
        prefs: SharedPreferences,
        batteryWarningEditedByUser: () -> Boolean,
        onContactNameFormatHydrated: (ContactNameFormat) -> Unit,
        onAccountFilterHydrated: (String) -> Unit
    ) {
        val savedSim = repository.getPreferredSim()
        vm.preferredSim.value = if (savedSim.isNotBlank()) savedSim else "Ask"
        prefs.edit { putString("preferred_sim", vm.preferredSim.value) }
        val savedVoicemail = repository.getVoicemailNumber()
        vm.voicemailNumber.value = if (savedVoicemail.isNotBlank()) {
            savedVoicemail
        } else {
            readCarrierVoicemailNumber(repository.context)
        }

        try {
            val settings = repository.dao.getAllSettingsList().associate { it.key to it.value }
            prefs.edit {
                settings["is_dark_theme"]?.toBooleanStrictOrNull()?.let {
                    vm.isDarkTheme.value = it
                    putBoolean("is_dark_theme", it)
                }
                settings["is_amoled_mode"]?.toBooleanStrictOrNull()?.let {
                    vm.isAmoledMode.value = it
                    putBoolean("is_amoled_mode", it)
                }
                settings["custom_color_hex"]?.takeIf { it.isNotBlank() }?.let {
                    vm.customColorHex.value = it
                    putString("custom_color_hex", it)
                }
                settings["is_m3_expressive"]?.toBooleanStrictOrNull()?.let {
                    vm.isM3Expressive.value = it
                    putBoolean("is_m3_expressive", it)
                }
                settings["avatar_shape_type"]?.takeIf { it.isNotBlank() }?.let {
                    vm.avatarShapeType.value = it
                    putString("avatar_shape_type", it)
                }
                settings["theme_color"]?.takeIf { it.isNotBlank() }?.let {
                    vm.themeColor.value = it
                    putString("theme_color", it)
                }
                settings["use_dynamic_color"]?.toBooleanStrictOrNull()?.let {
                    vm.useDynamicColor.value = it
                    putBoolean("use_dynamic_color", it)
                }
                settings["tab_slot_left"]?.takeIf { it.isNotBlank() }?.let {
                    vm.tabSlotLeft.value = it
                    putString("tab_slot_left", it)
                }
                settings["tab_slot_middle"]?.takeIf { it.isNotBlank() }?.let {
                    vm.tabSlotMiddle.value = it
                    putString("tab_slot_middle", it)
                }
                settings["tab_slot_right"]?.takeIf { it.isNotBlank() }?.let {
                    vm.tabSlotRight.value = it
                    putString("tab_slot_right", it)
                }
                settings["default_startup_tab_key"]?.takeIf { it.isNotBlank() }?.let { key ->
                    vm.defaultStartupTabKey.value = key
                    putString("default_startup_tab_key", key)
                    val slots = listOf(vm.tabSlotLeft.value, vm.tabSlotMiddle.value, vm.tabSlotRight.value)
                    vm.selectedTab.intValue = slots.indexOf(key).coerceAtLeast(0)
                }
                settings["contact_name_format"]?.let { saved ->
                    runCatching { ContactNameFormat.valueOf(saved) }.getOrNull()?.let { format ->
                        vm.contactNameFormat.value = format
                        onContactNameFormatHydrated(format)
                        putString("contact_name_format", format.name)
                    }
                }
                settings["dashboard_mode"]?.takeIf { it.isNotBlank() }?.let {
                    vm.dashboardMode.value = it
                    putString("dashboard_mode", it)
                }
                settings["preferred_whatsapp_package"]?.takeIf { it.isNotBlank() }?.let { pkgKey ->
                    vm.preferredWhatsAppPackage.value = pkgKey
                    WhatsAppHelper.setPreferredPackageKey(repository.context, pkgKey)
                    putString("preferred_whatsapp_package", pkgKey)
                }
                settings["dialpad_tones_enabled"]?.toBooleanStrictOrNull()?.let {
                    vm.dialpadTonesEnabled.value = it
                    putBoolean("dialpad_tones_enabled", it)
                }
                settings["vibrate_on_click_enabled"]?.toBooleanStrictOrNull()?.let {
                    vm.vibrateOnClickEnabled.value = it
                    putBoolean("vibrate_on_click_enabled", it)
                    RichHapticEngine.setHapticsEnabled(it)
                } ?: run {
                    RichHapticEngine.setHapticsEnabled(vm.vibrateOnClickEnabled.value)
                }
                settings["flip_to_silence_enabled"]?.toBooleanStrictOrNull()?.let {
                    vm.flipToSilenceEnabled.value = it
                    putBoolean("flip_to_silence_enabled", it)
                }
                settings["call_waiting_enabled"]?.toBooleanStrictOrNull()?.let {
                    vm.callWaitingEnabled.value = it
                    putBoolean("call_waiting_enabled", it)
                }
                settings["is_dynamic_island_enabled"]?.toBooleanStrictOrNull()?.let {
                    vm.isDynamicIslandEnabled.value = it
                    putBoolean("is_dynamic_island_enabled", it)
                }
                settings["is_dynamic_island_speaker_only"]?.toBooleanStrictOrNull()?.let {
                    vm.isDynamicIslandSpeakerOnly.value = it
                    putBoolean("is_dynamic_island_speaker_only", it)
                }
                settings["is_biometric_lock_enabled"]?.toBooleanStrictOrNull()?.let {
                    vm.isBiometricLockEnabled.value = it
                    putBoolean("is_biometric_lock_enabled", it)
                }
                settings[LockScreenCallPolicy.PREF_REQUIRE_UNLOCK_TO_ANSWER]?.toBooleanStrictOrNull()?.let {
                    vm.isRequireUnlockToAnswerEnabled.value = it
                    putBoolean(LockScreenCallPolicy.PREF_REQUIRE_UNLOCK_TO_ANSWER, it)
                }
                settings[LockScreenCallPolicy.PREF_INCOMING_DISPLAY_SCREEN_ON]?.let { saved ->
                    val normalized = IncomingCallDisplayMode.fromScreenOnKey(saved).key
                    vm.incomingCallScreenOnMode.value = normalized
                    putString(LockScreenCallPolicy.PREF_INCOMING_DISPLAY_SCREEN_ON, normalized)
                }
                settings[LockScreenCallPolicy.PREF_INCOMING_DISPLAY_SCREEN_OFF]?.let { saved ->
                    val normalized = IncomingCallDisplayMode.fromScreenOffKey(saved).key
                    vm.incomingCallScreenOffMode.value = normalized
                    putString(LockScreenCallPolicy.PREF_INCOMING_DISPLAY_SCREEN_OFF, normalized)
                }
                settings["is_pocket_protection_enabled"]?.toBooleanStrictOrNull()?.let {
                    vm.isPocketProtectionEnabled.value = it
                    putBoolean("is_pocket_protection_enabled", it)
                }
                settings["is_callback_reminders_enabled"]?.toBooleanStrictOrNull()?.let {
                    vm.isCallbackRemindersEnabled.value = it
                    putBoolean("is_callback_reminders_enabled", it)
                }
                settings["is_call_notes_enabled"]?.toBooleanStrictOrNull()?.let {
                    vm.isCallNotesEnabled.value = it
                    putBoolean("is_call_notes_enabled", it)
                }
                settings["is_fake_call_simulator_enabled"]?.toBooleanStrictOrNull()?.let {
                    vm.isFakeCallSimulatorEnabled.value = it
                    putBoolean("is_fake_call_simulator_enabled", it)
                }

                val savedPostCallEnabled = settings["is_post_call_actions_enabled"]?.toBooleanStrictOrNull()
                if (savedPostCallEnabled != null) {
                    vm.isPostCallActionsEnabled.value = savedPostCallEnabled
                    putBoolean("is_post_call_actions_enabled", savedPostCallEnabled)
                } else {
                    repository.dao.insertSetting(AppSetting("is_post_call_actions_enabled", vm.isPostCallActionsEnabled.value.toString()))
                }

                val savedDismissDuration = settings["post_call_dismiss_duration_seconds"]?.toIntOrNull()
                if (savedDismissDuration != null) {
                    vm.postCallDismissDurationSeconds.intValue = savedDismissDuration
                    putInt("post_call_dismiss_duration_seconds", savedDismissDuration)
                } else {
                    repository.dao.insertSetting(AppSetting("post_call_dismiss_duration_seconds", vm.postCallDismissDurationSeconds.intValue.toString()))
                }

                settings["flash_alerts_enabled"]?.toBooleanStrictOrNull()?.let {
                    vm.flashAlertsEnabled.value = it
                    putBoolean("flash_alerts_enabled", it)
                }
                settings["is_hide_caller_id_enabled"]?.toBooleanStrictOrNull()?.let {
                    vm.isHideCallerIdEnabled.value = it
                    putBoolean("is_hide_caller_id_enabled", it)
                }
                settings[BlockedNumberContractManager.PREF_BLOCK_UNKNOWN_PRIVATE]?.toBooleanStrictOrNull()?.let {
                    vm.isBlockUnknownPrivateEnabled.value = it
                    putBoolean(BlockedNumberContractManager.PREF_BLOCK_UNKNOWN_PRIVATE, it)
                }
                settings["clir_prefix"]?.let {
                    vm.clirPrefix.value = it
                    putString("clir_prefix", it)
                }
                settings["is_call_log_dashboard_enabled"]?.toBooleanStrictOrNull()?.let {
                    vm.isCallLogDashboardEnabled.value = it
                    putBoolean("is_call_log_dashboard_enabled", it)
                }
                settings["is_call_log_filters_enabled"]?.toBooleanStrictOrNull()?.let {
                    vm.isCallLogFiltersEnabled.value = it
                    putBoolean("is_call_log_filters_enabled", it)
                }
                settings["is_row_swipe_enabled"]?.toBooleanStrictOrNull()?.let {
                    vm.isRowSwipeEnabled.value = it
                    putBoolean("is_row_swipe_enabled", it)
                }
                settings["selected_account_filter"]?.let {
                    vm.selectedAccountFilter.value = it
                    onAccountFilterHydrated(it)
                    putString("selected_account_filter", it)
                }
                settings["default_contact_account_name"]?.let {
                    vm.defaultContactAccountName.value = it
                    putString("default_contact_account_name", it)
                }
                if (!batteryWarningEditedByUser()) {
                    settings[DialerViewModel.PREF_BATTERY_WARNING_MODE]?.let { savedMode ->
                        vm.batteryWarningMode.value = savedMode
                        putString(DialerViewModel.PREF_BATTERY_WARNING_MODE, savedMode)
                    }
                    settings[DialerViewModel.PREF_BATTERY_WARNING_SNOOZE_UNTIL]?.toLongOrNull()?.let { savedSnooze ->
                        vm.batteryWarningSnoozeUntilMs.longValue = savedSnooze
                        putLong(DialerViewModel.PREF_BATTERY_WARNING_SNOOZE_UNTIL, savedSnooze)
                    }
                }
            }
        } catch (_: Exception) {}
    }

    @SuppressLint("MissingPermission", "HardwareIds")
    private suspend fun readCarrierVoicemailNumber(context: Context): String =
        withContext(Dispatchers.IO) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return@withContext ""
            }
            try {
                val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                tm?.voiceMailNumber?.trim().orEmpty()
            } catch (_: SecurityException) {
                ""
            } catch (_: Throwable) {
                ""
            }
        }
}
