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

import androidx.paging.PagingSource
import androidx.room.*
import io.github.securephoneapps.securedialer.model.*
import kotlinx.coroutines.flow.Flow

@Dao
interface DialerDao {

    // ================= CONTACTS (SYSTEM CACHE + PRIVATE VAULT) =================

    @Query("""
        SELECT id, rawContactId, contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM contacts
        WHERE (:accountName = ''
           OR (:accountName = 'Phone' AND ((accountName = '' OR accountName IS NULL OR accountName = 'Phone' COLLATE NOCASE OR accountType LIKE '%local%' COLLATE NOCASE) AND accountType != 'com.securedialer.privatevault'))
           OR accountName = :accountName COLLATE NOCASE)
        UNION ALL
        SELECT -id AS id, 0 AS rawContactId, 0 AS contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM private_contacts
        WHERE (:accountName = ''
           OR (:accountName = 'Phone' AND ((accountName = '' OR accountName IS NULL OR accountName = 'Phone' COLLATE NOCASE OR accountType LIKE '%local%' COLLATE NOCASE) AND accountType != 'com.securedialer.privatevault'))
           OR accountName = :accountName COLLATE NOCASE)
        ORDER BY sortKeyFirst COLLATE NOCASE ASC
    """)
    fun getContactsPagedFirst(accountName: String = ""): PagingSource<Int, Contact>

    @Query("""
        SELECT id, rawContactId, contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM contacts
        WHERE (:accountName = ''
           OR (:accountName = 'Phone' AND ((accountName = '' OR accountName IS NULL OR accountName = 'Phone' COLLATE NOCASE OR accountType LIKE '%local%' COLLATE NOCASE) AND accountType != 'com.securedialer.privatevault'))
           OR accountName = :accountName COLLATE NOCASE)
        UNION ALL
        SELECT -id AS id, 0 AS rawContactId, 0 AS contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM private_contacts
        WHERE (:accountName = ''
           OR (:accountName = 'Phone' AND ((accountName = '' OR accountName IS NULL OR accountName = 'Phone' COLLATE NOCASE OR accountType LIKE '%local%' COLLATE NOCASE) AND accountType != 'com.securedialer.privatevault'))
           OR accountName = :accountName COLLATE NOCASE)
        ORDER BY sortKeyLast COLLATE NOCASE ASC
    """)
    fun getContactsPagedLast(accountName: String = ""): PagingSource<Int, Contact>

    fun getContactsPaged(accountName: String = "", isLastNameFirst: Boolean = false): PagingSource<Int, Contact> =
        if (isLastNameFirst) getContactsPagedLast(accountName) else getContactsPagedFirst(accountName)

    @Query("""
        SELECT id, name, accountName, accountType FROM (
            SELECT id, name, accountName, accountType, sortKeyFirst
            FROM contacts
            WHERE (:accountName = ''
               OR (:accountName = 'Phone' AND ((accountName = '' OR accountName IS NULL OR accountName = 'Phone' COLLATE NOCASE OR accountType LIKE '%local%' COLLATE NOCASE) AND accountType != 'com.securedialer.privatevault'))
               OR accountName = :accountName COLLATE NOCASE)
            UNION ALL
            SELECT -id AS id, name, accountName, accountType, sortKeyFirst
            FROM private_contacts
            WHERE (:accountName = ''
               OR (:accountName = 'Phone' AND ((accountName = '' OR accountName IS NULL OR accountName = 'Phone' COLLATE NOCASE OR accountType LIKE '%local%' COLLATE NOCASE) AND accountType != 'com.securedialer.privatevault'))
               OR accountName = :accountName COLLATE NOCASE)
        )
        ORDER BY sortKeyFirst COLLATE NOCASE ASC
    """)
    fun getContactIndexEntriesFirst(accountName: String = ""): Flow<List<ContactIndexEntry>>

