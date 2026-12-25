/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.util

import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.os.Trace
import androidx.annotation.VisibleForTesting
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight, zero-PII cold-start observability helper.
 *
 * Emits:
 * 1. Android system trace sections (`android.os.Trace`) visible in Perfetto / Macrobenchmark
 *    for both debug and `<profileable>` release builds.
 * 2. Monotonic [SystemClock.elapsedRealtime] deltas via [DebugLog] (debug builds only;
 *    stripped in release via R8). Never accepts or logs phone numbers, names, or URIs.
 */
object StartupTracer {

    private const val TAG = "StartupTrace"
    private const val MAX_TRACE_NAME_LEN = 127

    private const val TRACE_TTID = "Startup:TTID"
    private const val TRACE_TTFD = "Startup:TTFD"
    private const val TRACE_SPLASH_KEEP = "Startup:SplashKeep"

    private const val COOKIE_TTID = 0x53540001
    private const val COOKIE_TTFD = 0x53540002
    private const val COOKIE_SPLASH_KEEP = 0x53540003

    private val classInitElapsedMs: Long = safeElapsedRealtime()
    private val processStartElapsedMs: Long = resolveProcessStartElapsedMs(classInitElapsedMs)

    @Volatile
    private var appCreateStartElapsedMs: Long = 0L

    @Volatile
    private var frame1CommittedElapsedMs: Long = 0L

    private val ttidAsyncActive = AtomicBoolean(false)
    private val ttfdAsyncActive = AtomicBoolean(false)
    private val splashKeepActive = AtomicBoolean(false)
    private val splashKeepReleasedLogged = AtomicBoolean(false)
    private val sqlCipherLoadedLogged = AtomicBoolean(false)
    private val appDbReadyLogged = AtomicBoolean(false)
    private val dbKeyCacheHitLogged = AtomicBoolean(false)
    private val frame1CommittedLogged = AtomicBoolean(false)
    private val cacheVisibleLogged = AtomicBoolean(false)
    private val pagingPage1VisibleLogged = AtomicBoolean(false)
    private val fullyDrawnLogged = AtomicBoolean(false)

    private fun safeElapsedRealtime(): Long = try {
        SystemClock.elapsedRealtime()
    } catch (_: Throwable) {
        0L
    }

    private fun resolveProcessStartElapsedMs(fallbackMs: Long): Long {
        val start = try {
            Process.getStartElapsedRealtime()
        } catch (_: Throwable) {
            0L
        }
        return if (start > 0L && start <= fallbackMs) start else fallbackMs
    }

    private fun beginSyncTrace(name: String) {
        try {
            Trace.beginSection(name.take(MAX_TRACE_NAME_LEN))
        } catch (_: Throwable) {}
    }

    private fun endSyncTrace() {
        try {
            Trace.endSection()
        } catch (_: Throwable) {}
    }

    private fun beginAsyncTrace(name: String, cookie: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        try {
            Trace.beginAsyncSection(name.take(MAX_TRACE_NAME_LEN), cookie)
        } catch (_: Throwable) {}
    }

    private fun endAsyncTrace(name: String, cookie: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        try {
            Trace.endAsyncSection(name.take(MAX_TRACE_NAME_LEN), cookie)
        } catch (_: Throwable) {}
    }

    private fun ensureStartupSpansStarted() {
        if (ttidAsyncActive.compareAndSet(false, true)) {
            beginAsyncTrace(TRACE_TTID, COOKIE_TTID)
        }
        if (ttfdAsyncActive.compareAndSet(false, true)) {
            beginAsyncTrace(TRACE_TTFD, COOKIE_TTFD)
        }
    }

    private fun formatDeltas(nowMs: Long): String {
        val procDelta = (nowMs - processStartElapsedMs).coerceAtLeast(0L)
        val appAnchor = appCreateStartElapsedMs.let { if (it > 0L && it <= nowMs) it else classInitElapsedMs }
        val appDelta = (nowMs - appAnchor).coerceAtLeast(0L)
        val f1Anchor = frame1CommittedElapsedMs
        return if (f1Anchor > 0L && nowMs >= f1Anchor) {
            val f1Delta = nowMs - f1Anchor
            "proc=+${procDelta}ms app=+${appDelta}ms sinceFrame1=+${f1Delta}ms"
        } else {
            "proc=+${procDelta}ms app=+${appDelta}ms"
        }
    }

    fun beginSection(name: String): Long {
        beginSyncTrace(name)
        return safeElapsedRealtime()
    }

    fun endSectionOnly() {
        endSyncTrace()
    }

    fun onAppCreateStart(): Long {
        val now = safeElapsedRealtime()
        if (appCreateStartElapsedMs == 0L) {
            appCreateStartElapsedMs = now
        }
        ensureStartupSpansStarted()
        beginSyncTrace("Startup:DialerApplication.onCreate")
        DebugLog.d(TAG, "DialerApplication.onCreate START (${formatDeltas(now)})")
        return now
    }

