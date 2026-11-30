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

package com.example.data

import android.content.Context
import com.example.DialerRepository
import com.example.model.Contact
import com.example.model.LabeledAddress
import com.example.model.LabeledEmail
import com.example.model.LabeledNumber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.Locale

/**
 * High-performance vCard (VCF) serialization, parsing, and batch import/export coordinator.
 * Decoupled from BackupRestoreManager to ensure single responsibility and maintainability.
 */
object VcfBackupCoordinator {

    suspend fun exportContactsToVcf(
        context: Context,
        contactsOverride: List<Contact>? = null
    ): String = withContext(Dispatchers.IO) {
        try {
            val contacts = contactsOverride ?: AppDatabase.getDatabase(context).dialerDao().getAllContactsList()
            buildString {
                contacts.forEach { contact ->
                    append("BEGIN:VCARD\r\nVERSION:3.0\r\n")
                    append("FN:").append(escapeVcfValue(contact.name)).append("\r\n")
                    contact.getAllNumbers().forEach { num ->
                        val type = when (num.label.lowercase(Locale.ROOT)) {
                            "work" -> "WORK"
                            "home" -> "HOME"
                            "main" -> "PREF"
                            "mobile" -> "CELL"
                            else -> "VOICE"
                        }
                        append("TEL;TYPE=").append(type).append(":").append(num.number).append("\r\n")
                    }
                    contact.getAllEmails().forEach { eml ->
                        val type = when (eml.label.lowercase(Locale.ROOT)) {
                            "work" -> "WORK"
                            "other" -> "OTHER"
                            else -> "HOME"
                        }
                        append("EMAIL;TYPE=").append(type).append(":").append(escapeVcfValue(eml.email)).append("\r\n")
                    }
                    contact.getAllAddresses().forEach { adr ->
                        val type = when (adr.label.lowercase(Locale.ROOT)) {
                            "work" -> "WORK"
                            "other" -> "OTHER"
                            else -> "HOME"
                        }
                        append("ADR;TYPE=").append(type).append(":;;").append(escapeVcfValue(adr.address.replace(";", " "))).append(";;;;\r\n")
                    }
                    if (contact.note.isNotBlank()) {
                        append("NOTE:").append(escapeVcfValue(contact.note)).append("\r\n")
                    }
                    if (contact.isPrivateVault) {
                        append("X-SECUREDIALER-STORAGE:PRIVATE_VAULT\r\n")
                    }
                    append("END:VCARD\r\n")
                }
            }
        } catch (_: Exception) {
            ""
        }
    }

    suspend fun importContactsFromVcf(
        context: Context,
        vcfContent: String,
        saveToPrivateVault: Boolean = false,
        accountName: String = "",
        accountType: String = ""
    ): Boolean {
        val result = importContactsFromVcfDetailed(
            context = context,
            vcfContent = vcfContent,
            saveToPrivateVault = saveToPrivateVault,
            accountName = accountName,
            accountType = accountType
        )
        return result.importedCount > 0
    }

    suspend fun importContactsFromVcfDetailed(
        context: Context,
        vcfContent: String,
        saveToPrivateVault: Boolean = false,
        accountName: String = "",
        accountType: String = ""
    ): BackupRestoreManager.VcfImportResult = withContext(Dispatchers.IO) {
        try {
            val parsed = parseVcfRecords(vcfContent)
            if (parsed.isEmpty()) {
                return@withContext BackupRestoreManager.VcfImportResult(0, 0, saveToPrivateVault)
            }
            val repo = DialerRepository.getInstance(context)
            var imported = 0
            var skipped = 0
            for (record in parsed) {
                try {
                    repo.addContactWithDetails(
                        name = record.name,
                        numbers = record.numbers,
                        emails = record.emails,
                        addresses = record.addresses,
                        accountName = accountName,
                        accountType = accountType,
                        note = record.note,
                        organization = record.organization,
                        title = record.title,
                        birthday = record.birthday,
                        website = record.website,
                        nickname = record.nickname,
                        saveToPrivateVault = saveToPrivateVault,
                        syncAfter = false
                    )
                    imported++
                } catch (_: Exception) {
                    skipped++
                }
            }
            if (imported > 0 && !saveToPrivateVault) {
                repo.syncContacts(true)
            }
            BackupRestoreManager.VcfImportResult(imported, skipped, saveToPrivateVault)
        } catch (_: Exception) {
            BackupRestoreManager.VcfImportResult(0, 0, saveToPrivateVault)
        }
    }

