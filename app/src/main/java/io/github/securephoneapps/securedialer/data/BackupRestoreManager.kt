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
import android.net.Uri
import android.util.Base64
import androidx.room.withTransaction
import io.github.securephoneapps.securedialer.DialerRepository
import io.github.securephoneapps.securedialer.model.*
import io.github.securephoneapps.securedialer.ui.theme.AvatarPalette
import io.github.securephoneapps.securedialer.util.BlockedNumberContractManager
import io.github.securephoneapps.securedialer.util.DebugLog
import io.github.securephoneapps.securedialer.util.LockScreenCallPolicy
import io.github.securephoneapps.securedialer.util.RingtoneResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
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

enum class BackupPayloadFormat {
    ENCRYPTED_V2,
    ENCRYPTED_V1,
    PLAINTEXT_JSON,
    VCARD,
    INVALID
}

object BackupRestoreManager {

    internal const val PBKDF2_ITERATIONS = 600_000
    internal const val LEGACY_PBKDF2_ITERATIONS_250K = 250_000
    internal const val LEGACY_PBKDF2_ITERATIONS_10K = 10_000

    private val KNOWN_BACKUP_KEYS = listOf(
        "blocked_numbers",
        "speed_dial",
        "quick_responses",
        "app_settings",
        "call_notes",
        "spam_numbers",
        "call_reminders",
        "private_contacts",
        "version"
    )

    private const val MAX_TEXT_READ_CHARS = 16 * 1024 * 1024

    private val RESTORABLE_APP_SETTING_KEYS = setOf(
        "preferred_sim",
        "voicemail_number",
        "theme_mode",
        "theme_preference",
        "is_dark_theme",
        "is_amoled_mode",
        "custom_color_hex",
        "is_m3_expressive",
        "avatar_shape_type",
        "theme_color",
        "use_dynamic_color",
        "tab_slot_left",
        "tab_slot_middle",
        "tab_slot_right",
        "default_startup_tab_key",
        "default_tab",
        "contact_name_format",
        "dashboard_mode",
        "preferred_whatsapp_package",
        "dialpad_tones_enabled",
        "vibrate_on_click_enabled",
        "flip_to_silence_enabled",
        RingtoneResolver.PREF_SIM1_RINGTONE_URI,
        RingtoneResolver.PREF_SIM2_RINGTONE_URI,
        RingtoneResolver.PREF_SIM1_RINGTONE_TITLE,
        RingtoneResolver.PREF_SIM2_RINGTONE_TITLE,
        "call_waiting_enabled",
        "is_dynamic_island_enabled",
        "is_dynamic_island_speaker_only",
        LockScreenCallPolicy.PREF_INCOMING_DISPLAY_SCREEN_ON,
        LockScreenCallPolicy.PREF_INCOMING_DISPLAY_SCREEN_OFF,
        "is_pocket_protection_enabled",
        "is_callback_reminders_enabled",
        "is_call_notes_enabled",
        "is_fake_call_simulator_enabled",
        "is_post_call_actions_enabled",
        "post_call_dismiss_duration_seconds",
        "flash_alerts_enabled",
        "is_hide_caller_id_enabled",
        BlockedNumberContractManager.PREF_BLOCK_UNKNOWN_PRIVATE,
        "clir_prefix",
        "is_call_log_dashboard_enabled",
        "is_call_log_filters_enabled",
        "is_row_swipe_enabled",
        "selected_account_filter",
        "default_contact_account_name",
        "default_contact_account_type",
        "battery_warning_mode",
        "battery_warning_snooze_until_ms"
    )

    private fun isBase64Char(ch: Char): Boolean {
        return ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '+' || ch == '/' || ch == '='
    }

