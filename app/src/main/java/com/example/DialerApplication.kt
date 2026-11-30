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
import com.example.data.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DialerApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        com.example.util.DynamicIslandOverlayManager.startCallMonitoring(this)
        // Fast-path coordinated non-blocking native SQLCipher preload and database warm-up
        AppDatabase.warmUpAsync(this)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                val filter = IntentFilter(Intent.ACTION_USER_UNLOCKED)
                registerReceiver(object : BroadcastReceiver() {
                    override fun onReceive(context: Context?, intent: Intent?) {
                        if (intent?.action == Intent.ACTION_USER_UNLOCKED) {
                            AppDatabase.retryOpenOnTransientRecoveryIfUnlocked(this@DialerApplication, force = true)
                            val repo = DialerRepository.getInstance(this@DialerApplication)
                            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                                try {
                                    repo.syncContacts(force = false)
                                    repo.syncCallLogs(force = false)
                                } catch (_: Throwable) {}
                            }
                        }
                    }
                }, filter)
            } catch (_: Throwable) {}
        }
    }
}