    @Query("""
        SELECT id, name, accountName, accountType FROM (
            SELECT id, name, accountName, accountType, sortKeyLast
            FROM contacts
            WHERE (:accountName = ''
               OR (:accountName = 'Phone' AND ((accountName = '' OR accountName IS NULL OR accountName = 'Phone' COLLATE NOCASE OR accountType LIKE '%local%' COLLATE NOCASE) AND accountType != 'com.securedialer.privatevault'))
               OR accountName = :accountName COLLATE NOCASE)
            UNION ALL
            SELECT -id AS id, name, accountName, accountType, sortKeyLast
            FROM private_contacts
            WHERE (:accountName = ''
               OR (:accountName = 'Phone' AND ((accountName = '' OR accountName IS NULL OR accountName = 'Phone' COLLATE NOCASE OR accountType LIKE '%local%' COLLATE NOCASE) AND accountType != 'com.securedialer.privatevault'))
               OR accountName = :accountName COLLATE NOCASE)
        )
        ORDER BY sortKeyLast COLLATE NOCASE ASC
    """)
    fun getContactIndexEntriesLast(accountName: String = ""): Flow<List<ContactIndexEntry>>

    fun getContactIndexEntries(accountName: String = "", isLastNameFirst: Boolean = false): Flow<List<ContactIndexEntry>> =
        if (isLastNameFirst) getContactIndexEntriesLast(accountName) else getContactIndexEntriesFirst(accountName)

    @Query("""
        SELECT id, rawContactId, contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM contacts
        UNION ALL
        SELECT -id AS id, 0 AS rawContactId, 0 AS contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM private_contacts
        ORDER BY sortKeyFirst COLLATE NOCASE ASC
    """)
    fun getAllContactsFlowFirst(): Flow<List<Contact>>

    @Query("""
        SELECT id, rawContactId, contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM contacts
        UNION ALL
        SELECT -id AS id, 0 AS rawContactId, 0 AS contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM private_contacts
        ORDER BY sortKeyLast COLLATE NOCASE ASC
    """)
    fun getAllContactsFlowLast(): Flow<List<Contact>>

    fun getAllContactsFlow(isLastNameFirst: Boolean = false): Flow<List<Contact>> =
        if (isLastNameFirst) getAllContactsFlowLast() else getAllContactsFlowFirst()

    @Query("""
        SELECT id, rawContactId, contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM contacts
        UNION ALL
        SELECT -id AS id, 0 AS rawContactId, 0 AS contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM private_contacts
    """)
    suspend fun getAllContactsList(): List<Contact>

    @Query("SELECT COUNT(*) FROM contacts")
    suspend fun getContactsCount(): Int

    @Query("""
        SELECT id, rawContactId, contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM contacts WHERE favorite = 1
        UNION ALL
        SELECT -id AS id, 0 AS rawContactId, 0 AS contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM private_contacts WHERE favorite = 1
        ORDER BY sortKeyFirst COLLATE NOCASE ASC
    """)
    fun getFavoriteContactsFirst(): Flow<List<Contact>>

    @Query("""
        SELECT id, rawContactId, contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM contacts WHERE favorite = 1
        UNION ALL
        SELECT -id AS id, 0 AS rawContactId, 0 AS contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM private_contacts WHERE favorite = 1
        ORDER BY sortKeyLast COLLATE NOCASE ASC
    """)
    fun getFavoriteContactsLast(): Flow<List<Contact>>

    fun getFavoriteContacts(isLastNameFirst: Boolean = false): Flow<List<Contact>> =
        if (isLastNameFirst) getFavoriteContactsLast() else getFavoriteContactsFirst()

    @Query("""
        SELECT id, rawContactId, contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM contacts
        WHERE (:accountName = ''
           OR (:accountName = 'Phone' AND ((accountName = '' OR accountName IS NULL OR accountName = 'Phone' COLLATE NOCASE OR accountType LIKE '%local%' COLLATE NOCASE) AND accountType != 'com.securedialer.privatevault'))
           OR accountName = :accountName COLLATE NOCASE)
          AND (name LIKE :query ESCAPE '\' OR number LIKE :query ESCAPE '\' OR t9Mapping LIKE :query ESCAPE '\' OR note LIKE :query ESCAPE '\')
        UNION ALL
        SELECT -id AS id, 0 AS rawContactId, 0 AS contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM private_contacts
        WHERE (:accountName = ''
           OR (:accountName = 'Phone' AND ((accountName = '' OR accountName IS NULL OR accountName = 'Phone' COLLATE NOCASE OR accountType LIKE '%local%' COLLATE NOCASE) AND accountType != 'com.securedialer.privatevault'))
           OR accountName = :accountName COLLATE NOCASE)
          AND (name LIKE :query ESCAPE '\' OR number LIKE :query ESCAPE '\' OR t9Mapping LIKE :query ESCAPE '\' OR note LIKE :query ESCAPE '\')
        ORDER BY sortKeyFirst COLLATE NOCASE ASC
    """)
    fun searchContactsFirst(query: String, accountName: String = ""): PagingSource<Int, Contact>

