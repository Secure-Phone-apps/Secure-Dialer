/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.viewmodel

import android.os.SystemClock
import io.github.securephoneapps.securedialer.DialerRepository
import io.github.securephoneapps.securedialer.fetchAvailableAccounts
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.PRIVATE_VAULT_ACCOUNT_TYPE
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.ContactAccount
import io.github.securephoneapps.securedialer.model.LabeledAddress
import io.github.securephoneapps.securedialer.model.LabeledEmail
import io.github.securephoneapps.securedialer.model.LabeledNumber
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class DialerContactsCoordinator(
    private val repository: DialerRepository,
    private val scope: CoroutineScope,
    private val availableAccounts: MutableList<ContactAccount>,
    private val defaultAccountName: () -> String,
    private val defaultAccountType: () -> String
) {
    companion object {
        private const val SYNC_COALESCE_WINDOW_MS = 1_500L
    }

    private var isObserving = false
    private val syncCoalesceLock = Any()
    private var lastNonForcedCallLogSyncMs: Long = Long.MIN_VALUE
    private var lastNonForcedContactsSyncMs: Long = Long.MIN_VALUE

    private fun shouldDispatchCallLogSync(force: Boolean): Boolean {
        if (force) return true
        val nowMs = try {
            SystemClock.elapsedRealtime()
        } catch (_: Throwable) {
            return true
        }
        synchronized(syncCoalesceLock) {
            val prev = lastNonForcedCallLogSyncMs
            if (prev != Long.MIN_VALUE && (nowMs - prev) in 0L until SYNC_COALESCE_WINDOW_MS) {
                return false
            }
            lastNonForcedCallLogSyncMs = nowMs
            return true
        }
    }

    private fun shouldDispatchContactsSync(force: Boolean): Boolean {
        if (force) return true
        val nowMs = try {
            SystemClock.elapsedRealtime()
        } catch (_: Throwable) {
            return true
        }
        synchronized(syncCoalesceLock) {
            val prev = lastNonForcedContactsSyncMs
            if (prev != Long.MIN_VALUE && (nowMs - prev) in 0L until SYNC_COALESCE_WINDOW_MS) {
                return false
            }
            lastNonForcedContactsSyncMs = nowMs
            return true
        }
    }

    fun startDataSyncAndObservation() {
        if (isObserving) return
        isObserving = true

        syncData(force = false)
        refreshAvailableAccounts()

        repository.startObservingChanges(
            onContactsChanged = {
                syncContacts(force = false)
                refreshAvailableAccounts()
            },
            onCallLogsChanged = {
                syncCallLogs(force = false)
            }
        )
    }

    fun stopObserving() {
        isObserving = false
        synchronized(syncCoalesceLock) {
            lastNonForcedCallLogSyncMs = Long.MIN_VALUE
            lastNonForcedContactsSyncMs = Long.MIN_VALUE
        }
        repository.stopObservingChanges()
    }

    fun refreshAvailableAccounts() {
        scope.launch(Dispatchers.IO) {
            try {
                val accounts = repository.fetchAvailableAccounts()
                kotlinx.coroutines.withContext(Dispatchers.Main.immediate) {
                    availableAccounts.clear()
                    availableAccounts.addAll(accounts)
                }
            } catch (_: Exception) {}
        }
    }

    fun syncData(force: Boolean = true) {
        syncCallLogs(force)
        syncContacts(force)
    }

    fun syncContacts(force: Boolean = false) {
        if (!shouldDispatchContactsSync(force)) return
        scope.launch(Dispatchers.IO) {
            try {
                repository.syncContacts(force)
            } catch (_: Exception) {}
        }
    }

    fun syncCallLogs(force: Boolean = false) {
        if (!shouldDispatchCallLogSync(force)) return
        scope.launch(Dispatchers.IO) {
            try {
                repository.syncCallLogs(force)
            } catch (_: Exception) {}
        }
    }

    fun addContact(
        name: String,
        number: String,
        label: String,
        email: String = "",
        accountName: String = "",
        accountType: String = ""
    ) {
        scope.launch {
            repository.addContact(name, number, label, email, accountName, accountType)
            refreshAvailableAccounts()
        }
    }

    fun addContactWithDetails(
        name: String,
        numbers: List<LabeledNumber>,
        emails: List<LabeledEmail> = emptyList(),
        addresses: List<LabeledAddress> = emptyList(),
        accountName: String = "",
        accountType: String = "",
        note: String = "",
        saveToPrivateVault: Boolean = false
    ) {
        scope.launch {
            repository.addContactWithDetails(
                name = name,
                numbers = numbers,
                emails = emails,
                addresses = addresses,
                accountName = accountName,
                accountType = accountType,
                note = note,
                saveToPrivateVault = saveToPrivateVault || accountType == PRIVATE_VAULT_ACCOUNT_TYPE
            )
            refreshAvailableAccounts()
        }
    }

    fun updateContactWithDetails(
        oldContact: Contact,
        name: String,
        numbers: List<LabeledNumber>,
        emails: List<LabeledEmail> = emptyList(),
        addresses: List<LabeledAddress> = emptyList(),
        accountName: String = "",
        accountType: String = "",
        note: String? = null
    ) {
        scope.launch {
            repository.updateContactWithDetails(
                oldContact = oldContact,
                name = name,
                numbers = numbers,
                emails = emails,
                addresses = addresses,
                accountName = accountName,
                accountType = accountType,
                note = note
            )
            refreshAvailableAccounts()
        }
    }

    fun updateContactNumbers(
        contact: Contact,
        numbers: List<LabeledNumber>
    ) {
        updateContactWithDetails(
            oldContact = contact,
            name = contact.name,
            numbers = numbers,
            emails = contact.getAllEmails(),
            addresses = contact.getAllAddresses(),
            accountName = contact.accountName,
            accountType = contact.accountType,
            note = contact.note
        )
    }

    fun deleteContacts(contacts: List<Contact>, onComplete: (Int) -> Unit = {}) {
        scope.launch {
            val count = repository.deleteContacts(contacts)
            refreshAvailableAccounts()
            onComplete(count)
        }
    }

    fun moveContactsToPrivateVault(contacts: List<Contact>, onComplete: (Int) -> Unit = {}) {
        scope.launch {
            val moved = repository.moveContactsToPrivateVault(contacts)
            refreshAvailableAccounts()
            onComplete(moved)
        }
    }

    fun exportPrivateContactToSystem(contact: Contact, onComplete: () -> Unit = {}) {
        scope.launch {
            repository.exportPrivateContactToSystem(
                contact = contact,
                accountName = defaultAccountName(),
                accountType = defaultAccountType()
            )
            refreshAvailableAccounts()
            onComplete()
        }
    }

    fun deleteContact(number: String) {
        scope.launch {
            repository.deleteContact(number)
            refreshAvailableAccounts()
        }
    }

    fun deleteCallLog(id: Int) {
        scope.launch { repository.deleteCallLog(id) }
    }

    fun clearAllCallLogs() {
        scope.launch { repository.clearAllCallLogs() }
    }

    fun toggleFavorite(contact: Contact, isFavorite: Boolean) {
        scope.launch { repository.toggleFavorite(contact, isFavorite) }
    }

    fun toggleFavorite(number: String, isFavorite: Boolean) {
        scope.launch { repository.toggleFavorite(number, isFavorite) }
    }

    suspend fun getCallHistoryByNumber(number: String): List<CallRecord> =
        repository.getCallHistoryByNumber(number)
}
