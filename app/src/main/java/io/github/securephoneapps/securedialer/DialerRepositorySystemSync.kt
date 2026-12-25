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

import android.accounts.AccountManager
import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import io.github.securephoneapps.securedialer.model.*
import io.github.securephoneapps.securedialer.ui.theme.AvatarPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.Locale

private fun Cursor.stringOrEmpty(index: Int): String =
    if (index != -1) getString(index) ?: "" else ""

private fun Cursor.intOrDefault(index: Int, default: Int): Int =
    if (index != -1) getInt(index) else default

private fun Cursor.longOrDefault(index: Int, default: Long = 0L): Long =
    if (index != -1) getLong(index) else default

private fun ContentResolver.queryFirstSupported(
    uri: Uri,
    projections: List<Array<String>>,
    sortOrder: String? = null
): Cursor? {
    for (projection in projections) {
        try {
            return query(uri, projection, null, null, sortOrder)
        } catch (_: Exception) {
            // Fallback to next supported projection
        }
    }
    return null
}

internal fun nameToT9(name: String): String = io.github.securephoneapps.securedialer.util.T9HighlightHelper.nameToT9(name)

internal fun getNormalizedPhoneNumberKey(number: String): String {
    val digits = number.filter { it.isDigit() }
    return if (digits.length >= 10) digits.takeLast(10) else digits
}

internal fun getPhoneNumberQualityScore(number: String): Int {
    var score = 0
    val trimmed = number.trim()
    if (trimmed.startsWith("+")) score += 100
    if (trimmed.contains(" ")) score += 10
    if (!trimmed.startsWith("0")) score += 5
    return score
}

