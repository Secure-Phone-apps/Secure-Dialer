/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.util

import android.content.Context
import android.content.SharedPreferences
import android.os.UserManager
import java.util.concurrent.ConcurrentHashMap

/**
 * Provides Direct-Boot-safe access to SharedPreferences across locked (Device-Encrypted / DE)
 * and unlocked (Credential-Encrypted / CE) states.
 *
 * - Before first unlock (`!UserManager.isUserUnlocked`): reads/writes Device-Encrypted storage so
 *   call screening, incoming lockscreen presentation, active call policies, alarms, and overlays work
 *   immediately after reboot.
 * - After unlock: reads from CE storage (preserving full backward compatibility with upgraded
 *   installs and existing unit tests) while transparently mirroring every write to both CE and DE
 *   storage so DE always remains up-to-date.
 */
object DirectBootPrefs {

    private val syncedPrefsNames = ConcurrentHashMap.newKeySet<String>()
    private val backgroundMirrorExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "DirectBootPrefs-Sync").apply { isDaemon = true }
    }

    fun isUserUnlocked(context: Context): Boolean {
        return try {
            val um = context.getSystemService(UserManager::class.java)
            um?.isUserUnlocked ?: true
        } catch (_: Throwable) {
            true
        }
    }

    fun getDeviceProtectedContext(context: Context): Context {
        val appCtx = context.applicationContext ?: context
        return try {
            if (appCtx.isDeviceProtectedStorage) {
                appCtx
            } else {
                appCtx.createDeviceProtectedStorageContext() ?: appCtx
            }
        } catch (_: Throwable) {
            appCtx
        }
    }

    fun getPrefs(context: Context, name: String = "dialer_prefs"): SharedPreferences {
        val appCtx = context.applicationContext ?: context
        val deCtx = getDeviceProtectedContext(appCtx)

        if (!isUserUnlocked(appCtx)) {
            return deCtx.getSharedPreferences(name, Context.MODE_PRIVATE)
        }

        val cePrefs = try {
            appCtx.getSharedPreferences(name, Context.MODE_PRIVATE)
        } catch (_: IllegalStateException) {
            // Device reported unlocked transiently or called via DE context during early boot
            return deCtx.getSharedPreferences(name, Context.MODE_PRIVATE)
        } catch (_: SecurityException) {
            return deCtx.getSharedPreferences(name, Context.MODE_PRIVATE)
        }

        val dePrefs = try {
            if (deCtx === appCtx) null else deCtx.getSharedPreferences(name, Context.MODE_PRIVATE)
        } catch (_: Throwable) {
            null
        } ?: return cePrefs

        if (syncedPrefsNames.add(name)) {
            backgroundMirrorExecutor.execute {
                copyMissingOrChangedEntries(source = cePrefs, target = dePrefs)
            }
        }

        return DualSyncSharedPreferences(primary = cePrefs, mirror = dePrefs)
    }

    fun syncAllToDeviceProtectedStorage(context: Context) {
        val appCtx = context.applicationContext ?: context
        if (!isUserUnlocked(appCtx)) return
        val deCtx = getDeviceProtectedContext(appCtx)
        if (deCtx === appCtx) return

        val knownFiles = listOf("dialer_prefs", "secure_dialer_prefs", "secure_dialer_locale")
        for (name in knownFiles) {
            try {
                val cePrefs = appCtx.getSharedPreferences(name, Context.MODE_PRIVATE)
                val dePrefs = deCtx.getSharedPreferences(name, Context.MODE_PRIVATE)
                copyMissingOrChangedEntries(source = cePrefs, target = dePrefs)
                syncedPrefsNames.add(name)
            } catch (_: Throwable) {}
        }
    }

    private fun copyMissingOrChangedEntries(
        source: SharedPreferences,
        target: SharedPreferences
    ) {
        try {
            val allSource = source.all
            if (allSource.isEmpty()) return
            val allTarget = target.all
            var hasChanges = false
            val editor = target.edit()
            for ((key, value) in allSource) {
                if (allTarget[key] != value) {
                    putAny(editor, key, value)
                    hasChanges = true
                }
            }
            if (hasChanges) {
                editor.apply()
            }
        } catch (_: Throwable) {}
    }

    @Suppress("UNCHECKED_CAST")
    private fun putAny(editor: SharedPreferences.Editor, key: String, value: Any?) {
        when (value) {
            is Boolean -> editor.putBoolean(key, value)
            is Int -> editor.putInt(key, value)
            is Long -> editor.putLong(key, value)
            is Float -> editor.putFloat(key, value)
            is String -> editor.putString(key, value)
            is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
            null -> editor.remove(key)
        }
    }

    private class DualSyncSharedPreferences(
        private val primary: SharedPreferences,
        private val mirror: SharedPreferences
    ) : SharedPreferences {

        override fun getAll(): MutableMap<String, *> = primary.all
        override fun getString(key: String?, defValue: String?): String? =
            primary.getString(key, defValue)
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            primary.getStringSet(key, defValues)
        override fun getInt(key: String?, defValue: Int): Int = primary.getInt(key, defValue)
        override fun getLong(key: String?, defValue: Long): Long = primary.getLong(key, defValue)
        override fun getFloat(key: String?, defValue: Float): Float = primary.getFloat(key, defValue)
        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            primary.getBoolean(key, defValue)
        override fun contains(key: String?): Boolean = primary.contains(key)
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) {
            primary.registerOnSharedPreferenceChangeListener(listener)
        }
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) {
            primary.unregisterOnSharedPreferenceChangeListener(listener)
        }

        override fun edit(): SharedPreferences.Editor =
            DualSyncEditor(primary.edit(), mirror.edit())
    }

    private class DualSyncEditor(
        private val primary: SharedPreferences.Editor,
        private val mirror: SharedPreferences.Editor
    ) : SharedPreferences.Editor {

        override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
            primary.putString(key, value)
            mirror.putString(key, value)
        }

        override fun putStringSet(
            key: String?,
            values: MutableSet<String>?
        ): SharedPreferences.Editor = apply {
            primary.putStringSet(key, values)
            mirror.putStringSet(key, values)
        }

        override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
            primary.putInt(key, value)
            mirror.putInt(key, value)
        }

        override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
            primary.putLong(key, value)
            mirror.putLong(key, value)
        }

        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
            primary.putFloat(key, value)
            mirror.putFloat(key, value)
        }

        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
            primary.putBoolean(key, value)
            mirror.putBoolean(key, value)
        }

        override fun remove(key: String?): SharedPreferences.Editor = apply {
            primary.remove(key)
            mirror.remove(key)
        }

        override fun clear(): SharedPreferences.Editor = apply {
            primary.clear()
            mirror.clear()
        }

        override fun commit(): Boolean {
            val ok = primary.commit()
            try {
                mirror.apply()
            } catch (_: Throwable) {}
            return ok
        }

        override fun apply() {
            primary.apply()
            try {
                mirror.apply()
            } catch (_: Throwable) {}
        }
    }
}
