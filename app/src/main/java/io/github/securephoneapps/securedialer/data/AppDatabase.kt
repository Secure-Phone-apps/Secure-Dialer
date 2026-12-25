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
import android.database.SQLException
import android.os.Build
import android.os.SystemClock
import android.os.UserManager
import androidx.annotation.VisibleForTesting
import androidx.room.*
import androidx.room.migration.Migration
import io.github.securephoneapps.securedialer.model.*
import io.github.securephoneapps.securedialer.util.StartupTracer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File
import java.util.Arrays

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
    exportSchema = true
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

        private val dbScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
        fun readyDatabaseFlow(context: Context): Flow<AppDatabase> {
            val appContext = context.applicationContext ?: context
            if (isRobolectricEnvironment()) {
                val db = getDatabase(appContext)
                if (_readyDatabase.value !== db) {
                    _readyDatabase.value = db
                }
                return flow {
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
                    dbScope.launch {
                        retryOpenOnTransientRecoveryIfUnlocked(appContext)
                    }
                } else if (_readyDatabase.value !== current) {
                    _readyDatabase.value = current
                }
            } else {
                warmUpAsync(appContext)
            }
            return flow {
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
                        StartupTracer.markAppDatabaseFirstOpenReady(
                            integrityStatus = _integrityStatus.value.javaClass.simpleName,
                            validateCipherBeforeOpen = validateCipherBeforeOpen
                        )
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
            val reopened = try {
                buildDatabase(context.applicationContext ?: context, validateCipherBeforeOpen = true)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                return false
            }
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
        private var nativeSqlCipherLoaded = false

        @Volatile
        private var nativeSqlCipherFailureMessage: String? = null

        private val nativeLoadLock = Any()

        /**
         * Loads `libsqlcipher.so` at most once across concurrent startup tasks so [DialerApplication]
         * can overlap native `.so` loading with Android Keystore IPC without duplicating work.
         */
        fun preloadNativeSqlCipher(): Boolean {
            if (isRobolectricEnvironment() || nativeSqlCipherLoaded) return true
            synchronized(nativeLoadLock) {
                if (nativeSqlCipherLoaded) return true
                val sqlLoadStart = StartupTracer.beginSqlCipherLoad()
                var sqlLoadOk = false
                return try {
                    System.loadLibrary("sqlcipher")
                    sqlLoadOk = true
                    nativeSqlCipherLoaded = true
                    nativeSqlCipherFailureMessage = null
                    true
                } catch (e: UnsatisfiedLinkError) {
                    nativeSqlCipherFailureMessage = e.message ?: "Native SQLCipher library failed to load"
                    false
                } finally {
                    StartupTracer.endSqlCipherLoad(sqlLoadStart, sqlLoadOk)
                }
            }
        }

        @Volatile
        private var warmUpStarted = false
        private val warmUpLock = Any()
        @Volatile
        private var warmUpCompleted: CompletableDeferred<Unit> =
            CompletableDeferred<Unit>().apply { complete(Unit) }

        suspend fun awaitWarmUp() {
            try {
                warmUpCompleted.await()
            } catch (_: Throwable) {}
        }

        fun warmUpAsync(context: Context) {
            val deferredToRun: CompletableDeferred<Unit>
            synchronized(warmUpLock) {
                if (warmUpStarted || INSTANCE != null) return
                warmUpStarted = true
                deferredToRun = CompletableDeferred()
                warmUpCompleted = deferredToRun
            }
            val appContext = context.applicationContext ?: context
            dbScope.launch {
                try {
                    preloadNativeSqlCipher()
                    // Build without redundant pre-open canOpenDatabase() so SQLCipher runs PBKDF2 only ONCE.
                    // buildDatabase validates the opened database before INSTANCE is published.
                    getDatabaseInternal(appContext, validateCipherBeforeOpen = false)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    synchronized(warmUpLock) {
                        if (INSTANCE == null) {
                            warmUpStarted = false
                        }
                    }
                } finally {
                    deferredToRun.complete(Unit)
                }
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
                warmUpCompleted = CompletableDeferred<Unit>().apply { complete(Unit) }
            }
            synchronized(nativeLoadLock) {
                nativeSqlCipherLoaded = false
                nativeSqlCipherFailureMessage = null
            }
        }

        private fun openEncryptedRoomDatabase(appContext: Context, dbKey: ByteArray): AppDatabase {
            val factory = SupportOpenHelperFactory(dbKey.copyOf())
            return Room.databaseBuilder(
                appContext,
                AppDatabase::class.java,
                DATABASE_NAME
            )
                .openHelperFactory(factory)
                .addMigrations(*ALL_MIGRATIONS)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .build()
        }

        private fun isRecoverableSqlCipherOpenFailure(error: Throwable): Boolean {
            if (error is IllegalStateException || error is SecurityException || error is OutOfMemoryError) {
                return false
            }
            if (error.javaClass.simpleName == "SQLiteFullException") {
                return false
            }
            return error is SQLException
        }

        private fun buildDatabase(
            appContext: Context,
            validateCipherBeforeOpen: Boolean = true
        ): AppDatabase {
            StartupTracer.beginSection("Startup:AppDatabase.buildDatabase")
            try {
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

            if (!preloadNativeSqlCipher()) {
                _integrityStatus.value = DatabaseIntegrityStatus.NativeCryptoLoadError(
                    nativeSqlCipherFailureMessage ?: "Native SQLCipher library failed to load"
                )
                return Room.inMemoryDatabaseBuilder(appContext, AppDatabase::class.java)
                    .build()
            }

            val dbKey = try {
                DatabaseKeyManager.getDatabaseKey(appContext)
            } catch (e: TransientKeystoreException) {
                // Keep wrapped key & on-disk encrypted DB intact; expose recovery state
                _integrityStatus.value = DatabaseIntegrityStatus.TransientKeystoreError(
                    e.message ?: "Android Keystore temporarily unavailable"
                )
                return Room.inMemoryDatabaseBuilder(appContext, AppDatabase::class.java)
                    .build()
            }

            val rawKeyBytes = SqlCipherIntegrityHelper.toRawKeyBytes(dbKey)
            try {
                val dbFile = appContext.getDatabasePath(DATABASE_NAME)
                val isNewDb = !dbFile.exists() || dbFile.length() == 0L
                val useRawKey = if (isNewDb && !validateCipherBeforeOpen) {
                    _integrityStatus.value = DatabaseIntegrityStatus.Healthy
                    true
                } else if (!validateCipherBeforeOpen &&
                    SqlCipherIntegrityHelper.isRawKeyEnabled(appContext) &&
                    !isPlaintextDatabase(dbFile)
                ) {
                    _integrityStatus.value = DatabaseIntegrityStatus.Healthy
                    true
                } else {
                    ensureDatabaseIntegrity(appContext, dbKey)
                }

                val openKey = if (useRawKey) rawKeyBytes else dbKey
                val db = openEncryptedRoomDatabase(appContext, openKey)
                return try {
                    db.openHelper.writableDatabase.query("SELECT 1").use { it.moveToFirst() }
                    if (isNewDb && useRawKey) {
                        SqlCipherIntegrityHelper.setRawKeyEnabled(appContext, true)
                    }
                    db
                } catch (openError: Throwable) {
                    try { db.close() } catch (_: Throwable) {}
                    if (openError is CancellationException) throw openError
                    if (openError is UnsatisfiedLinkError) {
                        _integrityStatus.value = DatabaseIntegrityStatus.NativeCryptoLoadError(
                            openError.message ?: "Native SQLCipher library failed to load"
                        )
                        return Room.inMemoryDatabaseBuilder(appContext, AppDatabase::class.java).build()
                    }
                    if (!validateCipherBeforeOpen && dbFile.exists() && isRecoverableSqlCipherOpenFailure(openError)) {
                        val recoveredUseRawKey = ensureDatabaseIntegrity(appContext, dbKey)
                        val retried = openEncryptedRoomDatabase(appContext, if (recoveredUseRawKey) rawKeyBytes else dbKey)
                        try {
                            retried.openHelper.writableDatabase.query("SELECT 1").use { it.moveToFirst() }
                            return retried
                        } catch (retryError: Throwable) {
                            try { retried.close() } catch (_: Throwable) {}
                            throw retryError
                        }
                    }
                    throw openError
                }
            } finally {
                Arrays.fill(rawKeyBytes, 0.toByte())
                Arrays.fill(dbKey, 0.toByte())
            }
            } finally {
                StartupTracer.endSectionOnly()
            }
        }

        internal fun ensureDatabaseIntegrity(appContext: Context, dbKey: ByteArray): Boolean {
            return SqlCipherIntegrityHelper.ensureDatabaseIntegrity(appContext, dbKey) { status ->
                _integrityStatus.value = status
            }
        }

        internal fun quarantineDatabaseFiles(dbFile: File): String =
            SqlCipherIntegrityHelper.quarantineDatabaseFiles(dbFile)

        internal fun isPlaintextDatabase(dbFile: File): Boolean =
            SqlCipherIntegrityHelper.isPlaintextDatabase(dbFile)
    }
}