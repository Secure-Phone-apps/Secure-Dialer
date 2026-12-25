/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.securephoneapps.securedialer.DialerApplication
import io.github.securephoneapps.securedialer.data.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Re-registers pending [AlarmManager] triggers for scheduled fake calls and callback reminders
 * across device reboots (both locked Direct Boot and post-unlock) and package updates.
 */
class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        val ctx = context?.applicationContext ?: return
        val action = intent?.action ?: return
        if (action !in SUPPORTED_ACTIONS) return

        val pendingResult = goAsync()
        DialerApplication.applicationScope.launch(Dispatchers.IO) {
            try {
                // Fake call alarms live in DE storage and can be restored even during LOCKED_BOOT_COMPLETED
                FakeCallManager.rescheduleAllPendingCalls(ctx)

                // Callback reminders live inside encrypted SQLCipher Room DB, requiring user unlock
                if (DirectBootPrefs.isUserUnlocked(ctx)) {
                    AppDatabase.retryOpenOnTransientRecoveryIfUnlocked(ctx, force = true)
                    ReminderScheduler.rescheduleAllPending(ctx)
                }
            } catch (_: Throwable) {
            } finally {
                try {
                    pendingResult.finish()
                } catch (_: Throwable) {}
            }
        }
    }

    companion object {
        private val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON"
        )
    }
}