    @Query("""
        SELECT id, rawContactId, contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM contacts
        WHERE (:accountName = ''
           OR (:accountName = 'Phone' AND ((accountName = '' OR accountName IS NULL OR accountName = 'Phone' COLLATE NOCASE OR accountType LIKE '%local%' COLLATE NOCASE) AND accountType != 'com.securedialer.privatevault'))
           OR accountName = :accountName COLLATE NOCASE)
          AND (name LIKE :query ESCAPE '\' OR number LIKE :query ESCAPE '\' OR t9Mapping LIKE :query ESCAPE '\' OR note LIKE :query ESCAPE '\')
        UNION ALL
        SELECT -id AS id, 0 AS rawContactId, 0 AS contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM private_contacts
        WHERE (:accountName = ''
           OR (:accountName = 'Phone' AND ((accountName = '' OR accountName IS NULL OR accountName = 'Phone' COLLATE NOCASE OR accountType LIKE '%local%' COLLATE NOCASE) AND accountType != 'com.securedialer.privatevault'))
           OR accountName = :accountName COLLATE NOCASE)
          AND (name LIKE :query ESCAPE '\' OR number LIKE :query ESCAPE '\' OR t9Mapping LIKE :query ESCAPE '\' OR note LIKE :query ESCAPE '\')
        ORDER BY sortKeyLast COLLATE NOCASE ASC
    """)
    fun searchContactsLast(query: String, accountName: String = ""): PagingSource<Int, Contact>

    fun searchContacts(query: String, accountName: String = "", isLastNameFirst: Boolean = false): PagingSource<Int, Contact> =
        if (isLastNameFirst) searchContactsLast(query, accountName) else searchContactsFirst(query, accountName)

    @Query("""
        SELECT id, name, accountName, accountType FROM (
            SELECT id, name, accountName, accountType, sortKeyFirst
            FROM contacts
            WHERE (:accountName = ''
               OR (:accountName = 'Phone' AND ((accountName = '' OR accountName IS NULL OR accountName = 'Phone' COLLATE NOCASE OR accountType LIKE '%local%' COLLATE NOCASE) AND accountType != 'com.securedialer.privatevault'))
               OR accountName = :accountName COLLATE NOCASE)
              AND (name LIKE :query ESCAPE '\' OR number LIKE :query ESCAPE '\' OR t9Mapping LIKE :query ESCAPE '\' OR note LIKE :query ESCAPE '\')
            UNION ALL
            SELECT -id AS id, name, accountName, accountType, sortKeyFirst
            FROM private_contacts
            WHERE (:accountName = ''
               OR (:accountName = 'Phone' AND ((accountName = '' OR accountName IS NULL OR accountName = 'Phone' COLLATE NOCASE OR accountType LIKE '%local%' COLLATE NOCASE) AND accountType != 'com.securedialer.privatevault'))
               OR accountName = :accountName COLLATE NOCASE)
              AND (name LIKE :query ESCAPE '\' OR number LIKE :query ESCAPE '\' OR t9Mapping LIKE :query ESCAPE '\' OR note LIKE :query ESCAPE '\')
        )
        ORDER BY sortKeyFirst COLLATE NOCASE ASC
    """)
    suspend fun searchContactIndexEntriesFirst(query: String, accountName: String = ""): List<ContactIndexEntry>

    @Query("""
        SELECT id, name, accountName, accountType FROM (
            SELECT id, name, accountName, accountType, sortKeyLast
            FROM contacts
            WHERE (:accountName = ''
               OR (:accountName = 'Phone' AND ((accountName = '' OR accountName IS NULL OR accountName = 'Phone' COLLATE NOCASE OR accountType LIKE '%local%' COLLATE NOCASE) AND accountType != 'com.securedialer.privatevault'))
               OR accountName = :accountName COLLATE NOCASE)
              AND (name LIKE :query ESCAPE '\' OR number LIKE :query ESCAPE '\' OR t9Mapping LIKE :query ESCAPE '\' OR note LIKE :query ESCAPE '\')
            UNION ALL
            SELECT -id AS id, name, accountName, accountType, sortKeyLast
            FROM private_contacts
            WHERE (:accountName = ''
               OR (:accountName = 'Phone' AND ((accountName = '' OR accountName IS NULL OR accountName = 'Phone' COLLATE NOCASE OR accountType LIKE '%local%' COLLATE NOCASE) AND accountType != 'com.securedialer.privatevault'))
               OR accountName = :accountName COLLATE NOCASE)
              AND (name LIKE :query ESCAPE '\' OR number LIKE :query ESCAPE '\' OR t9Mapping LIKE :query ESCAPE '\' OR note LIKE :query ESCAPE '\')
        )
        ORDER BY sortKeyLast COLLATE NOCASE ASC
    """)
    suspend fun searchContactIndexEntriesLast(query: String, accountName: String = ""): List<ContactIndexEntry>