    internal fun parseVcfRecords(vcfContent: String): List<BackupRestoreManager.ParsedVcfContact> {
        val sanitized = vcfContent.removePrefix("\uFEFF")
        val rawLines = sanitized.split(Regex("\\r?\\n"))
        val logicalLines = mutableListOf<String>()

        for (rawLine in rawLines) {
            val prev = logicalLines.lastOrNull()
            if (prev != null && isInsideQuotedPrintableLine(prev) && prev.endsWith("=")) {
                val withoutSoftBreak = prev.dropLast(1)
                val nextPart = if (rawLine.startsWith(" ") || rawLine.startsWith("\t")) rawLine.drop(1) else rawLine
                logicalLines[logicalLines.lastIndex] = withoutSoftBreak + nextPart
            } else if (prev != null && (rawLine.startsWith(" ") || rawLine.startsWith("\t"))) {
                logicalLines[logicalLines.lastIndex] = prev + rawLine.drop(1)
            } else {
                logicalLines.add(rawLine)
            }
        }

        val results = mutableListOf<BackupRestoreManager.ParsedVcfContact>()
        var inCard = false
        var currentName = ""
        val currentNumbers = mutableListOf<LabeledNumber>()
        val currentEmails = mutableListOf<LabeledEmail>()
        val currentAddresses = mutableListOf<LabeledAddress>()
        val currentNotes = mutableListOf<String>()
        var currentOrg = ""
        var currentTitle = ""
        var currentBirthday = ""
        var currentUrl = ""
        val currentUrls = mutableListOf<String>()
        var currentNickname = ""
        val extraFields = mutableListOf<String>()
        val groupToPhoneIndex = mutableMapOf<String, Int>()
        val groupToEmailIndex = mutableMapOf<String, Int>()
        val groupToAddressIndex = mutableMapOf<String, Int>()

        fun resetCard() {
            currentName = ""
            currentNumbers.clear()
            currentEmails.clear()
            currentAddresses.clear()
            currentNotes.clear()
            currentOrg = ""
            currentTitle = ""
            currentBirthday = ""
            currentUrl = ""
            currentUrls.clear()
            currentNickname = ""
            extraFields.clear()
            groupToPhoneIndex.clear()
            groupToEmailIndex.clear()
            groupToAddressIndex.clear()
        }

        for (line in logicalLines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            if (trimmed.equals("BEGIN:VCARD", ignoreCase = true)) {
                inCard = true
                resetCard()
                continue
            }
            if (trimmed.equals("END:VCARD", ignoreCase = true)) {
                if (inCard) {
                    val fallbackName = currentNumbers.firstOrNull()?.number
                        ?: currentEmails.firstOrNull()?.email
                        ?: currentOrg
                        ?: currentNickname
                        ?: ""
                    val resolvedName = currentName.ifBlank { fallbackName }
                    val hasAnyData = resolvedName.isNotBlank() ||
                            currentNumbers.isNotEmpty() ||
                            currentEmails.isNotEmpty() ||
                            currentAddresses.isNotEmpty() ||
                            currentNotes.isNotEmpty() ||
                            currentOrg.isNotBlank() ||
                            currentTitle.isNotBlank() ||
                            currentBirthday.isNotBlank() ||
                            currentUrls.isNotEmpty() ||
                            currentNickname.isNotBlank() ||
                            extraFields.isNotEmpty()
                    if (hasAnyData) {
                        val combinedNote = buildString {
                            if (currentNotes.isNotEmpty()) append(currentNotes.joinToString("\n"))
                            val structuredExtras = buildList {
                                if (currentOrg.isNotBlank()) add("Company: $currentOrg")
                                if (currentTitle.isNotBlank()) add("Title: $currentTitle")
                                if (currentBirthday.isNotBlank()) add("Birthday: $currentBirthday")
                                if (currentUrls.isNotEmpty()) add("Website: ${currentUrls.joinToString(", ")}")
                                if (currentNickname.isNotBlank()) add("Nickname: $currentNickname")
                                addAll(extraFields)
                            }
                            if (structuredExtras.isNotEmpty()) {
                                if (isNotEmpty()) append("\n")
                                append(structuredExtras.joinToString("\n"))
                            }
                        }
                        results.add(
                            BackupRestoreManager.ParsedVcfContact(
                                name = resolvedName.ifBlank { "Unknown" },
                                numbers = currentNumbers.toList(),
                                emails = currentEmails.toList(),
                                addresses = currentAddresses.toList(),
                                note = combinedNote.trim(),
                                organization = currentOrg.trim(),
                                title = currentTitle.trim(),
                                birthday = currentBirthday.trim(),
                                website = currentUrls.joinToString(", "),
                                nickname = currentNickname.trim()
                            )
                        )
                    }
                }
                inCard = false
                continue
            }
            if (!inCard) continue

            val colonIndex = findUnquotedColonIndex(trimmed)
            if (colonIndex == -1) continue

            val header = trimmed.substring(0, colonIndex)
            val rawValue = trimmed.substring(colonIndex + 1)
            val firstSegment = header.substringBefore(";")
            val groupPrefix = if (firstSegment.contains(".")) {
                firstSegment.substringBeforeLast(".").trim().lowercase(Locale.ROOT)
            } else ""
            val propName = firstSegment.substringAfterLast(".").trim().uppercase(Locale.ROOT)
            val tagUpper = header.uppercase(Locale.ROOT)

            when (propName) {
                "FN" -> {
                    val decoded = decodeVcfField(header, rawValue).trim()
                    if (decoded.isNotEmpty()) currentName = decoded
                }
                "N" -> {
                    if (currentName.isBlank()) {
                        val rawParts = splitVcfStructuredValue(decodeVcfFieldWithoutUnescape(header, rawValue))
                        // RFC 2426 N format: Family;Given;Additional;Prefix;Suffix
                        val family = unescapeVcfValue(rawParts.getOrNull(0) ?: "")
                        val given = unescapeVcfValue(rawParts.getOrNull(1) ?: "")
                        val middle = unescapeVcfValue(rawParts.getOrNull(2) ?: "")
                        val prefix = unescapeVcfValue(rawParts.getOrNull(3) ?: "")
                        val suffix = unescapeVcfValue(rawParts.getOrNull(4) ?: "")
                        val assembled = listOf(prefix, given, middle, family, suffix)
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .joinToString(" ")
                        if (assembled.isNotBlank()) currentName = assembled
                    }
                }
                "TEL" -> {
                    var numVal = decodeVcfField(header, rawValue).trim()
                    if (numVal.startsWith("tel:", ignoreCase = true)) {
                        numVal = numVal.substring(4).trim()
                    }
                    val label = when {
                        tagUpper.contains("FAX") -> "Other"
                        tagUpper.contains("WORK") -> "Work"
                        tagUpper.contains("HOME") -> "Home"
                        tagUpper.contains("MAIN") -> "Main"
                        tagUpper.contains("OTHER") -> "Other"
                        tagUpper.contains("CELL") || tagUpper.contains("MOBILE") || tagUpper.contains("IPHONE") -> "Mobile"
                        else -> "Mobile"
                    }
                    val isPref = tagUpper.contains("PREF") || currentNumbers.isEmpty()
                    if (numVal.isNotBlank()) {
                        val insertIdx = currentNumbers.size
                        currentNumbers.add(LabeledNumber(number = numVal, label = label, isPrimary = isPref))
                        if (groupPrefix.isNotEmpty()) {
                            groupToPhoneIndex[groupPrefix] = insertIdx
                        }
                    }
                }
                "EMAIL" -> {
                    var emailVal = decodeVcfField(header, rawValue).trim()
                    if (emailVal.startsWith("mailto:", ignoreCase = true)) {
                        emailVal = emailVal.substring(7).trim()
                    }
                    val label = when {
                        tagUpper.contains("WORK") -> "Work"
                        tagUpper.contains("OTHER") -> "Other"
                        else -> "Home"
                    }
                    if (emailVal.isNotBlank()) {
                        val insertIdx = currentEmails.size
                        currentEmails.add(LabeledEmail(email = emailVal, label = label))
                        if (groupPrefix.isNotEmpty()) {
                            groupToEmailIndex[groupPrefix] = insertIdx
                        }
                    }
                }
                "ADR" -> {
                    val rawParts = splitVcfStructuredValue(decodeVcfFieldWithoutUnescape(header, rawValue))
                    val cleaned = rawParts
                        .map { unescapeVcfValue(it).trim() }
                        .filter { it.isNotBlank() }
                        .joinToString(", ")
                    val label = when {
                        tagUpper.contains("WORK") -> "Work"
                        tagUpper.contains("OTHER") -> "Other"
                        else -> "Home"
                    }
                    if (cleaned.isNotBlank()) {
                        val insertIdx = currentAddresses.size
                        currentAddresses.add(LabeledAddress(address = cleaned, label = label))
                        if (groupPrefix.isNotEmpty()) {
                            groupToAddressIndex[groupPrefix] = insertIdx
                        }
                    }
                }
                "X-ABLABEL" -> {
                    if (groupPrefix.isNotEmpty()) {
                        val customLabel = decodeVcfField(header, rawValue)
                            .removePrefix("_\$!<")
                            .removeSuffix(">!\$_")
                            .trim()
                        if (customLabel.isNotBlank()) {
                            groupToPhoneIndex[groupPrefix]?.let { idx ->
                                currentNumbers[idx] = currentNumbers[idx].copy(label = customLabel)
                            }
                            groupToEmailIndex[groupPrefix]?.let { idx ->
                                currentEmails[idx] = currentEmails[idx].copy(label = customLabel)
                            }
                            groupToAddressIndex[groupPrefix]?.let { idx ->
                                currentAddresses[idx] = currentAddresses[idx].copy(label = customLabel)
                            }
                        }
                    }
                }
                "NOTE" -> {
                    val noteVal = decodeVcfField(header, rawValue).trim()
                    if (noteVal.isNotBlank()) currentNotes.add(noteVal)
                }
                "ORG" -> {
                    val parts = splitVcfStructuredValue(decodeVcfFieldWithoutUnescape(header, rawValue))
                        .map { unescapeVcfValue(it).trim() }
                        .filter { it.isNotBlank() }
                    val orgVal = parts.firstOrNull() ?: ""
                    val deptVal = parts.drop(1).joinToString(" - ")
                    if (orgVal.isNotBlank()) currentOrg = orgVal
                    if (deptVal.isNotBlank()) extraFields.add("Department: $deptVal")
                }
                "TITLE" -> {
                    val titleVal = decodeVcfField(header, rawValue).trim()
                    if (titleVal.isNotBlank()) currentTitle = titleVal
                }
                "ROLE" -> {
                    val roleVal = decodeVcfField(header, rawValue).trim()
                    if (roleVal.isNotBlank()) {
                        if (currentTitle.isBlank()) currentTitle = roleVal else extraFields.add("Role: $roleVal")
                    }
                }
                "BDAY" -> {
                    val bdayVal = decodeVcfField(header, rawValue).trim()
                    if (bdayVal.isNotBlank()) currentBirthday = bdayVal
                }
                "URL" -> {
                    val urlVal = decodeVcfField(header, rawValue).trim()
                    if (urlVal.isNotBlank()) {
                        currentUrl = urlVal
                        currentUrls.add(urlVal)
                    }
                }
                "NICKNAME", "X-NICKNAME" -> {
                    val nickVal = decodeVcfField(header, rawValue).trim()
                    if (nickVal.isNotBlank()) currentNickname = nickVal
                }
                "IMPP" -> {
                    val imVal = decodeVcfField(header, rawValue).trim()
                    if (imVal.isNotBlank()) extraFields.add("IM: $imVal")
                }
                "CATEGORIES" -> {
                    val catVal = decodeVcfField(header, rawValue).trim()
                    if (catVal.isNotBlank()) extraFields.add("Categories: $catVal")
                }
            }
        }
        return results
    }

