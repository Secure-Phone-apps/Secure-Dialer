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

package com.example

import android.content.ContentProviderOperation
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.CallLog
import android.provider.ContactsContract
import androidx.annotation.VisibleForTesting
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.room.withTransaction
import com.example.data.AppDatabase
import com.example.model.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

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
        @Volatile
        private var INSTANCE: DialerRepository? = null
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

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeContactsForCache() {
        repositoryScope.launch {
            // Room Flow immediately emits initial dataset and auto-rebinds if AppDatabase recovers post-Direct Boot
            try {
                AppDatabase.databaseGeneration
                    .flatMapLatest { dao.getAllContactsFlow() }
                    .collectLatest { contacts ->
                        val settings = dao.getAllSettingsList()
                        ContactCache.init(contacts, settings)
                    }
            } catch (_: Exception) {}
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

    fun getContactsPaged(query: String, accountName: String = "", isLastNameFirst: Boolean = false): Flow<PagingData<Contact>> {
        val sanitizedQuery = query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        return Pager(
            config = PagingConfig(pageSize = 50, enablePlaceholders = false),
            pagingSourceFactory = {
                if (query.isEmpty()) dao.getContactsPaged(accountName, isLastNameFirst)
                else dao.searchContacts("%$sanitizedQuery%", accountName, isLastNameFirst)
            }
        ).flow
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun getFavoriteContacts(isLastNameFirst: Boolean = false): Flow<List<Contact>> =
        AppDatabase.databaseGeneration.flatMapLatest { dao.getFavoriteContacts(isLastNameFirst) }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun getAllContactsFlow(isLastNameFirst: Boolean = false): Flow<List<Contact>> =
        AppDatabase.databaseGeneration.flatMapLatest { dao.getAllContactsFlow(isLastNameFirst) }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun getPrivateContactsCountFlow(): Flow<Int> =
        AppDatabase.databaseGeneration.flatMapLatest { dao.getPrivateContactsCountFlow() }

    fun getCallHistoryPaged(): Flow<PagingData<CallRecord>> {
        return Pager(
            config = PagingConfig(pageSize = 50, enablePlaceholders = false),
            pagingSourceFactory = { dao.getCallHistoryPaged() }
        ).flow
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun getAllCallHistoryFlow(): Flow<List<CallRecord>> =
        AppDatabase.databaseGeneration.flatMapLatest { dao.getAllCallHistoryFlow() }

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
                override fun onChange(selfChange: Boolean) {
                    onChange(selfChange, null)
                }

                override fun onChange(selfChange: Boolean, uri: Uri?) {
                    val targets = routeChangedUriToChannels(uri)
                    for (channel in targets) {
                        controller.onSignal(channel)
                    }
                }
            }
            contentObserver = observer
            context.contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, observer)
            context.contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer)
        } catch (_: SecurityException) {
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
            } catch (_: Exception) {}
            contentObserver = null
        }
    }

    suspend fun syncContacts(force: Boolean = false) = withContext(Dispatchers.IO) {
        DialerSyncCoordinator.syncContacts(this@DialerRepository, context, db, dao, force) { filterRecentlyDeleted(it) }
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
    ) {
        val isPrivate = saveToPrivateVault ||
                accountType == PRIVATE_VAULT_ACCOUNT_TYPE ||
                accountName == PRIVATE_VAULT_ACCOUNT_NAME

        if (isPrivate) {
            val combinedNote = DialerContactProviderHelper.buildCombinedPrivateNote(
                context = context,
                note = note,
                organization = organization,
                title = title,
                birthday = birthday,
                website = website,
                nickname = nickname
            )
            val entity = DialerContactProviderHelper.buildPrivateContactEntity(
                name = name,
                numbers = numbers,
                emails = emails,
                addresses = addresses,
                note = combinedNote
            )
            dao.insertPrivateContact(entity)
            return
        }

        val ops = DialerContactProviderHelper.buildInsertContactOps(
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
            nickname = nickname
        )
        try { context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops) } catch (_: Exception) {}
        if (syncAfter) syncContacts(true)
    }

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
        val targetIsPrivate = accountType == PRIVATE_VAULT_ACCOUNT_TYPE || accountName == PRIVATE_VAULT_ACCOUNT_NAME
        if (oldContact.isPrivateVault && (targetIsPrivate || accountType.isBlank())) {
            val localId = if (oldContact.id < 0L) -oldContact.id else oldContact.id
            val updated = DialerContactProviderHelper.buildPrivateContactEntity(
                id = localId,
                name = name,
                numbers = numbers,
                emails = emails,
                addresses = addresses,
                note = note ?: oldContact.note,
                favorite = oldContact.favorite,
                photoUri = oldContact.photoUri
            )
            dao.insertPrivateContact(updated)
            return@withContext
        }

        if (!oldContact.isPrivateVault && targetIsPrivate) {
            moveContactsToPrivateVault(listOf(oldContact.copy(
                name = name,
                numbers = numbers,
                emails = emails,
                addresses = addresses,
                note = note ?: oldContact.note
            )))
            return@withContext
        }

        val rawId = DialerContactProviderHelper.resolveEditableRawContactId(context, oldContact)
        if (rawId == null || rawId <= 0L) {
            addContactWithDetails(
                name = name,
                numbers = numbers,
                emails = emails,
                addresses = addresses,
                accountName = accountName,
                accountType = accountType,
                note = note ?: oldContact.note,
                saveToPrivateVault = targetIsPrivate
            )
            if (oldContact.favorite) {
                val primaryNum = numbers.firstOrNull()?.number ?: oldContact.number
                if (primaryNum.isNotBlank()) toggleFavorite(primaryNum, true)
            }
            if (oldContact.isPrivateVault && !targetIsPrivate) {
                dao.deletePrivateContactById(-oldContact.id)
            }
            return@withContext
        }

        val (givenName, familyName) = splitFullNameParts(name)
        val ops = buildUpdateContactOps(
            rawContactId = rawId,
            existingNameDataId = DialerContactProviderHelper.findStructuredNameDataId(context, rawId),
            displayName = name.trim(),
            givenName = givenName,
            familyName = familyName,
            numbers = numbers,
            emails = emails,
            addresses = addresses,
            note = note
        )

        try { context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops) } catch (_: Exception) {}
        syncContacts(true)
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
        if (contacts.isEmpty()) return@withContext 0

        val privateIds = contacts.filter { it.isPrivateVault && it.id < 0L }.map { -it.id }.distinct()
        val systemContacts = contacts.filter { !it.isPrivateVault }

        if (privateIds.isNotEmpty()) {
            privateIds.chunked(500).forEach { chunk ->
                dao.deletePrivateContactsByIds(chunk)
            }
        }

        if (systemContacts.isNotEmpty()) {
            DialerContactProviderHelper.deleteSystemContactsCleanly(
                context = context,
                dao = dao,
                systemContacts = systemContacts,
                onRecordDeleted = { cIds, rIds -> recordRecentlyDeleted(cIds, rIds) },
                onSyncContacts = { syncContacts(true) }
            )
        }

        contacts.size
    }

    suspend fun moveContactsToPrivateVault(contacts: List<Contact>): Int = withContext(Dispatchers.IO) {
        val candidates = contacts.filter { !it.isPrivateVault }
        if (candidates.isEmpty()) return@withContext 0

        val privateEntities = candidates.map { it.toPrivateContact(preserveLocalId = false) }
        val insertedIds = db.withTransaction {
            dao.insertPrivateContacts(privateEntities)
        }
        if (insertedIds.size != candidates.size) return@withContext 0

        DialerContactProviderHelper.deleteSystemContactsCleanly(
            context = context,
            dao = dao,
            systemContacts = candidates,
            onRecordDeleted = { cIds, rIds -> recordRecentlyDeleted(cIds, rIds) },
            onSyncContacts = { syncContacts(true) }
        )
        candidates.size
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

    suspend fun deleteContact(number: String) {
        val contact = dao.getContactByNumber(number)
        if (contact != null) {
            deleteContact(contact)
        } else {
            try {
                DialerContactProviderHelper.getContactIdFromNumber(context, number)?.let { id ->
                    context.contentResolver.delete(
                        ContactsContract.RawContacts.CONTENT_URI,
                        "${ContactsContract.RawContacts.CONTACT_ID} = ?",
                        arrayOf(id)
                    )
                }
            } catch (_: Exception) {}
            syncContacts()
        }
    }

    suspend fun deleteCallLog(id: Int) {
        dao.deleteCallLog(id)
        try {
            context.contentResolver.delete(
                CallLog.Calls.CONTENT_URI,
                "${CallLog.Calls._ID} = ?",
                arrayOf(id.toString())
            )
        } catch (_: Exception) {}
    }

    suspend fun clearAllCallLogs() {
        dao.clearCallLogs()
        try {
            context.contentResolver.delete(CallLog.Calls.CONTENT_URI, null, null)
        } catch (_: Exception) {}
    }

    suspend fun getCallHistoryByNumber(number: String): List<CallRecord> = dao.getCallHistoryByNumber(number)

    suspend fun toggleFavorite(contact: Contact, isFavorite: Boolean) = withContext(Dispatchers.IO) {
        if (contact.isPrivateVault && contact.id < 0L) {
            dao.updatePrivateFavoriteById(-contact.id, isFavorite)
        } else {
            toggleFavorite(contact.number, isFavorite)
        }
    }

    suspend fun toggleFavorite(number: String, isFavorite: Boolean) {
        DialerContactProviderHelper.updateSystemContactStarred(context, number, isFavorite)
        dao.getContactByNumber(number)?.let { matched ->
            if (matched.isPrivateVault && matched.id < 0L) {
                dao.updatePrivateFavoriteById(-matched.id, isFavorite)
            } else {
                dao.updateContact(matched.copy(favorite = isFavorite))
            }
        }
    }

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