    fun onAppCreateEnd(startMs: Long) {
        endSyncTrace()
        val now = safeElapsedRealtime()
        val dur = (now - startMs).coerceAtLeast(0L)
        DebugLog.d(TAG, "DialerApplication.onCreate END dur=${dur}ms (${formatDeltas(now)})")
    }

    fun beginDatabaseKeyGet(): Long {
        beginSyncTrace("Startup:DatabaseKeyManager.getDatabaseKey")
        return safeElapsedRealtime()
    }

    fun endDatabaseKeyGet(
        startMs: Long,
        cacheHit: Boolean,
        retried: Boolean,
        outcome: String
    ) {
        endSyncTrace()
        val now = safeElapsedRealtime()
        val dur = (now - startMs).coerceAtLeast(0L)
        val shouldLog = !cacheHit || dbKeyCacheHitLogged.compareAndSet(false, true)
        if (shouldLog) {
            DebugLog.d(
                TAG,
                "DatabaseKeyManager.getDatabaseKey END dur=${dur}ms cacheHit=$cacheHit retried=$retried outcome=$outcome (${formatDeltas(now)})"
            )
        }
    }

    fun beginCallLogCacheInit(): Long {
        val now = safeElapsedRealtime()
        beginSyncTrace("Startup:CallLogCache.init")
        DebugLog.d(TAG, "CallLogCache.init START (${formatDeltas(now)})")
        return now
    }

    fun endCallLogCacheInit(startMs: Long, recordCount: Int, formatPath: String) {
        endSyncTrace()
        val now = safeElapsedRealtime()
        val dur = (now - startMs).coerceAtLeast(0L)
        DebugLog.d(
            TAG,
            "CallLogCache.init END dur=${dur}ms records=$recordCount path=$formatPath (${formatDeltas(now)})"
        )
    }

    fun beginSqlCipherLoad(): Long {
        beginSyncTrace("Startup:System.loadLibrary(sqlcipher)")
        return safeElapsedRealtime()
    }

    fun endSqlCipherLoad(startMs: Long, success: Boolean) {
        endSyncTrace()
        val now = safeElapsedRealtime()
        val dur = (now - startMs).coerceAtLeast(0L)
        if (sqlCipherLoadedLogged.compareAndSet(false, true) || !success) {
            DebugLog.d(
                TAG,
                "System.loadLibrary(sqlcipher) END ok=$success dur=${dur}ms (${formatDeltas(now)})"
            )
        }
    }

    fun markAppDatabaseFirstOpenReady(integrityStatus: String, validateCipherBeforeOpen: Boolean) {
        if (!appDbReadyLogged.compareAndSet(false, true)) return
        val now = safeElapsedRealtime()
        DebugLog.d(
            TAG,
            "AppDatabase FIRST_OPEN_READY status=$integrityStatus preValidated=$validateCipherBeforeOpen (${formatDeltas(now)})"
        )
    }

    fun onMainActivityCreateStart(hasSavedState: Boolean): Long {
        val now = safeElapsedRealtime()
        ensureStartupSpansStarted()
        beginSyncTrace("Startup:MainActivity.onCreate")
        DebugLog.d(TAG, "MainActivity.onCreate START savedState=$hasSavedState (${formatDeltas(now)})")
        return now
    }

    fun onMainActivityCreateEnd(startMs: Long) {
        endSyncTrace()
        val now = safeElapsedRealtime()
        val dur = (now - startMs).coerceAtLeast(0L)
        DebugLog.d(TAG, "MainActivity.onCreate END dur=${dur}ms (${formatDeltas(now)})")
    }

    fun markSplashKeepStart() {
        if (splashKeepActive.compareAndSet(false, true)) {
            beginAsyncTrace(TRACE_SPLASH_KEEP, COOKIE_SPLASH_KEEP)
        }
    }

    fun markSplashKeepReleased(cacheReady: Boolean, timedOut: Boolean) {
        if (!splashKeepReleasedLogged.compareAndSet(false, true)) return
        if (splashKeepActive.compareAndSet(true, false)) {
            endAsyncTrace(TRACE_SPLASH_KEEP, COOKIE_SPLASH_KEEP)
        }
        val now = safeElapsedRealtime()
        DebugLog.d(
            TAG,
            "SplashKeep RELEASED cacheReady=$cacheReady timedOut=$timedOut (${formatDeltas(now)})"
        )
    }

    fun beginHandleIntent(): Long {
        beginSyncTrace("Startup:MainActivity.handleIntent")
        return safeElapsedRealtime()
    }