    suspend fun searchContactIndexEntries(
        query: String,
        accountName: String = "",
        isLastNameFirst: Boolean = false
    ): List<ContactIndexEntry> =
        if (isLastNameFirst) searchContactIndexEntriesLast(query, accountName) else searchContactIndexEntriesFirst(query, accountName)

    @Query("SELECT * FROM contacts WHERE id IN (:ids)")
    suspend fun getSystemContactsByIds(ids: List<Long>): List<Contact>

    @Query("""
        SELECT -id AS id, 0 AS rawContactId, 0 AS contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM private_contacts WHERE id IN (:privateIds)
    """)
    suspend fun getPrivateContactsAsContactByIds(privateIds: List<Long>): List<Contact>

    @Transaction
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertContacts(contacts: List<Contact>)

    @Query("DELETE FROM contacts")
    suspend fun clearContacts()

    @Update
    suspend fun updateContact(contact: Contact)

    @Delete
    suspend fun deleteContact(contact: Contact)

    @Query("DELETE FROM contacts WHERE id = :id")
    suspend fun deleteContactById(id: Long)

    @Query("DELETE FROM contacts WHERE id IN (:ids)")
    suspend fun deleteContactsByIds(ids: List<Long>)

    @Query("DELETE FROM contacts WHERE contactId IN (:contactIds)")
    suspend fun deleteContactsByContactIds(contactIds: List<Long>)

    @Query("""
        SELECT id, rawContactId, contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM contacts WHERE number = :raw
        UNION ALL
        SELECT -id AS id, 0 AS rawContactId, 0 AS contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM private_contacts WHERE number = :raw
        LIMIT 1
    """)
    suspend fun findContactByRawNumber(raw: String): Contact?

    @Query("""
        SELECT id, rawContactId, contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM contacts WHERE normalizedNumber = :digits
        UNION ALL
        SELECT -id AS id, 0 AS rawContactId, 0 AS contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM private_contacts WHERE normalizedNumber = :digits
        LIMIT 1
    """)
    suspend fun findContactByNormalizedDigits(digits: String): Contact?

    @Query("""
        SELECT id, rawContactId, contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM contacts WHERE numberSuffix7 = :suffix7
        UNION ALL
        SELECT -id AS id, 0 AS rawContactId, 0 AS contactId, number, name, label, favorite, avatarText, avatarBgValue, avatarTextColorValue, t9Mapping, email, photoUri, accountName, accountType, numbers, emails, addresses, note, normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast
        FROM private_contacts WHERE numberSuffix7 = :suffix7
    """)
    suspend fun findContactBySuffix7(suffix7: String): List<Contact>

