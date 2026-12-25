/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.viewmodel

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.MutableState
import androidx.core.content.edit
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import io.github.securephoneapps.securedialer.ContactNameFormat
import io.github.securephoneapps.securedialer.DialerRepository
import io.github.securephoneapps.securedialer.addQuickResponse
import io.github.securephoneapps.securedialer.getQuickResponses
import io.github.securephoneapps.securedialer.model.AppSetting
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.CallType
import io.github.securephoneapps.securedialer.saveCallNote
import io.github.securephoneapps.securedialer.util.WhatsAppHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

internal object DialerPreferenceActionHelper {

    fun readCustomSimLabels(prefs: SharedPreferences): Map<Int, String> {
        val result = HashMap<Int, String>()
        val allPrefs = prefs.all
        for ((key, value) in allPrefs) {
            if (key.startsWith("custom_sim_label_") && value is String) {
                val subId = key.removePrefix("custom_sim_label_").toIntOrNull()
                if (subId != null) {
                    result[subId] = value
                }
            }
        }
        return result
    }

    fun loadCustomSimLabels(prefs: SharedPreferences, target: MutableMap<Int, String>) {
        target.putAll(readCustomSimLabels(prefs))
    }

    fun updateSimCustomLabel(
        prefs: SharedPreferences,
        target: MutableMap<Int, String>,
        subscriptionId: Int,
        label: String
    ) {
        val trimmed = label.trim()
        if (trimmed.isEmpty()) {
            target.remove(subscriptionId)
            prefs.edit { remove("custom_sim_label_$subscriptionId") }
        } else {
            target[subscriptionId] = trimmed
            prefs.edit { putString("custom_sim_label_$subscriptionId", trimmed) }
        }
    }

