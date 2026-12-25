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
import io.github.securephoneapps.securedialer.data.AppDatabase
import kotlinx.coroutines.CancellationException

object ReminderScheduler {
    private const val TAG = "ReminderScheduler"

    fun schedule(
        context: Context,
        reminderId: Int,
        triggerTimeMillis: Long,
        number: String = "",
        name: String = ""
    ) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        if (triggerTimeMillis <= System.currentTimeMillis()) return

        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            setPackage(context.packageName)
            putExtra("reminder_id", reminderId)
            if (number.isNotBlank()) putExtra("reminder_number", number)
            if (name.isNotBlank()) putExtra("reminder_name", name)
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            reminderId,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        try {
            val canScheduleExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alarmManager.canScheduleExactAlarms()
            } else {
                true
            }

            if (canScheduleExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTimeMillis, pendingIntent)
            } else {
                // Fires reliably during Doze mode without needing exact alarm permission
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTimeMillis, pendingIntent)
            }
        } catch (e: SecurityException) {
            DebugLog.w(TAG, "Exact alarm permission revoked; falling back to inexact alarm", e)
            // Safe fallback if revoked mid-execution
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTimeMillis, pendingIntent)
        }
    }

    fun cancel(context: Context, reminderId: Int) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            setPackage(context.packageName)
            putExtra("reminder_id", reminderId)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            reminderId,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE
        )
        if (pendingIntent != null) {
            try {
                alarmManager.cancel(pendingIntent)
                pendingIntent.cancel()
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed cancelling scheduled reminder alarm", e)
            }
        }
    }

    suspend fun rescheduleAllPending(context: Context) {
        if (!DirectBootPrefs.isUserUnlocked(context)) return
        val now = System.currentTimeMillis()
        try {
            val reminders = AppDatabase.getDatabase(context).dialerDao().getAllRemindersList()
            for (reminder in reminders) {
                if (!reminder.isCompleted && reminder.reminderTime > now) {
                    schedule(context, reminder.id, reminder.reminderTime, reminder.number, reminder.name)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            DebugLog.w(TAG, "Failed rescheduling pending reminders", t)
        }
    }
}