    fun endHandleIntent(startMs: Long, action: String?) {
        endSyncTrace()
        val now = safeElapsedRealtime()
        val dur = (now - startMs).coerceAtLeast(0L)
        val safeAction = action?.takeIf { it.isNotBlank() } ?: "none"
        DebugLog.d(
            TAG,
            "MainActivity.handleIntent END dur=${dur}ms action=$safeAction (${formatDeltas(now)})"
        )
    }

    fun onViewModelCreateStart(): Long {
        val now = safeElapsedRealtime()
        beginSyncTrace("Startup:DialerViewModel.init")
        DebugLog.d(TAG, "DialerViewModel.<init> START (${formatDeltas(now)})")
        return now
    }

    fun onViewModelCreateEnd(startMs: Long) {
        endSyncTrace()
        val now = safeElapsedRealtime()
        val dur = (now - startMs).coerceAtLeast(0L)
        DebugLog.d(TAG, "DialerViewModel.<init> END dur=${dur}ms (${formatDeltas(now)})")
    }

    fun markComposeFrame1Committed() {
        if (!frame1CommittedLogged.compareAndSet(false, true)) return
        val now = safeElapsedRealtime()
        frame1CommittedElapsedMs = now
        if (ttidAsyncActive.compareAndSet(true, false)) {
            endAsyncTrace(TRACE_TTID, COOKIE_TTID)
        }
        beginSyncTrace("Startup:ComposeFrame1Committed")
        endSyncTrace()
        DebugLog.d(TAG, "Compose FRAME_1_COMMITTED (TTID) (${formatDeltas(now)})")
    }

    fun markCallLogCacheVisible(groupedRows: Int, snapshotRecords: Int) {
        if (!cacheVisibleLogged.compareAndSet(false, true)) return
        val now = safeElapsedRealtime()
        beginSyncTrace("Startup:CallLogCacheVisible")
        endSyncTrace()
        DebugLog.d(
            TAG,
            "CallLog CONTENT_VISIBLE source=cache_snapshot groups=$groupedRows records=$snapshotRecords (${formatDeltas(now)})"
        )
    }

    fun markCallLogPagingPage1Visible(itemCount: Int) {
        if (!pagingPage1VisibleLogged.compareAndSet(false, true)) return
        val now = safeElapsedRealtime()
        beginSyncTrace("Startup:CallLogPagingPage1Visible")
        endSyncTrace()
        DebugLog.d(
            TAG,
            "CallLog CONTENT_VISIBLE source=paging_page1 items=$itemCount (${formatDeltas(now)})"
        )
    }

    fun markFullyDrawn(reason: String) {
        if (!fullyDrawnLogged.compareAndSet(false, true)) return
        val now = safeElapsedRealtime()
        if (ttfdAsyncActive.compareAndSet(true, false)) {
            endAsyncTrace(TRACE_TTFD, COOKIE_TTFD)
        }
        beginSyncTrace("Startup:ReportFullyDrawn")
        endSyncTrace()
        DebugLog.d(TAG, "TTFD reportFullyDrawn reason=$reason (${formatDeltas(now)})")
    }

    fun beginSyncCallLogsMetadataCheck(): Long {
        beginSyncTrace("Startup:syncCallLogs.metadataCheck")
        return safeElapsedRealtime()
    }

    fun endSyncCallLogsMetadataCheck(
        startMs: Long,
        skipped: Boolean,
        systemCount: Int,
        localCount: Int
    ) {
        endSyncTrace()
        val now = safeElapsedRealtime()
        val dur = (now - startMs).coerceAtLeast(0L)
        DebugLog.d(
            TAG,
            "syncCallLogs.metadataCheck END dur=${dur}ms skipped=$skipped sysCount=$systemCount localCount=$localCount (${formatDeltas(now)})"
        )
    }

    fun beginFetchSystemCallLogs(): Long {
        beginSyncTrace("Startup:fetchSystemCallLogs")
        return safeElapsedRealtime()
    }

    fun endFetchSystemCallLogs(startMs: Long, limit: Int, fetchedCount: Int) {
        endSyncTrace()
        val now = safeElapsedRealtime()
        val dur = (now - startMs).coerceAtLeast(0L)
        DebugLog.d(
            TAG,
            "fetchSystemCallLogs END dur=${dur}ms limit=$limit fetched=$fetchedCount (${formatDeltas(now)})"
        )
    }

    @VisibleForTesting
    internal fun resetForTesting() {
        appCreateStartElapsedMs = 0L
        frame1CommittedElapsedMs = 0L
        ttidAsyncActive.set(false)
        ttfdAsyncActive.set(false)
        splashKeepActive.set(false)
        splashKeepReleasedLogged.set(false)
        sqlCipherLoadedLogged.set(false)
        appDbReadyLogged.set(false)
        dbKeyCacheHitLogged.set(false)
        frame1CommittedLogged.set(false)
        cacheVisibleLogged.set(false)
        pagingPage1VisibleLogged.set(false)
        fullyDrawnLogged.set(false)
    }
}
