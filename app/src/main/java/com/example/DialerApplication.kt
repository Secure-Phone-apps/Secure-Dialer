/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.data.AppDatabase
import com.example.util.DirectBootPrefs
import com.example.util.ReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DialerApplication : Application() {

    companion object {
        val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    override fun onCreate() {
        super.onCreate()
        DirectBootPrefs.syncAllToDeviceProtectedStorage(this)
        com.example.util.DynamicIslandOverlayManager.startCallMonitoring(this)
        // Fast-path coordinated non-blocking native SQLCipher preload and database warm-up
        AppDatabase.warmUpAsync(this)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                val filter = IntentFilter(Intent.ACTION_USER_UNLOCKED)
                ContextCompat.registerReceiver(
                    this,
                    object : BroadcastReceiver() {
                        override fun onReceive(context: Context?, intent: Intent?) {
                            if (intent?.action == Intent.ACTION_USER_UNLOCKED) {
                                DirectBootPrefs.syncAllToDeviceProtectedStorage(this@DialerApplication)
                                AppDatabase.retryOpenOnTransientRecoveryIfUnlocked(this@DialerApplication, force = true)
                                val repo = DialerRepository.getInstance(this@DialerApplication)
                                applicationScope.launch {
                                    try {
                                        repo.syncContacts(force = false)
                                        repo.syncCallLogs(force = false)
                                        ReminderScheduler.rescheduleAllPending(this@DialerApplication)
                                    } catch (_: Throwable) {}
                                }
                            }
                        }
                    },
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
            } catch (_: Throwable) {}
        }
    }
}
