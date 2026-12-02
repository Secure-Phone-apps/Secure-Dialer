/*
 * Copyright (C) 2026 MovStore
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

package com.example.util

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.format.DateFormat
import androidx.annotation.StringRes
import com.example.R
import com.example.model.CallRecording
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

enum class RecordingCompressionProfile(
    val key: String,
    @param:StringRes val titleRes: Int,
    @param:StringRes val descriptionRes: Int,
    val bitRate: Int,
    val sampleRate: Int,
    val estMbPerHour: Double
) {
    COMPACT(
        key = "COMPACT",
        titleRes = R.string.compression_compact_title,
        descriptionRes = R.string.compression_compact_desc,
        bitRate = 24000,
        sampleRate = 16000,
        estMbPerHour = 10.8
    ),
    BALANCED(
        key = "BALANCED",
        titleRes = R.string.compression_balanced_title,
        descriptionRes = R.string.compression_balanced_desc,
        bitRate = 48000,
        sampleRate = 16000,
        estMbPerHour = 21.6
    ),
    HIGH_FIDELITY(
        key = "HIGH_FIDELITY",
        titleRes = R.string.compression_high_fidelity_title,
        descriptionRes = R.string.compression_high_fidelity_desc,
        bitRate = 96000,
        sampleRate = 44100,
        estMbPerHour = 43.2
    );

    companion object {
        fun fromKey(key: String?): RecordingCompressionProfile {
            return entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: BALANCED
        }
    }
}

object CallAudioRecorder {

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _recordingDuration = MutableStateFlow(0)
    val recordingDuration: StateFlow<Int> = _recordingDuration.asStateFlow()

    private var mediaRecorder: MediaRecorder? = null
    private var currentOutputFile: File? = null
    private var activeRecordingContext: Context? = null
    private var timerJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val isStoppingOrStopped = AtomicBoolean(false)

    @Volatile
    private var cachedLastResult: RecordingResult? = null

    data class RecordingResult(val file: File?, val durationSeconds: Long)

    fun startRecording(
        context: Context,
        phoneNumber: String,
        profile: RecordingCompressionProfile = getSelectedCompressionProfile(context)
    ): Boolean = synchronized(this) {
        if (_isRecording.value) return false
        cachedLastResult = null
        isStoppingOrStopped.set(false)

        try {
            val recordDir = File(context.filesDir, "CallRecordings").apply {
                if (!exists()) mkdirs()
            }

            val cleanNum = phoneNumber.filter { it.isDigit() }.ifEmpty { "Unknown" }
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            // Write into hidden temp file during recording, then encrypt atomically into .m4a.enc on stop
            val outputFile = File(recordDir, ".tmp_REC_${cleanNum}_$timestamp.m4a").apply {
                if (!exists()) {
                    try { createNewFile() } catch (_: Exception) {}
                }
            }

            var recorder: MediaRecorder? = null
            var success = false

            val candidateConfigs = listOf(
                Pair(MediaRecorder.AudioSource.VOICE_COMMUNICATION, profile.sampleRate),
                Pair(MediaRecorder.AudioSource.MIC, profile.sampleRate),
                Pair(MediaRecorder.AudioSource.VOICE_RECOGNITION, profile.sampleRate),
                Pair(MediaRecorder.AudioSource.DEFAULT, 16000)
            )

            for ((src, sampleRate) in candidateConfigs) {
                var rec: MediaRecorder? = null
                try {
                    @Suppress("DEPRECATION")
                    rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        MediaRecorder(context)
                    } else {
                        MediaRecorder()
                    }

                    rec.apply {
                        setAudioSource(src)
                        setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                        setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                        setAudioSamplingRate(sampleRate)
                        setAudioEncodingBitRate(profile.bitRate)
                        setOutputFile(outputFile.absolutePath)
                        prepare()
                        start()
                    }
                    recorder = rec
                    success = true
                    break
                } catch (_: Exception) {
                    releaseMediaRecorderSafely(rec)
                    recorder = null
                }
            }

            if (!success || recorder == null) {
                try { if (outputFile.exists() && outputFile.length() == 0L) outputFile.delete() } catch (_: Exception) {}
                return false
            }

            mediaRecorder = recorder
            currentOutputFile = outputFile
            activeRecordingContext = context.applicationContext ?: context
            _isRecording.value = true
            _recordingDuration.value = 0

            timerJob = scope.launch {
                while (isActive) {
                    delay(1000)
                    _recordingDuration.value += 1
                }
            }

            return true
        } catch (_: Exception) {
            stopRecording(context)
            return false
        }
    }

    @JvmOverloads
    fun stopRecording(context: Context? = null): RecordingResult = synchronized(this) {
        if (!_isRecording.value || !isStoppingOrStopped.compareAndSet(false, true)) {
            return cachedLastResult ?: RecordingResult(null, 0L)
        }

        timerJob?.cancel()
        timerJob = null

        val finalDuration = _recordingDuration.value.toLong()
        val file = currentOutputFile
        val appCtx = (context ?: activeRecordingContext)?.applicationContext

        try {
            mediaRecorder?.let { recorder ->
                try { recorder.stop() } catch (_: Exception) {}
                try { recorder.reset() } catch (_: Exception) {}
                try { recorder.release() } catch (_: Exception) {}
            }
        } finally {
            mediaRecorder = null
            _isRecording.value = false
            _recordingDuration.value = 0
            currentOutputFile = null
            activeRecordingContext = null
        }

        val result = if (file != null && file.exists()) {
            if (file.length() <= 128L) {
                try { file.delete() } catch (_: Exception) {}
                RecordingResult(null, 0L)
            } else {
                val baseName = file.name.removePrefix(".tmp_")
                val encryptedTarget = File(file.parentFile, "$baseName.enc")
                val sealedFile = if (appCtx != null) {
                    RecordingVaultCrypto.encryptFileAndDeleteSource(appCtx, file, encryptedTarget) ?: file
                } else {
                    val plainTarget = File(file.parentFile, baseName)
                    if (file.renameTo(plainTarget)) plainTarget else file
                }
                RecordingResult(sealedFile, finalDuration.coerceAtLeast(1L))
            }
        } else {
            RecordingResult(null, 0L)
        }

        cachedLastResult = result
        return result
    }

    internal fun releaseMediaRecorderSafely(rec: MediaRecorder?) {
        if (rec == null) return
        try { rec.reset() } catch (_: Exception) {}
        try { rec.release() } catch (_: Exception) {}
    }

    fun getSelectedCompressionProfile(context: Context): RecordingCompressionProfile {
        val prefs = DirectBootPrefs.getPrefs(context, "dialer_prefs")
        val key = prefs.getString("recording_compression_profile", null)
            ?: DirectBootPrefs.getPrefs(context, "secure_dialer_prefs")
                .getString("recording_compression_profile", RecordingCompressionProfile.BALANCED.key)
        return RecordingCompressionProfile.fromKey(key)
    }

    fun setCompressionProfile(context: Context, profile: RecordingCompressionProfile) {
        DirectBootPrefs.getPrefs(context, "dialer_prefs")
            .edit().putString("recording_compression_profile", profile.key).apply()
        DirectBootPrefs.getPrefs(context, "secure_dialer_prefs")
            .edit().putString("recording_compression_profile", profile.key).apply()
    }

    fun cleanupCorruptOrEmptyFiles(context: Context): Int {
        var cleaned = 0
        for (file in getRecordedFiles(context)) {
            if (file.exists() && file.length() <= 256L) {
                try { if (file.delete()) cleaned++ } catch (_: Exception) {}
            }
        }
        return cleaned
    }

    fun getRecordedFiles(context: Context): List<File> {
        val dirs = listOfNotNull(
            File(context.filesDir, "CallRecordings"),
            File(context.getExternalFilesDir(null), "CallRecordings"),
            File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC), "CallRecordings"),
            File(context.cacheDir, "CallRecordings")
        )
        return dirs.filter { it.exists() }
            .flatMap {
                it.listFiles()?.filter { f ->
                    !f.name.startsWith(".tmp_") && (
                        f.name.endsWith(".m4a", true) ||
                            f.name.endsWith(".mp4", true) ||
                            f.name.endsWith(".m4a.enc", true) ||
                            f.name.endsWith(".mp4.enc", true)
                        )
                }?.toList() ?: emptyList()
            }
            .distinctBy { it.name.removeSuffix(".enc") }
            .sortedByDescending { it.lastModified() }
    }

    fun formatShortDateTime(context: Context, timeMs: Long): String {
        val locale = com.example.ui.components.getCurrentLocale(context)
        val skeleton = if (DateFormat.is24HourFormat(context)) "MMM d, HH:mm" else "MMM d, h:mm a"
        val pattern = try {
            DateFormat.getBestDateTimePattern(locale, skeleton)
        } catch (_: Exception) {
            skeleton
        }
        return SimpleDateFormat(pattern, locale).format(Date(timeMs))
    }

    fun formatFullDateTime(context: Context, timeMs: Long): String {
        val locale = com.example.ui.components.getCurrentLocale(context)
        val skeleton = if (DateFormat.is24HourFormat(context)) "MMM d, yyyy, HH:mm" else "MMM d, yyyy, h:mm a"
        val pattern = try {
            DateFormat.getBestDateTimePattern(locale, skeleton)
        } catch (_: Exception) {
            skeleton
        }
        return SimpleDateFormat(pattern, locale).format(Date(timeMs))
    }

    fun formatTimeOnly(context: Context, timeMs: Long): String {
        val locale = com.example.ui.components.getCurrentLocale(context)
        val skeleton = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
        val pattern = try {
            DateFormat.getBestDateTimePattern(locale, skeleton)
        } catch (_: Exception) {
            skeleton
        }
        return SimpleDateFormat(pattern, locale).format(Date(timeMs))
    }

    fun formatDateOnly(context: Context, timeMs: Long): String {
        val locale = com.example.ui.components.getCurrentLocale(context)
        val pattern = try {
            DateFormat.getBestDateTimePattern(locale, "EEE, MMM d, yyyy")
        } catch (_: Exception) {
            "EEE, MMM d, yyyy"
        }
        return SimpleDateFormat(pattern, locale).format(Date(timeMs))
    }

    fun formatRecordingTimestamp(context: Context, timeMs: Long = System.currentTimeMillis()): String {
        return formatShortDateTime(context, timeMs)
    }

    fun formatStoredTimestampForDisplay(context: Context, storedTimestamp: String): String {
        val trimmed = storedTimestamp.trim()
        if (trimmed.length >= 10 && trimmed.all { it.isDigit() }) {
            val epochMs = trimmed.toLongOrNull()
            if (epochMs != null && epochMs > 0L) {
                return formatRecordingTimestamp(context, epochMs)
            }
        }
        return storedTimestamp
    }

    fun hasLegacyStorageWritePermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return true
        return androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    fun recoverRecordingsFromDisk(context: Context): List<CallRecording> {
        val files = getRecordedFiles(context)
        val result = mutableListOf<CallRecording>()
        val nameParseFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)

        for (file in files) {
            if (!file.exists() || file.length() <= 128L) continue

            val name = file.name.removeSuffix(".enc").substringBeforeLast('.')
            var extractedNumber = "Unknown"
            var timestampStr = formatShortDateTime(context, file.lastModified())

            if (name.startsWith("REC_")) {
                val parts = name.removePrefix("REC_").split("_")
                if (parts.size >= 3) {
                    extractedNumber = parts[0]
                    try {
                        nameParseFormat.parse(parts[1] + "_" + parts[2])?.let {
                            timestampStr = formatShortDateTime(context, it.time)
                        }
                    } catch (_: Exception) {}
                } else if (parts.size == 2) {
                    try {
                        nameParseFormat.parse(parts[0] + "_" + parts[1])?.let {
                            timestampStr = formatShortDateTime(context, it.time)
                        }
                    } catch (_: Exception) {
                        extractedNumber = parts[0]
                    }
                }
            } else {
                val digits = name.filter { it.isDigit() }
                if (digits.length >= 7) extractedNumber = digits
            }

            var durationSeconds = 1L
            val retriever = MediaMetadataRetriever()
            var mediaSource: android.media.MediaDataSource? = null
            try {
                mediaSource = RecordingVaultCrypto.createMediaDataSource(context, file)
                if (mediaSource != null) {
                    retriever.setDataSource(mediaSource)
                } else {
                    retriever.setDataSource(file.absolutePath)
                }
                val durationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                if (!durationStr.isNullOrEmpty()) {
                    durationSeconds = ((durationStr.toLongOrNull() ?: 1000L) / 1000L).coerceAtLeast(1L)
                }
            } catch (_: Exception) {
            } finally {
                try { mediaSource?.close() } catch (_: Exception) {}
                // FIXED: Explicitly releases native C++ media decoder client to prevent file descriptor leaks
                try { retriever.release() } catch (_: Exception) {}
            }

            result.add(
                CallRecording(
                    number = extractedNumber,
                    name = if (extractedNumber == "Unknown") context.getString(R.string.settings_call_recording) else extractedNumber,
                    timestamp = timestampStr,
                    duration = durationSeconds,
                    filePath = file.absolutePath
                )
            )
        }
        return result
    }

    fun exportRecordingToPublicDownloads(context: Context, sourceFile: File): Boolean {
        if (!sourceFile.exists()) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && !hasLegacyStorageWritePermission(context)) {
            return false
        }
        try {
            val fileName = sourceFile.name.removeSuffix(".enc")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                try {
                    resolver.query(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.SIZE),
                        "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                        arrayOf(fileName, "%${Environment.DIRECTORY_DOWNLOADS}/SecureDialer%"),
                        null
                    )?.use { cursor ->
                        val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                        if (cursor.moveToFirst()) {
                            val existingSize = if (sizeIdx != -1) cursor.getLong(sizeIdx) else sourceFile.length()
                            if (existingSize > 0L) {
                                return true
                            }
                        }
                    }
                } catch (_: Exception) {}

                val contentValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "audio/mp4")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/SecureDialer")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues) ?: return false
                val copied = resolver.openOutputStream(uri)?.use { out ->
                    RecordingVaultCrypto.decryptToStream(context, sourceFile, out)
                } ?: false
                contentValues.clear()
                contentValues.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, contentValues, null, null)
                return copied
            } else {
                @Suppress("DEPRECATION")
                val downloadsRoot = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val publicDir = File(downloadsRoot, "SecureDialer").apply {
                    if (!exists()) mkdirs()
                }
                val destFile = File(publicDir, fileName)
                if (destFile.exists() && destFile.length() > 0L) {
                    return true
                }
                val copied = FileOutputStream(destFile).use { output ->
                    RecordingVaultCrypto.decryptToStream(context, sourceFile, output)
                }
                if (copied) {
                    MediaScannerConnection.scanFile(context, arrayOf(destFile.absolutePath), arrayOf("audio/mp4"), null)
                }
                return copied
            }
        } catch (_: Exception) {
            return false
        }
    }

    fun exportAllRecordingsToDownloads(context: Context): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && !hasLegacyStorageWritePermission(context)) {
            return 0
        }
        var count = 0
        for (f in getRecordedFiles(context)) {
            if (f.exists() && f.length() > 128L) {
                if (exportRecordingToPublicDownloads(context, f)) count++
            }
        }
        return count
    }
}