    private fun isSuffixCandidateCompatible(
        queryNumber: String,
        queryDigits: String,
        candidate: Contact
    ): Boolean {
        val candNumber = candidate.number.trim()
        val candDigits = candidate.normalizedNumber.ifEmpty { extractPhoneDigits(candNumber) }
        if (candDigits.isEmpty()) return false
        if (candDigits == queryDigits) return true

        val queryHasIntl = queryNumber.startsWith("+") || queryDigits.startsWith("00")
        val candHasIntl = candNumber.startsWith("+") || candDigits.startsWith("00")

        if (queryDigits.length >= 10 && candDigits.length >= 10) {
            if (queryDigits.takeLast(10) != candDigits.takeLast(10)) return false
            val queryCc = queryDigits.dropLast(10).trimStart('0')
            val candCc = candDigits.dropLast(10).trimStart('0')
            if (queryCc.isNotEmpty() && candCc.isNotEmpty() && queryCc != candCc) return false
            if (queryHasIntl && candHasIntl && (queryCc.isNotEmpty() != candCc.isNotEmpty())) {
                return false
            }
            return true
        }

        if (queryHasIntl && candHasIntl) {
            val queryIntl = if (queryDigits.startsWith("00")) queryDigits.drop(2) else queryDigits
            val candIntl = if (candDigits.startsWith("00")) candDigits.drop(2) else candDigits
            val minLen = minOf(queryIntl.length, candIntl.length)
            if (minLen < 7) return false
            val qTail = queryIntl.takeLast(minLen)
            val cTail = candIntl.takeLast(minLen)
            if (qTail != cTail) return false
            val qPrefix = queryIntl.dropLast(minLen).trimStart('0')
            val cPrefix = candIntl.dropLast(minLen).trimStart('0')
            if (qPrefix != cPrefix && (qPrefix.isNotEmpty() || cPrefix.isNotEmpty())) return false
            return true
        }

        return queryDigits.endsWith(candDigits) || candDigits.endsWith(queryDigits)
    }

    suspend fun getContactByNumber(number: String): Contact? {
        if (number.isBlank()) return null
        val trimmed = number.trim()
        val digits = extractPhoneDigits(trimmed)
        if (digits.isNotEmpty()) {
            findContactByNormalizedDigits(digits)?.let { return it }
            if (digits.length >= 7) {
                val candidates = findContactBySuffix7(digits.takeLast(7))
                candidates.firstOrNull { isSuffixCandidateCompatible(trimmed, digits, it) }?.let { return it }
            }
        }
        return findContactByRawNumber(trimmed) ?: if (trimmed != number) findContactByRawNumber(number) else null
    }

    // ================= PRIVATE ENCRYPTED VAULT CONTACTS =================

    @Query("SELECT * FROM private_contacts ORDER BY sortKeyFirst COLLATE NOCASE ASC")
    suspend fun getAllPrivateContactsList(): List<PrivateContact>

    @Query("SELECT COUNT(*) FROM private_contacts")
    suspend fun getPrivateContactsCount(): Int

    @Query("SELECT COUNT(*) FROM private_contacts")
    fun getPrivateContactsCountFlow(): Flow<Int>

    @Query("SELECT * FROM private_contacts WHERE id = :id LIMIT 1")
    suspend fun getPrivateContactById(id: Long): PrivateContact?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPrivateContact(contact: PrivateContact): Long

    @Transaction
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPrivateContacts(contacts: List<PrivateContact>): List<Long>

    @Update
    suspend fun updatePrivateContact(contact: PrivateContact)

    @Query("DELETE FROM private_contacts WHERE id = :id")
    suspend fun deletePrivateContactById(id: Long)

    @Query("DELETE FROM private_contacts WHERE id IN (:ids)")
    suspend fun deletePrivateContactsByIds(ids: List<Long>)

    @Query("UPDATE private_contacts SET favorite = :isFavorite WHERE id = :id")
    suspend fun updatePrivateFavoriteById(id: Long, isFavorite: Boolean)

    @Query("UPDATE private_contacts SET favorite = :isFavorite WHERE number = :raw")
    suspend fun updatePrivateFavoriteByRaw(raw: String, isFavorite: Boolean)

    @Query("""
        UPDATE private_contacts SET favorite = :isFavorite
        WHERE normalizedNumber = :digits
           OR (
               :suffix7 != '' AND numberSuffix7 = :suffix7 AND (
                   CASE
                       WHEN :suffix10 != '' AND LENGTH(normalizedNumber) >= 10 THEN
                           SUBSTR(normalizedNumber, -10) = :suffix10
                           AND (
                               :countryPrefix = ''
                               OR (
                                   LENGTH(normalizedNumber) = 10
                                   AND SUBSTR(LTRIM(number), 1, 1) != '+'
                                   AND SUBSTR(normalizedNumber, 1, 2) != '00'
                               )
                               OR (
                                   LENGTH(normalizedNumber) > 10
                                   AND (
                                       LTRIM(SUBSTR(normalizedNumber, 1, LENGTH(normalizedNumber) - 10), '0') = ''
                                       OR LTRIM(SUBSTR(normalizedNumber, 1, LENGTH(normalizedNumber) - 10), '0') = :countryPrefix
                                   )
                               )
                           )
                       WHEN LENGTH(normalizedNumber) <= LENGTH(:digits) THEN
                           SUBSTR(:digits, -LENGTH(normalizedNumber)) = normalizedNumber
                       ELSE
                           SUBSTR(normalizedNumber, -LENGTH(:digits)) = :digits
                   END
               )
           )
    """)
    suspend fun updatePrivateFavoriteByIndexedDigits(
        digits: String,
        suffix7: String,
        suffix10: String,
        countryPrefix: String,
        isFavorite: Boolean
    )

