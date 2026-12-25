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

package io.github.securephoneapps.securedialer.data

import android.content.Context
import io.github.securephoneapps.securedialer.DialerRepository
import io.github.securephoneapps.securedialer.R
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.LabeledAddress
import io.github.securephoneapps.securedialer.model.LabeledEmail
import io.github.securephoneapps.securedialer.model.LabeledNumber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.StringReader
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
            val workLabel = context.getString(R.string.label_work).lowercase(Locale.ROOT)
            val homeLabel = context.getString(R.string.label_home).lowercase(Locale.ROOT)
            val mainLabel = context.getString(R.string.label_main).lowercase(Locale.ROOT)
            val mobileLabel = context.getString(R.string.label_mobile).lowercase(Locale.ROOT)
            val otherLabel = context.getString(R.string.label_other).lowercase(Locale.ROOT)
            buildString {
                contacts.forEach { contact ->
                    append("BEGIN:VCARD\r\nVERSION:3.0\r\n")
                    append("FN:").append(VcfEncodingUtils.escapeVcfValue(contact.name)).append("\r\n")
                    contact.getAllNumbers().forEach { num ->
                        val sanitizedNumber = num.number.replace("\r", "").replace("\n", "")
                        if (sanitizedNumber.isNotBlank()) {
                            val type = when (num.label.trim().lowercase(Locale.ROOT)) {
                                "work", workLabel -> "WORK"
                                "home", homeLabel -> "HOME"
                                "main", mainLabel -> "PREF"
                                "mobile", mobileLabel -> "CELL"
                                else -> "VOICE"
                            }
                            append("TEL;TYPE=").append(type).append(":").append(sanitizedNumber).append("\r\n")
                        }
                    }
                    contact.getAllEmails().forEach { eml ->
                        val type = when (eml.label.trim().lowercase(Locale.ROOT)) {
                            "work", workLabel -> "WORK"
                            "other", otherLabel -> "OTHER"
                            else -> "HOME"
                        }
                        append("EMAIL;TYPE=").append(type).append(":").append(VcfEncodingUtils.escapeVcfValue(eml.email)).append("\r\n")
                    }
                    contact.getAllAddresses().forEach { adr ->
                        val type = when (adr.label.trim().lowercase(Locale.ROOT)) {
                            "work", workLabel -> "WORK"
                            "other", otherLabel -> "OTHER"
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
            val parsed = parseVcfRecords(vcfContent, context)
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

    internal fun parseVcfRecords(
        vcfContent: String,
        context: Context? = null
    ): List<BackupRestoreManager.ParsedVcfContact> {
        val companyPrefix = context?.getString(R.string.company_colon_prefix) ?: "Company: "
        val titlePrefix = context?.getString(R.string.title_colon_prefix) ?: "Title: "
        val birthdayPrefix = context?.getString(R.string.birthday_colon_prefix) ?: "Birthday: "
        val websitePrefix = context?.getString(R.string.website_colon_prefix) ?: "Website: "
        val nicknamePrefix = context?.getString(R.string.nickname_colon_prefix) ?: "Nickname: "
        val unknownName = context?.getString(R.string.unknown) ?: "Unknown"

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

        fun processLogicalLine(line: String) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return
            if (trimmed.equals("BEGIN:VCARD", ignoreCase = true)) {
                inCard = true
                resetCard()
                return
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
                                if (currentOrg.isNotBlank()) add("$companyPrefix$currentOrg")
                                if (currentTitle.isNotBlank()) add("$titlePrefix$currentTitle")
                                if (currentBirthday.isNotBlank()) add("$birthdayPrefix$currentBirthday")
                                if (currentUrls.isNotEmpty()) add("$websitePrefix${currentUrls.joinToString(", ")}")
                                if (currentNickname.isNotBlank()) add("$nicknamePrefix$currentNickname")
                                addAll(extraFields)
                            }
                            if (structuredExtras.isNotEmpty()) {
                                if (isNotEmpty()) append("\n")
                                append(structuredExtras.joinToString("\n"))
                            }
                        }
                        results.add(
                            BackupRestoreManager.ParsedVcfContact(
                                name = resolvedName.ifBlank { unknownName },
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
                return
            }
            if (!inCard) return

            val colonIndex = VcfEncodingUtils.findUnquotedColonIndex(trimmed)
            if (colonIndex == -1) return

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

        val pendingLine = StringBuilder()
        var hasPendingLine = false
        var pendingIsQuotedPrintable = false
        var isFirstLine = true

        BufferedReader(StringReader(vcfContent)).use { reader ->
            while (true) {
                val rawRead = reader.readLine() ?: break
                val rawLine = if (isFirstLine) {
                    isFirstLine = false
                    rawRead.removePrefix("\uFEFF")
                } else {
                    rawRead
                }

                if (hasPendingLine &&
                    pendingIsQuotedPrintable &&
                    pendingLine.isNotEmpty() &&
                    pendingLine[pendingLine.length - 1] == '='
                ) {
                    pendingLine.setLength(pendingLine.length - 1)
                    if (rawLine.startsWith(" ") || rawLine.startsWith("\t")) {
                        pendingLine.append(rawLine, 1, rawLine.length)
                    } else {
                        pendingLine.append(rawLine)
                    }
                } else if (hasPendingLine && (rawLine.startsWith(" ") || rawLine.startsWith("\t"))) {
                    pendingLine.append(rawLine, 1, rawLine.length)
                    if (!pendingIsQuotedPrintable) {
                        pendingIsQuotedPrintable = VcfEncodingUtils.isInsideQuotedPrintableLine(pendingLine.toString())
                    }
                } else {
                    if (hasPendingLine) {
                        processLogicalLine(pendingLine.toString())
                    }
                    pendingLine.setLength(0)
                    pendingLine.append(rawLine)
                    hasPendingLine = true
                    pendingIsQuotedPrintable = VcfEncodingUtils.isInsideQuotedPrintableLine(rawLine)
                }
            }
        }
        if (hasPendingLine) {
            processLogicalLine(pendingLine.toString())
        }
        return results
    }
}
