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

package io.github.securephoneapps.securedialer.data

import android.content.Context
import androidx.core.content.edit
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File
import java.util.Arrays

internal object SqlCipherIntegrityHelper {

    private val HEX_CHARS = "0123456789abcdef".toCharArray()
    private const val PREFS_NAME = "dialer_secure_device_prefs"
    private const val PREF_DB_USES_RAW_KEY = "db_uses_raw_key"

    /**
     * Converts a 256-bit cryptographically random key into SQLCipher raw key format:
     * ASCII bytes for `x'<64-hex-chars>'` (67 bytes), bypassing PBKDF2 stretching
     * while preserving full AES-256 encryption.
     * Callers MUST zero out the returned array in a `finally` block.
     */
    fun toRawKeyBytes(dbKey: ByteArray): ByteArray {
        val out = ByteArray(dbKey.size * 2 + 3)
        out[0] = 'x'.code.toByte()
        out[1] = '\''.code.toByte()
        for (i in dbKey.indices) {
            val v = dbKey[i].toInt() and 0xFF
            out[2 + i * 2] = HEX_CHARS[v ushr 4].code.toByte()
            out[3 + i * 2] = HEX_CHARS[v and 0x0F].code.toByte()
        }
        out[out.size - 1] = '\''.code.toByte()
        return out
    }

