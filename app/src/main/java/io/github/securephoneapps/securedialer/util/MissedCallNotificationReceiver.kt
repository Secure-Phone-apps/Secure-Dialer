/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.util

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.CallLog
import android.provider.ContactsContract
import android.telecom.TelecomManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import io.github.securephoneapps.securedialer.DialerApplication
import io.github.securephoneapps.securedialer.MainActivity
import io.github.securephoneapps.securedialer.MyInCallService
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.isUnknownCallLogNumber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Handles Android Telecom's ACTION_SHOW_MISSED_CALLS_NOTIFICATION delegation broadcast
 * when Secure Dialer is the default phone app, and manages clearing missed-call state.
 *
 * Uses [CallLog.Calls] as the single source of truth so stale, corrupted, or boot-time
 * phantom broadcasts (e.g., Xiaomi HyperOS / Android 16-17) never surface fake missed calls.
 */
class MissedCallNotificationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION) return

        val broadcastCount = intent.getIntExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 0)

        val rawAppCtx = context.applicationContext ?: context
        val appContext = LocaleHelper.applyLocale(rawAppCtx)

        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        ensureMissedCallChannel(appContext, nm)

        if (broadcastCount <= 0) {
            if (DirectBootPrefs.isUserUnlocked(appContext)) {
                recordTelecomBroadcastTimestamp(appContext)
            }
            nm.cancel(MyInCallService.NOTIFICATION_ID_MISSED)
            return
        }

        // Credential-Encrypted CallLog storage is inaccessible before first unlock; never trust
        // unverified boot-time extras (real incoming calls during locked boot are covered locally
        // by MyInCallService's fallback timer).
        if (!DirectBootPrefs.isUserUnlocked(appContext)) {
            DebugLog.d(TAG, "Suppressing unverified missed-call broadcast while user is locked (count=$broadcastCount)")
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            DebugLog.d(TAG, "READ_CALL_LOG not granted; suppressing unverified missed-call broadcast")
            return
        }

        val pendingResult: PendingResult? = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val completed = withTimeoutOrNull(8000L) {
                    val snapshot = queryUnreadMissedCalls(appContext)
                    if (snapshot == null) {
                        DebugLog.w(TAG, "Skipping missed-call notification because CallLog query was unavailable")
                        return@withTimeoutOrNull
                    }

                    if (snapshot.count <= 0) {
                        nm.cancel(MyInCallService.NOTIFICATION_ID_MISSED)
                        cancelTelecomMissedCallsOnly(appContext)
                        DebugLog.d(TAG, "Suppressed phantom missed-call broadcast (broadcastCount=$broadcastCount, callLogUnread=0)")
                        return@withTimeoutOrNull
                    }

                    recordTelecomBroadcastTimestamp(appContext)

                    val verifiedNumber = snapshot.latestNumber
                    val displayName = if (verifiedNumber != null) {
                        withTimeoutOrNull(1200L) {
                            resolveDisplayName(appContext, verifiedNumber, snapshot.latestPresentation)
                        } ?: verifiedNumber
                    } else {
                        appContext.getString(R.string.unknown)
                    }

                    postMissedCallNotification(
                        context = appContext,
                        nm = nm,
                        count = snapshot.count,
                        rawNumber = verifiedNumber,
                        displayName = displayName,
                        numberPresentation = snapshot.latestPresentation
                    )
                }
                if (completed == null) {
                    DebugLog.w(TAG, "Missed call notification handling timed out")
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed handling missed call notification broadcast", e)
            } finally {
                try {
                    pendingResult?.finish()
                } catch (e: Exception) {
                    DebugLog.w(TAG, "Failed finishing missed call broadcast PendingResult", e)
                }
            }
        }
    }

    private fun resolveDisplayName(
        context: Context,
        rawNumber: String?,
        numberPresentation: Int = CallLog.Calls.PRESENTATION_ALLOWED
    ): String {
        val cleaned = rawNumber?.trim().orEmpty()
        if (isUnknownCallLogNumber(cleaned, numberPresentation)) {
            return context.getString(R.string.unknown)
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            try {
                val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(cleaned))
                context.contentResolver.query(
                    uri,
                    arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val name = cursor.getString(0)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed querying contact display name for missed call", e)
            }
        }
        return cleaned
    }

    companion object {
        private const val TAG = "MissedCallNotifReceiver"
        const val PREF_LAST_TELECOM_MISSED_BROADCAST_MS = "last_telecom_missed_broadcast_ms"
        private const val UNREAD_MISSED_SELECTION =
            "${CallLog.Calls.TYPE} = ? AND ${CallLog.Calls.NEW} = 1 AND (${CallLog.Calls.IS_READ} = 0 OR ${CallLog.Calls.IS_READ} IS NULL)"
        private const val CLEAR_MISSED_SELECTION =
            "${CallLog.Calls.TYPE} = ? AND (${CallLog.Calls.NEW} = 1 OR ${CallLog.Calls.IS_READ} = 0 OR ${CallLog.Calls.IS_READ} IS NULL)"

        internal data class UnreadMissedCallsSnapshot(
            val count: Int,
            val latestNumber: String?,
            val latestPresentation: Int
        )

        private fun recordTelecomBroadcastTimestamp(context: Context) {
            DirectBootPrefs.getPrefs(context, "dialer_prefs").edit {
                putLong(PREF_LAST_TELECOM_MISSED_BROADCAST_MS, System.currentTimeMillis())
            }
        }

        internal fun queryUnreadMissedCalls(context: Context): UnreadMissedCallsSnapshot? {
            if (!DirectBootPrefs.isUserUnlocked(context)) return null
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
                return null
            }
            return try {
                val cursor = context.contentResolver.query(
                    CallLog.Calls.CONTENT_URI,
                    arrayOf(
                        CallLog.Calls.NUMBER,
                        CallLog.Calls.NUMBER_PRESENTATION,
                        CallLog.Calls.DATE
                    ),
                    UNREAD_MISSED_SELECTION,
                    arrayOf(CallLog.Calls.MISSED_TYPE.toString()),
                    "${CallLog.Calls.DATE} DESC"
                )
                if (cursor == null) {
                    DebugLog.w(TAG, "CallLog query returned null cursor while verifying missed calls")
                    return null
                }
                cursor.use { c ->
                    val count = c.count
                    if (count <= 0 || !c.moveToFirst()) {
                        return UnreadMissedCallsSnapshot(
                            count = 0,
                            latestNumber = null,
                            latestPresentation = CallLog.Calls.PRESENTATION_ALLOWED
                        )
                    }
                    val numIdx = c.getColumnIndex(CallLog.Calls.NUMBER)
                    val presIdx = c.getColumnIndex(CallLog.Calls.NUMBER_PRESENTATION)
                    val rawNum = if (numIdx != -1) c.getString(numIdx).orEmpty() else ""
                    val presentation = if (presIdx != -1) {
                        c.getInt(presIdx)
                    } else {
                        CallLog.Calls.PRESENTATION_ALLOWED
                    }
                    val sanitizedNumber = if (isUnknownCallLogNumber(rawNum, presentation)) {
                        null
                    } else {
                        rawNum.trim()
                    }
                    UnreadMissedCallsSnapshot(
                        count = count,
                        latestNumber = sanitizedNumber,
                        latestPresentation = presentation
                    )
                }
            } catch (se: SecurityException) {
                DebugLog.w(TAG, "SecurityException querying unread missed calls", se)
                null
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed querying unread missed calls from CallLog", e)
                null
            }
        }

        internal fun markMissedCallsReadInCallLog(context: Context) {
            if (!DirectBootPrefs.isUserUnlocked(context)) return
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
                return
            }
            try {
                val values = ContentValues().apply {
                    put(CallLog.Calls.NEW, 0)
                    put(CallLog.Calls.IS_READ, 1)
                }
                context.contentResolver.update(
                    CallLog.Calls.CONTENT_URI,
                    values,
                    CLEAR_MISSED_SELECTION,
                    arrayOf(CallLog.Calls.MISSED_TYPE.toString())
                )
            } catch (se: SecurityException) {
                DebugLog.w(TAG, "SecurityException marking missed calls read in CallLog", se)
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed marking missed calls read in CallLog", e)
            }
        }

        @SuppressLint("MissingPermission")
        internal fun cancelTelecomMissedCallsOnly(context: Context) {
            try {
                val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                if (telecomManager != null && telecomManager.defaultDialerPackage == context.packageName) {
                    telecomManager.cancelMissedCallsNotification()
                }
            } catch (se: SecurityException) {
                DebugLog.w(TAG, "SecurityException canceling Telecom missed calls notification", se)
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed canceling Telecom missed calls notification", e)
            }
        }

        fun ensureMissedCallChannel(context: Context, nm: NotificationManager) {
            nm.createNotificationChannel(
                NotificationChannel(
                    MyInCallService.CHANNEL_MISSED,
                    context.getString(R.string.notif_channel_missed_name),
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = context.getString(R.string.notif_channel_missed_desc)
                }
            )
        }

        fun buildViewCallLogIntent(context: Context): Intent {
            return Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                type = CallLog.Calls.CONTENT_TYPE
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("SHOW_CALL_LOG", true)
                putExtra("MISSED_CALL", true)
            }
        }

        fun postMissedCallNotification(
            context: Context,
            nm: NotificationManager,
            count: Int,
            rawNumber: String?,
            displayName: String,
            numberPresentation: Int = CallLog.Calls.PRESENTATION_ALLOWED
        ) {
            val safeCount = count.coerceAtLeast(1)
            ensureMissedCallChannel(context, nm)

            val contentPendingIntent = PendingIntent.getActivity(
                context,
                301,
                buildViewCallLogIntent(context),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val title = if (safeCount > 1) {
                context.resources.getQuantityString(R.plurals.missed_calls_notification_title, safeCount, safeCount)
            } else {
                context.getString(R.string.call_type_missed)
            }

            val activeLocale = context.resources.configuration.locales.let { locales ->
                if (!locales.isEmpty) locales[0] else java.util.Locale.getDefault()
            }
            val isRtl = LocaleHelper.isRtlLocale(activeLocale)
            val isCallerNumber = (!rawNumber.isNullOrBlank() && displayName == rawNumber.trim()) ||
                (displayName.any { it.isDigit() } && displayName.none { it.isLetter() })
            val formattedCaller = if (isCallerNumber) {
                LocaleHelper.formatLtrIsolate(displayName, forceIsolate = isRtl)
            } else {
                displayName
            }

            val text = if (safeCount > 1) {
                if (!rawNumber.isNullOrBlank() && displayName != context.getString(R.string.unknown)) {
                    "$formattedCaller • ${context.getString(R.string.tap_to_view_call_log)}"
                } else {
                    context.getString(R.string.tap_to_view_call_log)
                }
            } else {
                "${context.getString(R.string.call_type_missed)}: $formattedCaller"
            }

            val builder = NotificationCompat.Builder(context, MyInCallService.CHANNEL_MISSED)
                .setSmallIcon(android.R.drawable.sym_call_missed)
                .setContentTitle(title)
                .setContentText(text)
                .setNumber(safeCount)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
                .setContentIntent(contentPendingIntent)
                .setAutoCancel(true)

            val validCallbackNumber = rawNumber?.trim()?.takeIf {
                !isUnknownCallLogNumber(it, numberPresentation)
            }
            if (safeCount == 1 && validCallbackNumber != null) {
                val callBackPendingIntent = PendingIntent.getActivity(
                    context,
                    302,
                    Intent(Intent.ACTION_DIAL).apply {
                        setPackage(context.packageName)
                        data = Uri.fromParts("tel", validCallbackNumber, null)
                    },
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                builder.addAction(
                    android.R.drawable.sym_action_call,
                    context.getString(R.string.btn_call_back),
                    callBackPendingIntent
                )
            }

            nm.notify(MyInCallService.NOTIFICATION_ID_MISSED, builder.build())
        }

        fun clearMissedCallNotifications(context: Context) {
            val appContext = context.applicationContext ?: context
            try {
                val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.cancel(MyInCallService.NOTIFICATION_ID_MISSED)
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed canceling missed call notification", e)
            }

            DialerApplication.applicationScope.launch(Dispatchers.IO) {
                markMissedCallsReadInCallLog(appContext)
                cancelTelecomMissedCallsOnly(appContext)
            }
        }
    }
}
