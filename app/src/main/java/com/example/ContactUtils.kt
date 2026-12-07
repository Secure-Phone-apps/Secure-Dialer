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

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import com.example.data.AppDatabase
import com.example.model.AppSetting
import com.example.model.Contact
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object ContactCache {
    private data class IndexSnapshot(
        val fullNumMap: Map<String, Contact>,
        val suffixMaps: Map<Int, Map<String, Contact>>,
        val cnapMap: Map<String, String>,
        val cnapSuffixMaps: Map<Int, Map<String, String>>
    )

    @Volatile
    private var snapshot = IndexSnapshot(
        fullNumMap = emptyMap(),
        suffixMaps = (7..10).associateWith { emptyMap() },
        cnapMap = emptyMap(),
        cnapSuffixMaps = (7..10).associateWith { emptyMap() }
    )

    @Synchronized
    fun init(contacts: List<Contact>, settings: List<AppSetting>) {
        val newFull = HashMap<String, Contact>()
        val newSuffixes = mutableMapOf<Int, MutableMap<String, Contact>>()
        for (i in 7..10) newSuffixes[i] = HashMap()

        for (contact in contacts) {
            for (labeledNum in contact.getAllNumbers()) {
                val clean = labeledNum.number.filter { it.isDigit() }
                if (clean.isEmpty()) continue
                newFull[clean] = contact
                val len = clean.length
                for (i in 7..10) {
                    if (len >= i) {
                        newSuffixes[i]?.put(clean.takeLast(i), contact)
                    }
                }
            }
        }

        val newCnap = HashMap<String, String>()
        val newCnapSuffixes = mutableMapOf<Int, MutableMap<String, String>>()
        for (i in 7..10) newCnapSuffixes[i] = HashMap()
        val prefix = "cnap_"

        for (setting in settings) {
            if (setting.key.startsWith(prefix)) {
                val cleanKey = setting.key.substring(prefix.length).filter { it.isDigit() }
                if (cleanKey.isNotEmpty()) {
                    val name = setting.value
                    newCnap[cleanKey] = name
                    val len = cleanKey.length
                    for (i in 7..10) {
                        if (len >= i) {
                            newCnapSuffixes[i]?.put(cleanKey.takeLast(i), name)
                        }
                    }
                }
            }
        }

        snapshot = IndexSnapshot(
            fullNumMap = newFull,
            suffixMaps = newSuffixes,
            cnapMap = newCnap,
            cnapSuffixMaps = newCnapSuffixes
        )
    }

    @Synchronized
    fun initCnapFromSettings(settings: List<AppSetting>) {
        val current = snapshot
        val newCnap = HashMap(current.cnapMap)
        val newCnapSuffixes = (7..10).associateWith { len ->
            HashMap(current.cnapSuffixMaps[len].orEmpty())
        }
        val prefix = "cnap_"

        for (setting in settings) {
            if (setting.key.startsWith(prefix)) {
                val cleanKey = setting.key.substring(prefix.length).filter { it.isDigit() }
                if (cleanKey.isNotEmpty()) {
                    val name = setting.value
                    newCnap[cleanKey] = name
                    val len = cleanKey.length
                    for (i in 7..10) {
                        if (len >= i) {
                            newCnapSuffixes[i]?.put(cleanKey.takeLast(i), name)
                        }
                    }
                }
            }
        }

        snapshot = current.copy(cnapMap = newCnap, cnapSuffixMaps = newCnapSuffixes)
    }

    @Synchronized
    fun putCnapName(number: String, cnapName: String) {
        val clean = number.filter { it.isDigit() }
        if (clean.isEmpty() || cnapName.isBlank()) return

        val current = snapshot
        val newCnap = HashMap(current.cnapMap).apply { put(clean, cnapName) }
        val newCnapSuffixes = (7..10).associateWith { len ->
            HashMap(current.cnapSuffixMaps[len].orEmpty())
        }
        val len = clean.length
        for (i in 7..10) {
            if (len >= i) {
                newCnapSuffixes[i]?.put(clean.takeLast(i), cnapName)
            }
        }

        snapshot = current.copy(cnapMap = newCnap, cnapSuffixMaps = newCnapSuffixes)
    }

    fun getContact(number: String): Contact? {
        val clean = number.filter { it.isDigit() }
        if (clean.isEmpty()) return null
        val current = snapshot

        current.fullNumMap[clean]?.let { return it }
        val len = clean.length
        for (i in 10 downTo 7) {
            if (len >= i) {
                current.suffixMaps[i]?.get(clean.takeLast(i))?.let { return it }
            }
        }
        return null
    }

    fun getCnapName(number: String): String? {
        val clean = number.filter { it.isDigit() }
        if (clean.isEmpty()) return null
        val current = snapshot

        current.cnapMap[clean]?.let { return it }
        val len = clean.length
        for (i in 10 downTo 7) {
            if (len >= i) {
                current.cnapSuffixMaps[i]?.get(clean.takeLast(i))?.let { return it }
            }
        }
        return null
    }
}