suspend fun DialerRepository.fetchSystemContacts(): List<Contact> = withContext(Dispatchers.IO) {
    val contactMap = LinkedHashMap<String, Contact>()
    val unknownLabel = context.getString(R.string.unknown)
    val customLabel = context.getString(R.string.label_custom)
    val workLabel = context.getString(R.string.label_work)
    val otherLabel = context.getString(R.string.label_other)
    val homeLabel = context.getString(R.string.label_home)
    val mobileLabel = context.getString(R.string.label_mobile)

    val (emailMap, addressMap, noteMap) = coroutineScope {
        val emailDeferred = async(Dispatchers.IO) {
            val map = mutableMapOf<String, MutableList<LabeledEmail>>()
            try {
                context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Email.CONTACT_ID,
                        ContactsContract.CommonDataKinds.Email.ADDRESS,
                        ContactsContract.CommonDataKinds.Email.TYPE,
                        ContactsContract.CommonDataKinds.Email.LABEL
                    ),
                    null, null, null
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Email.CONTACT_ID)
                    val addrIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Email.ADDRESS)
                    val typeIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Email.TYPE)
                    val labelIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Email.LABEL)
                    while (cursor.moveToNext()) {
                        val cid = cursor.stringOrEmpty(idIdx)
                        val email = cursor.stringOrEmpty(addrIdx)
                        if (cid.isNotEmpty() && email.isNotEmpty()) {
                            val type = cursor.intOrDefault(typeIdx, ContactsContract.CommonDataKinds.Email.TYPE_HOME)
                            val label = if (type == ContactsContract.CommonDataKinds.Email.TYPE_CUSTOM) {
                                cursor.stringOrEmpty(labelIdx).ifEmpty { customLabel }
                            } else when (type) {
                                ContactsContract.CommonDataKinds.Email.TYPE_WORK -> workLabel
                                ContactsContract.CommonDataKinds.Email.TYPE_OTHER -> otherLabel
                                else -> homeLabel
                            }
                            val list = map.getOrPut(cid) { mutableListOf() }
                            if (list.none { it.email.equals(email, ignoreCase = true) }) {
                                list.add(LabeledEmail(email = email, label = label))
                            }
                        }
                    }
                }
            } catch (_: Exception) {}
            map
        }

        val addressDeferred = async(Dispatchers.IO) {
            val map = mutableMapOf<String, MutableList<LabeledAddress>>()
            try {
                context.contentResolver.query(
                    ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_URI,
                    arrayOf(
                        ContactsContract.CommonDataKinds.StructuredPostal.CONTACT_ID,
                        ContactsContract.CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS,
                        ContactsContract.CommonDataKinds.StructuredPostal.TYPE,
                        ContactsContract.CommonDataKinds.StructuredPostal.LABEL
                    ),
                    null, null, null
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.StructuredPostal.CONTACT_ID)
                    val addrIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS)
                    val typeIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.StructuredPostal.TYPE)
                    val labelIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.StructuredPostal.LABEL)
                    while (cursor.moveToNext()) {
                        val cid = cursor.stringOrEmpty(idIdx)
                        val addr = cursor.stringOrEmpty(addrIdx)
                        if (cid.isNotEmpty() && addr.isNotEmpty()) {
                            val type = cursor.intOrDefault(typeIdx, ContactsContract.CommonDataKinds.StructuredPostal.TYPE_HOME)
                            val label = if (type == ContactsContract.CommonDataKinds.StructuredPostal.TYPE_CUSTOM) {
                                cursor.stringOrEmpty(labelIdx).ifEmpty { customLabel }
                            } else when (type) {
                                ContactsContract.CommonDataKinds.StructuredPostal.TYPE_WORK -> workLabel
                                ContactsContract.CommonDataKinds.StructuredPostal.TYPE_OTHER -> otherLabel
                                else -> homeLabel
                            }
                            val list = map.getOrPut(cid) { mutableListOf() }
                            if (list.none { it.address.equals(addr, ignoreCase = true) }) {
                                list.add(LabeledAddress(address = addr, label = label))
                            }
                        }
                    }
                }
            } catch (_: Exception) {}
            map
        }

        val noteDeferred = async(Dispatchers.IO) {
            val map = mutableMapOf<String, String>()
            try {
                context.contentResolver.query(
                    ContactsContract.Data.CONTENT_URI,
                    arrayOf(
                        ContactsContract.Data.CONTACT_ID,
                        ContactsContract.CommonDataKinds.Note.NOTE
                    ),
                    "${ContactsContract.Data.MIMETYPE} = ?",
                    arrayOf(ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE),
                    null
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(ContactsContract.Data.CONTACT_ID)
                    val noteIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Note.NOTE)
                    while (cursor.moveToNext()) {
                        val cid = cursor.stringOrEmpty(idIdx)
                        val noteVal = cursor.stringOrEmpty(noteIdx).trim()
                        if (cid.isNotEmpty() && noteVal.isNotEmpty()) {
                            val existing = map[cid]
                            map[cid] = if (existing.isNullOrBlank()) noteVal else "$existing\n$noteVal"
                        }
                    }
                }
            } catch (_: Exception) {}
            map
        }

        Triple(emailDeferred.await(), addressDeferred.await(), noteDeferred.await())
    }

    // Safe cursor query that falls back to standard projection if OEM ROM rejects RawContacts columns
    val primaryProjection = arrayOf(
        Phone._ID,
        Phone.RAW_CONTACT_ID,
        Phone.CONTACT_ID,
        Phone.DISPLAY_NAME,
        Phone.NUMBER,
        Phone.STARRED,
        Phone.PHOTO_THUMBNAIL_URI,
        Phone.TYPE,
        Phone.LABEL,
        Phone.IS_PRIMARY,
        Phone.IS_SUPER_PRIMARY,
        ContactsContract.RawContacts.ACCOUNT_NAME,
        ContactsContract.RawContacts.ACCOUNT_TYPE
    )

    val safeFallbackProjection = arrayOf(
        Phone._ID,
        Phone.RAW_CONTACT_ID,
        Phone.CONTACT_ID,
        Phone.DISPLAY_NAME,
        Phone.NUMBER,
        Phone.STARRED,
        Phone.PHOTO_THUMBNAIL_URI,
        Phone.TYPE,
        Phone.LABEL,
        Phone.IS_PRIMARY,
        Phone.IS_SUPER_PRIMARY
    )

    val cursor = context.contentResolver.queryFirstSupported(
        uri = Phone.CONTENT_URI,
        projections = listOf(primaryProjection, safeFallbackProjection),
        sortOrder = "${Phone.DISPLAY_NAME} ASC"
    )

    cursor?.use { c ->
        val idIdx = c.getColumnIndex(Phone._ID)
        val rawIdIdx = c.getColumnIndex(Phone.RAW_CONTACT_ID)
        val cidIdx = c.getColumnIndex(Phone.CONTACT_ID)
        val nameIdx = c.getColumnIndex(Phone.DISPLAY_NAME)
        val numIdx = c.getColumnIndex(Phone.NUMBER)
        val favIdx = c.getColumnIndex(Phone.STARRED)
        val photoIdx = c.getColumnIndex(Phone.PHOTO_THUMBNAIL_URI)
        val typeIdx = c.getColumnIndex(Phone.TYPE)
        val labelIdx = c.getColumnIndex(Phone.LABEL)
        val isPrimaryIdx = c.getColumnIndex(Phone.IS_PRIMARY)
        val isSuperPrimaryIdx = c.getColumnIndex(Phone.IS_SUPER_PRIMARY)
        val accNameIdx = c.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_NAME)
        val accTypeIdx = c.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_TYPE)

        while (c.moveToNext()) {
            val idVal = c.longOrDefault(idIdx)
            val rawIdVal = c.longOrDefault(rawIdIdx)
            val contactIdVal = c.longOrDefault(cidIdx)
            val num = c.stringOrEmpty(numIdx)
            val rawName = c.stringOrEmpty(nameIdx)
            val name = rawName.ifBlank { num.ifBlank { unknownLabel } }
            val fav = c.intOrDefault(favIdx, 0) == 1
            val photoUri = c.stringOrEmpty(photoIdx)
            val contactIdStr = c.stringOrEmpty(cidIdx)
            val emailsForContact = emailMap[contactIdStr] ?: emptyList()
            val addressesForContact = addressMap[contactIdStr] ?: emptyList()
            val noteForContact = noteMap[contactIdStr] ?: ""
            val accName = c.stringOrEmpty(accNameIdx)
            val accType = c.stringOrEmpty(accTypeIdx)
            val phoneType = c.intOrDefault(typeIdx, Phone.TYPE_MOBILE)
            val phoneLabel = if (phoneType == Phone.TYPE_CUSTOM) {
                c.stringOrEmpty(labelIdx).ifEmpty { customLabel }
            } else when (phoneType) {
                Phone.TYPE_HOME -> homeLabel
                Phone.TYPE_WORK -> workLabel
                Phone.TYPE_OTHER -> otherLabel
                else -> mobileLabel
            }
            val isPrimaryVal = c.intOrDefault(isPrimaryIdx, 0) == 1 || c.intOrDefault(isSuperPrimaryIdx, 0) == 1

            val uniqueId = if (contactIdVal != 0L) contactIdVal else if (idVal != 0L) idVal else (contactMap.size + 1).toLong()
            val personKey = if (contactIdVal != 0L) "c-$contactIdVal" else if (rawIdVal != 0L) "r-$rawIdVal" else "n-${name.lowercase(Locale.ROOT).trim()}"
            val labeledNum = LabeledNumber(number = num, label = phoneLabel, isPrimary = isPrimaryVal)

            val existing = contactMap[personKey]
            if (existing == null) {
                contactMap[personKey] = Contact(
                    id = uniqueId,
                    rawContactId = rawIdVal,
                    contactId = contactIdVal,
                    number = num,
                    name = name,
                    label = phoneLabel,
                    favorite = fav,
                    avatarText = "",
                    avatarBgValue = 0L,
                    avatarTextColorValue = 0L,
                    t9Mapping = "",
                    email = emailsForContact.firstOrNull()?.email ?: "",
                    photoUri = photoUri,
                    accountName = accName,
                    accountType = accType,
                    numbers = if (num.isNotBlank()) listOf(labeledNum) else emptyList(),
                    emails = emailsForContact,
                    addresses = addressesForContact,
                    note = noteForContact,
                    normalizedNumber = "",
                    numberSuffix7 = "",
                    sortKeyFirst = "",
                    sortKeyLast = ""
                )
            } else {
                val existingNumbers = existing.numbers.toMutableList()
                val numDigits = extractPhoneDigits(num)
                val existingIndex = existingNumbers.indexOfFirst { extractPhoneDigits(it.number) == numDigits }

                if (existingIndex == -1 && num.isNotBlank()) {
                    existingNumbers.add(LabeledNumber(number = num, label = phoneLabel, isPrimary = isPrimaryVal))
                } else if (existingIndex != -1 && isPrimaryVal) {
                    existingNumbers[existingIndex] = existingNumbers[existingIndex].copy(isPrimary = true, label = phoneLabel.ifBlank { existingNumbers[existingIndex].label })
                }

                contactMap[personKey] = existing.copy(
                    favorite = existing.favorite || fav,
                    photoUri = existing.photoUri.ifEmpty { photoUri },
                    email = existing.email.ifEmpty { emailsForContact.firstOrNull()?.email ?: "" },
                    accountName = existing.accountName.ifEmpty { accName },
                    accountType = existing.accountType.ifEmpty { accType },
                    numbers = existingNumbers,
                    emails = if (existing.emails.isNotEmpty()) existing.emails else emailsForContact,
                    addresses = if (existing.addresses.isNotEmpty()) existing.addresses else addressesForContact,
                    note = existing.note.ifEmpty { noteForContact }
                )
            }
        }
    }

    val finalizedContacts = contactMap.values.map { contact ->
        val pair = AvatarPalette.colorPairFor(contact.name)
        val initials = getInitials(contact.name)
        val t9 = nameToT9(contact.name)
        val sortFirst = computeContactSortKey(contact.name, lastNameFirst = false)
        val sortLast = computeContactSortKey(contact.name, lastNameFirst = true)
        val numbers = contact.numbers
        if (numbers.isNotEmpty()) {
            val primaryIdx = numbers.indexOfFirst { it.isPrimary }
            val chosenIdx = if (primaryIdx != -1) primaryIdx else 0
            val normalizedNumbers = numbers.mapIndexed { idx, n ->
                if (n.isPrimary == (idx == chosenIdx)) n else n.copy(isPrimary = idx == chosenIdx)
            }
            val primaryNum = normalizedNumbers[chosenIdx]
            val norm = extractPhoneDigits(primaryNum.number)
            contact.copy(
                number = primaryNum.number,
                label = primaryNum.label,
                numbers = normalizedNumbers,
                avatarText = initials,
                avatarBgValue = pair.first.value.toLong(),
                avatarTextColorValue = pair.second.value.toLong(),
                t9Mapping = t9,
                normalizedNumber = norm,
                numberSuffix7 = norm.takeLast(7),
                sortKeyFirst = sortFirst,
                sortKeyLast = sortLast
            )
        } else {
            val norm = extractPhoneDigits(contact.number)
            contact.copy(
                avatarText = initials,
                avatarBgValue = pair.first.value.toLong(),
                avatarTextColorValue = pair.second.value.toLong(),
                t9Mapping = t9,
                normalizedNumber = norm,
                numberSuffix7 = norm.takeLast(7),
                sortKeyFirst = sortFirst,
                sortKeyLast = sortLast
            )
        }
    }
    return@withContext finalizedContacts
}

