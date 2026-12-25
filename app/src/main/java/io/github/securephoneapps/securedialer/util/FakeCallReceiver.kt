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

import android.Manifest
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.github.securephoneapps.securedialer.MainActivity
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.ScheduledFakeCall

class FakeCallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        val rawAppCtx = context.applicationContext ?: context
        val appContext = LocaleHelper.applyLocale(rawAppCtx)
        val prefs = DirectBootPrefs.getPrefs(appContext, "dialer_prefs")
        if (!prefs.getBoolean("is_fake_call_simulator_enabled", true)) return

        val callId = intent.getStringExtra("call_id")
        val name = intent.getStringExtra("caller_name") ?: appContext.getString(R.string.unknown)
        val number = intent.getStringExtra("caller_number") ?: appContext.getString(R.string.unknown)
        val audioUri = intent.getStringExtra("audio_uri")
        val audioVoiceType = intent.getStringExtra("audio_voice_type") ?: "NONE"

        // Mark triggered in manager so pending list updates accurately
        FakeCallManager.onCallTriggered(appContext, callId)

        try {
            val mainIntent = Intent(appContext, MainActivity::class.java).apply {
                action = "io.github.securephoneapps.securedialer.TRIGGER_FAKE_CALL"
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("TRIGGER_FAKE_CALL", true)
                putExtra("FAKE_CALLER_NAME", name)
                putExtra("FAKE_CALLER_NUMBER", number)
                putExtra("FAKE_CALL_AUDIO_URI", audioUri)
                putExtra("FAKE_CALL_VOICE_TYPE", audioVoiceType)
            }

            val fullScreenPendingIntent = PendingIntent.getActivity(
                appContext,
                NOTIFICATION_ID,
                mainIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channelId = "incoming_calls_channel"

            // Delete obsolete legacy channel name to eradicate any traces of "Fake Call Simulation"
            try {
                nm.deleteNotificationChannel("fake_call_simulation_channel")
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed to delete legacy incoming notification channel", e)
            }

            val channel = NotificationChannel(
                channelId,
                appContext.getString(R.string.notif_channel_incoming_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = appContext.getString(R.string.notif_channel_incoming_fake_desc)
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .build()
                )
            }
            nm.createNotificationChannel(channel)

            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val km = appContext.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            val isScreenInteractive = pm?.isInteractive ?: false
            val isKeyguardLocked = km?.isKeyguardLocked ?: false
            val decision = LockScreenCallPolicy.resolveIncomingCallPresentation(
                context = appContext,
                isScreenInteractive = isScreenInteractive,
                isKeyguardLocked = isKeyguardLocked
            )

            val shadeChannelId = "${channelId}_shade_v2"
            val channelToUse = if (decision.useSilentShadeNotification) {
                shadeChannelId
            } else {
                channelId
            }

            if (decision.useSilentShadeNotification) {
                try {
                    nm.deleteNotificationChannel("${channelId}_shade")
                } catch (e: Exception) {
                    DebugLog.w(TAG, "Failed to delete legacy shade notification channel", e)
                }
                // Android 10-16 silently drops fullScreenIntent on channels below IMPORTANCE_HIGH.
                val shadeChannel = NotificationChannel(
                    shadeChannelId,
                    appContext.getString(R.string.notif_channel_incoming_shade_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = appContext.getString(R.string.notif_channel_incoming_shade_desc)
                    enableVibration(true)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setBypassDnd(true)
                    setSound(
                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                        AudioAttributes.Builder()
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                            .build()
                    )
                }
                nm.createNotificationChannel(shadeChannel)
            }

            val canUseFsi = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
                CallScreenPermissionHelper.canUseFullScreenIntent(appContext)
            val attachFsi = decision.attachFullScreenIntent && canUseFsi

            // Authentic incoming call appearance: zero "fake" branding on lockscreen or status bar
            val notification = NotificationCompat.Builder(appContext, channelToUse)
                .setSmallIcon(android.R.drawable.sym_action_call)
                .setContentTitle(name)
                .setContentText(appContext.getString(R.string.notif_incoming_call_number, number))
                .setPriority(
                    if (attachFsi || !decision.useSilentShadeNotification) {
                        NotificationCompat.PRIORITY_MAX
                    } else {
                        NotificationCompat.PRIORITY_DEFAULT
                    }
                )
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(fullScreenPendingIntent)
                .setAutoCancel(true)
                .also {
                    if (attachFsi) {
                        it.setFullScreenIntent(fullScreenPendingIntent, true)
                    } else {
                        it.setFullScreenIntent(null, false)
                    }
                }
                .build()

            val canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (canNotify) {
                try {
                    nm.cancel(NOTIFICATION_ID)
                } catch (e: Exception) {
                    DebugLog.w(TAG, "Failed to cancel previous incoming notification", e)
                }
                nm.notify(NOTIFICATION_ID, notification)
            }
            if (decision.launchFullScreenUi && (!canNotify || !attachFsi)) {
                try {
                    appContext.startActivity(mainIntent)
                } catch (e: Exception) {
                    DebugLog.w(TAG, "Failed to launch full-screen incoming call activity", e)
                }
            }
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed to dispatch incoming call notification", e)
        }
    }

    companion object {
        private const val TAG = "FakeCallReceiver"
        const val NOTIFICATION_ID = 9999

        fun scheduleFakeCall(
            context: Context,
            name: String,
            number: String,
            delaySeconds: Int,
            repeatCount: Int = 1,
            repeatIntervalSeconds: Int = 0,
            audioUri: String? = null,
            audioVoiceType: String = "NONE"
        ) {
            val safeRepeatCount = repeatCount.coerceIn(1, 16)
            val baseTriggerTime = System.currentTimeMillis() + (delaySeconds * 1000L)

            for (i in 0 until safeRepeatCount) {
                val triggerTime = baseTriggerTime + (i * repeatIntervalSeconds * 1000L)
                val call = ScheduledFakeCall(
                    name = name,
                    number = number,
                    triggerTimeMillis = triggerTime,
                    audioUri = audioUri,
                    audioVoiceType = audioVoiceType
                )
                FakeCallManager.scheduleCall(context, call)
            }
        }

        fun cancelFakeCall(context: Context) {
            FakeCallManager.cancelAll(context)
        }
    }
}