    fun detectBackupFormat(content: String): BackupPayloadFormat {
        val sanitized = content.removePrefix("\uFEFF").trim()
        if (sanitized.isEmpty()) return BackupPayloadFormat.INVALID

        val startsWithVcard = sanitized.startsWith("BEGIN:VCARD", ignoreCase = true) ||
            sanitized.lineSequence().take(5).any { it.trim().equals("BEGIN:VCARD", ignoreCase = true) }
        if (startsWithVcard) {
            return BackupPayloadFormat.VCARD
        }

        if (sanitized.startsWith("{")) {
            return try {
                val json = JSONObject(sanitized)
                if (json.optBoolean("encrypted", false)) {
                    val hasEnvelope = json.optString("salt", "").isNotBlank() &&
                        json.optString("iv", "").isNotBlank() &&
                        json.optString("ciphertext", "").isNotBlank()
                    if (hasEnvelope) BackupPayloadFormat.ENCRYPTED_V2 else BackupPayloadFormat.INVALID
                } else if (KNOWN_BACKUP_KEYS.any { json.has(it) }) {
                    BackupPayloadFormat.PLAINTEXT_JSON
                } else {
                    BackupPayloadFormat.INVALID
                }
            } catch (_: Exception) {
                BackupPayloadFormat.INVALID
            }
        }

        if (sanitized.any { it.isWhitespace() && it != '\n' && it != '\r' }) {
            return BackupPayloadFormat.INVALID
        }
        val compact = sanitized.replace("\n", "").replace("\r", "")
        if (compact.length < 56 || compact.any { !isBase64Char(it) }) {
            return BackupPayloadFormat.INVALID
        }
        return try {
            val decoded = Base64.decode(compact, Base64.NO_WRAP)
            if (decoded.size >= 44) BackupPayloadFormat.ENCRYPTED_V1 else BackupPayloadFormat.INVALID
        } catch (_: Exception) {
            BackupPayloadFormat.INVALID
        }
    }

    fun isBackupPayloadEncrypted(content: String): Boolean {
        val format = detectBackupFormat(content)
        return format == BackupPayloadFormat.ENCRYPTED_V2 || format == BackupPayloadFormat.ENCRYPTED_V1
    }

