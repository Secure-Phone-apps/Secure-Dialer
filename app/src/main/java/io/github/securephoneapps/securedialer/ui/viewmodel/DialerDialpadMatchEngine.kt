/*
 * Copyright (C) 2026 Secure-Phone-apps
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
    private fun newLruCache(): MutableMap<String, String> = java.util.Collections.synchronizedMap(
        object : java.util.LinkedHashMap<String, String>(128, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 1024
        }
    )

    private val normalizedTextCache = newLruCache()
    private val dialableDigitsCache = newLruCache()
    private val t9Cache = newLruCache()

    private fun normalizeText(input: String): String {
        if (input.isEmpty()) return ""
        normalizedTextCache[input]?.let { return it }
        val ascii = input.all { it.code in 32..126 }
        val result = if (ascii) {
            input.lowercase(Locale.ROOT)
        } else {
            Normalizer.normalize(input, Normalizer.Form.NFD)
                .replace(diacriticsRegex, "")
                .lowercase(Locale.ROOT)
        }
        normalizedTextCache[input] = result
        return result
    }

    private fun extractDialable(raw: String): String {
        if (raw.isEmpty()) return ""
        dialableDigitsCache[raw]?.let { return it }
        val sb = StringBuilder(raw.length)
        for (i in 0 until raw.length) {
            val c = raw[i]
            if (c.isDigit() || c == '+') sb.append(c)
        }
        val result = sb.toString()
        dialableDigitsCache[raw] = result
        return result
    }

    private fun cachedT9(name: String): String {
        if (name.isEmpty()) return ""
        t9Cache[name]?.let { return it }
        return T9HighlightHelper.nameToT9(name).also { t9Cache[name] = it }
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
        val cleanQueryDigits = extractDialable(cleanQuery)
        val normalizedQuery = normalizeText(cleanQuery)

        val matchedContacts = contacts.asSequence().filter { contact ->
            if (contact.number.isBlank()) return@filter false

            val normalizedName = normalizeText(contact.name)
            val cleanContactNumber = extractDialable(contact.number)
            val t9 = if (contact.t9Mapping.isNotBlank()) contact.t9Mapping else cachedT9(contact.name)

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

        val contactNumbers = matchedContacts.mapTo(HashSet(matchedContacts.size)) { it.number }
        val matchedRecents = recents.asSequence().filter { record ->
            if (record.number.isBlank() || record.number in contactNumbers) return@filter false

            val normalizedName = normalizeText(record.name)
            val cleanRecNumber = extractDialable(record.number)
            val t9 = cachedT9(record.name)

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
