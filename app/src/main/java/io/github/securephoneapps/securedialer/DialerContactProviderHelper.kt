/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import io.github.securephoneapps.securedialer.data.DialerDao
import io.github.securephoneapps.securedialer.model.*
import io.github.securephoneapps.securedialer.util.PhoneFormatHelper

internal object DialerContactProviderHelper {

    fun splitFullNameParts(fullName: String): Pair<String, String> =
        DialerContactBatchOpsBuilder.splitFullNameParts(fullName)

    fun buildPrivateContactEntity(
        id: Long = 0L,
        name: String,
        numbers: List<LabeledNumber>,
        emails: List<LabeledEmail>,
        addresses: List<LabeledAddress>,
        note: String,
        favorite: Boolean = false,
        photoUri: String = ""
    ): PrivateContact = DialerContactBatchOpsBuilder.buildPrivateContactEntity(
        id = id,
        name = name,
        numbers = numbers,
        emails = emails,
        addresses = addresses,
        note = note,
        favorite = favorite,
        photoUri = photoUri
    )

    fun buildCombinedPrivateNote(
        context: Context,
        note: String,
        organization: String,
        title: String,
        birthday: String,
        website: String,
        nickname: String
    ): String = DialerContactBatchOpsBuilder.buildCombinedPrivateNote(
        context = context,
        note = note,
        organization = organization,
        title = title,
        birthday = birthday,
        website = website,
        nickname = nickname
    )

