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

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.edit
import io.github.securephoneapps.securedialer.model.ScheduledFakeCall
import org.json.JSONArray
import org.json.JSONObject

object FakeCallManager {

    private const val TAG = "FakeCallManager"
    private const val PREFS_FILE = "dialer_prefs"
    private const val PREFS_KEY = "scheduled_fake_calls_json"
    private const val REQUEST_CODES_KEY = "scheduled_fake_call_request_codes_json"
    private const val NEXT_REQUEST_CODE_KEY = "scheduled_fake_call_next_request_code"
    private const val MIN_REQUEST_CODE = 20_000
    private const val NOTIFICATION_BASE_ID = 9999

    fun getScheduledCalls(context: Context): List<ScheduledFakeCall> {
        val prefs = DirectBootPrefs.getPrefs(context, PREFS_FILE)
        val jsonStr = prefs.getString(PREFS_KEY, "[]") ?: "[]"
        val list = mutableListOf<ScheduledFakeCall>()
        try {
            val arr = JSONArray(jsonStr)
            val now = System.currentTimeMillis()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val item = ScheduledFakeCall.fromJson(obj)
                // Filter out calls that are more than 5 minutes in the past
                if (item.triggerTimeMillis > now - 300_000L) {
                    list.add(item)
                }
            }
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed to parse scheduled fake calls", e)
        }
        return list.sortedBy { it.triggerTimeMillis }
    }

    fun saveScheduledCalls(context: Context, calls: List<ScheduledFakeCall>) {
        val prefs = DirectBootPrefs.getPrefs(context, PREFS_FILE)
        val arr = JSONArray()
        calls.forEach { arr.put(it.toJson()) }
        prefs.edit { putString(PREFS_KEY, arr.toString()) }
    }

    fun rescheduleAllPendingCalls(context: Context) {
        val now = System.currentTimeMillis()
        getScheduledCalls(context)
            .filter { it.triggerTimeMillis > now }
            .forEach { scheduleCall(context, it) }
    }

    fun scheduleCall(context: Context, call: ScheduledFakeCall) {
        val requestCode = synchronized(this) {
            val currentList = getScheduledCalls(context).toMutableList()
            currentList.removeAll { it.id == call.id }
            currentList.add(call)
            saveScheduledCalls(context, currentList)
            getOrCreateRequestCodeLocked(context, call.id)
        }

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = buildAlarmIntent(context, call)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val canScheduleExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }

        try {
            if (canScheduleExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, call.triggerTimeMillis, pendingIntent)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, call.triggerTimeMillis, pendingIntent)
            }
        } catch (se: SecurityException) {
            DebugLog.w(TAG, "Exact fake call alarm denied, falling back to setAndAllowWhileIdle", se)
            try {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, call.triggerTimeMillis, pendingIntent)
            } catch (fallbackEx: Exception) {
                DebugLog.w(TAG, "Fallback setAndAllowWhileIdle failed", fallbackEx)
            }
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed to schedule fake call alarm", e)
        }
    }

    fun cancelCall(context: Context, callId: String) {
        val requestCodeToCancel = synchronized(this) {
            val currentList = getScheduledCalls(context).toMutableList()
            currentList.removeAll { it.id == callId }
            saveScheduledCalls(context, currentList)
            removeRequestCodeLocked(context, callId) ?: legacyRequestCode(callId)
        }

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        cancelPendingAlarm(context, alarmManager, requestCodeToCancel)
    }

    fun cancelAll(context: Context) {
        val requestCodesToCancel = LinkedHashSet<Int>()
        synchronized(this) {
            val currentList = getScheduledCalls(context)
            val storedMap = loadRequestCodeMapLocked(context)
            val keys = storedMap.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val storedCode = storedMap.optInt(key, -1)
                if (storedCode > 0) requestCodesToCancel.add(storedCode)
            }
            currentList.forEach { call ->
                requestCodesToCancel.add(legacyRequestCode(call.id))
            }
            for (i in 0..15) {
                requestCodesToCancel.add(NOTIFICATION_BASE_ID + i)
            }
            clearRequestCodeMapLocked(context)
            saveScheduledCalls(context, emptyList())
        }

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        for (code in requestCodesToCancel) {
            cancelPendingAlarm(context, alarmManager, code)
        }
    }

    fun onCallTriggered(context: Context, callId: String?) {
        if (callId.isNullOrEmpty()) return
        synchronized(this) {
            val currentList = getScheduledCalls(context).toMutableList()
            currentList.removeAll { it.id == callId }
            saveScheduledCalls(context, currentList)
            removeRequestCodeLocked(context, callId)
        }
    }

    private fun buildAlarmIntent(context: Context, call: ScheduledFakeCall? = null): Intent {
        return Intent(context, FakeCallReceiver::class.java).apply {
            setPackage(context.packageName)
            if (call != null) {
                putExtra("call_id", call.id)
                putExtra("caller_name", call.name)
                putExtra("caller_number", call.number)
                putExtra("audio_uri", call.audioUri)
                putExtra("audio_voice_type", call.audioVoiceType)
            }
        }
    }

    private fun cancelPendingAlarm(context: Context, alarmManager: AlarmManager, requestCode: Int) {
        val intent = buildAlarmIntent(context)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE
        )
        if (pendingIntent != null) {
            try {
                alarmManager.cancel(pendingIntent)
                pendingIntent.cancel()
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed to cancel pending fake call alarm", e)
            }
        }
    }

    private fun legacyRequestCode(callId: String): Int = callId.hashCode() and 0x7FFFFFFF

    private fun loadRequestCodeMapLocked(context: Context): JSONObject {
        val prefs = DirectBootPrefs.getPrefs(context, PREFS_FILE)
        val raw = prefs.getString(REQUEST_CODES_KEY, "{}") ?: "{}"
        return try {
            JSONObject(raw)
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed to parse stored fake call request codes", e)
            JSONObject()
        }
    }

    private fun getOrCreateRequestCodeLocked(context: Context, callId: String): Int {
        val prefs = DirectBootPrefs.getPrefs(context, PREFS_FILE)
        val map = loadRequestCodeMapLocked(context)
        val existing = map.optInt(callId, -1)
        if (existing >= MIN_REQUEST_CODE) {
            return existing
        }

        val inUse = HashSet<Int>()
        val keys = map.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = map.optInt(key, -1)
            if (value > 0) inUse.add(value)
        }

        var candidate = prefs.getInt(NEXT_REQUEST_CODE_KEY, MIN_REQUEST_CODE).coerceAtLeast(MIN_REQUEST_CODE)
        while (candidate in inUse || candidate in NOTIFICATION_BASE_ID..(NOTIFICATION_BASE_ID + 15)) {
            candidate = if (candidate >= Int.MAX_VALUE - 1) MIN_REQUEST_CODE else candidate + 1
        }
        val nextSeed = if (candidate >= Int.MAX_VALUE - 1) MIN_REQUEST_CODE else candidate + 1

        map.put(callId, candidate)
        prefs.edit {
            putString(REQUEST_CODES_KEY, map.toString())
            putInt(NEXT_REQUEST_CODE_KEY, nextSeed)
        }
        return candidate
    }

    private fun removeRequestCodeLocked(context: Context, callId: String): Int? {
        val prefs = DirectBootPrefs.getPrefs(context, PREFS_FILE)
        val map = loadRequestCodeMapLocked(context)
        if (!map.has(callId)) return null
        val removedCode = map.optInt(callId, -1).takeIf { it > 0 }
        map.remove(callId)
        prefs.edit { putString(REQUEST_CODES_KEY, map.toString()) }
        return removedCode
    }

    private fun clearRequestCodeMapLocked(context: Context) {
        val prefs = DirectBootPrefs.getPrefs(context, PREFS_FILE)
        prefs.edit { remove(REQUEST_CODES_KEY) }
    }
}