    suspend fun updatePrivateFavoriteByNumber(number: String, isFavorite: Boolean) {
        if (number.isBlank()) return
        val digits = extractPhoneDigits(number)
        if (digits.isNotEmpty()) {
            val suffix7 = if (digits.length >= 7) digits.takeLast(7) else ""
            val suffix10 = if (digits.length >= 10) digits.takeLast(10) else ""
            val countryPrefix = if (digits.length > 10) digits.dropLast(10).trimStart('0') else ""
            updatePrivateFavoriteByIndexedDigits(digits, suffix7, suffix10, countryPrefix, isFavorite)
        } else {
            updatePrivateFavoriteByRaw(number, isFavorite)
        }
    }

    // ================= CALL HISTORY =================

    @Query("""
        SELECT * FROM call_history
        WHERE (:filterType = '' OR type = :filterType)
          AND (:query = '' OR (name LIKE :query ESCAPE '\' OR number LIKE :query ESCAPE '\' OR callScreeningAppName LIKE :query ESCAPE '\'))
        ORDER BY timestampMs DESC, id DESC
    """)
    fun getCallHistoryPaged(filterType: String, query: String): PagingSource<Int, CallRecord>

    @Query("SELECT * FROM call_history ORDER BY timestampMs DESC, id DESC")
    fun getCallHistoryPaged(): PagingSource<Int, CallRecord>

    @Query("SELECT * FROM call_history WHERE id = :id LIMIT 1")
    suspend fun getCallRecordById(id: Int): CallRecord?

    @Query("""
        SELECT 
            COUNT(*) AS totalCallsCount,
            COALESCE(SUM(CASE WHEN type = 'MISSED' THEN 1 ELSE 0 END), 0) AS missedCallsCount,
            COALESCE(SUM(CASE WHEN type = 'OUTGOING' THEN 1 ELSE 0 END), 0) AS outgoingCallsCount,
            COALESCE(SUM(CASE WHEN type = 'INCOMING' THEN 1 ELSE 0 END), 0) AS receivedCallsCount,
            COALESCE(SUM(CASE WHEN type = 'BLOCKED' THEN 1 ELSE 0 END), 0) AS blockedCallsCount,
            COALESCE(SUM(CASE WHEN type = 'REJECTED' THEN 1 ELSE 0 END), 0) AS rejectedCallsCount,
            COALESCE(SUM(duration), 0) AS totalDurationSeconds
        FROM call_history
        WHERE (:sinceMs <= 0 OR timestampMs >= :sinceMs)
    """)
    suspend fun getCallDashboardStats(sinceMs: Long = 0L): CallDashboardStats

    @Query("""
        SELECT 
            COUNT(*) AS totalCallsCount,
            COALESCE(SUM(CASE WHEN type = 'MISSED' THEN 1 ELSE 0 END), 0) AS missedCallsCount,
            COALESCE(SUM(CASE WHEN type = 'OUTGOING' THEN 1 ELSE 0 END), 0) AS outgoingCallsCount,
            COALESCE(SUM(CASE WHEN type = 'INCOMING' THEN 1 ELSE 0 END), 0) AS receivedCallsCount,
            COALESCE(SUM(CASE WHEN type = 'BLOCKED' THEN 1 ELSE 0 END), 0) AS blockedCallsCount,
            COALESCE(SUM(CASE WHEN type = 'REJECTED' THEN 1 ELSE 0 END), 0) AS rejectedCallsCount,
            COALESCE(SUM(duration), 0) AS totalDurationSeconds
        FROM call_history
        WHERE (:sinceMs <= 0 OR timestampMs >= :sinceMs)
    """)
    fun getCallDashboardStatsFlow(sinceMs: Long = 0L): Flow<CallDashboardStats>

    @Query("SELECT * FROM call_history ORDER BY timestampMs DESC, id DESC LIMIT 5000")
    fun getAllCallHistoryFlow(): Flow<List<CallRecord>>