    private fun isInsideQuotedPrintableLine(line: String): Boolean {
        val colonIdx = findUnquotedColonIndex(line)
        return if (colonIdx > 0) {
            line.substring(0, colonIdx).contains("QUOTED-PRINTABLE", ignoreCase = true)
        } else {
            false
        }
    }

    private fun findUnquotedColonIndex(line: String): Int {
        var inQuotes = false
        for (i in line.indices) {
            val c = line[i]
            if (c == '"') {
                inQuotes = !inQuotes
            } else if (c == ':' && !inQuotes) {
                return i
            }
        }
        return -1
    }

    private fun splitVcfStructuredValue(value: String): List<String> {
        val parts = mutableListOf<String>()
        val sb = StringBuilder()
        var escaped = false
        for (c in value) {
            if (escaped) {
                sb.append('\\').append(c)
                escaped = false
            } else if (c == '\\') {
                escaped = true
            } else if (c == ';') {
                parts.add(sb.toString())
                sb.clear()
            } else {
                sb.append(c)
            }
        }
        if (escaped) sb.append('\\')
        parts.add(sb.toString())
        return parts
    }

    private fun decodeVcfFieldWithoutUnescape(header: String, rawValue: String): String {
        if (header.contains("QUOTED-PRINTABLE", ignoreCase = true)) {
            val charsetName = extractCharsetFromHeader(header)
            return decodeQuotedPrintable(rawValue, charsetName)
        }
        return rawValue
    }

