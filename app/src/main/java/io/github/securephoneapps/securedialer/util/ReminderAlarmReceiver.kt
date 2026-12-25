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

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import io.github.securephoneapps.securedialer.MainActivity
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.data.AppDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class ReminderAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        val rawAppCtx = context.applicationContext ?: context
        val appContext = LocaleHelper.applyLocale(rawAppCtx)

        val prefs = DirectBootPrefs.getPrefs(appContext)
        if (!prefs.getBoolean("is_callback_reminders_enabled", true)) return

        val reminderId = intent.getIntExtra("reminder_id", -1)
        if (reminderId == -1) return

        val pendingResult: PendingResult? = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // ANR GUARD: Ensure DB operations never exceed the OS BroadcastReceiver execution budget
                val completed = withTimeoutOrNull(8000L) {
                    val unlocked = DirectBootPrefs.isUserUnlocked(appContext)
                    var targetNumber = intent.getStringExtra("reminder_number").orEmpty()
                    var targetName = intent.getStringExtra("reminder_name").orEmpty()

                    if (unlocked) {
                        val db = AppDatabase.getDatabase(appContext)
                        val reminder = db.dialerDao().getAllRemindersList().find { it.id == reminderId }
                        if (reminder != null) {
                            targetNumber = reminder.number
                            targetName = reminder.name
                            // Mark reminder as completed
                            db.dialerDao().updateReminder(reminder.copy(isCompleted = true))
                        } else if (targetNumber.isBlank()) {
                            return@withTimeoutOrNull
                        }
                    } else if (targetNumber.isBlank()) {
                        return@withTimeoutOrNull
                    }

                    val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                        ?: return@withTimeoutOrNull
                    val channelId = "call_reminders_channel"
                    nm.createNotificationChannel(
                        NotificationChannel(
                            channelId,
                            appContext.getString(R.string.callback_reminders_title),
                            NotificationManager.IMPORTANCE_HIGH
                        ).apply {
                            description = appContext.getString(R.string.notif_channel_reminders_desc)
                            enableVibration(true)
                        }
                    )

                    // Intent to open Main Dialer Screen
                    val mainPendingIntent = PendingIntent.getActivity(
                        appContext,
                        reminderId,
                        Intent(appContext, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        },
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )

                    // FIXED: Use ACTION_DIAL to eliminate ActivityNotFoundException crashes
                    val callPendingIntent = PendingIntent.getActivity(
                        appContext,
                        reminderId + 100000,
                        Intent(Intent.ACTION_DIAL).apply {
                            data = Uri.fromParts("tel", targetNumber, null)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        },
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )

                    val targetLabel = if (targetName.isNotBlank()) "$targetName ($targetNumber)" else targetNumber
                    val notification = NotificationCompat.Builder(appContext, channelId)
                        .setSmallIcon(android.R.drawable.sym_action_chat)
                        .setContentTitle(appContext.getString(R.string.callback_reminders_title))
                        .setContentText(appContext.getString(R.string.remind_call_back_prompt, targetLabel))
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setCategory(NotificationCompat.CATEGORY_REMINDER)
                        .setContentIntent(mainPendingIntent)
                        .setAutoCancel(true)
                        .addAction(
                            android.R.drawable.sym_action_call,
                            appContext.getString(R.string.btn_call_back),
                            callPendingIntent
                        )
                        .build()

                    nm.notify(reminderId, notification)
                }
                if (completed == null) {
                    DebugLog.w(TAG, "Reminder alarm handling timed out")
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed handling reminder alarm broadcast", e)
            } finally {
                try {
                    pendingResult?.finish()
                } catch (e: Exception) {
                    DebugLog.w(TAG, "Failed finishing reminder alarm PendingResult", e)
                }
            }
        }
    }

    companion object {
        private const val TAG = "ReminderAlarmReceiver"
    }
}