fun getContactNameFromNumber(context: Context, number: String): String? {
    if (number.isBlank()) return null

    ContactCache.getContact(number)?.name?.let { return it }

    return try {
        val safeContext = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try { context.createAttributionContext("default") } catch (_: Exception) { context }
        } else {
            context
        }
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        safeContext.contentResolver.query(
            uri,
            arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    } catch (_: Exception) {
        null
    }
}

suspend fun getContactNameFromNumberAsync(context: Context, number: String): String? {
    if (number.isBlank()) return null
    ContactCache.getContact(number)?.name?.let { return it }
    return withContext(Dispatchers.IO) {
        getContactNameFromNumber(context, number)
    }
}

suspend fun getSavedCnapName(context: Context, number: String): String? {
    if (number.isBlank()) return null
    ContactCache.getCnapName(number)?.let { return it }

    return withContext(Dispatchers.IO) {
        try {
            val clean = number.filter { it.isDigit() }
            val db = AppDatabase.getDatabase(context)
            val direct = db.dialerDao().getSetting("cnap_$clean")
            if (!direct.isNullOrBlank()) {
                ContactCache.putCnapName(clean, direct)
                return@withContext direct
            }
            val settings = db.dialerDao().getAllSettingsList()
            ContactCache.initCnapFromSettings(settings)
            ContactCache.getCnapName(number)
        } catch (_: Exception) {
            null
        }
    }
}

fun getSavedCnapNameSync(
    @Suppress("UNUSED_PARAMETER") context: Context,
    number: String
): String? = getSavedCnapNameSync(number)

fun getSavedCnapNameSync(number: String): String? {
    if (number.isBlank()) return null
    return ContactCache.getCnapName(number)
}

enum class ContactNameFormat(val key: String) {
    FIRST_NAME_FIRST("FIRST_NAME_FIRST"),
    LAST_NAME_FIRST("LAST_NAME_FIRST")
}

fun formatContactName(rawName: String, format: ContactNameFormat): String {
    val trimmed = rawName.trim()
    if (trimmed.isEmpty()) return ""

    if (trimmed.contains(",")) {
        val parts = trimmed.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size >= 2) {
            val lastName = parts[0]
            val firstName = parts.drop(1).joinToString(" ")
            return when (format) {
                ContactNameFormat.FIRST_NAME_FIRST -> "$firstName $lastName"
                ContactNameFormat.LAST_NAME_FIRST -> "$lastName, $firstName"
            }
        }
        return trimmed
    }

    val parts = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (parts.size <= 1) return trimmed

    val firstName = parts.dropLast(1).joinToString(" ")
    val lastName = parts.last()

    return when (format) {
        ContactNameFormat.FIRST_NAME_FIRST -> "$firstName $lastName"
        ContactNameFormat.LAST_NAME_FIRST -> "$lastName, $firstName"
    }
}

fun getContactSortKey(rawName: String, format: ContactNameFormat): String {
    val trimmed = rawName.trim()
    if (trimmed.isEmpty()) return ""
    return formatContactName(trimmed, format).uppercase(java.util.Locale.ROOT)
}