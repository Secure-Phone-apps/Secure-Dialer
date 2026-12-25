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

package io.github.securephoneapps.securedialer

import android.net.Uri
import android.os.SystemClock
import android.provider.CallLog
import android.provider.ContactsContract

internal const val CHANNEL_CONTACTS = "contacts"
internal const val CHANNEL_CALL_LOG = "call_log"

internal fun routeChangedUriToChannels(uri: Uri?): List<String> {
    if (uri == null) return listOf(CHANNEL_CONTACTS, CHANNEL_CALL_LOG)
    val authority = uri.authority.orEmpty()
    val str = uri.toString()
    return when {
        authority.equals(CallLog.AUTHORITY, ignoreCase = true) ||
            str.startsWith(CallLog.Calls.CONTENT_URI.toString(), ignoreCase = true) -> listOf(CHANNEL_CALL_LOG)
        authority.equals(ContactsContract.AUTHORITY, ignoreCase = true) ||
            str.startsWith(ContactsContract.Contacts.CONTENT_URI.toString(), ignoreCase = true) -> listOf(CHANNEL_CONTACTS)
        else -> listOf(CHANNEL_CONTACTS, CHANNEL_CALL_LOG)
    }
}

internal interface ObserverThrottleScheduler {
    fun postDelayed(delayMs: Long, action: Runnable): Any
    fun cancel(token: Any)
}

internal class ObserverThrottleController(
    private val scheduler: ObserverThrottleScheduler,
    private val nowMsProvider: () -> Long = { SystemClock.elapsedRealtime() },
    private val debounceMs: Long = 450L,
    private val maxWaitMs: Long = 2_000L,
    private val minIntervalMs: Long = 1_000L
) {
    private data class ChannelState(
        val callback: () -> Unit,
        var pendingToken: Any? = null,
        var pendingRunnable: Runnable? = null,
        var firstPendingAtMs: Long? = null,
        var lastFlushedAtMs: Long = 0L
    )

    private val lock = Any()
    private val channels = HashMap<String, ChannelState>()
    @Volatile
    private var cancelled = false

    fun registerChannel(channel: String, callback: () -> Unit) {
        synchronized(lock) {
            cancelled = false
            channels[channel] = ChannelState(callback = callback)
        }
    }

    fun onSignal(channel: String) {
        synchronized(lock) {
            if (cancelled) return
            val state = channels[channel] ?: return
            val nowMs = nowMsProvider()

            val firstPending = state.firstPendingAtMs ?: nowMs.also { state.firstPendingAtMs = it }
            val earliestAllowedAt = if (state.lastFlushedAtMs == 0L) {
                nowMs
            } else {
                state.lastFlushedAtMs + minIntervalMs
            }
            val maxAllowedAt = firstPending + maxWaitMs
            val targetAt = maxOf(earliestAllowedAt, minOf(nowMs + debounceMs, maxAllowedAt))
            val delayMs = (targetAt - nowMs).coerceAtLeast(0L)

            state.pendingToken?.let { scheduler.cancel(it) }
            lateinit var runnable: Runnable
            runnable = Runnable {
                val callbackToInvoke: (() -> Unit)? = synchronized(lock) {
                    if (cancelled || state.pendingRunnable !== runnable) {
                        null
                    } else {
                        state.pendingToken = null
                        state.pendingRunnable = null
                        state.firstPendingAtMs = null
                        state.lastFlushedAtMs = nowMsProvider()
                        state.callback
                    }
                }
                callbackToInvoke?.invoke()
            }
            state.pendingRunnable = runnable
            state.pendingToken = scheduler.postDelayed(delayMs, runnable)
        }
    }

    fun cancelAll() {
        synchronized(lock) {
            cancelled = true
            channels.values.forEach { state ->
                state.pendingToken?.let { scheduler.cancel(it) }
                state.pendingToken = null
                state.pendingRunnable = null
                state.firstPendingAtMs = null
            }
            channels.clear()
        }
    }
}