    @Query("SELECT * FROM call_history")
    suspend fun getAllCallLogsList(): List<CallRecord>

    @Query("SELECT COUNT(*) FROM call_history")
    suspend fun getCallLogCount(): Int

    @Query("SELECT MAX(id) FROM call_history")
    suspend fun getMaxCallLogId(): Int?

    @Query("SELECT MIN(id) FROM call_history")
    suspend fun getMinCallLogId(): Int?

    @Transaction
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCallLogs(logs: List<CallRecord>)

    @Query("DELETE FROM call_history")
    suspend fun clearCallLogs()

    @Query("DELETE FROM call_history WHERE id > 0")
    suspend fun clearSystemCallLogs()

    @Query("DELETE FROM call_history WHERE id = :id")
    suspend fun deleteCallLog(id: Int)

    @Query("DELETE FROM call_history WHERE id IN (:ids)")
    suspend fun deleteCallLogsByIds(ids: List<Int>)

    @Query("SELECT * FROM call_history WHERE number = :number ORDER BY id DESC")
    suspend fun getCallHistoryByNumber(number: String): List<CallRecord>

    // ================= BLOCKED NUMBERS =================

    @Query("SELECT * FROM blocked_numbers")
    fun getBlockedNumbersFlow(): Flow<List<BlockedNumber>>

    @Query("SELECT * FROM blocked_numbers")
    suspend fun getBlockedNumbersList(): List<BlockedNumber>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBlockedNumber(blockedNumber: BlockedNumber)

    @Delete
    suspend fun deleteBlockedNumber(blockedNumber: BlockedNumber)

    @Query(
        "SELECT EXISTS(SELECT 1 FROM blocked_numbers WHERE " +
            "LENGTH(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(number, '*', ''), '+', ''), '-', ''), ' ', ''), '(', ''), ')', '')) > 0 " +
            "AND (number = :number " +
            "OR (:number LIKE REPLACE(REPLACE(REPLACE(REPLACE(number, '\\', '\\\\'), '%', '\\%'), '_', '\\_'), '*', '%') ESCAPE '\\')))"
    )
    suspend fun isBlockedSql(number: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM blocked_numbers WHERE number = :number)")
    suspend fun isBlocked(number: String): Boolean

    @Query(
        "SELECT number FROM blocked_numbers WHERE " +
            "number LIKE '%*%' " +
            "OR LOWER(number) = LOWER(:raw) " +
            "OR number = :clean " +
            "OR (:suffix7 != '' AND number LIKE '%' || SUBSTR(:suffix7, 4, 1) || '%' || SUBSTR(:suffix7, 5, 1) || '%' || SUBSTR(:suffix7, 6, 1) || '%' || SUBSTR(:suffix7, 7, 1) || '%') " +
            "OR (:suffix7 = '' AND LENGTH(:digits) = 1 AND number LIKE '%' || :digits || '%') " +
            "OR (:suffix7 = '' AND LENGTH(:digits) > 1 AND number LIKE '%' || SUBSTR(:digits, 1, 1) || '%' || SUBSTR(:digits, -1, 1) || '%')"
    )
    suspend fun findCandidateBlockedNumbers(raw: String, clean: String, digits: String, suffix7: String): List<String>

    // ================= SPEED DIAL =================

    @Query("SELECT * FROM speed_dial")
    fun getSpeedDialFlow(): Flow<List<SpeedDial>>

    @Query("SELECT * FROM speed_dial")
    suspend fun getSpeedDialList(): List<SpeedDial>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSpeedDial(speedDial: SpeedDial)

    @Query("DELETE FROM speed_dial WHERE `key` = :key")
    suspend fun deleteSpeedDial(key: Int)

    // ================= QUICK RESPONSES =================

    @Query("SELECT * FROM quick_responses")
    fun getQuickResponsesFlow(): Flow<List<QuickResponse>>

    @Query("SELECT * FROM quick_responses")
    suspend fun getQuickResponsesList(): List<QuickResponse>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQuickResponse(response: QuickResponse)

    @Delete
    suspend fun deleteQuickResponse(response: QuickResponse)

    // ================= APP SETTINGS =================

    @Query("SELECT value FROM app_settings WHERE `key` = :key")
    suspend fun getSetting(key: String): String?

    @Query("SELECT * FROM app_settings")
    suspend fun getAllSettingsList(): List<AppSetting>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSetting(setting: AppSetting)

