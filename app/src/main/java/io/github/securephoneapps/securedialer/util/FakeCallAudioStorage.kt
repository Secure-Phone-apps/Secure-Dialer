/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.util

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Copies user-picked fake-call custom audio into app-private storage so scheduled
 * alarms and future fake-call runs remain playable even after temporary SAF URI
 * read grants expire across Activity or device restarts.
 */
object FakeCallAudioStorage {

    private const val AUDIO_DIR_NAME = "fake_call_audio"
    private const val ORPHAN_GRACE_MS = 5 * 60 * 1000L

    data class ImportedFakeAudio(
        val localUri: String,
        val displayName: String
    )

    suspend fun importCustomAudio(
        context: Context,
        sourceUri: Uri,
        preservedUris: Set<String> = emptySet()
    ): ImportedFakeAudio? = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val resolver = appContext.contentResolver
        val dir = File(appContext.filesDir, AUDIO_DIR_NAME).apply {
            if (!exists()) mkdirs()
        }

        val fallbackName = "custom_audio"
        var resolvedName = fallbackName
        try {
            resolver.query(sourceUri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val nameCol = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameCol != -1 && cursor.moveToFirst()) {
                    val raw = cursor.getString(nameCol)
                    if (!raw.isNullOrBlank()) resolvedName = raw
                }
            }
        } catch (e: Exception) {
            DebugLog.d("FakeCallAudioStorage", "Could not query display name for custom audio URI: ${e.message}")
        }

        val mimeType = try {
            resolver.getType(sourceUri)
        } catch (e: Exception) {
            DebugLog.d("FakeCallAudioStorage", "Could not query mime type for custom audio URI: ${e.message}")
            null
        }
        val ext = resolveExtension(resolvedName, mimeType)
        val outFile = File(dir, "fake_voice_${System.currentTimeMillis()}.$ext")

        val copied = try {
            resolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
                true
            } ?: false
        } catch (e: Exception) {
            DebugLog.w("FakeCallAudioStorage", "Failed copying custom fake audio stream", e)
            try {
                if (outFile.exists()) outFile.delete()
            } catch (delEx: Exception) {
                DebugLog.w("FakeCallAudioStorage", "Failed cleaning up partial fake audio file", delEx)
            }
            false
        }

        if (!copied || !outFile.exists() || outFile.length() == 0L) {
            try {
                if (outFile.exists()) outFile.delete()
            } catch (delEx: Exception) {
                DebugLog.w("FakeCallAudioStorage", "Failed cleaning up empty fake audio file", delEx)
            }
            return@withContext null
        }

        val localUri = Uri.fromFile(outFile).toString()
        val keepUris = preservedUris + localUri
        cleanupUnusedFiles(appContext, keepUris)
        ImportedFakeAudio(localUri = localUri, displayName = resolvedName)
    }

    fun cleanupUnusedFiles(context: Context, activeUris: Set<String> = emptySet()) {
        try {
            val appContext = context.applicationContext
            val dir = File(appContext.filesDir, AUDIO_DIR_NAME)
            if (!dir.exists() || !dir.isDirectory) return

            val scheduledUris = FakeCallManager.getScheduledCalls(appContext)
                .mapNotNull { it.audioUri }
                .toSet()
            val allPreservedPaths = (activeUris + scheduledUris).mapNotNull { uriStr ->
                try {
                    val parsed = uriStr.toUri()
                    if (parsed.scheme == "file") parsed.path else uriStr
                } catch (e: Exception) {
                    DebugLog.d("FakeCallAudioStorage", "Failed parsing preserved audio URI: ${e.message}")
                    null
                }
            }.toSet()

            val cutoffMs = System.currentTimeMillis() - ORPHAN_GRACE_MS
            dir.listFiles()?.forEach { file ->
                if (file.isFile &&
                    file.absolutePath !in allPreservedPaths &&
                    file.lastModified() < cutoffMs
                ) {
                    try {
                        file.delete()
                    } catch (e: Exception) {
                        DebugLog.w("FakeCallAudioStorage", "Failed deleting orphaned fake audio file", e)
                    }
                }
            }
        } catch (e: Exception) {
            DebugLog.w("FakeCallAudioStorage", "Failed during cleanupUnusedFiles", e)
        }
    }

    private fun resolveExtension(displayName: String, mimeType: String?): String {
        val fromName = displayName.substringAfterLast('.', "").lowercase()
            .filter { it.isLetterOrDigit() }
            .take(8)
        if (fromName.isNotEmpty() && fromName != displayName.lowercase()) {
            return fromName
        }
        val fromMime = mimeType?.let {
            MimeTypeMap.getSingleton().getExtensionFromMimeType(it)
        }?.lowercase()?.filter { it.isLetterOrDigit() }
        return if (!fromMime.isNullOrEmpty()) fromMime else "m4a"
    }
}
