/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.content.Context
import android.provider.Settings
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.data.Converters
import io.github.securephoneapps.securedialer.data.DatabaseMigrations
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.CallType
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.LabeledAddress
import io.github.securephoneapps.securedialer.model.LabeledEmail
import io.github.securephoneapps.securedialer.model.LabeledNumber
import io.github.securephoneapps.securedialer.model.PrivateContact
import io.github.securephoneapps.securedialer.ui.components.RecentsFilter
import io.github.securephoneapps.securedialer.ui.components.groupCallRecordsByDate
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerDialpadMatchEngine
import io.github.securephoneapps.securedialer.util.BlockedNumberContractManager
import io.github.securephoneapps.securedialer.util.DateTimeFormatHelper
import io.github.securephoneapps.securedialer.util.SimCallTracker
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FullOverhaulPerformanceAndCorrectnessTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        BlockedNumberContractManager.invalidateCaches()
    }

    @After
    fun tearDown() {
        db.close()
        BlockedNumberContractManager.invalidateCaches()
    }

    @Test
    fun `converters D1 encoding round-trips special characters and falls back cleanly for legacy JSON`() {
        val converters = Converters()

        val numbers = listOf(
            LabeledNumber("+1 (555) 123-4567", "Mobile\\Primary", isPrimary = true),
            LabeledNumber("555\u001E000\u001F99", "Work\u001EOffice", isPrimary = false)
        )
        val encodedNumbers = converters.fromLabeledNumberList(numbers)
        assertTrue(encodedNumbers.startsWith("D1:"))
        assertEquals(numbers, converters.toLabeledNumberList(encodedNumbers))

        val emails = listOf(
            LabeledEmail("alice\\bob@example.com", "Work\u001FMain"),
            LabeledEmail("étoile@domain.org", "Personal")
        )
        val encodedEmails = converters.fromLabeledEmailList(emails)
        assertTrue(encodedEmails.startsWith("D1:"))
        assertEquals(emails, converters.toLabeledEmailList(encodedEmails))

        val addresses = listOf(
            LabeledAddress("123 Main St, Apt 4\\B\u001ENY", "Home\u001FAddress")
        )
        val encodedAddresses = converters.fromLabeledAddressList(addresses)
        assertTrue(encodedAddresses.startsWith("D1:"))
        assertEquals(addresses, converters.toLabeledAddressList(encodedAddresses))

        val legacyNumbersJson = """[{"num":"+44 20 7946 0958","lbl":"Work","pri":true}]"""
        val decodedLegacyNumbers = converters.toLabeledNumberList(legacyNumbersJson)
        assertEquals(1, decodedLegacyNumbers.size)
        assertEquals("+44 20 7946 0958", decodedLegacyNumbers[0].number)
        assertEquals("Work", decodedLegacyNumbers[0].label)
        assertTrue(decodedLegacyNumbers[0].isPrimary)

        val legacyEmailsJson = """[{"eml":"legacy@example.com","lbl":"Other"}]"""
        val decodedLegacyEmails = converters.toLabeledEmailList(legacyEmailsJson)
        assertEquals(listOf(LabeledEmail("legacy@example.com", "Other")), decodedLegacyEmails)

        val legacyAddressesJson = """[{"adr":"742 Evergreen Terrace","lbl":"Home"}]"""
        val decodedLegacyAddresses = converters.toLabeledAddressList(legacyAddressesJson)
        assertEquals(listOf(LabeledAddress("742 Evergreen Terrace", "Home")), decodedLegacyAddresses)
    }

    @Test
    fun `migration 12 to 13 backfills derived contact columns and builds all 14 indexes`() {
        val dbName = "migration_12_13_test.db"
        context.deleteDatabase(dbName)

        val openHelper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(12) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE `contacts` (
                                `id` INTEGER NOT NULL PRIMARY KEY,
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
                                `note` TEXT NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE `private_contacts` (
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
                        db.execSQL(
                            """
                            CREATE TABLE `call_history` (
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
                                `simSlot` INTEGER NOT NULL,
                                `numberPresentation` INTEGER NOT NULL,
                                `blockReason` INTEGER NOT NULL,
                                `callScreeningAppName` TEXT NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE TABLE `call_notes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `number` TEXT NOT NULL, `note` TEXT NOT NULL, `lastUpdated` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE `call_reminders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `number` TEXT NOT NULL, `name` TEXT NOT NULL, `reminderTime` INTEGER NOT NULL, `isCompleted` INTEGER NOT NULL, `note` TEXT NOT NULL)")

                        db.execSQL(
                            "INSERT INTO `contacts` VALUES (10, 10, 10, '+1 (555) 234-5678', 'Alice Zeta', 'Mobile', 0, 'AZ', 0, 0, '254239382', '', '', '', '', '', '', '', '')"
                        )
                        db.execSQL(
                            "INSERT INTO `private_contacts` VALUES (1, '+44 20 7946 0192', 'Bob Alpha', 'Work', 0, 'BA', 0, 0, '26225742', '', '', '', '', '', '', '', '')"
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )

        try {
            val rawDb = openHelper.writableDatabase
            DatabaseMigrations.MIGRATION_12_13.migrate(rawDb)

            rawDb.query("SELECT normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast FROM contacts WHERE id = 10").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("15552345678", c.getString(0))
                assertEquals("2345678", c.getString(1))
                assertEquals("ALICE ZETA", c.getString(2))
                assertEquals("ZETA, ALICE", c.getString(3))
            }

            rawDb.query("SELECT normalizedNumber, numberSuffix7, sortKeyFirst, sortKeyLast FROM private_contacts WHERE id = 1").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("442079460192", c.getString(0))
                assertEquals("9460192", c.getString(1))
                assertEquals("BOB ALPHA", c.getString(2))
                assertEquals("ALPHA, BOB", c.getString(3))
            }

            val indexNames = HashSet<String>()
            rawDb.query("SELECT name FROM sqlite_master WHERE type = 'index'").use { c ->
                while (c.moveToNext()) {
                    indexNames.add(c.getString(0))
                }
            }
            val expectedIndexes = listOf(
                "index_contacts_normalizedNumber",
                "index_contacts_numberSuffix7",
                "index_contacts_sortKeyFirst",
                "index_contacts_sortKeyLast",
                "index_contacts_favorite",
                "index_private_contacts_normalizedNumber",
                "index_private_contacts_numberSuffix7",
                "index_private_contacts_sortKeyFirst",
                "index_private_contacts_sortKeyLast",
                "index_private_contacts_favorite",
                "index_call_history_timestampMs_id",
                "index_call_history_type_timestampMs",
                "index_call_notes_number",
                "index_call_reminders_number"
            )
            for (idx in expectedIndexes) {
                assertTrue("Expected index $idx in sqlite_master", idx in indexNames)
            }
        } finally {
            openHelper.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `indexed dao queries resolve normalized numbers favorites and first vs last sort keys`() = runBlocking {
        val dao = db.dialerDao()
        dao.insertContacts(
            listOf(
                Contact(
                    id = 1L,
                    rawContactId = 1L,
                    contactId = 1L,
                    number = "+1 (800) 555-0101",
                    name = "ZoeAdams",
                    label = "Mobile",
                    avatarText = "ZA",
                    avatarBgValue = 0L,
                    avatarTextColorValue = 0L
                ),
                Contact(
                    id = 2L,
                    rawContactId = 2L,
                    contactId = 2L,
                    number = "444-333-2211",
                    name = "Aaron Brown",
                    label = "Home",
                    avatarText = "AB",
                    avatarBgValue = 0L,
                    avatarTextColorValue = 0L
                )
            )
        )
        dao.insertPrivateContact(
            PrivateContact(
                number = "+1 (999) 888-7766",
                name = "Bella Aardvark",
                label = "Vault",
                favorite = false,
                avatarText = "BA",
                avatarBgValue = 0L,
                avatarTextColorValue = 0L
            )
        )

        val byFormatted = dao.getContactByNumber("+1 800-555-0101")
        assertNotNull(byFormatted)
        assertEquals("ZoeAdams", byFormatted?.name)

        val bySuffix = dao.getContactByNumber("8887766")
        assertNotNull(bySuffix)
        assertEquals("Bella Aardvark", bySuffix?.name)

        dao.updatePrivateFavoriteByNumber("888-7766", isFavorite = true)
        val updatedPrivate = dao.getContactByNumber("+19998887766")
        assertTrue(updatedPrivate?.favorite == true)

        val firstOrder = dao.getContactIndexEntries(accountName = "", isLastNameFirst = false).first()
        assertEquals(listOf("Aaron Brown", "Bella Aardvark", "ZoeAdams"), firstOrder.map { it.name })

        val lastOrder = dao.getContactIndexEntries(accountName = "", isLastNameFirst = true).first()
        // Sort keys: "AARDVARK, BELLA", "BROWN, AARON", "ZOEADAMS"
        assertEquals(listOf("Bella Aardvark", "Aaron Brown", "ZoeAdams"), lastOrder.map { it.name })
    }

    @Test
    fun `date time format helper switches dynamically between 12h and 24h while reusing cached formatters`() {
        val cal = Calendar.getInstance(Locale.US).apply {
            set(2026, Calendar.AUGUST, 20, 19, 15, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val ts = cal.timeInMillis

        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "24")
        val time24 = DateTimeFormatHelper.formatTimeOnly(context, ts)
        assertTrue("Expected 19:15 in '$time24'", time24.contains("19:15"))
        assertFalse(time24.contains("PM", ignoreCase = true))

        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "12")
        val time12 = DateTimeFormatHelper.formatTimeOnly(context, ts)
        assertTrue("Expected 7:15 in '$time12'", time12.contains("7:15"))
        assertTrue(time12.contains("PM", ignoreCase = true))
    }

    @Test
    fun `sim call tracker returns recent slot and short-circuits timestamps older than 48 hours`() {
        val now = System.currentTimeMillis()
        SimCallTracker.recordOutgoingCall(context, "+1 (555) 765-4321", simSlot = 2, timestampMs = now)
        assertEquals(2, SimCallTracker.getSimSlotForCall(context, "5557654321", now + 2_000L))

        val olderThan48h = now - (49L * 60L * 60L * 1000L)
        assertNull(SimCallTracker.getSimSlotForCall(context, "5557654321", olderThan48h))
    }

    @Test
    fun `recents grouping and dialpad match engine preserve exact behavior with cached lookups`() {
        val now = 1_780_000_000_000L
        val logs = listOf(
            CallRecord(
                id = 2, name = "José García", number = "+1 555 111 2222", label = "Mobile",
                timestamp = "Now", type = CallType.INCOMING, avatarText = "JG",
                avatarBgValue = 0L, avatarTextColorValue = 0L, duration = 20L, hasVoicemail = false,
                timestampMs = now - 1_000L
            ),
            CallRecord(
                id = 1, name = "José García", number = "5551112222", label = "Mobile",
                timestamp = "Earlier", type = CallType.INCOMING, avatarText = "JG",
                avatarBgValue = 0L, avatarTextColorValue = 0L, duration = 10L, hasVoicemail = false,
                timestampMs = now - 5_000L
            )
        )
        val sections = groupCallRecordsByDate(logs, RecentsFilter.ALL, "", nowMs = now)
        assertEquals(1, sections.size)
        assertEquals(1, sections[0].groups.size)
        assertEquals(2, sections[0].groups[0].calls.size)

        val contacts = listOf(
            Contact(
                id = 100L, number = "+1 (555) 111-2222", name = "José García", label = "Mobile",
                avatarText = "JG", avatarBgValue = 0L, avatarTextColorValue = 0L
            )
        )
        val firstNameMatch = DialerDialpadMatchEngine.computeMatches(
            contacts, logs, "jose", ContactNameFormat.FIRST_NAME_FIRST
        )
        val t9Match = DialerDialpadMatchEngine.computeMatches(
            contacts, logs, "5673", ContactNameFormat.FIRST_NAME_FIRST
        )
        assertTrue(firstNameMatch.isNotEmpty())
        assertTrue(firstNameMatch[0].isFromContacts)
        assertEquals("José García", firstNameMatch[0].name)
        assertEquals(firstNameMatch[0].number, t9Match.firstOrNull()?.number)
    }

    @Test
    fun `blocked number contract manager compiled wildcard and suffix matching ignores emergency`() {
        val rules = listOf("+1800*", "(555) 900-1234", "***")
        assertTrue(BlockedNumberContractManager.matchesAnyRule("+18005559999", rules))
        assertTrue(BlockedNumberContractManager.matchesAnyRule("1-555-900-1234", rules))
        assertFalse(BlockedNumberContractManager.matchesAnyRule("555-000-0000", rules))
        assertFalse(BlockedNumberContractManager.matchesAnyRule("911", rules, context))
    }

    @Test
    fun `t9 highlight helper caches non ascii scripts cleanly while preserving exact spans`() {
        val scripts = listOf("José García", "Иван", "أحمد", "さくら", "Barış", "Νίκος", "अमन", "Ｊｏｈｎ")
        for (name in scripts) {
            val firstPass = io.github.securephoneapps.securedialer.util.T9HighlightHelper.nameToT9(name)
            val secondPass = io.github.securephoneapps.securedialer.util.T9HighlightHelper.nameToT9(name)
            assertEquals(name.length, firstPass.length)
            assertEquals(firstPass, secondPass)
        }

        val highlighted = io.github.securephoneapps.securedialer.util.T9HighlightHelper.highlightName(
            displayName = "Barış Özcan",
            query = "22747",
            highlightColor = androidx.compose.ui.graphics.Color.Blue,
            defaultColor = androidx.compose.ui.graphics.Color.Black
        )
        assertEquals("Barış Özcan", highlighted.text)
        assertTrue(highlighted.spanStyles.any { it.item.color == androidx.compose.ui.graphics.Color.Blue && it.start == 0 && it.end == 5 })
    }
}
