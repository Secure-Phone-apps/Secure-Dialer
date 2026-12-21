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

package io.github.securephoneapps.securedialer.data

import android.content.Context
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File

internal object SqlCipherIntegrityHelper {

    private val HEX_CHARS = "0123456789abcdef".toCharArray()

    fun ensureDatabaseIntegrity(
        appContext: Context,
        dbKey: ByteArray,
        onStatusUpdate: (DatabaseIntegrityStatus) -> Unit
    ) {
        val dbFile = appContext.getDatabasePath(AppDatabase.DATABASE_NAME)
        if (!dbFile.exists() || dbFile.length() == 0L) {
            onStatusUpdate(DatabaseIntegrityStatus.Healthy)
            return
        }

        // 1. Verify if database opens cleanly with the current key via native SQLCipher open
        if (canOpenDatabase(dbFile, dbKey)) {
            onStatusUpdate(DatabaseIntegrityStatus.Healthy)
            return
        }

        // 2. If it cannot be opened with the key, check if it's an unencrypted plaintext SQLite database
        if (isPlaintextDatabase(dbFile)) {
            val migrated = migratePlaintextDatabase(dbFile, dbKey)
            if (migrated && canOpenDatabase(dbFile, dbKey)) {
                onStatusUpdate(DatabaseIntegrityStatus.Healthy)
                return
            }
        }

        // 3. Database is unreadable with current key: quarantine rather than permanently deleting
        val backupName = quarantineDatabaseFiles(dbFile)
        onStatusUpdate(DatabaseIntegrityStatus.CorruptedQuarantined(backupName))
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

    fun canOpenDatabase(dbFile: File, dbKey: ByteArray): Boolean {
        if (!dbFile.exists() || dbFile.length() == 0L) return true
        var testDb: SQLiteDatabase? = null
        var cursor: android.database.Cursor? = null
        return try {
            testDb = SQLiteDatabase.openDatabase(
                dbFile.absolutePath,
                dbKey,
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

    private fun migratePlaintextDatabase(dbFile: File, dbKey: ByteArray): Boolean {
        val tempEncryptedFile = File(dbFile.parentFile, "${dbFile.name}_encrypted_temp.db")
        val plaintextBackup = File(dbFile.parentFile, "${dbFile.name}_plaintext_backup.db")
        if (tempEncryptedFile.exists()) tempEncryptedFile.delete()
        if (plaintextBackup.exists()) deleteDatabaseFiles(plaintextBackup)

        var plaintextDb: SQLiteDatabase? = null
        val movedSidecars = mutableListOf<Pair<File, File>>()
        return try {
            plaintextDb = SQLiteDatabase.openDatabase(
                dbFile.absolutePath,
                byteArrayOf(),
                null,
                SQLiteDatabase.OPEN_READWRITE,
                null,
                null
            )
            val escapedPath = tempEncryptedFile.absolutePath.replace("'", "''")
            val hexChars = CharArray(dbKey.size * 2)
            val sqlPrefix = "ATTACH DATABASE '$escapedPath' AS encrypted KEY \"x'"
            val sqlSuffix = "'\";"
            val sqlBuilder = StringBuilder(sqlPrefix.length + hexChars.size + sqlSuffix.length)
            try {
                for (i in dbKey.indices) {
                    val v = dbKey[i].toInt() and 0xFF
                    hexChars[i * 2] = HEX_CHARS[v ushr 4]
                    hexChars[i * 2 + 1] = HEX_CHARS[v and 0x0F]
                }
                sqlBuilder.append(sqlPrefix)
                sqlBuilder.append(hexChars)
                sqlBuilder.append(sqlSuffix)
                plaintextDb.execSQL(sqlBuilder.toString())
            } finally {
                hexChars.fill('\u0000')
                for (i in 0 until sqlBuilder.length) {
                    sqlBuilder.setCharAt(i, '\u0000')
                }
                sqlBuilder.setLength(0)
            }
            plaintextDb.rawQuery("SELECT sqlcipher_export('encrypted');", null)?.use { cursor ->
                cursor.moveToFirst()
            }
            plaintextDb.execSQL("DETACH DATABASE encrypted;")
            plaintextDb.close()
            plaintextDb = null

            if (!tempEncryptedFile.exists() || tempEncryptedFile.length() == 0L || !canOpenDatabase(tempEncryptedFile, dbKey)) {
                if (tempEncryptedFile.exists()) tempEncryptedFile.delete()
                return false
            }

            // Stage plaintext DB aside before replacing so a failed renameTo never loses user data
            if (dbFile.exists() && !dbFile.renameTo(plaintextBackup)) {
                if (tempEncryptedFile.exists()) tempEncryptedFile.delete()
                return false
            }
            val sidecarSuffixes = listOf("-wal", "-shm", "-journal")
            sidecarSuffixes.forEach { suffix ->
                val sidecar = File("${dbFile.absolutePath}$suffix")
                if (sidecar.exists()) {
                    val staged = File("${plaintextBackup.absolutePath}$suffix")
                    if (sidecar.renameTo(staged)) {
                        movedSidecars.add(sidecar to staged)
                    }
                }
            }

            if (tempEncryptedFile.renameTo(dbFile)) {
                deleteDatabaseFiles(plaintextBackup)
                true
            } else {
                // Roll back staged plaintext DB and sidecars intact on rename failure
                if (plaintextBackup.exists()) {
                    plaintextBackup.renameTo(dbFile)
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
            try { plaintextDb?.close() } catch (_: Exception) {}
            if (!dbFile.exists() && plaintextBackup.exists()) {
                try { plaintextBackup.renameTo(dbFile) } catch (_: Exception) {}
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