suspend fun DialerRepository.fetchAvailableAccounts(): List<ContactAccount> = withContext(Dispatchers.IO) {
    val list = mutableListOf<ContactAccount>()
    val seen = mutableSetOf<Pair<String, String>>()
    try {
        context.contentResolver.query(
            ContactsContract.RawContacts.CONTENT_URI,
            arrayOf(ContactsContract.RawContacts.ACCOUNT_NAME, ContactsContract.RawContacts.ACCOUNT_TYPE),
            "${ContactsContract.RawContacts.DELETED} = 0",
            null,
            null
        )?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_NAME)
            val typeIdx = cursor.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_TYPE)
            while (cursor.moveToNext()) {
                val accName = cursor.stringOrEmpty(nameIdx)
                val accType = cursor.stringOrEmpty(typeIdx)
                if (accName.isNotBlank() || accType.isNotBlank()) {
                    val key = Pair(accName, accType)
                    if (key !in seen) {
                        seen.add(key)
                        val display = when {
                            accType.equals("com.google", ignoreCase = true) -> context.getString(R.string.account_source_google, accName)
                            accType.contains("exchange", ignoreCase = true) -> context.getString(R.string.account_source_exchange, accName)
                            accType.contains("whatsapp", ignoreCase = true) -> context.getString(R.string.account_source_whatsapp, accName)
                            accType.contains("sim", ignoreCase = true) -> context.getString(R.string.account_source_sim, accName)
                            accName.isBlank() -> context.getString(R.string.contact_source_phone)
                            else -> "$accName (${accType.substringAfterLast('.')})"
                        }
                        list.add(ContactAccount(name = accName, type = accType, displayName = display))
                    }
                }
            }
        }
    } catch (_: Exception) {}

    try {
        val am = AccountManager.get(context)
        for (acc in am.accounts) {
            val key = Pair(acc.name, acc.type)
            if (acc.name.isNotBlank() && key !in seen) {
                seen.add(key)
                val display = if (acc.type == "com.google") {
                    context.getString(R.string.account_source_google, acc.name)
                } else {
                    "${acc.name} (${acc.type.substringAfterLast('.')})"
                }
                list.add(ContactAccount(name = acc.name, type = acc.type, displayName = display))
            }
        }
    } catch (_: Exception) {}

    if (list.none { it.name.isBlank() || it.type.contains("local") || it.name == "Phone" }) {
        list.add(ContactAccount(name = "Phone", type = "com.android.localphone", displayName = context.getString(R.string.contact_source_phone)))
    }
    list
}