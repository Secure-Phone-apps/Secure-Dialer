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

import android.content.Context
import io.github.securephoneapps.securedialer.DialerRepository
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.LabeledAddress
import io.github.securephoneapps.securedialer.model.LabeledEmail
import io.github.securephoneapps.securedialer.model.LabeledNumber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
            val contacts = contactsOverride ?: AppDatabase.getDatabase(context).dialerDao()
                .getAllContactsList()
                .filterNot { it.isPrivateVault }
            buildString {
                contacts.forEach { contact ->
                    append("BEGIN:VCARD\r\nVERSION:3.0\r\n")
                    append("FN:").append(VcfEncodingUtils.escapeVcfValue(contact.name)).append("\r\n")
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
                        append("EMAIL;TYPE=").append(type).append(":").append(VcfEncodingUtils.escapeVcfValue(eml.email)).append("\r\n")
                    }
                    contact.getAllAddresses().forEach { adr ->
                        val type = when (adr.label.lowercase(Locale.ROOT)) {
                            "work" -> "WORK"
                            "other" -> "OTHER"
                            else -> "HOME"
                        }
                        append("ADR;TYPE=").append(type).append(":;;").append(VcfEncodingUtils.escapeVcfValue(adr.address.replace(";", " "))).append(";;;;\r\n")
                    }
                    if (contact.note.isNotBlank()) {
                        append("NOTE:").append(VcfEncodingUtils.escapeVcfValue(contact.note)).append("\r\n")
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
            if (prev != null && VcfEncodingUtils.isInsideQuotedPrintableLine(prev) && prev.endsWith("=")) {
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

            val colonIndex = VcfEncodingUtils.findUnquotedColonIndex(trimmed)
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
                    val decoded = VcfEncodingUtils.decodeVcfField(header, rawValue).trim()
                    if (decoded.isNotEmpty()) currentName = decoded
                }
                "N" -> {
                    if (currentName.isBlank()) {
                        val rawParts = VcfEncodingUtils.splitVcfStructuredValue(VcfEncodingUtils.decodeVcfFieldWithoutUnescape(header, rawValue))
                        // RFC 2426 N format: Family;Given;Additional;Prefix;Suffix
                        val family = VcfEncodingUtils.unescapeVcfValue(rawParts.getOrNull(0) ?: "")
                        val given = VcfEncodingUtils.unescapeVcfValue(rawParts.getOrNull(1) ?: "")
                        val middle = VcfEncodingUtils.unescapeVcfValue(rawParts.getOrNull(2) ?: "")
                        val prefix = VcfEncodingUtils.unescapeVcfValue(rawParts.getOrNull(3) ?: "")
                        val suffix = VcfEncodingUtils.unescapeVcfValue(rawParts.getOrNull(4) ?: "")
                        val assembled = listOf(prefix, given, middle, family, suffix)
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .joinToString(" ")
                        if (assembled.isNotBlank()) currentName = assembled
                    }
                }
                "TEL" -> {
                    var numVal = VcfEncodingUtils.decodeVcfField(header, rawValue).trim()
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
                    var emailVal = VcfEncodingUtils.decodeVcfField(header, rawValue).trim()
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
                    val rawParts = VcfEncodingUtils.splitVcfStructuredValue(VcfEncodingUtils.decodeVcfFieldWithoutUnescape(header, rawValue))
                    val cleaned = rawParts
                        .map { VcfEncodingUtils.unescapeVcfValue(it).trim() }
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
                        val customLabel = VcfEncodingUtils.decodeVcfField(header, rawValue)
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
                    val noteVal = VcfEncodingUtils.decodeVcfField(header, rawValue).trim()
                    if (noteVal.isNotBlank()) currentNotes.add(noteVal)
                }
                "ORG" -> {
                    val parts = VcfEncodingUtils.splitVcfStructuredValue(VcfEncodingUtils.decodeVcfFieldWithoutUnescape(header, rawValue))
                        .map { VcfEncodingUtils.unescapeVcfValue(it).trim() }
                        .filter { it.isNotBlank() }
                    val orgVal = parts.firstOrNull() ?: ""
                    val deptVal = parts.drop(1).joinToString(" - ")
                    if (orgVal.isNotBlank()) currentOrg = orgVal
                    if (deptVal.isNotBlank()) extraFields.add("Department: $deptVal")
                }
                "TITLE" -> {
                    val titleVal = VcfEncodingUtils.decodeVcfField(header, rawValue).trim()
                    if (titleVal.isNotBlank()) currentTitle = titleVal
                }
                "ROLE" -> {
                    val roleVal = VcfEncodingUtils.decodeVcfField(header, rawValue).trim()
                    if (roleVal.isNotBlank()) {
                        if (currentTitle.isBlank()) currentTitle = roleVal else extraFields.add("Role: $roleVal")
                    }
                }
                "BDAY" -> {
                    val bdayVal = VcfEncodingUtils.decodeVcfField(header, rawValue).trim()
                    if (bdayVal.isNotBlank()) currentBirthday = bdayVal
                }
                "URL" -> {
                    val urlVal = VcfEncodingUtils.decodeVcfField(header, rawValue).trim()
                    if (urlVal.isNotBlank()) {
                        currentUrls.add(urlVal)
                    }
                }
                "NICKNAME", "X-NICKNAME" -> {
                    val nickVal = VcfEncodingUtils.decodeVcfField(header, rawValue).trim()
                    if (nickVal.isNotBlank()) currentNickname = nickVal
                }
                "IMPP" -> {
                    val imVal = VcfEncodingUtils.decodeVcfField(header, rawValue).trim()
                    if (imVal.isNotBlank()) extraFields.add("IM: $imVal")
                }
                "CATEGORIES" -> {
                    val catVal = VcfEncodingUtils.decodeVcfField(header, rawValue).trim()
                    if (catVal.isNotBlank()) extraFields.add("Categories: $catVal")
                }
            }
        }
        return results
    }
}
