/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.ui.viewmodel

import io.github.securephoneapps.securedialer.ContactNameFormat
import io.github.securephoneapps.securedialer.formatContactName
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.DialpadMatch
import io.github.securephoneapps.securedialer.util.T9HighlightHelper
import java.text.Normalizer
import java.util.Locale

internal object DialerDialpadMatchEngine {
    private val diacriticsRegex = Regex("\\p{InCombiningDiacriticalMarks}+")

    private fun normalizeText(input: String): String {
        if (input.all { it.code in 32..126 }) {
            return input.lowercase(Locale.ROOT)
        }
        return Normalizer.normalize(input, Normalizer.Form.NFD)
            .replace(diacriticsRegex, "")
            .lowercase(Locale.ROOT)
    }

    fun computeMatches(
        contacts: List<Contact>,
        recents: List<CallRecord>,
        query: String,
        nameFormat: ContactNameFormat,
        limit: Int = 15
    ): List<DialpadMatch> {
        if (query.isBlank()) return emptyList()

        val cleanQuery = query.trim()
        val cleanQueryDigits = cleanQuery.filter { it.isDigit() || it == '+' }
        val normalizedQuery = normalizeText(cleanQuery)

        val matchedContacts = contacts.asSequence().filter { contact ->
            if (contact.number.isBlank()) return@filter false

            val normalizedName = normalizeText(contact.name)
            val cleanContactNumber = contact.number.filter { it.isDigit() || it == '+' }
            val t9 = if (contact.t9Mapping.isNotBlank()) contact.t9Mapping else T9HighlightHelper.nameToT9(contact.name)

            normalizedName.contains(normalizedQuery) ||
                (cleanQueryDigits.isNotEmpty() && cleanContactNumber.contains(cleanQueryDigits)) ||
                contact.number.contains(cleanQuery, ignoreCase = true) ||
                t9.contains(cleanQuery, ignoreCase = true)
        }.distinctBy { it.number }
            .map { contact ->
                DialpadMatch(
                    number = contact.number,
                    name = formatContactName(contact.name, nameFormat),
                    label = contact.label,
                    avatarText = contact.avatarText,
                    avatarBgValue = contact.avatarBgValue,
                    avatarTextColorValue = contact.avatarTextColorValue,
                    isFromContacts = true,
                    isFromRecents = false,
                    photoUri = contact.photoUri
                )
            }.take(limit).toList()

        if (matchedContacts.size >= limit) {
            return matchedContacts
        }

        val contactNumbers = matchedContacts.map { it.number }.toSet()
        val matchedRecents = recents.asSequence().filter { record ->
            if (record.number.isBlank() || record.number in contactNumbers) return@filter false

            val normalizedName = normalizeText(record.name)
            val cleanRecNumber = record.number.filter { it.isDigit() || it == '+' }
            val t9 = T9HighlightHelper.nameToT9(record.name)

            normalizedName.contains(normalizedQuery) ||
                (cleanQueryDigits.isNotEmpty() && cleanRecNumber.contains(cleanQueryDigits)) ||
                record.number.contains(cleanQuery, ignoreCase = true) ||
                t9.contains(cleanQuery, ignoreCase = true)
        }.distinctBy { it.number }
            .map { record ->
                DialpadMatch(
                    number = record.number,
                    name = if (record.name == "Unknown" || record.name.isBlank()) {
                        record.name
                    } else {
                        formatContactName(record.name, nameFormat)
                    },
                    label = "Recent • ${record.label}",
                    avatarText = record.avatarText,
                    avatarBgValue = record.avatarBgValue,
                    avatarTextColorValue = record.avatarTextColorValue,
                    isFromContacts = false,
                    isFromRecents = true,
                    photoUri = record.photoUri
                )
            }.take(limit - matchedContacts.size).toList()

        return matchedContacts + matchedRecents
    }
}
