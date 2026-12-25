/*
 * Copyright (C) 2026 Secure-Phone-apps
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
import io.github.securephoneapps.securedialer.util.StartupTracer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

class DialerApplication : Application() {

    companion object {
        val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    override fun onCreate() {
        val onCreateStartMs = StartupTracer.onAppCreateStart()
        try {
        super.onCreate()
        // Structured cold-start DAG:
        // 1. Load native SQLCipher `.so` and unwrap Android Keystore DB key concurrently on Dispatchers.IO.
        // 2. Once key is cached, fan out CallLogCache.init() and AppDatabase warm-up concurrently.
        // 3. Wait for CallLogCache emission before warming ContactCache and DirectBootPrefs mirroring
        //    so secondary caches never compete for locks, CPU, or disk bandwidth with Frame 1 Recents.
        applicationScope.launch(Dispatchers.IO) {
            val sqlCipherPreload = async {
                AppDatabase.preloadNativeSqlCipher()
            }
            val keyReady = async {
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
            }
            keyReady.await()

            val callLogReady = async {
                CallLogCache.init(this@DialerApplication)
            }
            launch {
                sqlCipherPreload.await()
                AppDatabase.warmUpAsync(this@DialerApplication)
            }

            callLogReady.await()
            ContactCache.init(this@DialerApplication)
            DirectBootPrefs.syncAllToDeviceProtectedStorage(this@DialerApplication)
        }

        val hasActiveCallAtCreate = CallManager.currentCall.value != null ||
            CallManager.calls.value.isNotEmpty() ||
            CallManager.fakeCallOverlayState.value.isActive
        if (hasActiveCallAtCreate) {
            io.github.securephoneapps.securedialer.util.DynamicIslandOverlayManager.startCallMonitoring(this)
        } else {
            applicationScope.launch(Dispatchers.Default) {
                io.github.securephoneapps.securedialer.util.DynamicIslandOverlayManager.startCallMonitoring(
                    this@DialerApplication
                )
            }
        }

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
                            DirectBootPrefs.syncAllToDeviceProtectedStorage(this@DialerApplication, force = true)
                            AppDatabase.retryOpenOnTransientRecoveryIfUnlocked(this@DialerApplication, force = true)
                            val repo = DialerRepository.getInstance(this@DialerApplication)
                            applicationScope.launch {
                                launch {
                                    try {
                                        repo.syncCallLogs(force = false)
                                    } catch (e: Throwable) {
                                        DebugLog.w("DialerApplication", "Failed post-unlock call log sync", e)
                                    }
                                }
                                launch {
                                    try {
                                        repo.syncContacts(force = false)
                                    } catch (e: Throwable) {
                                        DebugLog.w("DialerApplication", "Failed post-unlock contacts sync", e)
                                    }
                                }
                                try {
                                    ReminderScheduler.rescheduleAllPending(this@DialerApplication)
                                } catch (e: Throwable) {
                                    DebugLog.w("DialerApplication", "Failed post-unlock reminder scheduling", e)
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
        } finally {
            StartupTracer.onAppCreateEnd(onCreateStartMs)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            DatabaseKeyManager.wipeInMemoryKey()
        }
    }
}
