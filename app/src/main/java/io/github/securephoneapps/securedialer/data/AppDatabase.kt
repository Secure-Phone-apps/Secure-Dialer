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
import android.os.Build
import android.os.SystemClock
import android.os.UserManager
import androidx.annotation.VisibleForTesting
import androidx.room.*
import androidx.room.migration.Migration
import io.github.securephoneapps.securedialer.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File

@Database(
    entities = [
        Contact::class,
        PrivateContact::class,
        CallRecord::class,
        BlockedNumber::class,
        SpeedDial::class,
        QuickResponse::class,
        AppSetting::class,
        CallNote::class,
        SpamNumber::class,
        CallReminder::class
    ],
    version = 13,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dialerDao(): DialerDao

    companion object {
        const val DATABASE_NAME = "dialer_database"

        val MIGRATION_1_9: Migration get() = DatabaseMigrations.MIGRATION_1_9
        val MIGRATION_2_9: Migration get() = DatabaseMigrations.MIGRATION_2_9
        val MIGRATION_3_9: Migration get() = DatabaseMigrations.MIGRATION_3_9
        val MIGRATION_4_9: Migration get() = DatabaseMigrations.MIGRATION_4_9
        val MIGRATION_5_9: Migration get() = DatabaseMigrations.MIGRATION_5_9
        val MIGRATION_6_9: Migration get() = DatabaseMigrations.MIGRATION_6_9
        val MIGRATION_7_9: Migration get() = DatabaseMigrations.MIGRATION_7_9
        val MIGRATION_8_9: Migration get() = DatabaseMigrations.MIGRATION_8_9
        val MIGRATION_9_10: Migration get() = DatabaseMigrations.MIGRATION_9_10
        val MIGRATION_10_11: Migration get() = DatabaseMigrations.MIGRATION_10_11
        val MIGRATION_11_12: Migration get() = DatabaseMigrations.MIGRATION_11_12
        val MIGRATION_12_13: Migration get() = DatabaseMigrations.MIGRATION_12_13
        val ALL_MIGRATIONS: Array<Migration> get() = DatabaseMigrations.ALL_MIGRATIONS

        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val _readyDatabase = MutableStateFlow<AppDatabase?>(null)

        fun peekDatabaseOrNull(): AppDatabase? = INSTANCE

        @Volatile
        private var lastRecoveryAttemptAtMs: Long = 0L
        private const val AUTO_RECOVERY_COOLDOWN_MS = 1_500L

        private val _integrityStatus = MutableStateFlow<DatabaseIntegrityStatus>(DatabaseIntegrityStatus.Healthy)
        val integrityStatus: StateFlow<DatabaseIntegrityStatus> = _integrityStatus.asStateFlow()

        private val _databaseGeneration = MutableStateFlow(0)
        val databaseGeneration: StateFlow<Int> = _databaseGeneration.asStateFlow()

        private fun bumpGeneration() {
            _databaseGeneration.value = _databaseGeneration.value + 1
        }

        fun dismissIntegrityWarning() {
            if (_integrityStatus.value is DatabaseIntegrityStatus.CorruptedQuarantined) {
                _integrityStatus.value = DatabaseIntegrityStatus.Healthy
            }
        }

        internal fun isDeviceUserUnlocked(context: Context): Boolean {
            return try {
                val userManager = context.getSystemService(UserManager::class.java)
                userManager?.isUserUnlocked ?: true
            } catch (_: Throwable) {
                true
            }
        }

        /**
         * Emits the active [AppDatabase] instance without blocking the caller thread.
         * Triggers asynchronous warm-up on [Dispatchers.IO] when the database is not yet initialized.
         */
        fun readyDatabaseFlow(context: Context): kotlinx.coroutines.flow.Flow<AppDatabase> {
            val appContext = context.applicationContext ?: context
            if (isRobolectricEnvironment()) {
                val db = getDatabase(appContext)
                if (_readyDatabase.value !== db) {
                    _readyDatabase.value = db
                }
                return kotlinx.coroutines.flow.flow {
                    emit(db)
                    _readyDatabase.collect { next ->
                        if (next != null && next !== db) {
                            emit(next)
                        }
                    }
                }
            }
            val current = INSTANCE
            if (current != null) {
                if (_integrityStatus.value is DatabaseIntegrityStatus.TransientKeystoreError &&
                    isDeviceUserUnlocked(appContext)
                ) {
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                        retryOpenOnTransientRecoveryIfUnlocked(appContext)
                    }
                } else if (_readyDatabase.value !== current) {
                    _readyDatabase.value = current
                }
            } else {
                warmUpAsync(appContext)
            }
            return kotlinx.coroutines.flow.flow {
                var lastEmitted: AppDatabase? = null
                _readyDatabase.collect { next ->
                    if (next != null && next !== lastEmitted) {
                        lastEmitted = next
                        emit(next)
                    }
                }
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            val current = INSTANCE
            if (current != null) {
                if (_readyDatabase.value !== current) {
                    _readyDatabase.value = current
                }
                if (_integrityStatus.value is DatabaseIntegrityStatus.TransientKeystoreError &&
                    isDeviceUserUnlocked(context)
                ) {
                    retryOpenOnTransientRecoveryIfUnlocked(context)
                    return INSTANCE ?: current
                }
                return current
            }
            return getDatabaseInternal(context, validateCipherBeforeOpen = true)
        }

        private fun getDatabaseInternal(
            context: Context,
            validateCipherBeforeOpen: Boolean
        ): AppDatabase {
            val current = INSTANCE
            if (current != null) {
                if (_readyDatabase.value !== current) {
                    _readyDatabase.value = current
                }
                return current
            }
            return synchronized(this) {
                val lockedCurrent = INSTANCE
                if (lockedCurrent != null) {
                    if (_integrityStatus.value is DatabaseIntegrityStatus.TransientKeystoreError &&
                        isDeviceUserUnlocked(context)
                    ) {
                        retryOpenOnTransientRecoveryIfUnlocked(context)
                    }
                    val resolved = INSTANCE ?: lockedCurrent
                    if (_readyDatabase.value !== resolved) {
                        _readyDatabase.value = resolved
                    }
                    resolved
                } else {
                    buildDatabase(
                        appContext = context.applicationContext ?: context,
                        validateCipherBeforeOpen = validateCipherBeforeOpen
                    ).also {
                        INSTANCE = it
                        _readyDatabase.value = it
                        bumpGeneration()
                    }
                }
            }
        }

        /**
         * Attempts to reopen the encrypted on-disk database only when currently in a recoverable
         * error state and the device has completed credential unlock (Direct Boot safe).
         */
        fun retryOpenOnTransientRecoveryIfUnlocked(
            context: Context,
            force: Boolean = false
        ): Boolean {
            val currentStatus = _integrityStatus.value
            if (currentStatus !is DatabaseIntegrityStatus.TransientKeystoreError &&
                currentStatus !is DatabaseIntegrityStatus.NativeCryptoLoadError
            ) {
                return true
            }
            if (!isDeviceUserUnlocked(context)) {
                return false
            }
            return retryOpenOnTransientRecovery(context, force = force)
        }

        /**
         * Attempts to reopen the encrypted on-disk database after a TransientKeystoreError
         * (e.g. device unlocked after Direct Boot or Keystore daemon recovered) or NativeCryptoLoadError.
         */
        @Synchronized
        @JvmOverloads
        fun retryOpenOnTransientRecovery(context: Context, force: Boolean = false): Boolean {
            val currentStatus = _integrityStatus.value
            if (currentStatus !is DatabaseIntegrityStatus.TransientKeystoreError &&
                currentStatus !is DatabaseIntegrityStatus.NativeCryptoLoadError
            ) {
                return true
            }
            val now = SystemClock.elapsedRealtime()
            if (!force && lastRecoveryAttemptAtMs != 0L && (now - lastRecoveryAttemptAtMs) < AUTO_RECOVERY_COOLDOWN_MS) {
                return false
            }
            lastRecoveryAttemptAtMs = now

            val prevInstance = INSTANCE
            val reopened = buildDatabase(context.applicationContext ?: context, validateCipherBeforeOpen = true)
            val newStatus = _integrityStatus.value
            return if (newStatus == DatabaseIntegrityStatus.Healthy ||
                newStatus is DatabaseIntegrityStatus.CorruptedQuarantined ||
                newStatus is DatabaseIntegrityStatus.RobolectricTestFallback
            ) {
                INSTANCE = reopened
                _readyDatabase.value = reopened
                bumpGeneration()
                if (prevInstance != null && prevInstance !== reopened) {
                    try { prevInstance.close() } catch (_: Throwable) {}
                }
                true
            } else {
                // Keep existing fallback instance intact rather than leaking repeated in-memory DBs
                if (prevInstance != null) {
                    if (reopened !== prevInstance) {
                        try { reopened.close() } catch (_: Throwable) {}
                    }
                    INSTANCE = prevInstance
                    _readyDatabase.value = prevInstance
                } else {
                    INSTANCE = reopened
                    _readyDatabase.value = reopened
                }
                false
            }
        }

        @Volatile
        private var warmUpStarted = false
        private val warmUpLock = Any()
        @Volatile
        private var warmUpCompleted: kotlinx.coroutines.CompletableDeferred<Unit> =
            kotlinx.coroutines.CompletableDeferred<Unit>().apply { complete(Unit) }

        suspend fun awaitWarmUp() {
            try {
                warmUpCompleted.await()
            } catch (_: Throwable) {}
        }

        fun warmUpAsync(context: Context) {
            val deferredToRun: kotlinx.coroutines.CompletableDeferred<Unit>
            synchronized(warmUpLock) {
                if (warmUpStarted || INSTANCE != null) return
                warmUpStarted = true
                deferredToRun = kotlinx.coroutines.CompletableDeferred()
                warmUpCompleted = deferredToRun
            }
            val appContext = context.applicationContext ?: context
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                try {
                    if (!isRobolectricEnvironment()) {
                        try {
                            System.loadLibrary("sqlcipher")
                        } catch (_: UnsatisfiedLinkError) {
                            // buildDatabase will report NativeCryptoLoadError if missing
                        }
                    }
                    // Build without redundant pre-open canOpenDatabase() so SQLCipher runs PBKDF2 only ONCE.
                    val db = getDatabaseInternal(appContext, validateCipherBeforeOpen = false)
                    try {
                        db.dialerDao().getContactsCount()
                    } catch (openError: Throwable) {
                        if (!isRobolectricEnvironment() && isDeviceUserUnlocked(appContext)) {
                            recoverFailedWarmUpDatabase(appContext, db, openError)
                        }
                    }
                } catch (_: Throwable) {
                } finally {
                    deferredToRun.complete(Unit)
                }
            }
        }

        private fun recoverFailedWarmUpDatabase(
            appContext: Context,
            failedDb: AppDatabase,
            openError: Throwable
        ) {
            synchronized(this) {
                val dbFile = appContext.getDatabasePath(DATABASE_NAME)
                try { failedDb.close() } catch (_: Throwable) {}
                val rebuilt = try {
                    val dbKey = DatabaseKeyManager.getDatabaseKey(appContext)
                    if (dbFile.exists()) {
                        ensureDatabaseIntegrity(appContext, dbKey)
                    }
                    val factory = SupportOpenHelperFactory(dbKey.copyOf())
                    Room.databaseBuilder(
                        appContext,
                        AppDatabase::class.java,
                        DATABASE_NAME
                    )
                        .openHelperFactory(factory)
                        .addMigrations(*ALL_MIGRATIONS)
                        .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                        .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                        .build()
                } catch (e: TransientKeystoreException) {
                    _integrityStatus.value = DatabaseIntegrityStatus.TransientKeystoreError(
                        e.message ?: "Android Keystore temporarily unavailable"
                    )
                    Room.inMemoryDatabaseBuilder(appContext, AppDatabase::class.java).build()
                } catch (_: Throwable) {
                    if (dbFile.exists() && openError !is UnsatisfiedLinkError) {
                        val backupName = quarantineDatabaseFiles(dbFile)
                        _integrityStatus.value = DatabaseIntegrityStatus.CorruptedQuarantined(backupName)
                    }
                    Room.inMemoryDatabaseBuilder(appContext, AppDatabase::class.java).build()
                }
                INSTANCE = rebuilt
                _readyDatabase.value = rebuilt
                bumpGeneration()
            }
        }

        internal fun isRobolectricEnvironment(): Boolean {
            return Build.FINGERPRINT.equals("robolectric", ignoreCase = true) ||
                Build.HARDWARE.equals("robolectric", ignoreCase = true)
        }

        @VisibleForTesting
        internal fun resetForTesting(status: DatabaseIntegrityStatus = DatabaseIntegrityStatus.Healthy) {
            synchronized(this) {
                lastRecoveryAttemptAtMs = 0L
                val prev = INSTANCE
                INSTANCE = null
                _readyDatabase.value = null
                try { prev?.close() } catch (_: Throwable) {}
                _integrityStatus.value = status
                bumpGeneration()
            }
            synchronized(warmUpLock) {
                warmUpStarted = false
                warmUpCompleted = kotlinx.coroutines.CompletableDeferred<Unit>().apply { complete(Unit) }
            }
        }

        private fun buildDatabase(
            appContext: Context,
            validateCipherBeforeOpen: Boolean = true
        ): AppDatabase {
            if (isRobolectricEnvironment()) {
                _integrityStatus.value = DatabaseIntegrityStatus.RobolectricTestFallback("Robolectric JVM test runtime")
                return Room.inMemoryDatabaseBuilder(appContext, AppDatabase::class.java)
                    .allowMainThreadQueries()
                    .build()
            }

            if (!isDeviceUserUnlocked(appContext)) {
                _integrityStatus.value = DatabaseIntegrityStatus.TransientKeystoreError("Direct Boot credential lock active")
                return Room.inMemoryDatabaseBuilder(appContext, AppDatabase::class.java).build()
            }

            try {
                System.loadLibrary("sqlcipher")
            } catch (e: UnsatisfiedLinkError) {
                _integrityStatus.value = DatabaseIntegrityStatus.NativeCryptoLoadError(
                    e.message ?: "Native SQLCipher library failed to load"
                )
                return Room.inMemoryDatabaseBuilder(appContext, AppDatabase::class.java)
                    .build()
            }

            return try {
                val dbKey = DatabaseKeyManager.getDatabaseKey(appContext)
                val dbFile = appContext.getDatabasePath(DATABASE_NAME)
                if (validateCipherBeforeOpen || isPlaintextDatabase(dbFile)) {
                    ensureDatabaseIntegrity(appContext, dbKey)
                } else {
                    _integrityStatus.value = DatabaseIntegrityStatus.Healthy
                }
                val factory = SupportOpenHelperFactory(dbKey.copyOf())

                Room.databaseBuilder(
                    appContext,
                    AppDatabase::class.java,
                    DATABASE_NAME
                )
                    .openHelperFactory(factory)
                    .addMigrations(*ALL_MIGRATIONS)
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                    .build()
            } catch (e: TransientKeystoreException) {
                // Keep wrapped key & on-disk encrypted DB intact; expose recovery state
                _integrityStatus.value = DatabaseIntegrityStatus.TransientKeystoreError(
                    e.message ?: "Android Keystore temporarily unavailable"
                )
                Room.inMemoryDatabaseBuilder(appContext, AppDatabase::class.java)
                    .build()
            } catch (e: Throwable) {
                val dbFile = appContext.getDatabasePath(DATABASE_NAME)
                if (isDeviceUserUnlocked(appContext) && e !is UnsatisfiedLinkError && dbFile.exists()) {
                    val backupName = quarantineDatabaseFiles(dbFile)
                    _integrityStatus.value = DatabaseIntegrityStatus.CorruptedQuarantined(backupName)
                } else {
                    _integrityStatus.value = DatabaseIntegrityStatus.TransientKeystoreError(
                        e.message ?: "Encrypted database open interrupted"
                    )
                }
                Room.inMemoryDatabaseBuilder(appContext, AppDatabase::class.java)
                    .build()
            }
        }

        internal fun ensureDatabaseIntegrity(appContext: Context, dbKey: ByteArray) {
            SqlCipherIntegrityHelper.ensureDatabaseIntegrity(appContext, dbKey) { status ->
                _integrityStatus.value = status
            }
        }

        internal fun quarantineDatabaseFiles(dbFile: File): String =
            SqlCipherIntegrityHelper.quarantineDatabaseFiles(dbFile)

        internal fun isPlaintextDatabase(dbFile: File): Boolean =
            SqlCipherIntegrityHelper.isPlaintextDatabase(dbFile)
    }
}