    private fun getSecureDevicePrefs(appContext: Context) = try {
        appContext.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    } catch (_: Throwable) {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun isRawKeyEnabled(appContext: Context): Boolean = try {
        getSecureDevicePrefs(appContext).getBoolean(PREF_DB_USES_RAW_KEY, false)
    } catch (_: Throwable) {
        false
    }

    fun setRawKeyEnabled(appContext: Context, enabled: Boolean) {
        try {
            getSecureDevicePrefs(appContext).edit(commit = true) {
                putBoolean(PREF_DB_USES_RAW_KEY, enabled)
            }
        } catch (_: Throwable) {}
    }

    /**
     * Validates or migrates the database file and returns `true` if callers should open it
     * using SQLCipher raw key mode ([toRawKeyBytes]), or `false` to fall back to legacy passphrase mode.
     */
    fun ensureDatabaseIntegrity(
        appContext: Context,
        dbKey: ByteArray,
        onStatusUpdate: (DatabaseIntegrityStatus) -> Unit
    ): Boolean {
        val dbFile = appContext.getDatabasePath(AppDatabase.DATABASE_NAME)
        if (!dbFile.exists() || dbFile.length() == 0L) {
            setRawKeyEnabled(appContext, true)
            onStatusUpdate(DatabaseIntegrityStatus.Healthy)
            return true
        }

        val rawKeyBytes = toRawKeyBytes(dbKey)
        try {
            // 1. Fast path: already migrated to raw key format (no PBKDF2)
            if (canOpenDatabase(dbFile, rawKeyBytes)) {
                setRawKeyEnabled(appContext, true)
                onStatusUpdate(DatabaseIntegrityStatus.Healthy)
                return true
            }

            // 2. Legacy passphrase-encrypted DB: migrate once to raw key mode with atomic swap & rollback
            if (canOpenDatabase(dbFile, dbKey)) {
                val migrated = migratePassphraseDatabaseToRawKey(dbFile, dbKey, rawKeyBytes)
                if (migrated && canOpenDatabase(dbFile, rawKeyBytes)) {
                    setRawKeyEnabled(appContext, true)
                    onStatusUpdate(DatabaseIntegrityStatus.Healthy)
                    return true
                }
                // Keep legacy passphrase mode intact rather than risking data loss
                setRawKeyEnabled(appContext, false)
                onStatusUpdate(DatabaseIntegrityStatus.Healthy)
                return false
            }

            // 3. Unencrypted plaintext SQLite DB: export straight into raw-key encrypted DB
            if (isPlaintextDatabase(dbFile)) {
                val migrated = migratePlaintextDatabase(dbFile, dbKey, rawKeyBytes)
                if (migrated && canOpenDatabase(dbFile, rawKeyBytes)) {
                    setRawKeyEnabled(appContext, true)
                    onStatusUpdate(DatabaseIntegrityStatus.Healthy)
                    return true
                }
            }

            // 4. Database is unreadable with current key: quarantine rather than permanently deleting
            val backupName = quarantineDatabaseFiles(dbFile)
            setRawKeyEnabled(appContext, true)
            onStatusUpdate(DatabaseIntegrityStatus.CorruptedQuarantined(backupName))
            return true
        } finally {
            Arrays.fill(rawKeyBytes, 0.toByte())
        }
    }

    fun quarantineDatabaseFiles(dbFile: File): String {
        val timestamp = System.currentTimeMillis()
        val parent = dbFile.parentFile
        val backupName = "${dbFile.name}.corrupt.$timestamp.bak"
        if (parent != null) {
            // Prune older quarantine backups beyond 2 copies (including WAL/SHM/journal sidecars)
            val sidecarSuffixes = listOf("-wal", "-shm", "-journal")
            parent.listFiles { f ->
                f.name.startsWith("${dbFile.name}.corrupt.") && f.name.endsWith(".bak")
            }?.sortedByDescending { it.lastModified() }?.drop(1)?.forEach { old ->
                try { old.delete() } catch (_: Throwable) {}
                sidecarSuffixes.forEach { suffix ->
                    try { File("${old.absolutePath}$suffix").delete() } catch (_: Throwable) {}
                }
            }
            parent.listFiles { f ->
                f.name.startsWith("${dbFile.name}.corrupt.") &&
                    sidecarSuffixes.any { suffix -> f.name.endsWith(".bak$suffix") }
            }?.forEach { sidecar ->
                val bakIdx = sidecar.name.lastIndexOf(".bak")
                if (bakIdx != -1) {
                    val baseFile = File(parent, sidecar.name.substring(0, bakIdx + 4))
                    if (!baseFile.exists()) {
                        try { sidecar.delete() } catch (_: Throwable) {}
                    }
                }
            }

            val backupFile = File(parent, backupName)
            if (dbFile.exists()) {
                try {
                    if (!dbFile.renameTo(backupFile)) {
                        dbFile.copyTo(backupFile, overwrite = true)
                        dbFile.delete()
                    }
                } catch (_: Throwable) {}
            }
            listOf("-wal", "-shm", "-journal").forEach { suffix ->
                val sidecar = File("${dbFile.absolutePath}$suffix")
                if (sidecar.exists()) {
                    try { sidecar.renameTo(File(parent, "$backupName$suffix")) } catch (_: Throwable) {}
                }
            }
        } else {
            deleteDatabaseFiles(dbFile)
        }
        return backupName
    }

    fun canOpenDatabase(dbFile: File, keyOrPassphrase: ByteArray): Boolean {
        if (!dbFile.exists() || dbFile.length() == 0L) return true
        var testDb: SQLiteDatabase? = null
        var cursor: android.database.Cursor? = null
        return try {
            testDb = SQLiteDatabase.openDatabase(
                dbFile.absolutePath,
                keyOrPassphrase,
                null,
                SQLiteDatabase.OPEN_READWRITE,
                null,
                null
            )
            cursor = testDb?.rawQuery("SELECT count(*) FROM sqlite_master;", null)
            cursor != null && cursor.moveToFirst()
        } catch (_: Throwable) {
            false
        } finally {
            try { cursor?.close() } catch (_: Throwable) {}
            try { testDb?.close() } catch (_: Throwable) {}
        }
    }

    fun isPlaintextDatabase(dbFile: File): Boolean {
        if (!dbFile.exists() || dbFile.length() < 16L) return false
        return try {
            dbFile.inputStream().use { stream ->
                val header = ByteArray(16)
                val read = stream.read(header)
                read == 16 && String(header, Charsets.US_ASCII).startsWith("SQLite format 3")
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun migratePassphraseDatabaseToRawKey(
        dbFile: File,
        legacyDbKey: ByteArray,
        rawKeyBytes: ByteArray
    ): Boolean {
        return exportDatabaseWithRawKey(
            dbFile = dbFile,
            sourceOpenKey = legacyDbKey,
            targetDbKey = legacyDbKey,
            targetRawKeyBytes = rawKeyBytes,
            tempName = "${dbFile.name}_rawkey_temp.db",
            backupName = "${dbFile.name}_passphrase_backup.db"
        )
    }

    private fun migratePlaintextDatabase(
        dbFile: File,
        dbKey: ByteArray,
        rawKeyBytes: ByteArray
    ): Boolean {
        return exportDatabaseWithRawKey(
            dbFile = dbFile,
            sourceOpenKey = byteArrayOf(),
            targetDbKey = dbKey,
            targetRawKeyBytes = rawKeyBytes,
            tempName = "${dbFile.name}_encrypted_temp.db",
            backupName = "${dbFile.name}_plaintext_backup.db"
        )
    }

    private fun exportDatabaseWithRawKey(
        dbFile: File,
        sourceOpenKey: ByteArray,
        targetDbKey: ByteArray,
        targetRawKeyBytes: ByteArray,
        tempName: String,
        backupName: String
    ): Boolean {
        val tempEncryptedFile = File(dbFile.parentFile, tempName)
        val backupFile = File(dbFile.parentFile, backupName)
        if (tempEncryptedFile.exists()) tempEncryptedFile.delete()
        if (backupFile.exists()) deleteDatabaseFiles(backupFile)

        var sourceDb: SQLiteDatabase? = null
        val movedSidecars = mutableListOf<Pair<File, File>>()
        return try {
            sourceDb = SQLiteDatabase.openDatabase(
                dbFile.absolutePath,
                sourceOpenKey,
                null,
                SQLiteDatabase.OPEN_READWRITE,
                null,
                null
            )
            val escapedPath = tempEncryptedFile.absolutePath.replace("'", "''")
            val hexChars = CharArray(targetDbKey.size * 2)
            val sqlPrefix = "ATTACH DATABASE '$escapedPath' AS encrypted KEY \"x'"
            val sqlSuffix = "'\";"
            val sqlBuilder = StringBuilder(sqlPrefix.length + hexChars.size + sqlSuffix.length)
            try {
                for (i in targetDbKey.indices) {
                    val v = targetDbKey[i].toInt() and 0xFF
                    hexChars[i * 2] = HEX_CHARS[v ushr 4]
                    hexChars[i * 2 + 1] = HEX_CHARS[v and 0x0F]
                }
                sqlBuilder.append(sqlPrefix)
                sqlBuilder.append(hexChars)
                sqlBuilder.append(sqlSuffix)
                sourceDb.execSQL(sqlBuilder.toString())
            } finally {
                hexChars.fill('\u0000')
                for (i in 0 until sqlBuilder.length) {
                    sqlBuilder.setCharAt(i, '\u0000')
                }
                sqlBuilder.setLength(0)
            }
            sourceDb.rawQuery("SELECT sqlcipher_export('encrypted');", null)?.use { cursor ->
                cursor.moveToFirst()
            }
            sourceDb.execSQL("DETACH DATABASE encrypted;")
            sourceDb.close()
            sourceDb = null

            if (!tempEncryptedFile.exists() || tempEncryptedFile.length() == 0L || !canOpenDatabase(tempEncryptedFile, targetRawKeyBytes)) {
                if (tempEncryptedFile.exists()) tempEncryptedFile.delete()
                return false
            }

            // Stage existing DB aside before replacing so a failed renameTo never loses user data
            if (dbFile.exists() && !dbFile.renameTo(backupFile)) {
                if (tempEncryptedFile.exists()) tempEncryptedFile.delete()
                return false
            }
            val sidecarSuffixes = listOf("-wal", "-shm", "-journal")
            sidecarSuffixes.forEach { suffix ->
                val sidecar = File("${dbFile.absolutePath}$suffix")
                if (sidecar.exists()) {
                    val staged = File("${backupFile.absolutePath}$suffix")
                    if (sidecar.renameTo(staged)) {
                        movedSidecars.add(sidecar to staged)
                    }
                }
            }

            if (tempEncryptedFile.renameTo(dbFile)) {
                deleteDatabaseFiles(backupFile)
                true
            } else {
                // Roll back staged DB and sidecars intact on rename failure
                if (backupFile.exists()) {
                    backupFile.renameTo(dbFile)
                }
                movedSidecars.forEach { (original, staged) ->
                    if (staged.exists()) {
                        staged.renameTo(original)
                    }
                }
                if (tempEncryptedFile.exists()) tempEncryptedFile.delete()
                false
            }
        } catch (_: Exception) {
            try { sourceDb?.close() } catch (_: Exception) {}
            if (!dbFile.exists() && backupFile.exists()) {
                try { backupFile.renameTo(dbFile) } catch (_: Exception) {}
            }
            movedSidecars.forEach { (original, staged) ->
                if (staged.exists() && !original.exists()) {
                    try { staged.renameTo(original) } catch (_: Exception) {}
                }
            }
            if (tempEncryptedFile.exists()) tempEncryptedFile.delete()
            false
        }
    }

    private fun deleteDatabaseFiles(dbFile: File) {
        try {
            android.database.sqlite.SQLiteDatabase.deleteDatabase(dbFile)
        } catch (_: Throwable) {}
        try {
            dbFile.delete()
            File("${dbFile.absolutePath}-wal").delete()
            File("${dbFile.absolutePath}-shm").delete()
            File("${dbFile.absolutePath}-journal").delete()
        } catch (_: Throwable) {}
    }
}
