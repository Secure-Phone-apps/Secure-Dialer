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

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentProviderOperation
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.model.*
import io.github.securephoneapps.securedialer.util.DebugLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class DialerRepository private constructor(rawContext: Context) {
    val context: Context = rawContext.applicationContext
    val db: AppDatabase
        get() = AppDatabase.getDatabase(context)
    val dao
        get() = db.dialerDao()
    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recentlyDeletedContactIds = ConcurrentHashMap<Long, Long>()
    private val recentlyDeletedRawIds = ConcurrentHashMap<Long, Long>()

    companion object {
        @SuppressLint("StaticFieldLeak") // Holds applicationContext only, never an Activity or View context
        @Volatile
        private var INSTANCE: DialerRepository? = null
        private const val TAG = "DialerRepository"
        private const val DELETED_TOMBSTONE_TTL_MS = 1500L

        fun getInstance(context: Context): DialerRepository {
            val appContext = context.applicationContext ?: context
            val current = INSTANCE
            if (current != null && current.context === appContext) {
                return current
            }
            return synchronized(this) {
                val locked = INSTANCE
                if (locked != null && locked.context === appContext) {
                    locked
                } else {
                    locked?.shutdown()
                    DialerRepository(appContext).also { INSTANCE = it }
                }
            }
        }

        operator fun invoke(context: Context): DialerRepository = getInstance(context)

        @VisibleForTesting
        internal fun resetForTesting() {
            synchronized(this) {
                INSTANCE?.shutdown()
                INSTANCE = null
            }
        }
    }

    suspend fun awaitDao() = AppDatabase.readyDatabaseFlow(context).first().dialerDao()

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeContactsForCache() {
        repositoryScope.launch {
            AppDatabase.readyDatabaseFlow(context)
                .flatMapLatest { database ->
                    database.dialerDao().getAllContactsFlow().map { contacts ->
                        database to contacts
                    }
                }
                .retryWhen { cause, attempt ->
                    if (cause is CancellationException) {
                        false
                    } else {
                        DebugLog.w(TAG, "observeContactsForCache stream failed; retrying", cause)
                        delay((1000L * (attempt + 1)).coerceAtMost(10_000L))
                        true
                    }
                }
                .collectLatest { (database, contacts) ->
                    val freshSettings = try {
                        database.dialerDao().getAllSettingsList()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        DebugLog.w(TAG, "Failed loading settings while refreshing ContactCache", e)
                        emptyList()
                    }
                    try {
                        ContactCache.updateContacts(contacts, context, freshSettings)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        DebugLog.w(TAG, "Failed updating ContactCache from contacts flow", e)
                    }
                    try {
                        val hasContactsPermission = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.READ_CONTACTS
                        ) == PackageManager.PERMISSION_GRANTED
                        DialerSyncCoordinator.reResolveStoredCallLogs(
                            context = context,
                            db = database,
                            dao = database.dialerDao(),
                            allowClearingUnmatchedNames = hasContactsPermission
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        DebugLog.w(TAG, "Failed re-resolving call logs after contact update", e)
                    }
                }
        }
    }

    init {
        observeContactsForCache()
    }

    fun shutdown() {
        stopObservingChanges()
        repositoryScope.cancel()
    }

    // --- Paging & Flows ---

    @OptIn(ExperimentalCoroutinesApi::class)
    fun getContactsPaged(query: String, accountName: String = "", isLastNameFirst: Boolean = false): Flow<PagingData<Contact>> {
        val sanitizedQuery = query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        return AppDatabase.readyDatabaseFlow(context).flatMapLatest { database ->
            val currentDao = database.dialerDao()
            Pager(
                config = PagingConfig(pageSize = 50, enablePlaceholders = false),
                pagingSourceFactory = {
                    if (query.isEmpty()) currentDao.getContactsPaged(accountName, isLastNameFirst)
                    else currentDao.searchContacts("%$sanitizedQuery%", accountName, isLastNameFirst)
                }
            ).flow
        }
    }

    fun getInitialFavoriteContacts(): List<Contact> = ContactCache.getSnapshotFavorites()
    fun getInitialAllContacts(): List<Contact> = ContactCache.getSnapshotContacts()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun getFavoriteContacts(isLastNameFirst: Boolean = false): Flow<List<Contact>> =
        AppDatabase.readyDatabaseFlow(context).flatMapLatest { it.dialerDao().getFavoriteContacts(isLastNameFirst) }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun getAllContactsFlow(isLastNameFirst: Boolean = false): Flow<List<Contact>> =
        AppDatabase.readyDatabaseFlow(context).flatMapLatest { it.dialerDao().getAllContactsFlow(isLastNameFirst) }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun getContactIndexEntriesFlow(accountName: String = "", isLastNameFirst: Boolean = false): Flow<List<ContactIndexEntry>> =
        AppDatabase.readyDatabaseFlow(context).flatMapLatest { it.dialerDao().getContactIndexEntries(accountName, isLastNameFirst) }

    suspend fun searchContactIndexEntries(
        query: String,
        accountName: String = "",
        isLastNameFirst: Boolean = false
    ): List<ContactIndexEntry> = withContext(Dispatchers.IO) {
        val sanitizedQuery = query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        awaitDao().searchContactIndexEntries("%$sanitizedQuery%", accountName, isLastNameFirst)
    }

    suspend fun getContactsByIds(ids: Collection<Long>): List<Contact> = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext emptyList()
        val currentDao = awaitDao()
        val resultById = HashMap<Long, Contact>(ids.size)
        val systemIds = ids.filter { it > 0L }.distinct()
        val privateIds = ids.filter { it < 0L }.map { -it }.distinct()
        systemIds.chunked(500).forEach { chunk ->
            currentDao.getSystemContactsByIds(chunk).forEach { contact ->
                resultById[contact.id] = contact
            }
        }
        privateIds.chunked(500).forEach { chunk ->
            currentDao.getPrivateContactsAsContactByIds(chunk).forEach { contact ->
                resultById[contact.id] = contact
            }
        }
        ids.mapNotNull { resultById[it] }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun getPrivateContactsCountFlow(): Flow<Int> =
        AppDatabase.readyDatabaseFlow(context).flatMapLatest { it.dialerDao().getPrivateContactsCountFlow() }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun getCallHistoryPaged(
        filterType: String = "",
        query: String = ""
    ): Flow<PagingData<CallRecord>> {
        val sanitizedQuery = query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        val finalQuery = if (sanitizedQuery.isEmpty()) "" else "%$sanitizedQuery%"
        return AppDatabase.readyDatabaseFlow(context).flatMapLatest { database ->
            val currentDao = database.dialerDao()
            Pager(
                config = PagingConfig(pageSize = 50, enablePlaceholders = false),
                pagingSourceFactory = { currentDao.getCallHistoryPaged(filterType, finalQuery) }
            ).flow
        }
    }

    suspend fun getCallRecordById(id: Int): CallRecord? = withContext(Dispatchers.IO) {
        awaitDao().getCallRecordById(id)
    }

    suspend fun getCallDashboardStats(sinceMs: Long = 0L): CallDashboardStats = withContext(Dispatchers.IO) {
        awaitDao().getCallDashboardStats(sinceMs)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun getCallDashboardStatsFlow(sinceMs: Long = 0L): Flow<CallDashboardStats> =
        AppDatabase.readyDatabaseFlow(context).flatMapLatest { it.dialerDao().getCallDashboardStatsFlow(sinceMs) }

    fun getInitialCallRecords(): List<CallRecord> = CallLogCache.getSnapshot()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun getAllCallHistoryFlow(): Flow<List<CallRecord>> = channelFlow {
        val dbEmitted = AtomicBoolean(false)
        val cacheJob = launch {
            CallLogCache.snapshotFlow.collect { cached ->
                if (!dbEmitted.get() && cached.isNotEmpty()) {
                    trySend(cached)
                }
            }
        }
        AppDatabase.readyDatabaseFlow(context)
            .flatMapLatest { it.dialerDao().getAllCallHistoryFlow() }
            .collect { records ->
                dbEmitted.set(true)
                cacheJob.cancel()
                if (records.isNotEmpty() || CallLogCache.isWarmedUp()) {
                    CallLogCache.update(records, context)
                }
                send(records)
            }
    }.flowOn(Dispatchers.IO)

    // --- Sync Logic ---

    private var contentObserver: ContentObserver? = null
    private val observerHandler = Handler(Looper.getMainLooper())
    private var throttleController: ObserverThrottleController? = null

    fun startObservingChanges(onChanged: () -> Unit) {
        startObservingChanges(
            onContactsChanged = onChanged,
            onCallLogsChanged = onChanged
        )
    }

    fun startObservingChanges(
        onContactsChanged: () -> Unit,
        onCallLogsChanged: () -> Unit
    ) {
        if (contentObserver != null) return
        try {
            val controller = ObserverThrottleController(
                scheduler = object : ObserverThrottleScheduler {
                    override fun postDelayed(delayMs: Long, action: Runnable): Any {
                        observerHandler.postDelayed(action, delayMs)
                        return action
                    }

                    override fun cancel(token: Any) {
                        (token as? Runnable)?.let { observerHandler.removeCallbacks(it) }
                    }
                }
            )
            controller.registerChannel(CHANNEL_CONTACTS, onContactsChanged)
            controller.registerChannel(CHANNEL_CALL_LOG, onCallLogsChanged)
            throttleController = controller

            val observer = object : ContentObserver(observerHandler) {
                override fun onChange(selfChange: Boolean) = onChange(selfChange, null)
                override fun onChange(selfChange: Boolean, uri: Uri?) {
                    routeChangedUriToChannels(uri).forEach(controller::onSignal)
                }
            }
            contentObserver = observer
            context.contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, observer)
            context.contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer)
        } catch (e: SecurityException) {
            DebugLog.w(TAG, "Missing permission to register ContentObserver", e)
            contentObserver?.let { observer ->
                try {
                    context.contentResolver.unregisterContentObserver(observer)
                } catch (unregEx: Exception) {
                    DebugLog.w(TAG, "Failed cleaning up partial ContentObserver", unregEx)
                }
            }
            contentObserver = null
            throttleController?.cancelAll()
            throttleController = null
        }
    }

    fun stopObservingChanges() {
        throttleController?.cancelAll()
        throttleController = null
        contentObserver?.let { observer ->
            try {
                context.contentResolver.unregisterContentObserver(observer)
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed to unregister ContentObserver", e)
            }
            contentObserver = null
        }
    }

    suspend fun syncContacts(force: Boolean = false) = withContext(Dispatchers.IO) {
        DialerSyncCoordinator.syncContacts(this@DialerRepository, context, db, dao, force, ::filterRecentlyDeleted)
    }

    suspend fun syncCallLogs(force: Boolean = false) = withContext(Dispatchers.IO) {
        DialerSyncCoordinator.syncCallLogs(this@DialerRepository, context, db, dao, force)
    }

    // --- Actions ---

    suspend fun addContact(
        name: String,
        number: String,
        label: String,
        email: String = "",
        accountName: String = "",
        accountType: String = "",
        note: String = "",
        saveToPrivateVault: Boolean = false
    ) {
        val numbers = if (number.isNotBlank()) listOf(LabeledNumber(number, label.ifBlank { "Mobile" }, true)) else emptyList()
        val emails = if (email.isNotBlank()) listOf(LabeledEmail(email, "Home")) else emptyList()
        addContactWithDetails(
            name = name,
            numbers = numbers,
            emails = emails,
            addresses = emptyList(),
            accountName = accountName,
            accountType = accountType,
            note = note,
            saveToPrivateVault = saveToPrivateVault || accountType == PRIVATE_VAULT_ACCOUNT_TYPE
        )
    }

    internal fun splitFullNameParts(fullName: String): Pair<String, String> =
        DialerContactProviderHelper.splitFullNameParts(fullName)

    suspend fun addContactWithDetails(
        name: String,
        numbers: List<LabeledNumber>,
        emails: List<LabeledEmail> = emptyList(),
        addresses: List<LabeledAddress> = emptyList(),
        accountName: String = "",
        accountType: String = "",
        note: String = "",
        organization: String = "",
        title: String = "",
        birthday: String = "",
        website: String = "",
        nickname: String = "",
        saveToPrivateVault: Boolean = false,
        syncAfter: Boolean = true
    ) = DialerContactMutationHelper.addContactWithDetails(
        context = context,
        dao = dao,
        name = name,
        numbers = numbers,
        emails = emails,
        addresses = addresses,
        accountName = accountName,
        accountType = accountType,
        note = note,
        organization = organization,
        title = title,
        birthday = birthday,
        website = website,
        nickname = nickname,
        saveToPrivateVault = saveToPrivateVault,
        syncAfter = syncAfter,
        onSyncContacts = { syncContacts(true) }
    )

    suspend fun updateContactWithDetails(
        oldContact: Contact,
        name: String,
        numbers: List<LabeledNumber>,
        emails: List<LabeledEmail> = emptyList(),
        addresses: List<LabeledAddress> = emptyList(),
        accountName: String = "",
        accountType: String = "",
        note: String? = null
    ) = withContext(Dispatchers.IO) {
        DialerContactMutationHelper.updateContactWithDetails(
            context = context,
            dao = dao,
            oldContact = oldContact,
            name = name,
            numbers = numbers,
            emails = emails,
            addresses = addresses,
            accountName = accountName,
            accountType = accountType,
            note = note,
            onAddFallback = { savePrivate ->
                addContactWithDetails(
                    name = name,
                    numbers = numbers,
                    emails = emails,
                    addresses = addresses,
                    accountName = accountName,
                    accountType = accountType,
                    note = note ?: oldContact.note,
                    saveToPrivateVault = savePrivate
                )
            },
            onMoveToPrivateVault = { moveContactsToPrivateVault(it) },
            onToggleFavorite = { num, fav -> toggleFavorite(num, fav) },
            onSyncContacts = { syncContacts(true) }
        )
    }

    internal fun buildUpdateContactOps(
        rawContactId: Long,
        existingNameDataId: Long?,
        displayName: String,
        givenName: String,
        familyName: String,
        numbers: List<LabeledNumber>,
        emails: List<LabeledEmail>,
        addresses: List<LabeledAddress>,
        note: String? = null
    ): ArrayList<ContentProviderOperation> = DialerContactProviderHelper.buildUpdateContactOps(
        rawContactId = rawContactId,
        existingNameDataId = existingNameDataId,
        displayName = displayName,
        givenName = givenName,
        familyName = familyName,
        numbers = numbers,
        emails = emails,
        addresses = addresses,
        note = note
    )

    internal fun buildBatchDeleteOperations(contacts: List<Contact>): ArrayList<ContentProviderOperation> =
        DialerContactProviderHelper.buildBatchDeleteOperations(context, contacts)

    internal fun recordRecentlyDeleted(
        contactIds: Collection<Long>,
        rawIds: Collection<Long>,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val expiresAt = nowMs + DELETED_TOMBSTONE_TTL_MS
        contactIds.filter { it > 0L }.forEach { recentlyDeletedContactIds[it] = expiresAt }
        rawIds.filter { it > 0L }.forEach { recentlyDeletedRawIds[it] = expiresAt }
    }

    internal fun filterRecentlyDeleted(
        contacts: List<Contact>,
        nowMs: Long = System.currentTimeMillis()
    ): List<Contact> {
        recentlyDeletedContactIds.entries.removeIf { it.value <= nowMs }
        recentlyDeletedRawIds.entries.removeIf { it.value <= nowMs }
        if (recentlyDeletedContactIds.isEmpty() && recentlyDeletedRawIds.isEmpty()) return contacts

        return contacts.filterNot { contact ->
            val cExpired = recentlyDeletedContactIds[contact.contactId]
            val rExpired = recentlyDeletedRawIds[contact.rawContactId]
            (cExpired != null && cExpired > nowMs) || (rExpired != null && rExpired > nowMs)
        }
    }

    suspend fun resolveContactByNumber(number: String, fallbackName: String = ""): Contact? =
        withContext(Dispatchers.IO) {
            DialerContactProviderHelper.resolveContactByNumber(context, dao, number, fallbackName)
        }

    suspend fun deleteContact(contact: Contact) {
        deleteContacts(listOf(contact))
    }

    suspend fun deleteContacts(contacts: List<Contact>): Int = withContext(Dispatchers.IO) {
        DialerContactMutationHelper.deleteContacts(
            context = context,
            dao = dao,
            contacts = contacts,
            onRecordDeleted = { cIds, rIds -> recordRecentlyDeleted(cIds, rIds) },
            onSyncContacts = { syncContacts(true) }
        )
    }

    suspend fun moveContactsToPrivateVault(contacts: List<Contact>): Int = withContext(Dispatchers.IO) {
        DialerContactMutationHelper.moveContactsToPrivateVault(
            context = context,
            db = db,
            dao = dao,
            contacts = contacts,
            onRecordDeleted = { cIds, rIds -> recordRecentlyDeleted(cIds, rIds) },
            onSyncContacts = { syncContacts(true) }
        )
    }

    suspend fun exportPrivateContactToSystem(
        contact: Contact,
        accountName: String = "",
        accountType: String = ""
    ) = withContext(Dispatchers.IO) {
        if (!contact.isPrivateVault) return@withContext
        addContactWithDetails(
            name = contact.name,
            numbers = contact.getAllNumbers(),
            emails = contact.getAllEmails(),
            addresses = contact.getAllAddresses(),
            accountName = accountName,
            accountType = accountType,
            note = contact.note,
            saveToPrivateVault = false,
            syncAfter = true
        )
    }

    suspend fun deleteContact(number: String) = DialerContactMutationHelper.deleteContactByNumber(
        context = context,
        dao = dao,
        number = number,
        onDeleteContact = ::deleteContact,
        onSyncContacts = { syncContacts() }
    )

    suspend fun deleteCallLog(id: Int) {
        CallLogCache.removeRecord(id, context)
        dao.deleteCallLog(id)
        try {
            context.contentResolver.delete(
                CallLog.Calls.CONTENT_URI,
                "${CallLog.Calls._ID} = ?",
                arrayOf(id.toString())
            )
        } catch (e: SecurityException) {
            DebugLog.w(TAG, "Missing permission to delete call log from system provider", e)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed to delete call log from system provider", e)
        }
    }

    suspend fun clearAllCallLogs() {
        CallLogCache.clear(context)
        dao.clearCallLogs()
        try {
            context.contentResolver.delete(CallLog.Calls.CONTENT_URI, null, null)
        } catch (e: SecurityException) {
            DebugLog.w(TAG, "Missing permission to clear system call logs", e)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed to clear system call logs", e)
        }
    }

    suspend fun getCallHistoryByNumber(number: String): List<CallRecord> = dao.getCallHistoryByNumber(number)

    suspend fun toggleFavorite(contact: Contact, isFavorite: Boolean) = withContext(Dispatchers.IO) {
        if (contact.isPrivateVault && contact.id < 0L) {
            dao.updatePrivateFavoriteById(-contact.id, isFavorite)
        } else {
            toggleFavorite(contact.number, isFavorite)
        }
    }

    suspend fun toggleFavorite(number: String, isFavorite: Boolean) =
        DialerContactMutationHelper.toggleFavoriteByNumber(context, dao, number, isFavorite)

    suspend fun insertManualCallRecord(
        name: String,
        number: String,
        type: CallType,
        durationSeconds: Long,
        simSlot: Int = 1
    ) = withContext(Dispatchers.IO) {
        DialerSyncCoordinator.insertManualCallRecord(context, dao, name, number, type, durationSeconds, simSlot)
    }
}