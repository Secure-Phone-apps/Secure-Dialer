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
import io.github.securephoneapps.securedialer.util.RingtoneResolver
import io.github.securephoneapps.securedialer.util.WhatsAppHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object DialerSettingsHydrator {

    suspend fun hydrateFromRoom(
        vm: DialerViewModel,
        repository: DialerRepository,
        prefs: SharedPreferences,
        batteryWarningEditedByUser: () -> Boolean,
        themeEditedByUser: () -> Boolean = { false },
        onContactNameFormatHydrated: (ContactNameFormat) -> Unit,
        onAccountFilterHydrated: (String) -> Unit
    ) {
        try {
            val (settings, existingPrefs) = withContext(Dispatchers.IO) {
                val loadedSettings = repository.awaitDao().getAllSettingsList().associate { it.key to it.value }
                val loadedPrefs = prefs.all
                loadedSettings to loadedPrefs
            }
            val pendingStrings = ArrayList<Pair<String, String>>()
            val pendingBooleans = ArrayList<Pair<String, Boolean>>()
            val pendingInts = ArrayList<Pair<String, Int>>()
            val pendingLongs = ArrayList<Pair<String, Long>>()

            fun stageString(key: String, value: String) {
                if ((existingPrefs[key] as? String) != value) {
                    pendingStrings.add(key to value)
                }
            }

            fun stageBoolean(key: String, value: Boolean) {
                if ((existingPrefs[key] as? Boolean) != value) {
                    pendingBooleans.add(key to value)
                }
            }

            fun stageInt(key: String, value: Int) {
                if ((existingPrefs[key] as? Int) != value) {
                    pendingInts.add(key to value)
                }
            }

            fun stageLong(key: String, value: Long) {
                if ((existingPrefs[key] as? Long) != value) {
                    pendingLongs.add(key to value)
                }
            }

            val savedSim = settings["preferred_sim"]?.takeIf { it.isNotBlank() } ?: "Ask"
            vm.preferredSim.value = savedSim
            stageString("preferred_sim", savedSim)

            val savedVoicemail = settings["voicemail_number"].orEmpty()
            vm.voicemailNumber.value = if (savedVoicemail.isNotBlank()) {
                savedVoicemail
            } else {
                readCarrierVoicemailNumber(repository.context)
            }

            if (!themeEditedByUser()) {
                val savedThemeMode = settings["theme_mode"]?.let { io.github.securephoneapps.securedialer.model.ThemeMode.fromString(it) }
                if (savedThemeMode != null) {
                    vm.themeMode.value = savedThemeMode
                    stageString("theme_mode", savedThemeMode.name)
                } else {
                    settings["is_dark_theme"]?.toBooleanStrictOrNull()?.let { legacyDark ->
                        val inferredMode = if (legacyDark) io.github.securephoneapps.securedialer.model.ThemeMode.DARK else io.github.securephoneapps.securedialer.model.ThemeMode.LIGHT
                        vm.themeMode.value = inferredMode
                        stageString("theme_mode", inferredMode.name)
                    }
                }

                if (savedThemeMode != null || settings.containsKey("is_dark_theme")) {
                    val effectiveDark = when (vm.themeMode.value) {
                        io.github.securephoneapps.securedialer.model.ThemeMode.DARK -> true
                        io.github.securephoneapps.securedialer.model.ThemeMode.LIGHT -> false
                        io.github.securephoneapps.securedialer.model.ThemeMode.SYSTEM -> {
                            val uiMode = repository.context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
                            uiMode == android.content.res.Configuration.UI_MODE_NIGHT_YES
                        }
                    }
                    vm.isDarkTheme.value = effectiveDark
                    stageBoolean("is_dark_theme", effectiveDark)
                }
                settings["is_amoled_mode"]?.toBooleanStrictOrNull()?.let {
                    vm.isAmoledMode.value = it
                    stageBoolean("is_amoled_mode", it)
                }
            }
            settings["custom_color_hex"]?.takeIf { it.isNotBlank() }?.let {
                vm.customColorHex.value = it
                stageString("custom_color_hex", it)
            }
            settings["is_m3_expressive"]?.toBooleanStrictOrNull()?.let {
                vm.isM3Expressive.value = it
                stageBoolean("is_m3_expressive", it)
            }
            settings["avatar_shape_type"]?.takeIf { it.isNotBlank() }?.let {
                vm.avatarShapeType.value = it
                stageString("avatar_shape_type", it)
            }
            settings["theme_color"]?.takeIf { it.isNotBlank() }?.let {
                vm.themeColor.value = it
                stageString("theme_color", it)
            }
            settings["use_dynamic_color"]?.toBooleanStrictOrNull()?.let {
                vm.useDynamicColor.value = it
                stageBoolean("use_dynamic_color", it)
            }
            settings["tab_slot_left"]?.takeIf { it.isNotBlank() }?.let {
                vm.tabSlotLeft.value = it
                stageString("tab_slot_left", it)
            }
            settings["tab_slot_middle"]?.takeIf { it.isNotBlank() }?.let {
                vm.tabSlotMiddle.value = it
                stageString("tab_slot_middle", it)
            }
            settings["tab_slot_right"]?.takeIf { it.isNotBlank() }?.let {
                vm.tabSlotRight.value = it
                stageString("tab_slot_right", it)
            }
            settings["default_startup_tab_key"]?.takeIf { it.isNotBlank() }?.let { key ->
                vm.defaultStartupTabKey.value = key
                stageString("default_startup_tab_key", key)
                val slots = listOf(vm.tabSlotLeft.value, vm.tabSlotMiddle.value, vm.tabSlotRight.value)
                vm.selectedTab.intValue = slots.indexOf(key).coerceAtLeast(0)
            }
            settings["contact_name_format"]?.let { saved ->
                runCatching { ContactNameFormat.valueOf(saved) }.getOrNull()?.let { format ->
                    vm.contactNameFormat.value = format
                    onContactNameFormatHydrated(format)
                    stageString("contact_name_format", format.name)
                }
            }
            settings["dashboard_mode"]?.takeIf { it.isNotBlank() }?.let {
                vm.dashboardMode.value = it
                stageString("dashboard_mode", it)
            }
            settings["preferred_whatsapp_package"]?.takeIf { it.isNotBlank() }?.let { pkgKey ->
                vm.preferredWhatsAppPackage.value = pkgKey
                WhatsAppHelper.setPreferredPackageKey(repository.context, pkgKey)
                stageString("preferred_whatsapp_package", pkgKey)
            }
            settings["dialpad_tones_enabled"]?.toBooleanStrictOrNull()?.let {
                vm.dialpadTonesEnabled.value = it
                stageBoolean("dialpad_tones_enabled", it)
            }
            settings["vibrate_on_click_enabled"]?.toBooleanStrictOrNull()?.let {
                vm.vibrateOnClickEnabled.value = it
                stageBoolean("vibrate_on_click_enabled", it)
                RichHapticEngine.setHapticsEnabled(it)
            } ?: run {
                RichHapticEngine.setHapticsEnabled(vm.vibrateOnClickEnabled.value)
            }
            settings["flip_to_silence_enabled"]?.toBooleanStrictOrNull()?.let {
                vm.flipToSilenceEnabled.value = it
                stageBoolean("flip_to_silence_enabled", it)
            }
            settings[RingtoneResolver.PREF_SIM1_RINGTONE_URI]?.let {
                vm.sim1RingtoneUri.value = it
                stageString(RingtoneResolver.PREF_SIM1_RINGTONE_URI, it)
            }
            settings[RingtoneResolver.PREF_SIM2_RINGTONE_URI]?.let {
                vm.sim2RingtoneUri.value = it
                stageString(RingtoneResolver.PREF_SIM2_RINGTONE_URI, it)
            }
            settings[RingtoneResolver.PREF_SIM1_RINGTONE_TITLE]?.let {
                vm.sim1RingtoneTitle.value = it
                stageString(RingtoneResolver.PREF_SIM1_RINGTONE_TITLE, it)
            }
            settings[RingtoneResolver.PREF_SIM2_RINGTONE_TITLE]?.let {
                vm.sim2RingtoneTitle.value = it
                stageString(RingtoneResolver.PREF_SIM2_RINGTONE_TITLE, it)
            }
            settings["call_waiting_enabled"]?.toBooleanStrictOrNull()?.let {
                vm.callWaitingEnabled.value = it
                stageBoolean("call_waiting_enabled", it)
            }
            settings["is_dynamic_island_enabled"]?.toBooleanStrictOrNull()?.let {
                vm.isDynamicIslandEnabled.value = it
                stageBoolean("is_dynamic_island_enabled", it)
            }
            settings["is_dynamic_island_speaker_only"]?.toBooleanStrictOrNull()?.let {
                vm.isDynamicIslandSpeakerOnly.value = it
                stageBoolean("is_dynamic_island_speaker_only", it)
            }
            settings["is_biometric_lock_enabled"]?.toBooleanStrictOrNull()?.let {
                vm.isBiometricLockEnabled.value = it
                stageBoolean("is_biometric_lock_enabled", it)
            }
            settings[LockScreenCallPolicy.PREF_REQUIRE_UNLOCK_TO_ANSWER]?.toBooleanStrictOrNull()?.let {
                vm.isRequireUnlockToAnswerEnabled.value = it
                stageBoolean(LockScreenCallPolicy.PREF_REQUIRE_UNLOCK_TO_ANSWER, it)
            }
            settings[LockScreenCallPolicy.PREF_INCOMING_DISPLAY_SCREEN_ON]?.let { saved ->
                val normalized = IncomingCallDisplayMode.fromScreenOnKey(saved).key
                vm.incomingCallScreenOnMode.value = normalized
                stageString(LockScreenCallPolicy.PREF_INCOMING_DISPLAY_SCREEN_ON, normalized)
            }
            settings[LockScreenCallPolicy.PREF_INCOMING_DISPLAY_SCREEN_OFF]?.let { saved ->
                val normalized = IncomingCallDisplayMode.fromScreenOffKey(saved).key
                vm.incomingCallScreenOffMode.value = normalized
                stageString(LockScreenCallPolicy.PREF_INCOMING_DISPLAY_SCREEN_OFF, normalized)
            }
            settings["is_pocket_protection_enabled"]?.toBooleanStrictOrNull()?.let {
                vm.isPocketProtectionEnabled.value = it
                stageBoolean("is_pocket_protection_enabled", it)
            }
            settings["is_callback_reminders_enabled"]?.toBooleanStrictOrNull()?.let {
                vm.isCallbackRemindersEnabled.value = it
                stageBoolean("is_callback_reminders_enabled", it)
            }
            settings["is_call_notes_enabled"]?.toBooleanStrictOrNull()?.let {
                vm.isCallNotesEnabled.value = it
                stageBoolean("is_call_notes_enabled", it)
            }
            settings["is_fake_call_simulator_enabled"]?.toBooleanStrictOrNull()?.let {
                vm.isFakeCallSimulatorEnabled.value = it
                stageBoolean("is_fake_call_simulator_enabled", it)
            }

            val savedPostCallEnabled = settings["is_post_call_actions_enabled"]?.toBooleanStrictOrNull()
            if (savedPostCallEnabled != null) {
                vm.isPostCallActionsEnabled.value = savedPostCallEnabled
                stageBoolean("is_post_call_actions_enabled", savedPostCallEnabled)
            } else {
                withContext(Dispatchers.IO) {
                    repository.awaitDao().insertSetting(AppSetting("is_post_call_actions_enabled", vm.isPostCallActionsEnabled.value.toString()))
                }
            }

            val savedDismissDuration = settings["post_call_dismiss_duration_seconds"]?.toIntOrNull()
            if (savedDismissDuration != null) {
                vm.postCallDismissDurationSeconds.intValue = savedDismissDuration
                stageInt("post_call_dismiss_duration_seconds", savedDismissDuration)
            } else {
                withContext(Dispatchers.IO) {
                    repository.awaitDao().insertSetting(AppSetting("post_call_dismiss_duration_seconds", vm.postCallDismissDurationSeconds.intValue.toString()))
                }
            }

            settings["flash_alerts_enabled"]?.toBooleanStrictOrNull()?.let {
                vm.flashAlertsEnabled.value = it
                stageBoolean("flash_alerts_enabled", it)
            }
            settings["is_hide_caller_id_enabled"]?.toBooleanStrictOrNull()?.let {
                vm.isHideCallerIdEnabled.value = it
                stageBoolean("is_hide_caller_id_enabled", it)
            }
            settings[BlockedNumberContractManager.PREF_BLOCK_UNKNOWN_PRIVATE]?.toBooleanStrictOrNull()?.let {
                vm.isBlockUnknownPrivateEnabled.value = it
                stageBoolean(BlockedNumberContractManager.PREF_BLOCK_UNKNOWN_PRIVATE, it)
            }
            settings["clir_prefix"]?.let {
                vm.clirPrefix.value = it
                stageString("clir_prefix", it)
            }
            settings["is_call_log_dashboard_enabled"]?.toBooleanStrictOrNull()?.let {
                vm.isCallLogDashboardEnabled.value = it
                stageBoolean("is_call_log_dashboard_enabled", it)
            }
            settings["is_call_log_filters_enabled"]?.toBooleanStrictOrNull()?.let {
                vm.isCallLogFiltersEnabled.value = it
                stageBoolean("is_call_log_filters_enabled", it)
            }
            settings["is_row_swipe_enabled"]?.toBooleanStrictOrNull()?.let {
                vm.isRowSwipeEnabled.value = it
                stageBoolean("is_row_swipe_enabled", it)
            }
            settings["selected_account_filter"]?.let {
                vm.selectedAccountFilter.value = it
                onAccountFilterHydrated(it)
                stageString("selected_account_filter", it)
            }
            settings["default_contact_account_name"]?.let {
                vm.defaultContactAccountName.value = it
                stageString("default_contact_account_name", it)
            }
            if (!batteryWarningEditedByUser()) {
                settings[DialerViewModel.PREF_BATTERY_WARNING_MODE]?.let { savedMode ->
                    vm.batteryWarningMode.value = savedMode
                    stageString(DialerViewModel.PREF_BATTERY_WARNING_MODE, savedMode)
                }
                settings[DialerViewModel.PREF_BATTERY_WARNING_SNOOZE_UNTIL]?.toLongOrNull()?.let { savedSnooze ->
                    vm.batteryWarningSnoozeUntilMs.longValue = savedSnooze
                    stageLong(DialerViewModel.PREF_BATTERY_WARNING_SNOOZE_UNTIL, savedSnooze)
                }
            }

            if (pendingStrings.isNotEmpty() || pendingBooleans.isNotEmpty() || pendingInts.isNotEmpty() || pendingLongs.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    prefs.edit {
                        for ((k, v) in pendingStrings) putString(k, v)
                        for ((k, v) in pendingBooleans) putBoolean(k, v)
                        for ((k, v) in pendingInts) putInt(k, v)
                        for ((k, v) in pendingLongs) putLong(k, v)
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
