/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example

import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import com.example.data.DialerDao
import com.example.model.*
import com.example.ui.theme.*
import com.example.util.PhoneFormatHelper
import java.util.Locale

internal object DialerContactProviderHelper {

    fun splitFullNameParts(fullName: String): Pair<String, String> {
        val trimmed = fullName.trim()
        if (trimmed.isEmpty()) return "" to ""
        if (trimmed.contains(",")) {
            val parts = trimmed.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size >= 2) {
                return parts.drop(1).joinToString(" ") to parts[0]
            }
        }
        val words = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return if (words.size <= 1) {
            trimmed to ""
        } else {
            words.dropLast(1).joinToString(" ") to words.last()
        }
    }

    fun buildPrivateContactEntity(
        id: Long = 0L,
        name: String,
        numbers: List<LabeledNumber>,
        emails: List<LabeledEmail>,
        addresses: List<LabeledAddress>,
        note: String,
        favorite: Boolean = false,
        photoUri: String = ""
    ): PrivateContact {
        val primaryNumber = numbers.firstOrNull { it.isPrimary }?.number
            ?: numbers.firstOrNull()?.number
            ?: ""
        val primaryLabel = numbers.firstOrNull { it.isPrimary }?.label
            ?: numbers.firstOrNull()?.label
            ?: "Mobile"
        val cleanName = name.trim().ifBlank { primaryNumber.ifBlank { "Unknown" } }
        val colors = listOf(AvatarBlue to AvatarBlueText, AvatarOrange to AvatarOrangeText, AvatarGreen to AvatarGreenText)
        val pair = colors[Math.abs(cleanName.hashCode()) % colors.size]
        return PrivateContact(
            id = id,
            number = primaryNumber,
            name = cleanName,
            label = primaryLabel,
            favorite = favorite,
            avatarText = getInitials(cleanName),
            avatarBgValue = pair.first.value.toLong(),
            avatarTextColorValue = pair.second.value.toLong(),
            t9Mapping = nameToT9(cleanName),
            email = emails.firstOrNull()?.email ?: "",
            photoUri = photoUri,
            accountName = PRIVATE_VAULT_ACCOUNT_NAME,
            accountType = PRIVATE_VAULT_ACCOUNT_TYPE,
            numbers = numbers,
            emails = emails,
            addresses = addresses,
            note = note.trim()
        )
    }

    fun buildCombinedPrivateNote(
        context: Context,
        note: String,
        organization: String,
        title: String,
        birthday: String,
        website: String,
        nickname: String
    ): String = buildString {
        if (note.isNotBlank()) append(note.trim())
        if (organization.isNotBlank() && !note.contains(organization.trim())) {
            if (isNotEmpty()) append("\n")
            append(context.getString(R.string.company_colon_prefix)).append(organization.trim())
        }
        if (title.isNotBlank() && !note.contains(title.trim())) {
            if (isNotEmpty()) append("\n")
            append(context.getString(R.string.title_colon_prefix)).append(title.trim())
        }
        if (birthday.isNotBlank() && !note.contains(birthday.trim())) {
            if (isNotEmpty()) append("\n")
            append(context.getString(R.string.birthday_colon_prefix)).append(birthday.trim())
        }
        if (website.isNotBlank() && !note.contains(website.trim())) {
            if (isNotEmpty()) append("\n")
            append(context.getString(R.string.website_colon_prefix)).append(website.trim())
        }
        if (nickname.isNotBlank() && !note.contains(nickname.trim())) {
            if (isNotEmpty()) append("\n")
            append(context.getString(R.string.nickname_colon_prefix)).append(nickname.trim())
        }
    }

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
    ): ArrayList<ContentProviderOperation> {
        val (givenName, familyName) = splitFullNameParts(name)
        val ops = arrayListOf<ContentProviderOperation>()
        val rawInsert = ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
        if (accountName.isNotBlank() && accountType.isNotBlank() && accountName != "Phone") {
            rawInsert.withValue(ContactsContract.RawContacts.ACCOUNT_NAME, accountName)
            rawInsert.withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, accountType)
        } else {
            rawInsert.withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
            rawInsert.withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
        }
        ops.add(rawInsert.build())
        ops.add(
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name.trim())
                .withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, givenName)
                .withValue(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, familyName)
                .build()
        )

        appendContactDetailInsertOps(
            ops = ops,
            rawContactId = null,
            backRefIndex = 0,
            numbers = numbers,
            emails = emails,
            addresses = addresses,
            note = note.takeIf { it.isNotBlank() },
            organization = organization.takeIf { it.isNotBlank() },
            title = title.takeIf { it.isNotBlank() },
            birthday = birthday.takeIf { it.isNotBlank() },
            website = website.takeIf { it.isNotBlank() },
            nickname = nickname.takeIf { it.isNotBlank() }
        )
        return ops
    }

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
    ): ArrayList<ContentProviderOperation> {
        val ops = arrayListOf<ContentProviderOperation>()

        if (existingNameDataId != null && existingNameDataId > 0L) {
            ops.add(
                ContentProviderOperation.newUpdate(ContactsContract.Data.CONTENT_URI)
                    .withSelection("${ContactsContract.Data._ID} = ?", arrayOf(existingNameDataId.toString()))
                    .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, displayName)
                    .withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, givenName)
                    .withValue(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, familyName)
                    .build()
            )
        } else {
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, displayName)
                    .withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, givenName)
                    .withValue(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, familyName)
                    .build()
            )
        }

        // Only replace phones, emails, postal addresses (and Note only if explicitly edited); preserve all other metadata rows
        if (note != null) {
            ops.add(
                ContentProviderOperation.newDelete(ContactsContract.Data.CONTENT_URI)
                    .withSelection(
                        "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} IN (?, ?, ?, ?)",
                        arrayOf(
                            rawContactId.toString(),
                            Phone.CONTENT_ITEM_TYPE,
                            ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE,
                            ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE,
                            ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE
                        )
                    )
                    .build()
            )
        } else {
            ops.add(
                ContentProviderOperation.newDelete(ContactsContract.Data.CONTENT_URI)
                    .withSelection(
                        "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} IN (?, ?, ?)",
                        arrayOf(
                            rawContactId.toString(),
                            Phone.CONTENT_ITEM_TYPE,
                            ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE,
                            ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE
                        )
                    )
                    .build()
            )
        }

        appendContactDetailInsertOps(
            ops = ops,
            rawContactId = rawContactId,
            backRefIndex = null,
            numbers = numbers,
            emails = emails,
            addresses = addresses,
            note = note?.trim()?.takeIf { it.isNotEmpty() }
        )

        return ops
    }

    private fun appendContactDetailInsertOps(
        ops: ArrayList<ContentProviderOperation>,
        rawContactId: Long?,
        backRefIndex: Int?,
        numbers: List<LabeledNumber>,
        emails: List<LabeledEmail>,
        addresses: List<LabeledAddress>,
        note: String? = null,
        organization: String? = null,
        title: String? = null,
        birthday: String? = null,
        website: String? = null,
        nickname: String? = null
    ) {
        fun baseDataInsert(): ContentProviderOperation.Builder {
            val builder = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
            if (rawContactId != null) {
                builder.withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId)
            } else if (backRefIndex != null) {
                builder.withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, backRefIndex)
            }
            return builder
        }

        for (numItem in numbers) {
            if (numItem.number.isBlank()) continue
            val phoneType = when (numItem.label.lowercase(Locale.ROOT)) {
                "work" -> Phone.TYPE_WORK
                "home" -> Phone.TYPE_HOME
                "other" -> Phone.TYPE_OTHER
                "main" -> Phone.TYPE_MAIN
                "mobile" -> Phone.TYPE_MOBILE
                else -> Phone.TYPE_CUSTOM
            }
            val builder = baseDataInsert()
                .withValue(ContactsContract.Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
                .withValue(Phone.NUMBER, numItem.number)
                .withValue(Phone.TYPE, phoneType)
            if (phoneType == Phone.TYPE_CUSTOM) {
                builder.withValue(Phone.LABEL, numItem.label)
            }
            if (numItem.isPrimary) {
                builder.withValue(Phone.IS_PRIMARY, 1)
            }
            ops.add(builder.build())
        }

        for (emailItem in emails) {
            if (emailItem.email.isBlank()) continue
            val emailType = when (emailItem.label.lowercase(Locale.ROOT)) {
                "work" -> ContactsContract.CommonDataKinds.Email.TYPE_WORK
                "other" -> ContactsContract.CommonDataKinds.Email.TYPE_OTHER
                else -> ContactsContract.CommonDataKinds.Email.TYPE_HOME
            }
            ops.add(
                baseDataInsert()
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, emailItem.email)
                    .withValue(ContactsContract.CommonDataKinds.Email.TYPE, emailType)
                    .build()
            )
        }

        for (addrItem in addresses) {
            if (addrItem.address.isBlank()) continue
            val addrType = when (addrItem.label.lowercase(Locale.ROOT)) {
                "work" -> ContactsContract.CommonDataKinds.StructuredPostal.TYPE_WORK
                "other" -> ContactsContract.CommonDataKinds.StructuredPostal.TYPE_OTHER
                else -> ContactsContract.CommonDataKinds.StructuredPostal.TYPE_HOME
            }
            ops.add(
                baseDataInsert()
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS, addrItem.address)
                    .withValue(ContactsContract.CommonDataKinds.StructuredPostal.TYPE, addrType)
                    .build()
            )
        }

        if (!note.isNullOrBlank()) {
            ops.add(
                baseDataInsert()
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Note.NOTE, note.trim())
                    .build()
            )
        }

        if (!organization.isNullOrBlank() || !title.isNullOrBlank()) {
            val orgBuilder = baseDataInsert()
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Organization.TYPE, ContactsContract.CommonDataKinds.Organization.TYPE_WORK)
            if (!organization.isNullOrBlank()) {
                orgBuilder.withValue(ContactsContract.CommonDataKinds.Organization.COMPANY, organization.trim())
            }
            if (!title.isNullOrBlank()) {
                orgBuilder.withValue(ContactsContract.CommonDataKinds.Organization.TITLE, title.trim())
            }
            ops.add(orgBuilder.build())
        }

        if (!website.isNullOrBlank()) {
            ops.add(
                baseDataInsert()
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Website.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Website.URL, website.trim())
                    .withValue(ContactsContract.CommonDataKinds.Website.TYPE, ContactsContract.CommonDataKinds.Website.TYPE_OTHER)
                    .build()
            )
        }

        if (!birthday.isNullOrBlank()) {
            ops.add(
                baseDataInsert()
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Event.START_DATE, birthday.trim())
                    .withValue(ContactsContract.CommonDataKinds.Event.TYPE, ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY)
                    .build()
            )
        }

        if (!nickname.isNullOrBlank()) {
            ops.add(
                baseDataInsert()
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Nickname.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Nickname.NAME, nickname.trim())
                    .build()
            )
        }
    }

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
    ): ArrayList<ContentProviderOperation> {
        val ops = arrayListOf<ContentProviderOperation>()
        val seenContactIds = mutableSetOf<String>()
        val seenRawIds = mutableSetOf<Long>()

        for (contact in contacts) {
            if (contact.isPrivateVault) continue
            when {
                contact.contactId > 0L && seenContactIds.add(contact.contactId.toString()) -> {
                    ops.add(
                        ContentProviderOperation.newDelete(ContactsContract.RawContacts.CONTENT_URI)
                            .withSelection("${ContactsContract.RawContacts.CONTACT_ID} = ?", arrayOf(contact.contactId.toString()))
                            .build()
                    )
                    if (contact.rawContactId > 0L) {
                        seenRawIds.add(contact.rawContactId)
                    }
                }
                contact.rawContactId > 0L && seenRawIds.add(contact.rawContactId) -> {
                    ops.add(
                        ContentProviderOperation.newDelete(ContactsContract.RawContacts.CONTENT_URI)
                            .withSelection("${ContactsContract.RawContacts._ID} = ?", arrayOf(contact.rawContactId.toString()))
                            .build()
                    )
                }
                else -> {
                    getContactIdFromNumber(context, contact.number)?.let { resolvedId ->
                        if (seenContactIds.add(resolvedId)) {
                            ops.add(
                                ContentProviderOperation.newDelete(ContactsContract.RawContacts.CONTENT_URI)
                                    .withSelection("${ContactsContract.RawContacts.CONTACT_ID} = ?", arrayOf(resolvedId))
                                    .build()
                            )
                        }
                    }
                }
            }
        }
        return ops
    }

    suspend fun resolveContactByNumber(
        context: Context,
        dao: DialerDao,
        number: String,
        fallbackName: String = ""
    ): Contact? {
        if (number.isBlank()) return null
        ContactCache.getContact(number)?.let { return it }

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
