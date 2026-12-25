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

import androidx.room.TypeConverter
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.securephoneapps.securedialer.model.CallType
import io.github.securephoneapps.securedialer.model.LabeledAddress
import io.github.securephoneapps.securedialer.model.LabeledEmail
import io.github.securephoneapps.securedialer.model.LabeledNumber
import io.github.securephoneapps.securedialer.model.computeContactSortKey
import io.github.securephoneapps.securedialer.model.extractPhoneDigits
import org.json.JSONArray
import org.json.JSONObject

sealed interface DatabaseIntegrityStatus {
    data object Healthy : DatabaseIntegrityStatus
    data class TransientKeystoreError(val reason: String) : DatabaseIntegrityStatus
    data class NativeCryptoLoadError(val reason: String) : DatabaseIntegrityStatus
    data class CorruptedQuarantined(val backupFileName: String) : DatabaseIntegrityStatus
    data class RobolectricTestFallback(val reason: String) : DatabaseIntegrityStatus
}

class Converters {
    private companion object {
        const val DELIM_PREFIX = "D1:"
        const val REC_SEP = '\u001E'
        const val FIELD_SEP = '\u001F'
    }

    private fun escapeField(raw: String, sb: StringBuilder) {
        for (i in 0 until raw.length) {
            when (val ch = raw[i]) {
                '\\' -> sb.append("\\\\")
                REC_SEP -> sb.append("\\e")
                FIELD_SEP -> sb.append("\\f")
                else -> sb.append(ch)
            }
        }
    }

    private fun unescapeField(raw: String): String {
        if (raw.indexOf('\\') == -1) return raw
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                when (val next = raw[i + 1]) {
                    '\\' -> sb.append('\\')
                    'e' -> sb.append(REC_SEP)
                    'f' -> sb.append(FIELD_SEP)
                    else -> {
                        sb.append('\\')
                        sb.append(next)
                    }
                }
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }

    @TypeConverter
    fun fromCallType(value: CallType?): String = (value ?: CallType.INCOMING).name

    @TypeConverter
    fun toCallType(value: String?): CallType = try {
        if (!value.isNullOrBlank()) CallType.valueOf(value) else CallType.INCOMING
    } catch (_: Exception) {
        CallType.INCOMING
    }

    @TypeConverter
    fun fromLabeledNumberList(list: List<LabeledNumber>?): String {
        if (list.isNullOrEmpty()) return ""
        val sb = StringBuilder(list.size * 28 + 4)
        sb.append(DELIM_PREFIX)
        for (i in list.indices) {
            if (i > 0) sb.append(REC_SEP)
            val item = list[i]
            escapeField(item.number, sb)
            sb.append(FIELD_SEP)
            escapeField(item.label, sb)
            sb.append(FIELD_SEP)
            sb.append(if (item.isPrimary) '1' else '0')
        }
        return sb.toString()
    }

