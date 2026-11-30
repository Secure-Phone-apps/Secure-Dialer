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
import android.net.Uri
import android.util.Base64
import com.example.DialerRepository
import com.example.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object BackupRestoreManager {

    fun isBackupPayloadEncrypted(content: String): Boolean {
        val trimmed = content.trim()
        if (!trimmed.startsWith("{")) return true
        return try {
            val json = JSONObject(trimmed)
            json.optBoolean("encrypted", false)
        } catch (_: Exception) {
            true
        }
    }

    suspend fun writeTextToUri(context: Context, uri: Uri, content: String): Boolean = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openOutputStream(uri)?.use { os ->
                OutputStreamWriter(os, Charsets.UTF_8).use { it.write(content); it.flush() }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun readTextFromUri(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun exportBlockedNumbers(context: Context): String = withContext(Dispatchers.IO) {
        try {
            val list = AppDatabase.getDatabase(context).dialerDao().getBlockedNumbersList()
            val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
            buildString {
                append("# Dialer Blocked Numbers Export\n# Exported: $timestamp\n# Format: One phone number per line\n\n")
                list.forEach { if (it.number.isNotBlank()) append(it.number.trim()).append("\n") }
            }
        } catch (_: Exception) {
            ""
        }
    }

    suspend fun importBlockedNumbers(context: Context, rawData: String): Int = withContext(Dispatchers.IO) {
        try {
            val dao = AppDatabase.getDatabase(context).dialerDao()
            var count = 0
            val trimmed = rawData.trim()

            if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
                try {
                    val array = if (trimmed.startsWith("[")) {
                        JSONArray(trimmed)
                    } else {
                        JSONObject(trimmed).optJSONArray("blocked_numbers") ?: JSONArray()
                    }
                    for (i in 0 until array.length()) {
                        val num = array.optString(i, "").trim()
                        if (num.isNotBlank()) {
                            dao.insertBlockedNumber(BlockedNumber(number = num))
                            count++
                        }
                    }
                } catch (_: Exception) {}
            }

            if (count == 0) {
                trimmed.lineSequence()
                    .map { it.trim().replace("\"", "") }
                    .filter { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("//") }
                    .map { if (it.contains(",")) it.split(",")[0].trim() else it }
                    .filter { it.length >= 2 }
                    .forEach {
                        dao.insertBlockedNumber(BlockedNumber(number = it))
                        count++
                    }
            }
            count
        } catch (_: Exception) {
            0
        }
    }

    data class VcfImportResult(
        val importedCount: Int,
        val skippedCount: Int,
        val savedToPrivateVault: Boolean
    )

    internal data class ParsedVcfContact(
        val name: String,
        val numbers: List<LabeledNumber>,
        val emails: List<LabeledEmail>,
        val addresses: List<LabeledAddress>,
        val note: String,
        val organization: String,
        val title: String,
        val birthday: String,
        val website: String,
        val nickname: String
    )

    suspend fun exportBackup(context: Context, password: String = ""): String {
        val chars = password.toCharArray()
        return exportBackup(context, chars)
    }

    suspend fun exportBackup(context: Context, passwordChars: CharArray): String = withContext(Dispatchers.IO) {
        try {
            val dao = AppDatabase.getDatabase(context).dialerDao()
            val converters = Converters()

            val json = JSONObject().apply {
                put("version", 3)
                put("timestamp", System.currentTimeMillis())

                put("blocked_numbers", JSONArray().apply {
                    dao.getBlockedNumbersList().forEach { put(it.number) }
                })

                put("speed_dial", JSONArray().apply {
                    dao.getSpeedDialList().forEach {
                        put(JSONObject().apply {
                            put("key", it.key)
                            put("number", it.number)
                            put("name", it.name)
                        })
                    }
                })

                put("quick_responses", JSONArray().apply {
                    dao.getQuickResponsesList().forEach { put(it.message) }
                })

                put("app_settings", JSONArray().apply {
                    dao.getAllSettingsList().forEach {
                        put(JSONObject().apply {
                            put("key", it.key)
                            put("value", it.value)
                        })
                    }
                })

                put("call_notes", JSONArray().apply {
                    dao.getAllCallNotesList().forEach {
                        put(JSONObject().apply {
                            put("number", it.number)
                            put("note", it.note)
                            put("lastUpdated", it.lastUpdated)
                        })
                    }
                })

                put("spam_numbers", JSONArray().apply {
                    dao.getAllSpamNumbersList().forEach { put(it.number) }
                })

                put("call_reminders", JSONArray().apply {
                    dao.getAllRemindersList().forEach {
                        put(JSONObject().apply {
                            put("number", it.number)
                            put("contactName", it.contactName)
                            put("reminderTime", it.reminderTime)
                            put("note", it.note)
                        })
                    }
                })

                put("private_contacts", JSONArray().apply {
                    dao.getAllPrivateContactsList().forEach { pc ->
                        put(JSONObject().apply {
                            put("name", pc.name)
                            put("number", pc.number)
                            put("label", pc.label)
                            put("favorite", pc.favorite)
                            put("email", pc.email)
                            put("photoUri", pc.photoUri)
                            put("note", pc.note)
                            put("numbersJson", converters.fromLabeledNumberList(pc.numbers))
                            put("emailsJson", converters.fromLabeledEmailList(pc.emails))
                            put("addressesJson", converters.fromLabeledAddressList(pc.addresses))
                        })
                    }
                })
            }

            val jsonString = json.toString(2)
            val hasPassword = passwordChars.any { !it.isWhitespace() && it != '\u0000' }
            if (hasPassword) encryptData(jsonString, passwordChars) else jsonString
        } finally {
            passwordChars.fill('\u0000')
        }
    }

    suspend fun importBackup(context: Context, rawData: String, password: String = ""): Boolean {
        val chars = password.toCharArray()
        return importBackup(context, rawData, chars)
    }

    suspend fun importBackup(context: Context, rawData: String, passwordChars: CharArray): Boolean = withContext(Dispatchers.IO) {
        val dao = AppDatabase.getDatabase(context).dialerDao()
        val converters = Converters()
        try {
            val hasPassword = passwordChars.any { !it.isWhitespace() && it != '\u0000' }
            val jsonString = if (hasPassword) {
                decryptData(rawData, passwordChars)
            } else {
                if (rawData.trim().startsWith("{")) rawData else decryptData(rawData, passwordChars)
            }

            val json = JSONObject(jsonString)

            json.optJSONArray("blocked_numbers")?.let { arr ->
                for (i in 0 until arr.length()) dao.insertBlockedNumber(BlockedNumber(arr.getString(i)))
            }

            json.optJSONArray("speed_dial")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    dao.insertSpeedDial(SpeedDial(obj.getInt("key"), obj.getString("number"), obj.getString("name")))
                }
            }

            json.optJSONArray("quick_responses")?.let { arr ->
                for (i in 0 until arr.length()) dao.insertQuickResponse(QuickResponse(message = arr.getString(i)))
            }

            json.optJSONArray("app_settings")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    dao.insertSetting(AppSetting(obj.getString("key"), obj.getString("value")))
                }
            }

            json.optJSONArray("call_notes")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    dao.insertCallNote(
                        CallNote(
                            number = obj.getString("number"),
                            note = obj.getString("note"),
                            lastUpdated = obj.optLong("lastUpdated", System.currentTimeMillis())
                        )
                    )
                }
            }

            json.optJSONArray("spam_numbers")?.let { arr ->
                val spamList = mutableListOf<SpamNumber>()
                for (i in 0 until arr.length()) spamList.add(SpamNumber(arr.getString(i)))
                dao.insertSpamNumbers(spamList)
            }

            json.optJSONArray("call_reminders")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    dao.insertReminder(
                        CallReminder(
                            number = obj.getString("number"),
                            name = obj.optString("contactName", ""),
                            reminderTime = obj.getLong("reminderTime"),
                            note = obj.optString("note", "")
                        )
                    )
                }
            }

            json.optJSONArray("private_contacts")?.let { arr ->
                val existing = dao.getAllPrivateContactsList()
                val existingKeys = existing.map { "${it.name.lowercase(Locale.ROOT)}|${it.number.filter { c -> c.isDigit() }}" }.toMutableSet()
                val colors = listOf(
                    com.example.ui.theme.AvatarBlue to com.example.ui.theme.AvatarBlueText,
                    com.example.ui.theme.AvatarOrange to com.example.ui.theme.AvatarOrangeText,
                    com.example.ui.theme.AvatarGreen to com.example.ui.theme.AvatarGreenText
                )
                val toInsert = mutableListOf<PrivateContact>()
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val name = obj.optString("name", "")
                    val number = obj.optString("number", "")
                    val key = "${name.lowercase(Locale.ROOT)}|${number.filter { c -> c.isDigit() }}"
                    if (key in existingKeys) continue
                    existingKeys.add(key)

                    val numbers = converters.toLabeledNumberList(obj.optString("numbersJson", ""))
                    val emails = converters.toLabeledEmailList(obj.optString("emailsJson", ""))
                    val addresses = converters.toLabeledAddressList(obj.optString("addressesJson", ""))
                    val pair = colors[Math.abs(name.hashCode()) % colors.size]
                    toInsert.add(
                        PrivateContact(
                            number = number,
                            name = name.ifBlank { number.ifBlank { "Unknown" } },
                            label = obj.optString("label", "Mobile"),
                            favorite = obj.optBoolean("favorite", false),
                            avatarText = getInitials(name.ifBlank { number }),
                            avatarBgValue = pair.first.value.toLong(),
                            avatarTextColorValue = pair.second.value.toLong(),
                            t9Mapping = com.example.nameToT9(name.ifBlank { number }),
                            email = obj.optString("email", ""),
                            photoUri = obj.optString("photoUri", ""),
                            numbers = if (numbers.isNotEmpty()) numbers else if (number.isNotBlank()) listOf(LabeledNumber(number, obj.optString("label", "Mobile"), true)) else emptyList(),
                            emails = emails,
                            addresses = addresses,
                            note = obj.optString("note", "")
                        )
                    )
                }
                if (toInsert.isNotEmpty()) {
                    dao.insertPrivateContacts(toInsert)
                }
            }
            com.example.util.ReminderScheduler.rescheduleAllPending(context)
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun exportContactsToVcf(
        context: Context,
        contactsOverride: List<Contact>? = null
    ): String = VcfBackupCoordinator.exportContactsToVcf(context, contactsOverride)

    suspend fun importContactsFromVcf(
        context: Context,
        vcfContent: String,
        saveToPrivateVault: Boolean = false,
        accountName: String = "",
        accountType: String = ""
    ): Boolean = VcfBackupCoordinator.importContactsFromVcf(
        context = context,
        vcfContent = vcfContent,
        saveToPrivateVault = saveToPrivateVault,
        accountName = accountName,
        accountType = accountType
    )

    suspend fun importContactsFromVcfDetailed(
        context: Context,
        vcfContent: String,
        saveToPrivateVault: Boolean = false,
        accountName: String = "",
        accountType: String = ""
    ): VcfImportResult = VcfBackupCoordinator.importContactsFromVcfDetailed(
        context = context,
        vcfContent = vcfContent,
        saveToPrivateVault = saveToPrivateVault,
        accountName = accountName,
        accountType = accountType
    )

    internal fun parseVcfRecords(vcfContent: String): List<ParsedVcfContact> =
        VcfBackupCoordinator.parseVcfRecords(vcfContent)

    private fun deriveKey(passwordChars: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(passwordChars, salt, iterations, 256)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun encryptData(plainText: String, passwordChars: CharArray): String {
        val random = SecureRandom()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }

        val key = try {
            deriveKey(passwordChars, salt, 250000)
        } finally {
            passwordChars.fill('\u0000')
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))

        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(salt.size + iv.size + encrypted.size)

        System.arraycopy(salt, 0, combined, 0, salt.size)
        System.arraycopy(iv, 0, combined, salt.size, iv.size)
        System.arraycopy(encrypted, 0, combined, salt.size + iv.size, encrypted.size)

        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decryptData(cipherText: String, passwordChars: CharArray): String {
        val combined = Base64.decode(cipherText, Base64.DEFAULT)
        if (combined.size < 28) throw IllegalArgumentException("Corrupt backup payload")

        val salt = ByteArray(16)
        val iv = ByteArray(12)
        val encrypted = ByteArray(combined.size - 28)

        System.arraycopy(combined, 0, salt, 0, 16)
        System.arraycopy(combined, 16, iv, 0, 12)
        System.arraycopy(combined, 28, encrypted, 0, encrypted.size)

        return try {
            try {
                val key = deriveKey(passwordChars, salt, 250000)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                String(cipher.doFinal(encrypted), Charsets.UTF_8)
            } catch (_: Exception) {
                val legacyKey = deriveKey(passwordChars, salt, 10000)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, legacyKey, GCMParameterSpec(128, iv))
                String(cipher.doFinal(encrypted), Charsets.UTF_8)
            }
        } finally {
            passwordChars.fill('\u0000')
        }
    }
}

fun isBackupPayloadEncrypted(content: String): Boolean = BackupRestoreManager.isBackupPayloadEncrypted(content)