    suspend fun writeTextToUri(context: Context, uri: Uri, content: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val outputStream = context.contentResolver.openOutputStream(uri)
            if (outputStream == null) {
                DebugLog.w("BackupRestoreManager", "openOutputStream returned null for backup destination")
                return@withContext false
            }
            outputStream.use { os ->
                OutputStreamWriter(os, Charsets.UTF_8).use { writer ->
                    writer.write(content)
                    writer.flush()
                }
            }
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            DebugLog.w("BackupRestoreManager", "Failed writing text to backup URI", e)
            false
        }
    }

    suspend fun readTextFromUri(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                    val sb = StringBuilder()
                    val buffer = CharArray(8192)
                    var totalChars = 0
                    while (true) {
                        val read = reader.read(buffer)
                        if (read == -1) break
                        totalChars += read
                        if (totalChars > MAX_TEXT_READ_CHARS) {
                            return@withContext null
                        }
                        sb.append(buffer, 0, read)
                    }
                    sb.toString()
                }
            }
        } catch (ce: CancellationException) {
            throw ce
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
            val trimmed = rawData.trim()
            if (trimmed.isEmpty()) return@withContext 0

            val candidateRules = LinkedHashSet<String>()
            if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
                try {
                    val array = if (trimmed.startsWith("[")) {
                        JSONArray(trimmed)
                    } else {
                        JSONObject(trimmed).optJSONArray("blocked_numbers") ?: JSONArray()
                    }
                    for (i in 0 until array.length()) {
                        val num = array.optString(i, "").trim()
                        if (BlockedNumberContractManager.isValidBlockRule(num)) {
                            candidateRules.add(num)
                        }
                    }
                } catch (_: Exception) {}
            }

            if (candidateRules.isEmpty()) {
                trimmed.lineSequence()
                    .map { it.trim().replace("\"", "") }
                    .filter { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("//") }
                    .map { if (it.contains(",")) it.split(",")[0].trim() else it }
                    .filter { it.length >= 2 && BlockedNumberContractManager.isValidBlockRule(it) }
                    .forEach { candidateRules.add(it) }
            }

            if (candidateRules.isEmpty()) return@withContext 0

            val db = AppDatabase.getDatabase(context)
            val dao = db.dialerDao()
            db.withTransaction {
                val existingRules = dao.getBlockedNumbersList()
                    .map { it.number.trim() }
                    .filter { it.isNotEmpty() }
                    .toMutableSet()
                var count = 0
                candidateRules.forEach { rule ->
                    if (existingRules.add(rule)) {
                        dao.insertBlockedNumber(BlockedNumber(number = rule))
                        count++
                    }
                }
                count
            }
        } catch (ce: CancellationException) {
            throw ce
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

    private fun normalizeDedupNumberKey(rawNumber: String): String {
        val digits = rawNumber.filter { it.isDigit() }
        return if (digits.isNotEmpty()) digits else rawNumber.trim().lowercase(Locale.ROOT)
    }

    suspend fun exportBackup(context: Context, password: String = ""): String {
        val chars = password.toCharArray()
        return exportBackup(context, chars)
    }

    suspend fun exportBackup(context: Context, passwordChars: CharArray): String = withContext(Dispatchers.IO) {
        try {
            val dao = AppDatabase.getDatabase(context).dialerDao()
            val converters = Converters()
            val hasPassword = passwordChars.any { !it.isWhitespace() && it != '\u0000' }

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

                if (hasPassword) {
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
                } else {
                    put("private_contacts_excluded_from_plaintext", true)
                }
            }

            val jsonString = json.toString(2)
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
        val db = AppDatabase.getDatabase(context)
        val dao = db.dialerDao()
        val converters = Converters()
        try {
            val format = detectBackupFormat(rawData)
            if (format == BackupPayloadFormat.VCARD || format == BackupPayloadFormat.INVALID) {
                return@withContext false
            }

            val hasPassword = passwordChars.any { !it.isWhitespace() && it != '\u0000' }
            val jsonString = when (format) {
                BackupPayloadFormat.PLAINTEXT_JSON -> rawData.removePrefix("\uFEFF").trim()
                BackupPayloadFormat.ENCRYPTED_V2,
                BackupPayloadFormat.ENCRYPTED_V1 -> {
                    if (!hasPassword) return@withContext false
                    decryptData(rawData, passwordChars)
                }
                BackupPayloadFormat.VCARD,
                BackupPayloadFormat.INVALID -> return@withContext false
            }

            val json = JSONObject(jsonString)

            db.withTransaction {
                json.optJSONArray("blocked_numbers")?.let { arr ->
                    val existingBlocked = dao.getBlockedNumbersList().map { it.number.trim() }.toMutableSet()
                    for (i in 0 until arr.length()) {
                        val rule = arr.optString(i, "").trim()
                        if (BlockedNumberContractManager.isValidBlockRule(rule) && existingBlocked.add(rule)) {
                            dao.insertBlockedNumber(BlockedNumber(rule))
                        }
                    }
                }

                json.optJSONArray("speed_dial")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        dao.insertSpeedDial(SpeedDial(obj.getInt("key"), obj.getString("number"), obj.getString("name")))
                    }
                }

                json.optJSONArray("quick_responses")?.let { arr ->
                    val existingQuick = dao.getQuickResponsesList()
                        .map { it.message.trim().lowercase(Locale.ROOT) }
                        .toMutableSet()
                    for (i in 0 until arr.length()) {
                        val message = arr.optString(i, "").trim()
                        if (message.isNotEmpty() && existingQuick.add(message.lowercase(Locale.ROOT))) {
                            dao.insertQuickResponse(QuickResponse(message = message))
                        }
                    }
                }

                json.optJSONArray("app_settings")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val key = obj.optString("key", "").trim()
                        if (key in RESTORABLE_APP_SETTING_KEYS && !obj.isNull("value")) {
                            dao.insertSetting(AppSetting(key, obj.getString("value")))
                        }
                    }
                }

                json.optJSONArray("call_notes")?.let { arr ->
                    val existingNotes = dao.getAllCallNotesList()
                        .map { normalizeDedupNumberKey(it.number) to it.note.trim() }
                        .toMutableSet()
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val number = obj.optString("number", "").trim()
                        val note = obj.optString("note", "").trim()
                        if (number.isNotEmpty() && note.isNotEmpty() &&
                            existingNotes.add(normalizeDedupNumberKey(number) to note)
                        ) {
                            dao.insertCallNote(
                                CallNote(
                                    number = number,
                                    note = note,
                                    lastUpdated = obj.optLong("lastUpdated", System.currentTimeMillis())
                                )
                            )
                        }
                    }
                }

                json.optJSONArray("spam_numbers")?.let { arr ->
                    val existingSpam = dao.getAllSpamNumbersList().map { it.number.trim() }.toMutableSet()
                    val spamList = mutableListOf<SpamNumber>()
                    for (i in 0 until arr.length()) {
                        val spamNum = arr.optString(i, "").trim()
                        if (spamNum.isNotEmpty() && existingSpam.add(spamNum)) {
                            spamList.add(SpamNumber(spamNum))
                        }
                    }
                    if (spamList.isNotEmpty()) {
                        dao.insertSpamNumbers(spamList)
                    }
                }

                json.optJSONArray("call_reminders")?.let { arr ->
                    val existingReminders = dao.getAllRemindersList()
                        .map { Triple(normalizeDedupNumberKey(it.number), it.reminderTime, it.note.trim()) }
                        .toMutableSet()
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val number = obj.optString("number", "").trim()
                        val reminderTime = obj.getLong("reminderTime")
                        val note = obj.optString("note", "").trim()
                        if (number.isNotEmpty() &&
                            existingReminders.add(Triple(normalizeDedupNumberKey(number), reminderTime, note))
                        ) {
                            dao.insertReminder(
                                CallReminder(
                                    number = number,
                                    name = obj.optString("contactName", ""),
                                    reminderTime = reminderTime,
                                    note = note
                                )
                            )
                        }
                    }
                }

                json.optJSONArray("private_contacts")?.let { arr ->
                    val existing = dao.getAllPrivateContactsList()
                    val existingKeys = existing.map { "${it.name.lowercase(Locale.ROOT)}|${it.number.filter { c -> c.isDigit() }}" }.toMutableSet()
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
                        val pair = AvatarPalette.colorPairFor(name)
                        toInsert.add(
                            PrivateContact(
                                number = number,
                                name = name.ifBlank { number.ifBlank { "Unknown" } },
                                label = obj.optString("label", "Mobile"),
                                favorite = obj.optBoolean("favorite", false),
                                avatarText = getInitials(name.ifBlank { number }),
                                avatarBgValue = pair.first.value.toLong(),
                                avatarTextColorValue = pair.second.value.toLong(),
                                t9Mapping = io.github.securephoneapps.securedialer.nameToT9(name.ifBlank { number }),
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
            }
            io.github.securephoneapps.securedialer.util.ReminderScheduler.rescheduleAllPending(context)
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            false
        } finally {
            passwordChars.fill('\u0000')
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

    internal fun parseVcfRecords(
        vcfContent: String,
        context: Context? = null
    ): List<ParsedVcfContact> = VcfBackupCoordinator.parseVcfRecords(vcfContent, context)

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
            deriveKey(passwordChars, salt, PBKDF2_ITERATIONS)
        } finally {
            passwordChars.fill('\u0000')
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))

        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return JSONObject().apply {
            put("encrypted", true)
            put("v", 2)
            put("kdf", "PBKDF2WithHmacSHA256")
            put("iterations", PBKDF2_ITERATIONS)
            put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            put("ciphertext", Base64.encodeToString(encrypted, Base64.NO_WRAP))
        }.toString()
    }

    private fun decryptData(cipherPayload: String, passwordChars: CharArray): String {
        val sanitized = cipherPayload.removePrefix("\uFEFF").trim()
        return try {
            if (sanitized.startsWith("{")) {
                val json = JSONObject(sanitized)
                if (!json.optBoolean("encrypted", false)) {
                    throw IllegalArgumentException("Payload is not marked encrypted")
                }
                val iterations = json.optInt("iterations", PBKDF2_ITERATIONS)
                if (iterations !in 10_000..2_000_000) {
                    throw IllegalArgumentException("Unsupported PBKDF2 iteration count: $iterations")
                }
                val salt = Base64.decode(json.getString("salt"), Base64.NO_WRAP)
                val iv = Base64.decode(json.getString("iv"), Base64.NO_WRAP)
                val encrypted = Base64.decode(json.getString("ciphertext"), Base64.NO_WRAP)
                if (salt.size < 8 || iv.size != 12 || encrypted.size < 16) {
                    throw IllegalArgumentException("Corrupt encrypted backup envelope")
                }
                val key = deriveKey(passwordChars, salt, iterations)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                String(cipher.doFinal(encrypted), Charsets.UTF_8)
            } else {
                val compact = sanitized.replace("\n", "").replace("\r", "")
                val combined = Base64.decode(compact, Base64.NO_WRAP)
                if (combined.size < 44) throw IllegalArgumentException("Corrupt backup payload")

                val salt = ByteArray(16)
                val iv = ByteArray(12)
                val encrypted = ByteArray(combined.size - 28)

                System.arraycopy(combined, 0, salt, 0, 16)
                System.arraycopy(combined, 16, iv, 0, 12)
                System.arraycopy(combined, 28, encrypted, 0, encrypted.size)

                try {
                    val key = deriveKey(passwordChars, salt, LEGACY_PBKDF2_ITERATIONS_250K)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                    String(cipher.doFinal(encrypted), Charsets.UTF_8)
                } catch (_: Exception) {
                    val legacyKey = deriveKey(passwordChars, salt, LEGACY_PBKDF2_ITERATIONS_10K)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, legacyKey, GCMParameterSpec(128, iv))
                    String(cipher.doFinal(encrypted), Charsets.UTF_8)
                }
            }
        } finally {
            passwordChars.fill('\u0000')
        }
    }
}

fun isBackupPayloadEncrypted(content: String): Boolean = BackupRestoreManager.isBackupPayloadEncrypted(content)