    fun persistBatteryWarningPreference(
        repository: DialerRepository,
        prefs: SharedPreferences,
        scope: CoroutineScope,
        mode: String,
        snoozeUntilMs: Long
    ) {
        prefs.edit {
            putString(DialerViewModel.PREF_BATTERY_WARNING_MODE, mode)
            putLong(DialerViewModel.PREF_BATTERY_WARNING_SNOOZE_UNTIL, snoozeUntilMs)
        }
        scope.launch(DialerSettingsHydrator.settingsDbDispatcher) {
            try {
                DialerSettingsHydrator.settingsDbMutex.withLock {
                    val dao = repository.awaitDao()
                    dao.insertSetting(AppSetting(DialerViewModel.PREF_BATTERY_WARNING_MODE, mode))
                    dao.insertSetting(
                        AppSetting(DialerViewModel.PREF_BATTERY_WARNING_SNOOZE_UNTIL, snoozeUntilMs.toString())
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {}
        }
    }

    fun persistAccountFilter(
        repository: DialerRepository,
        prefs: SharedPreferences,
        scope: CoroutineScope,
        accountName: String
    ) {
        prefs.edit { putString("selected_account_filter", accountName) }
        scope.launch(DialerSettingsHydrator.settingsDbDispatcher) {
            try {
                DialerSettingsHydrator.settingsDbMutex.withLock {
                    repository.awaitDao().insertSetting(AppSetting("selected_account_filter", accountName))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {}
        }
    }

    fun persistDefaultContactAccount(
        repository: DialerRepository,
        prefs: SharedPreferences,
        scope: CoroutineScope,
        accountName: String,
        accountType: String
    ) {
        prefs.edit {
            putString("default_contact_account_name", accountName)
            putString("default_contact_account_type", accountType)
        }
        scope.launch(DialerSettingsHydrator.settingsDbDispatcher) {
            try {
                DialerSettingsHydrator.settingsDbMutex.withLock {
                    val dao = repository.awaitDao()
                    dao.insertSetting(AppSetting("default_contact_account_name", accountName))
                    dao.insertSetting(AppSetting("default_contact_account_type", accountType))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {}
        }
    }

    fun persistContactNameFormat(
        repository: DialerRepository,
        prefs: SharedPreferences,
        scope: CoroutineScope,
        format: ContactNameFormat
    ) {
        prefs.edit { putString("contact_name_format", format.name) }
        scope.launch(DialerSettingsHydrator.settingsDbDispatcher) {
            try {
                DialerSettingsHydrator.settingsDbMutex.withLock {
                    repository.awaitDao().insertSetting(AppSetting("contact_name_format", format.name))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {}
        }
    }

    fun swapTabSlot(
        vm: DialerViewModel,
        settingsCoordinator: DialerSettingsCoordinator,
        slotIndex: Int,
        screen: String
    ) {
        val currentSlots = mutableListOf(vm.tabSlotLeft.value, vm.tabSlotMiddle.value, vm.tabSlotRight.value)
        val previous = currentSlots[slotIndex]
        val existingIndex = currentSlots.indexOf(screen)
        if (existingIndex != -1 && existingIndex != slotIndex) {
            currentSlots[existingIndex] = previous
        }
        currentSlots[slotIndex] = screen

        vm.tabSlotLeft.value = currentSlots[0]
        vm.tabSlotMiddle.value = currentSlots[1]
        vm.tabSlotRight.value = currentSlots[2]

        settingsCoordinator.updateSettingString("tab_slot_left", currentSlots[0])
        settingsCoordinator.updateSettingString("tab_slot_middle", currentSlots[1])
        settingsCoordinator.updateSettingString("tab_slot_right", currentSlots[2])
        vm.selectedTab.intValue = currentSlots.indexOf(vm.defaultStartupTabKey.value).coerceAtLeast(0)
    }

    suspend fun ensureDefaultQuickResponses(repository: DialerRepository) {
        try {
            val currentResponses = repository.getQuickResponses().first()
            if (currentResponses.isEmpty()) {
                listOf(
                    "Can't talk right now. I'll call you later.",
                    "I'm in a meeting. What's up?",
                    "I'm driving. I'll get back to you shortly.",
                    "Sorry, I'm busy. Can I call you back?"
                ).forEach { repository.addQuickResponse(it) }
            }
        } catch (_: Exception) {}
    }

    fun shouldShowBatteryWarning(mode: String, snoozeUntilMs: Long, nowMs: Long): Boolean = when (mode) {
        DialerViewModel.BATTERY_WARNING_DISABLED -> false
        DialerViewModel.BATTERY_WARNING_SNOOZED -> nowMs >= snoozeUntilMs
        else -> true
    }

    fun handleExternalNumber(vm: DialerViewModel, number: String) {
        if (number.isNotBlank()) {
            vm.pendingExternalNumber.value = number
            vm.onDialpadInputChange(number)
            vm.selectTabBySlotKey("DIALPAD")
        }
    }

    fun flushPendingExternalNumber(vm: DialerViewModel) {
        val pending = vm.pendingExternalNumber.value
        if (!pending.isNullOrBlank()) {
            vm.onDialpadInputChange(pending)
            vm.selectTabBySlotKey("DIALPAD")
            vm.pendingExternalNumber.value = null
        }
    }

    fun applyDialpadInputString(
        textFieldState: MutableState<TextFieldValue>,
        dialpadInputState: MutableState<String>,
        newInput: String,
        onFlowUpdate: (String) -> Unit
    ) {
        if (textFieldState.value.text != newInput) {
            textFieldState.value = TextFieldValue(text = newInput, selection = TextRange(newInput.length))
        }
        dialpadInputState.value = newInput
        onFlowUpdate(newInput)
    }

    fun saveLastOutgoingNumber(
        lastDialedState: MutableState<String>,
        prefs: SharedPreferences,
        number: String
    ) {
        if (number.isNotBlank()) {
            lastDialedState.value = number
            prefs.edit { putString("last_dialed_number", number) }
        }
    }

    fun resolveLastOutgoingNumber(lastDialed: String, history: List<CallRecord>): String =
        lastDialed.ifBlank { history.firstOrNull { it.type == CallType.OUTGOING }?.number ?: "" }

    fun logManualCallAndSync(
        repository: DialerRepository,
        scope: CoroutineScope,
        name: String,
        number: String,
        type: CallType,
        durationSeconds: Long,
        simSlot: Int,
        onSynced: () -> Unit
    ) {
        scope.launch {
            repository.insertManualCallRecord(name, number, type, durationSeconds, simSlot)
            onSynced()
        }
    }

    fun updatePreferredWhatsAppPackage(
        context: Context,
        state: MutableState<String>,
        settingsCoordinator: DialerSettingsCoordinator,
        pkgKey: String
    ) {
        WhatsAppHelper.setPreferredPackageKey(context, pkgKey)
        state.value = pkgKey
        settingsCoordinator.updateSettingString("preferred_whatsapp_package", pkgKey)
    }
}
