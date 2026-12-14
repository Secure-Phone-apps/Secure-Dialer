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
            // Prune older quarantine backups beyond 2 copies to prevent storage bloat
            parent.listFiles { f ->
                f.name.startsWith("${dbFile.name}.corrupt.") && f.name.endsWith(".bak")
            }?.sortedByDescending { it.lastModified() }?.drop(1)?.forEach { old ->
                try { old.delete() } catch (_: Throwable) {}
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
        if (tempEncryptedFile.exists()) tempEncryptedFile.delete()

        var plaintextDb: SQLiteDatabase? = null
        return try {
            plaintextDb = SQLiteDatabase.openDatabase(
                dbFile.absolutePath,
                byteArrayOf(),
                null,
                SQLiteDatabase.OPEN_READWRITE,
                null,
                null
            )
            val keyHex = dbKey.joinToString("") { "%02x".format(it) }
            val escapedPath = tempEncryptedFile.absolutePath.replace("'", "''")
            plaintextDb.execSQL("ATTACH DATABASE '$escapedPath' AS encrypted KEY \"x'$keyHex'\";")
            val cursor = plaintextDb.rawQuery("SELECT sqlcipher_export('encrypted');", null)
            cursor?.moveToFirst()
            cursor?.close()
            plaintextDb.execSQL("DETACH DATABASE encrypted;")
            plaintextDb.close()
            plaintextDb = null

            deleteDatabaseFiles(dbFile)
            tempEncryptedFile.renameTo(dbFile)
        } catch (_: Exception) {
            try { plaintextDb?.close() } catch (_: Exception) {}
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