    private fun decodeVcfField(tag: String, rawValue: String): String {
        val value = decodeVcfFieldWithoutUnescape(tag, rawValue)
        return unescapeVcfValue(value)
    }

    private fun extractCharsetFromHeader(header: String): String {
        val match = Regex("CHARSET=([^;:]+)", RegexOption.IGNORE_CASE).find(header)
        return match?.groupValues?.getOrNull(1)?.trim()?.removeSurrounding("\"") ?: "UTF-8"
    }

    private fun decodeQuotedPrintable(input: String, charsetName: String = "UTF-8"): String {
        return try {
            val bytes = ByteArrayOutputStream()
            var i = 0
            while (i < input.length) {
                val c = input[i]
                if (c == '=' && i + 2 < input.length) {
                    val hex = input.substring(i + 1, i + 3)
                    val b = hex.toIntOrNull(16)
                    if (b != null) {
                        bytes.write(b)
                        i += 3
                        continue
                    }
                }
                bytes.write(c.code and 0xFF)
                i++
            }
            try {
                bytes.toString(charsetName)
            } catch (_: Exception) {
                bytes.toString("UTF-8")
            }
        } catch (_: Exception) {
            input
        }
    }

    private fun escapeVcfValue(value: String): String {
        return buildString(value.length) {
            for (c in value) {
                when (c) {
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    '\r' -> {}
                    ',' -> append("\\,")
                    ';' -> append("\\;")
                    else -> append(c)
                }
            }
        }
    }

    private fun unescapeVcfValue(value: String): String {
        val trimmed = value.trim()
        if (!trimmed.contains('\\')) return trimmed
        val sb = StringBuilder(trimmed.length)
        var i = 0
        while (i < trimmed.length) {
            val c = trimmed[i]
            if (c == '\\' && i + 1 < trimmed.length) {
                when (val next = trimmed[i + 1]) {
                    'n', 'N' -> sb.append('\n')
                    ',' -> sb.append(',')
                    ';' -> sb.append(';')
                    ':' -> sb.append(':')
                    '\\' -> sb.append('\\')
                    else -> sb.append(next)
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
}