    fun buildInsertContactOps(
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
        nickname: String
    ): ArrayList<ContentProviderOperation> = DialerContactBatchOpsBuilder.buildInsertContactOps(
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

    fun buildUpdateContactOps(
        rawContactId: Long,
        existingNameDataId: Long?,
        displayName: String,
        givenName: String,
        familyName: String,
        numbers: List<LabeledNumber>,
        emails: List<LabeledEmail>,
        addresses: List<LabeledAddress>,
        note: String? = null
    ): ArrayList<ContentProviderOperation> = DialerContactBatchOpsBuilder.buildUpdateContactOps(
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

    fun resolveEditableRawContactId(context: Context, contact: Contact): Long? {
        try {
            if (contact.rawContactId > 0L) {
                context.contentResolver.query(
                    ContactsContract.RawContacts.CONTENT_URI,
                    arrayOf(ContactsContract.RawContacts._ID, ContactsContract.RawContacts.ACCOUNT_TYPE),
                    "${ContactsContract.RawContacts._ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
                    arrayOf(contact.rawContactId.toString()),
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val accType = cursor.getString(1) ?: ""
                        if (!accType.contains("whatsapp", ignoreCase = true)) {
                            return cursor.getLong(0)
                        }
                    }
                }
            }

            val contactIdStr = if (contact.contactId > 0L) contact.contactId.toString() else getContactIdFromNumber(context, contact.number)
            if (!contactIdStr.isNullOrBlank()) {
                context.contentResolver.query(
                    ContactsContract.RawContacts.CONTENT_URI,
                    arrayOf(ContactsContract.RawContacts._ID, ContactsContract.RawContacts.ACCOUNT_TYPE),
                    "${ContactsContract.RawContacts.CONTACT_ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
                    arrayOf(contactIdStr),
                    null
                )?.use { cursor ->
                    var fallbackId: Long? = null
                    while (cursor.moveToNext()) {
                        val rawId = cursor.getLong(0)
                        val accType = cursor.getString(1) ?: ""
                        if (!accType.contains("whatsapp", ignoreCase = true)) {
                            return rawId
                        }
                        if (fallbackId == null) fallbackId = rawId
                    }
                    return fallbackId
                }
            }
        } catch (_: Exception) {}
        return null
    }

    fun findStructuredNameDataId(context: Context, rawContactId: Long): Long? {
        return try {
            context.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(ContactsContract.Data._ID),
                "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                arrayOf(rawContactId.toString(), ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun buildBatchDeleteOperations(
        context: Context,
        contacts: List<Contact>
    ): ArrayList<ContentProviderOperation> =
        DialerContactBatchOpsBuilder.buildBatchDeleteOperations(context, contacts)

    suspend fun resolveContactByNumber(
        context: Context,
        dao: DialerDao,
        number: String,
        fallbackName: String = ""
    ): Contact? {
        if (number.isBlank()) return null
        ContactCache.getContact(number)?.let { return it }

        try {
            val fastHit = dao.getContactByNumber(number)
            if (fastHit != null && (fallbackName.isBlank() || fastHit.name.equals(fallbackName, ignoreCase = true))) {
                return fastHit
            }
        } catch (_: Exception) {}

        val allContacts = try {
            dao.getAllContactsList()
        } catch (_: Exception) {
            emptyList()
        }
        if (allContacts.isEmpty()) return null

        val targetDialable = number.filter { it.isDigit() || it == '+' }
        val targetDigits = number.filter { it.isDigit() }
        val candidates = allContacts.filter { contact ->
            val contactNumbers = contact.getAllNumbers().map { it.number } + contact.number
            contactNumbers.any { candidate ->
                if (candidate.isBlank()) {
                    false
                } else if (candidate == number) {
                    true
                } else if (targetDialable.isNotEmpty() && candidate.filter { it.isDigit() || it == '+' } == targetDialable) {
                    true
                } else {
                    PhoneFormatHelper.isSameCaller(candidate, number, context) ||
                        (targetDigits.length >= 7 && candidate.filter { it.isDigit() }.let { cd ->
                            cd.length >= 7 && (cd.endsWith(targetDigits.takeLast(7)) || targetDigits.endsWith(cd.takeLast(7)))
                        })
                }
            }
        }
        if (candidates.isEmpty()) return null
        if (fallbackName.isNotBlank()) {
            candidates.firstOrNull { it.name.equals(fallbackName, ignoreCase = true) }?.let { return it }
        }
        return candidates.firstOrNull()
    }

    private fun queryRemainingRawContactIds(
        context: Context,
        contactIds: Set<Long>,
        rawIds: Set<Long>
    ): List<Long> {
        if (contactIds.isEmpty() && rawIds.isEmpty()) return emptyList()
        val found = linkedSetOf<Long>()
        val notDeleted = "(${ContactsContract.RawContacts.DELETED} = 0 OR ${ContactsContract.RawContacts.DELETED} IS NULL)"

        contactIds.chunked(100).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            val args = chunk.map { it.toString() }.toTypedArray()
            try {
                context.contentResolver.query(
                    ContactsContract.RawContacts.CONTENT_URI,
                    arrayOf(ContactsContract.RawContacts._ID),
                    "${ContactsContract.RawContacts.CONTACT_ID} IN ($placeholders) AND $notDeleted",
                    args,
                    null
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        cursor.getLong(0).takeIf { it > 0L }?.let { found.add(it) }
                    }
                }
            } catch (_: Exception) {}
        }

        rawIds.chunked(100).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            val args = chunk.map { it.toString() }.toTypedArray()
            try {
                context.contentResolver.query(
                    ContactsContract.RawContacts.CONTENT_URI,
                    arrayOf(ContactsContract.RawContacts._ID),
                    "${ContactsContract.RawContacts._ID} IN ($placeholders) AND $notDeleted",
                    args,
                    null
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        cursor.getLong(0).takeIf { it > 0L }?.let { found.add(it) }
                    }
                }
            } catch (_: Exception) {}
        }
        return found.toList()
    }

    suspend fun deleteSystemContactsCleanly(
        context: Context,
        dao: DialerDao,
        systemContacts: List<Contact>,
        onRecordDeleted: (Set<Long>, Set<Long>) -> Unit,
        onSyncContacts: suspend () -> Unit
    ) {
        if (systemContacts.isEmpty()) return

        val resolvedContactIds = linkedSetOf<Long>()
        val resolvedRawIds = linkedSetOf<Long>()
        val systemCacheIds = linkedSetOf<Long>()

        for (contact in systemContacts) {
            if (contact.isPrivateVault) continue
            if (contact.id > 0L) systemCacheIds.add(contact.id)
            if (contact.contactId > 0L) resolvedContactIds.add(contact.contactId)
            if (contact.rawContactId > 0L) resolvedRawIds.add(contact.rawContactId)

            val candidateNumbers = (contact.getAllNumbers().map { it.number } + contact.number)
                .filter { it.isNotBlank() }
                .distinct()
            for (num in candidateNumbers) {
                getContactIdFromNumber(context, num)?.toLongOrNull()?.takeIf { it > 0L }?.let { cid ->
                    resolvedContactIds.add(cid)
                }
            }
            if (contact.contactId == 0L && contact.id > 0L && contact.rawContactId == 0L) {
                resolvedContactIds.add(contact.id)
            }
        }

        onRecordDeleted(resolvedContactIds, resolvedRawIds)

        val ops = buildBatchDeleteOperations(context, systemContacts)
        ops.chunked(150).forEach { batch ->
            try {
                context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ArrayList(batch))
            } catch (_: Exception) {
                for (singleOp in batch) {
                    try {
                        context.contentResolver.applyBatch(ContactsContract.AUTHORITY, arrayListOf(singleOp))
                    } catch (_: Exception) {}
                }
            }
        }

        val remainingRawIds = queryRemainingRawContactIds(context, resolvedContactIds, resolvedRawIds)
        for (rawId in remainingRawIds) {
            try {
                context.contentResolver.delete(
                    ContactsContract.RawContacts.CONTENT_URI,
                    "${ContactsContract.RawContacts._ID} = ?",
                    arrayOf(rawId.toString())
                )
            } catch (_: Exception) {}
        }

        for (cid in resolvedContactIds) {
            try {
                val contactUri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_URI, cid.toString())
                context.contentResolver.delete(contactUri, null, null)
            } catch (_: Exception) {
                try {
                    context.contentResolver.delete(
                        ContactsContract.Contacts.CONTENT_URI,
                        "${ContactsContract.Contacts._ID} = ?",
                        arrayOf(cid.toString())
                    )
                } catch (_: Exception) {}
            }
        }

        if (systemCacheIds.isNotEmpty()) {
            systemCacheIds.toList().chunked(500).forEach { chunk ->
                dao.deleteContactsByIds(chunk)
            }
        }
        if (resolvedContactIds.isNotEmpty()) {
            resolvedContactIds.toList().chunked(500).forEach { chunk ->
                dao.deleteContactsByContactIds(chunk)
            }
        }
        onSyncContacts()
    }

    fun getContactIdFromNumber(context: Context, number: String): String? {
        if (number.isBlank()) return null
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup._ID),
                null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) return cursor.getString(0)
            }

            val phoneUri = Phone.CONTENT_URI
            val cleanedNumber = number.filter { it.isDigit() }
            val selection = "${Phone.NUMBER} = ? OR ${Phone.NORMALIZED_NUMBER} = ? OR REPLACE(REPLACE(REPLACE(REPLACE(${Phone.NUMBER}, ' ', ''), '-', ''), '(', ''), ')', '') = ?"
            val selectionArgs = arrayOf(number, number, cleanedNumber)
            context.contentResolver.query(
                phoneUri,
                arrayOf(Phone.CONTACT_ID),
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) return cursor.getString(0)
            }

            if (cleanedNumber.length >= 7) {
                context.contentResolver.query(
                    phoneUri,
                    arrayOf(Phone.CONTACT_ID),
                    "${Phone.NUMBER} LIKE ?",
                    arrayOf("%${cleanedNumber.takeLast(7)}"),
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            } else null
        } catch (_: Exception) {
            null
        }
    }

    fun updateSystemContactStarred(context: Context, number: String, isFavorite: Boolean) {
        try {
            getContactIdFromNumber(context, number)?.let { contactId ->
                val values = ContentValues().apply { put(ContactsContract.Contacts.STARRED, if (isFavorite) 1 else 0) }
                context.contentResolver.update(
                    ContactsContract.Contacts.CONTENT_URI,
                    values,
                    "${ContactsContract.Contacts._ID} = ?",
                    arrayOf(contactId)
                )
            }
        } catch (_: Exception) {}
    }
}