    @TypeConverter
    fun toLabeledNumberList(value: String?): List<LabeledNumber> {
        if (value.isNullOrBlank()) return emptyList()
        if (value.startsWith(DELIM_PREFIX)) {
            val payload = value.substring(DELIM_PREFIX.length)
            if (payload.isEmpty()) return emptyList()
            val records = payload.split(REC_SEP)
            val list = ArrayList<LabeledNumber>(records.size)
            for (rec in records) {
                if (rec.isEmpty()) continue
                val f1 = rec.indexOf(FIELD_SEP)
                if (f1 == -1) continue
                val f2 = rec.indexOf(FIELD_SEP, f1 + 1)
                if (f2 == -1) {
                    list.add(
                        LabeledNumber(
                            number = unescapeField(rec.substring(0, f1)),
                            label = unescapeField(rec.substring(f1 + 1)).ifEmpty { "Mobile" },
                            isPrimary = false
                        )
                    )
                } else {
                    list.add(
                        LabeledNumber(
                            number = unescapeField(rec.substring(0, f1)),
                            label = unescapeField(rec.substring(f1 + 1, f2)).ifEmpty { "Mobile" },
                            isPrimary = rec.substring(f2 + 1) == "1"
                        )
                    )
                }
            }
            return list
        }
        val list = mutableListOf<LabeledNumber>()
        try {
            val jsonArray = JSONArray(value)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                list.add(
                    LabeledNumber(
                        number = obj.optString("num", ""),
                        label = obj.optString("lbl", "Mobile"),
                        isPrimary = obj.optBoolean("pri", false)
                    )
                )
            }
        } catch (_: Exception) {}
        return list
    }

    @TypeConverter
    fun fromLabeledEmailList(list: List<LabeledEmail>?): String {
        if (list.isNullOrEmpty()) return ""
        val sb = StringBuilder(list.size * 28 + 4)
        sb.append(DELIM_PREFIX)
        for (i in list.indices) {
            if (i > 0) sb.append(REC_SEP)
            val item = list[i]
            escapeField(item.email, sb)
            sb.append(FIELD_SEP)
            escapeField(item.label, sb)
        }
        return sb.toString()
    }

    @TypeConverter
    fun toLabeledEmailList(value: String?): List<LabeledEmail> {
        if (value.isNullOrBlank()) return emptyList()
        if (value.startsWith(DELIM_PREFIX)) {
            val payload = value.substring(DELIM_PREFIX.length)
            if (payload.isEmpty()) return emptyList()
            val records = payload.split(REC_SEP)
            val list = ArrayList<LabeledEmail>(records.size)
            for (rec in records) {
                if (rec.isEmpty()) continue
                val sep = rec.indexOf(FIELD_SEP)
                if (sep == -1) {
                    list.add(LabeledEmail(email = unescapeField(rec), label = "Home"))
                } else {
                    list.add(
                        LabeledEmail(
                            email = unescapeField(rec.substring(0, sep)),
                            label = unescapeField(rec.substring(sep + 1)).ifEmpty { "Home" }
                        )
                    )
                }
            }
            return list
        }
        val list = mutableListOf<LabeledEmail>()
        try {
            val jsonArray = JSONArray(value)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                list.add(
                    LabeledEmail(
                        email = obj.optString("eml", ""),
                        label = obj.optString("lbl", "Home")
                    )
                )
            }
        } catch (_: Exception) {}
        return list
    }

    @TypeConverter
    fun fromLabeledAddressList(list: List<LabeledAddress>?): String {
        if (list.isNullOrEmpty()) return ""
        val sb = StringBuilder(list.size * 36 + 4)
        sb.append(DELIM_PREFIX)
        for (i in list.indices) {
            if (i > 0) sb.append(REC_SEP)
            val item = list[i]
            escapeField(item.address, sb)
            sb.append(FIELD_SEP)
            escapeField(item.label, sb)
        }
        return sb.toString()
    }

    @TypeConverter
    fun toLabeledAddressList(value: String?): List<LabeledAddress> {
        if (value.isNullOrBlank()) return emptyList()
        if (value.startsWith(DELIM_PREFIX)) {
            val payload = value.substring(DELIM_PREFIX.length)
            if (payload.isEmpty()) return emptyList()
            val records = payload.split(REC_SEP)
            val list = ArrayList<LabeledAddress>(records.size)
            for (rec in records) {
                if (rec.isEmpty()) continue
                val sep = rec.indexOf(FIELD_SEP)
                if (sep == -1) {
                    list.add(LabeledAddress(address = unescapeField(rec), label = "Home"))
                } else {
                    list.add(
                        LabeledAddress(
                            address = unescapeField(rec.substring(0, sep)),
                            label = unescapeField(rec.substring(sep + 1)).ifEmpty { "Home" }
                        )
                    )
                }
            }
            return list
        }
        val list = mutableListOf<LabeledAddress>()
        try {
            val jsonArray = JSONArray(value)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                list.add(
                    LabeledAddress(
                        address = obj.optString("adr", ""),
                        label = obj.optString("lbl", "Home")
                    )
                )
            }
        } catch (_: Exception) {}
        return list
    }
}

