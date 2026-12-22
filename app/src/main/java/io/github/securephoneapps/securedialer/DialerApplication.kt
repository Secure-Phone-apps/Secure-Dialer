/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.app.Application
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.data.DatabaseKeyManager
import io.github.securephoneapps.securedialer.util.DebugLog
import io.github.securephoneapps.securedialer.util.DirectBootPrefs
import io.github.securephoneapps.securedialer.util.ReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

class DialerApplication : Application() {

    companion object {
        val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    override fun onCreate() {
        super.onCreate()
        // Ultra-fast non-blocking cold startup:
        // Resolve the Android Keystore DB key ONCE before fanning out CallLogCache, ContactCache,
        // and AppDatabase warm-up to eliminate 3-way @Synchronized lock contention on startup.
        applicationScope.launch(Dispatchers.IO) {
            if (!AppDatabase.isRobolectricEnvironment() && DirectBootPrefs.isUserUnlocked(this@DialerApplication)) {
                var warmKey: ByteArray? = null
                try {
                    warmKey = DatabaseKeyManager.getDatabaseKey(this@DialerApplication)
                } catch (e: Throwable) {
                    DebugLog.w("DialerApplication", "Keystore key warm-up deferred", e)
                } finally {
                    warmKey?.fill(0)
                }
            }
            launch(Dispatchers.IO) {
                CallLogCache.init(this@DialerApplication)
            }
            launch(Dispatchers.IO) {
                ContactCache.init(this@DialerApplication)
                DirectBootPrefs.syncAllToDeviceProtectedStorage(this@DialerApplication)
            }
            AppDatabase.warmUpAsync(this@DialerApplication)
        }

        io.github.securephoneapps.securedialer.util.DynamicIslandOverlayManager.startCallMonitoring(this)

        if (!DirectBootPrefs.isUserUnlocked(this)) {
            try {
                val unregisteredFlag = AtomicBoolean(false)
                val filter = IntentFilter(Intent.ACTION_USER_UNLOCKED)
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(context: Context?, intent: Intent?) {
                        if (intent?.action == Intent.ACTION_USER_UNLOCKED) {
                            if (unregisteredFlag.compareAndSet(false, true)) {
                                try {
                                    unregisterReceiver(this)
                                } catch (e: Exception) {
                                    DebugLog.w("DialerApplication", "Failed to unregister ACTION_USER_UNLOCKED receiver", e)
                                }
                            }
                            DirectBootPrefs.syncAllToDeviceProtectedStorage(this@DialerApplication)
                            AppDatabase.retryOpenOnTransientRecoveryIfUnlocked(this@DialerApplication, force = true)
                            val repo = DialerRepository.getInstance(this@DialerApplication)
                            applicationScope.launch {
                                try {
                                    repo.syncContacts(force = false)
                                    repo.syncCallLogs(force = false)
                                    ReminderScheduler.rescheduleAllPending(this@DialerApplication)
                                } catch (e: Throwable) {
                                    DebugLog.w("DialerApplication", "Failed post-unlock sync or reminder scheduling", e)
                                }
                            }
                        }
                    }
                }
                ContextCompat.registerReceiver(
                    this,
                    receiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
            } catch (e: Throwable) {
                DebugLog.w("DialerApplication", "Failed registering ACTION_USER_UNLOCKED receiver", e)
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            DatabaseKeyManager.wipeInMemoryKey()
        }
    }
}
