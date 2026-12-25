/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.content.Context
import android.provider.ContactsContract
import androidx.room.withTransaction
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.data.DialerDao
import io.github.securephoneapps.securedialer.model.*

internal object DialerContactMutationHelper {

    suspend fun addContactWithDetails(
        context: Context,
        dao: DialerDao,
        name: String,
        numbers: List<LabeledNumber>,
        emails: List<LabeledEmail>,
        addresses: List<LabeledAddress>,
        accountName: String,
        accountType: String,
        note: String,
        organization: String,
        title: String,
        birthday: String,
        website: String,
        nickname: String,
        saveToPrivateVault: Boolean,
        syncAfter: Boolean,
        onSyncContacts: suspend () -> Unit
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
        if (syncAfter) onSyncContacts()
    }

    suspend fun updateContactWithDetails(
        context: Context,
        dao: DialerDao,
        oldContact: Contact,
        name: String,
        numbers: List<LabeledNumber>,
        emails: List<LabeledEmail>,
        addresses: List<LabeledAddress>,
        accountName: String,
        accountType: String,
        note: String?,
        onAddFallback: suspend (saveToPrivateVault: Boolean) -> Unit,
        onMoveToPrivateVault: suspend (List<Contact>) -> Int,
        onToggleFavorite: suspend (String, Boolean) -> Unit,
        onSyncContacts: suspend () -> Unit
    ) {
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
            return
        }

        if (!oldContact.isPrivateVault && targetIsPrivate) {
            val updatedPrimary = numbers.firstOrNull { it.isPrimary }?.number
                ?: numbers.firstOrNull()?.number
                ?: oldContact.number
            val norm = extractPhoneDigits(updatedPrimary)
            onMoveToPrivateVault(
                listOf(
                    oldContact.copy(
                        number = updatedPrimary,
                        name = name,
                        numbers = numbers,
                        emails = emails,
                        addresses = addresses,
                        note = note ?: oldContact.note,
                        normalizedNumber = norm,
                        numberSuffix7 = norm.takeLast(7),
                        sortKeyFirst = computeContactSortKey(name, lastNameFirst = false),
                        sortKeyLast = computeContactSortKey(name, lastNameFirst = true)
                    )
                )
            )
            return
        }

        val rawId = DialerContactProviderHelper.resolveEditableRawContactId(context, oldContact)
        if (rawId == null || rawId <= 0L) {
            onAddFallback(targetIsPrivate)
            if (oldContact.favorite) {
                val primaryNum = numbers.firstOrNull()?.number ?: oldContact.number
                if (primaryNum.isNotBlank()) onToggleFavorite(primaryNum, true)
            }
            if (oldContact.isPrivateVault && !targetIsPrivate) {
                dao.deletePrivateContactById(-oldContact.id)
            }
            return
        }

        val (givenName, familyName) = DialerContactProviderHelper.splitFullNameParts(name)
        val ops = DialerContactProviderHelper.buildUpdateContactOps(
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

        val batchApplied = try {
            context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            true
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) {
                android.util.Log.w("ContactMutation", "Batch update failed", e)
            }
            false
        }
        if (batchApplied) {
            onSyncContacts()
        }
    }

    suspend fun deleteContacts(
        context: Context,
        dao: DialerDao,
        contacts: List<Contact>,
        onRecordDeleted: (Set<Long>, Set<Long>) -> Unit,
        onSyncContacts: suspend () -> Unit
    ): Int {
        if (contacts.isEmpty()) return 0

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
                onRecordDeleted = onRecordDeleted,
                onSyncContacts = onSyncContacts
            )
        }

        return contacts.size
    }

    suspend fun moveContactsToPrivateVault(
        context: Context,
        db: AppDatabase,
        dao: DialerDao,
        contacts: List<Contact>,
        onRecordDeleted: (Set<Long>, Set<Long>) -> Unit,
        onSyncContacts: suspend () -> Unit
    ): Int {
        val candidates = contacts.filter { !it.isPrivateVault }
        if (candidates.isEmpty()) return 0

        val privateEntities = candidates.map { it.toPrivateContact(preserveLocalId = false) }
        val insertedIds = db.withTransaction {
            dao.insertPrivateContacts(privateEntities)
        }
        if (insertedIds.size != candidates.size) return 0

        DialerContactProviderHelper.deleteSystemContactsCleanly(
            context = context,
            dao = dao,
            systemContacts = candidates,
            onRecordDeleted = onRecordDeleted,
            onSyncContacts = onSyncContacts
        )
        return candidates.size
    }

    suspend fun deleteContactByNumber(
        context: Context,
        dao: DialerDao,
        number: String,
        onDeleteContact: suspend (Contact) -> Unit,
        onSyncContacts: suspend () -> Unit
    ) {
        val contact = dao.getContactByNumber(number)
        if (contact != null) {
            onDeleteContact(contact)
            return
        }
        try {
            DialerContactProviderHelper.getContactIdFromNumber(context, number)?.let { id ->
                context.contentResolver.delete(
                    ContactsContract.RawContacts.CONTENT_URI,
                    "${ContactsContract.RawContacts.CONTACT_ID} = ?",
                    arrayOf(id)
                )
            }
        } catch (_: Exception) {}
        onSyncContacts()
    }

    suspend fun toggleFavoriteByNumber(
        context: Context,
        dao: DialerDao,
        number: String,
        isFavorite: Boolean
    ) {
        DialerContactProviderHelper.updateSystemContactStarred(context, number, isFavorite)
        dao.getContactByNumber(number)?.let { matched ->
            if (matched.isPrivateVault && matched.id < 0L) {
                dao.updatePrivateFavoriteById(-matched.id, isFavorite)
            } else {
                dao.updateContact(matched.copy(favorite = isFavorite))
            }
        }
    }
}