internal object DatabaseMigrations {
    private fun hasColumn(db: SupportSQLiteDatabase, table: String, column: String): Boolean {
        db.query("PRAGMA table_info(`$table`)").use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIdx != -1 && cursor.getString(nameIdx) == column) {
                    return true
                }
            }
        }
        return false
    }

    private fun addColumnIfMissing(
        db: SupportSQLiteDatabase,
        table: String,
        column: String,
        definition: String
    ) {
        if (!hasColumn(db, table, column)) {
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `$column` $definition")
        }
    }

    private fun reconcileV9Schema(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `contacts` (
                `id` INTEGER NOT NULL,
                `rawContactId` INTEGER NOT NULL,
                `contactId` INTEGER NOT NULL,
                `number` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `label` TEXT NOT NULL,
                `favorite` INTEGER NOT NULL,
                `avatarText` TEXT NOT NULL,
                `avatarBgValue` INTEGER NOT NULL,
                `avatarTextColorValue` INTEGER NOT NULL,
                `t9Mapping` TEXT NOT NULL,
                `email` TEXT NOT NULL,
                `photoUri` TEXT NOT NULL,
                `accountName` TEXT NOT NULL,
                `accountType` TEXT NOT NULL,
                `numbers` TEXT NOT NULL,
                `emails` TEXT NOT NULL,
                `addresses` TEXT NOT NULL,
                `note` TEXT NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        addColumnIfMissing(db, "contacts", "rawContactId", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "contacts", "contactId", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "contacts", "t9Mapping", "TEXT NOT NULL DEFAULT ''")
        addColumnIfMissing(db, "contacts", "email", "TEXT NOT NULL DEFAULT ''")
        addColumnIfMissing(db, "contacts", "photoUri", "TEXT NOT NULL DEFAULT ''")
        addColumnIfMissing(db, "contacts", "accountName", "TEXT NOT NULL DEFAULT ''")
        addColumnIfMissing(db, "contacts", "accountType", "TEXT NOT NULL DEFAULT ''")
        addColumnIfMissing(db, "contacts", "numbers", "TEXT NOT NULL DEFAULT ''")
        addColumnIfMissing(db, "contacts", "emails", "TEXT NOT NULL DEFAULT ''")
        addColumnIfMissing(db, "contacts", "addresses", "TEXT NOT NULL DEFAULT ''")
        addColumnIfMissing(db, "contacts", "note", "TEXT NOT NULL DEFAULT ''")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_contacts_number` ON `contacts` (`number`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_contacts_name` ON `contacts` (`name`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_contacts_t9Mapping` ON `contacts` (`t9Mapping`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_contacts_accountName` ON `contacts` (`accountName`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_contacts_rawContactId` ON `contacts` (`rawContactId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_contacts_contactId` ON `contacts` (`contactId`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `call_history` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `name` TEXT NOT NULL,
                `number` TEXT NOT NULL,
                `label` TEXT NOT NULL,
                `timestamp` TEXT NOT NULL,
                `type` TEXT NOT NULL,
                `avatarText` TEXT NOT NULL,
                `avatarBgValue` INTEGER NOT NULL,
                `avatarTextColorValue` INTEGER NOT NULL,
                `duration` INTEGER NOT NULL,
                `hasVoicemail` INTEGER NOT NULL,
                `photoUri` TEXT NOT NULL,
                `timestampMs` INTEGER NOT NULL,
                `isVerified` INTEGER NOT NULL,
                `simSlot` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        addColumnIfMissing(db, "call_history", "photoUri", "TEXT NOT NULL DEFAULT ''")
        addColumnIfMissing(db, "call_history", "timestampMs", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "call_history", "isVerified", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "call_history", "simSlot", "INTEGER NOT NULL DEFAULT 1")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_history_number` ON `call_history` (`number`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_history_timestamp` ON `call_history` (`timestamp`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `blocked_numbers` (`number` TEXT NOT NULL, PRIMARY KEY(`number`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `speed_dial` (`key` INTEGER NOT NULL, `number` TEXT NOT NULL, `name` TEXT NOT NULL, PRIMARY KEY(`key`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `quick_responses` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `message` TEXT NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `app_settings` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`key`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `call_notes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `number` TEXT NOT NULL, `note` TEXT NOT NULL, `lastUpdated` INTEGER NOT NULL)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `call_recordings` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `number` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `timestamp` TEXT NOT NULL,
                `duration` INTEGER NOT NULL,
                `filePath` TEXT NOT NULL,
                `note` TEXT NOT NULL
            )
            """.trimIndent()
        )
        addColumnIfMissing(db, "call_recordings", "note", "TEXT NOT NULL DEFAULT ''")

        db.execSQL("CREATE TABLE IF NOT EXISTS `spam_numbers` (`number` TEXT NOT NULL, `label` TEXT NOT NULL, PRIMARY KEY(`number`))")
        addColumnIfMissing(db, "spam_numbers", "label", "TEXT NOT NULL DEFAULT 'Spam'")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `call_reminders` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `number` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `reminderTime` INTEGER NOT NULL,
                `isCompleted` INTEGER NOT NULL,
                `note` TEXT NOT NULL
            )
            """.trimIndent()
        )
        addColumnIfMissing(db, "call_reminders", "note", "TEXT NOT NULL DEFAULT ''")
    }

    private fun legacyUpgradeToV9(startVersion: Int): Migration = object : Migration(startVersion, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            reconcileV9Schema(db)
        }
    }

    val MIGRATION_1_9: Migration = legacyUpgradeToV9(1)
    val MIGRATION_2_9: Migration = legacyUpgradeToV9(2)
    val MIGRATION_3_9: Migration = legacyUpgradeToV9(3)
    val MIGRATION_4_9: Migration = legacyUpgradeToV9(4)
    val MIGRATION_5_9: Migration = legacyUpgradeToV9(5)
    val MIGRATION_6_9: Migration = legacyUpgradeToV9(6)
    val MIGRATION_7_9: Migration = legacyUpgradeToV9(7)
    val MIGRATION_8_9: Migration = legacyUpgradeToV9(8)

    val MIGRATION_9_10 = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `private_contacts` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `number` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `label` TEXT NOT NULL,
                    `favorite` INTEGER NOT NULL,
                    `avatarText` TEXT NOT NULL,
                    `avatarBgValue` INTEGER NOT NULL,
                    `avatarTextColorValue` INTEGER NOT NULL,
                    `t9Mapping` TEXT NOT NULL,
                    `email` TEXT NOT NULL,
                    `photoUri` TEXT NOT NULL,
                    `accountName` TEXT NOT NULL,
                    `accountType` TEXT NOT NULL,
                    `numbers` TEXT NOT NULL,
                    `emails` TEXT NOT NULL,
                    `addresses` TEXT NOT NULL,
                    `note` TEXT NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_private_contacts_number` ON `private_contacts` (`number`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_private_contacts_name` ON `private_contacts` (`name`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_private_contacts_t9Mapping` ON `private_contacts` (`t9Mapping`)")
        }
    }

    val MIGRATION_10_11 = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addColumnIfMissing(db, "call_history", "numberPresentation", "INTEGER NOT NULL DEFAULT 1")
            addColumnIfMissing(db, "call_history", "blockReason", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "call_history", "callScreeningAppName", "TEXT NOT NULL DEFAULT ''")
        }
    }

    val MIGRATION_11_12 = object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("DROP TABLE IF EXISTS `call_recordings`")
        }
    }

    private fun backfillContactDerivedColumns(db: SupportSQLiteDatabase, table: String) {
        val pendingUpdates = ArrayList<Array<Any>>()
        db.query("SELECT `id`, `number`, `name` FROM `$table`").use { cursor ->
            val idIdx = cursor.getColumnIndex("id")
            val numIdx = cursor.getColumnIndex("number")
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                val id = if (idIdx != -1) cursor.getLong(idIdx) else continue
                val number = if (numIdx != -1) cursor.getString(numIdx) ?: "" else ""
                val name = if (nameIdx != -1) cursor.getString(nameIdx) ?: "" else ""
                val norm = extractPhoneDigits(number)
                val suffix7 = norm.takeLast(7)
                val sortFirst = computeContactSortKey(name, lastNameFirst = false)
                val sortLast = computeContactSortKey(name, lastNameFirst = true)
                pendingUpdates.add(arrayOf(norm, suffix7, sortFirst, sortLast, id))
            }
        }
        if (pendingUpdates.isNotEmpty()) {
            val stmt = db.compileStatement(
                "UPDATE `$table` SET `normalizedNumber` = ?, `numberSuffix7` = ?, `sortKeyFirst` = ?, `sortKeyLast` = ? WHERE `id` = ?"
            )
            try {
                for (row in pendingUpdates) {
                    stmt.bindString(1, row[0] as String)
                    stmt.bindString(2, row[1] as String)
                    stmt.bindString(3, row[2] as String)
                    stmt.bindString(4, row[3] as String)
                    stmt.bindLong(5, row[4] as Long)
                    stmt.executeUpdateDelete()
                }
            } finally {
                stmt.close()
            }
        }
    }

    val MIGRATION_12_13 = object : Migration(12, 13) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addColumnIfMissing(db, "contacts", "normalizedNumber", "TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, "contacts", "numberSuffix7", "TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, "contacts", "sortKeyFirst", "TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, "contacts", "sortKeyLast", "TEXT NOT NULL DEFAULT ''")

            addColumnIfMissing(db, "private_contacts", "normalizedNumber", "TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, "private_contacts", "numberSuffix7", "TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, "private_contacts", "sortKeyFirst", "TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, "private_contacts", "sortKeyLast", "TEXT NOT NULL DEFAULT ''")

            backfillContactDerivedColumns(db, "contacts")
            backfillContactDerivedColumns(db, "private_contacts")

            db.execSQL("CREATE INDEX IF NOT EXISTS `index_contacts_normalizedNumber` ON `contacts` (`normalizedNumber`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_contacts_numberSuffix7` ON `contacts` (`numberSuffix7`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_contacts_sortKeyFirst` ON `contacts` (`sortKeyFirst`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_contacts_sortKeyLast` ON `contacts` (`sortKeyLast`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_contacts_favorite` ON `contacts` (`favorite`)")

            db.execSQL("CREATE INDEX IF NOT EXISTS `index_private_contacts_normalizedNumber` ON `private_contacts` (`normalizedNumber`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_private_contacts_numberSuffix7` ON `private_contacts` (`numberSuffix7`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_private_contacts_sortKeyFirst` ON `private_contacts` (`sortKeyFirst`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_private_contacts_sortKeyLast` ON `private_contacts` (`sortKeyLast`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_private_contacts_favorite` ON `private_contacts` (`favorite`)")

            db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_history_timestampMs_id` ON `call_history` (`timestampMs`, `id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_history_type_timestampMs` ON `call_history` (`type`, `timestampMs`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_notes_number` ON `call_notes` (`number`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_reminders_number` ON `call_reminders` (`number`)")
        }
    }

    val ALL_MIGRATIONS: Array<Migration> = arrayOf(
        MIGRATION_1_9,
        MIGRATION_2_9,
        MIGRATION_3_9,
        MIGRATION_4_9,
        MIGRATION_5_9,
        MIGRATION_6_9,
        MIGRATION_7_9,
        MIGRATION_8_9,
        MIGRATION_9_10,
        MIGRATION_10_11,
        MIGRATION_11_12,
        MIGRATION_12_13
    )
}