    @Query("""
        DELETE FROM app_settings
        WHERE `key` LIKE 'cnap\_%' ESCAPE '\'
          AND rowid NOT IN (
              SELECT rowid FROM app_settings
              WHERE `key` LIKE 'cnap\_%' ESCAPE '\'
              ORDER BY rowid DESC
              LIMIT :maxEntries
          )
    """)
    suspend fun pruneOldCnapSettings(maxEntries: Int = MAX_CACHED_CNAP_ENTRIES)

    @Transaction
    suspend fun upsertCnapSettingCapped(
        key: String,
        value: String,
        maxEntries: Int = MAX_CACHED_CNAP_ENTRIES
    ) {
        insertSetting(AppSetting(key, value))
        pruneOldCnapSettings(maxEntries.coerceAtLeast(1))
    }

    companion object {
        const val MAX_CACHED_CNAP_ENTRIES = 200
    }

    // ================= CALL NOTES =================

    @Query("SELECT * FROM call_notes WHERE number = :number ORDER BY id DESC")
    fun getCallNotesForNumberFlow(number: String): Flow<List<CallNote>>

    @Query("SELECT * FROM call_notes WHERE number = :number ORDER BY id DESC LIMIT 1")
    suspend fun getLatestCallNote(number: String): CallNote?

    @Query("SELECT * FROM call_notes ORDER BY id DESC")
    fun getAllCallNotesFlow(): Flow<List<CallNote>>

    @Query("SELECT * FROM call_notes ORDER BY id DESC")
    suspend fun getAllCallNotesList(): List<CallNote>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCallNote(callNote: CallNote)

    @Query("DELETE FROM call_notes WHERE id = :id")
    suspend fun deleteCallNoteById(id: Long)

    @Query("DELETE FROM call_notes WHERE number = :number")
    suspend fun deleteCallNotesForNumber(number: String)

    // ================= SPAM NUMBERS =================

    @Query("SELECT * FROM spam_numbers ORDER BY number ASC")
    fun getAllSpamNumbersFlow(): Flow<List<SpamNumber>>

    @Query("SELECT * FROM spam_numbers ORDER BY number ASC")
    suspend fun getAllSpamNumbersList(): List<SpamNumber>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSpamNumber(spam: SpamNumber)

    @Transaction
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSpamNumbers(spam: List<SpamNumber>)

    @Delete
    suspend fun deleteSpamNumber(spam: SpamNumber)

    @Query("DELETE FROM spam_numbers")
    suspend fun clearAllSpam()

    @Query("SELECT EXISTS(SELECT 1 FROM spam_numbers WHERE number = :number)")
    suspend fun isSpamNumber(number: String): Boolean

    @Query(
        "SELECT number FROM spam_numbers WHERE " +
            "number LIKE '%*%' " +
            "OR LOWER(number) = LOWER(:raw) " +
            "OR number = :clean " +
            "OR (:suffix7 != '' AND number LIKE '%' || SUBSTR(:suffix7, 4, 1) || '%' || SUBSTR(:suffix7, 5, 1) || '%' || SUBSTR(:suffix7, 6, 1) || '%' || SUBSTR(:suffix7, 7, 1) || '%') " +
            "OR (:suffix7 = '' AND LENGTH(:digits) = 1 AND number LIKE '%' || :digits || '%') " +
            "OR (:suffix7 = '' AND LENGTH(:digits) > 1 AND number LIKE '%' || SUBSTR(:digits, 1, 1) || '%' || SUBSTR(:digits, -1, 1) || '%')"
    )
    suspend fun findCandidateSpamNumbers(raw: String, clean: String, digits: String, suffix7: String): List<String>

    // ================= CALL REMINDERS =================

    @Query("SELECT * FROM call_reminders ORDER BY reminderTime ASC")
    fun getAllRemindersFlow(): Flow<List<CallReminder>>

    @Query("SELECT * FROM call_reminders ORDER BY reminderTime ASC")
    suspend fun getAllRemindersList(): List<CallReminder>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReminder(reminder: CallReminder): Long

    @Update
    suspend fun updateReminder(reminder: CallReminder)

    @Delete
    suspend fun deleteReminder(reminder: CallReminder)

    @Query("DELETE FROM call_reminders WHERE id = :id")
    suspend fun deleteReminderById(id: Int)
}