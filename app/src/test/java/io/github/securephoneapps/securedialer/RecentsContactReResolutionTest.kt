/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.provider.CallLog
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.CallType
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.LabeledNumber
import io.github.securephoneapps.securedialer.model.PRIVATE_VAULT_ACCOUNT_NAME
import io.github.securephoneapps.securedialer.model.PRIVATE_VAULT_ACCOUNT_TYPE
import io.github.securephoneapps.securedialer.ui.components.isSavedCallRecordContact
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentsContactReResolutionTest {

    @After
    fun tearDown() {
        ContactCache.resetForTesting()
    }

    private fun testContact(
        id: Long = 1L,
        name: String,
        number: String,
        label: String = "Mobile",
        photoUri: String = "",
        isPrivateVault: Boolean = false
    ) = Contact(
        id = if (isPrivateVault && id > 0L) -id else id,
        rawContactId = if (isPrivateVault) 0L else id,
        contactId = if (isPrivateVault) 0L else id,
        number = number,
        name = name,
        label = label,
        avatarText = name.take(2).uppercase(),
        avatarBgValue = 0xFF4CAF50L,
        avatarTextColorValue = 0xFFFFFFFFL,
        photoUri = photoUri,
        accountName = if (isPrivateVault) PRIVATE_VAULT_ACCOUNT_NAME else "",
        accountType = if (isPrivateVault) PRIVATE_VAULT_ACCOUNT_TYPE else "",
        numbers = listOf(LabeledNumber(number, label, isPrimary = true))
    )

    private fun testCallRecord(
        id: Int = 10,
        name: String,
        number: String,
        label: String = "",
        photoUri: String = "",
        isVerified: Boolean = false,
        numberPresentation: Int = CallLog.Calls.PRESENTATION_ALLOWED,
        blockReason: Int = 0,
        screeningApp: String = ""
    ) = CallRecord(
        id = id,
        name = name,
        number = number,
        label = label,
        timestamp = "12:00",
        type = CallType.OUTGOING,
        avatarText = name.take(2).uppercase(),
        avatarBgValue = 0xFF000000L,
        avatarTextColorValue = 0xFFFFFFFFL,
        duration = 42L,
        hasVoicemail = false,
        photoUri = photoUri,
        timestampMs = 1700000000000L,
        isVerified = isVerified,
        simSlot = 2,
        numberPresentation = numberPresentation,
        blockReason = blockReason,
        callScreeningAppName = screeningApp
    )

    @Test
    fun reResolveCallLogs_addingContactUpgradesRawNumberAndPreservesCallMetadata() {
        val rawRecord = testCallRecord(
            id = 42,
            name = "+15550199",
            number = "+15550199",
            blockReason = 3,
            screeningApp = "Carrier Filter"
        )
        val saved = testContact(
            id = 5L,
            name = "Alice Vance",
            number = "+15550199",
            label = "Work",
            photoUri = "content://contacts/5/photo"
        )

        val changed = reResolveCallLogsWithContacts(
            records = listOf(rawRecord),
            contactLookup = { if (it == "+15550199") saved else null },
            cnapLookup = { null },
            isContactCacheWarmed = true,
            unknownLabel = "Unknown"
        )

        assertEquals(1, changed.size)
        val updated = changed.single()
        assertEquals(42, updated.id)
        assertEquals("Alice Vance", updated.name)
        assertEquals("Work", updated.label)
        assertEquals("content://contacts/5/photo", updated.photoUri)
        assertEquals("AV", updated.avatarText)
        assertFalse(updated.isVerified)
        assertEquals(42L, updated.duration)
        assertEquals(2, updated.simSlot)
        assertEquals(3, updated.blockReason)
        assertEquals("Carrier Filter", updated.callScreeningAppName)
        assertEquals(1700000000000L, updated.timestampMs)
    }

    @Test
    fun reResolveCallLogs_addingContactOverridesCnapAndClearsCarrierIdBadge() {
        val cnapRecord = testCallRecord(
            name = "Acme Support",
            number = "+18005550100",
            isVerified = true
        )
        val saved = testContact(name = "Work Helpdesk", number = "+18005550100", label = "Work")

        val changed = reResolveCallLogsWithContacts(
            records = listOf(cnapRecord),
            contactLookup = { saved },
            cnapLookup = { "Acme Support" },
            isContactCacheWarmed = true,
            unknownLabel = "Unknown"
        )

        assertEquals(1, changed.size)
        assertEquals("Work Helpdesk", changed.single().name)
        assertFalse(changed.single().isVerified)
        assertEquals("Work", changed.single().label)
    }

    @Test
    fun reResolveCallLogs_renamingContactUpdatesRowAndUnchangedRowsEmitZeroDiffs() {
        val existingSaved = testCallRecord(
            id = 1,
            name = "Alice Old",
            number = "+15550101",
            label = "Mobile"
        )
        val existingUnchanged = testCallRecord(
            id = 2,
            name = "Bob",
            number = "+15550102",
            label = "Home"
        )
        val contacts = mapOf(
            "+15550101" to testContact(id = 1L, name = "Alice New", number = "+15550101", label = "Mobile"),
            "+15550102" to testContact(id = 2L, name = "Bob", number = "+15550102", label = "Home")
        )

        val changed = reResolveCallLogsWithContacts(
            records = listOf(existingSaved, existingUnchanged),
            contactLookup = { contacts[it] },
            cnapLookup = { null },
            isContactCacheWarmed = true,
            unknownLabel = "Unknown"
        )

        assertEquals(1, changed.size)
        assertEquals(1, changed.single().id)
        assertEquals("Alice New", changed.single().name)
        assertEquals("AN", changed.single().avatarText)
    }

    @Test
    fun reResolveCallLogs_deletingContactRevertsToCnapOrRawNumber() {
        val withCnap = testCallRecord(
            id = 1,
            name = "Deleted Alice",
            number = "+15550111",
            label = "Work",
            photoUri = "content://contacts/1/photo",
            isVerified = false
        )
        val withoutCnap = testCallRecord(
            id = 2,
            name = "Deleted Bob",
            number = "+15550222",
            label = "Mobile",
            photoUri = "content://contacts/2/photo",
            isVerified = false
        )

        val changed = reResolveCallLogsWithContacts(
            records = listOf(withCnap, withoutCnap),
            contactLookup = { null },
            cnapLookup = { if (it == "+15550111") "City Clinic" else null },
            isContactCacheWarmed = true,
            unknownLabel = "Unknown"
        )

        assertEquals(2, changed.size)
        val revertedCnap = changed.first { it.id == 1 }
        assertEquals("City Clinic", revertedCnap.name)
        assertTrue(revertedCnap.isVerified)
        assertEquals("", revertedCnap.label)
        assertEquals("", revertedCnap.photoUri)

        val revertedRaw = changed.first { it.id == 2 }
        assertEquals("+15550222", revertedRaw.name)
        assertFalse(revertedRaw.isVerified)
        assertEquals("", revertedRaw.label)
        assertEquals("", revertedRaw.photoUri)
    }

    @Test
    fun reResolveCallLogs_privateVaultUpgradesEvenWithoutContactsPermissionAndSkipsClearingUnmatched() {
        val vaultMatch = testCallRecord(
            id = 1,
            name = "+15550333",
            number = "+15550333"
        )
        val unmatchedCached = testCallRecord(
            id = 2,
            name = "System Cached Name",
            number = "+15550444"
        )
        val vaultContact = testContact(
            id = 99L,
            name = "Secret Contact",
            number = "+15550333",
            label = "Private",
            isPrivateVault = true
        )
        assertTrue(vaultContact.isPrivateVault)

        ContactCache.updateContacts(listOf(vaultContact))
        assertNotNull(ContactCache.getContact("+15550333"))

        val changed = reResolveCallLogsWithContacts(
            records = listOf(vaultMatch, unmatchedCached),
            contactLookup = { ContactCache.getContact(it) },
            cnapLookup = { ContactCache.getCnapName(it) },
            isContactCacheWarmed = ContactCache.isWarmedUp(),
            unknownLabel = "Unknown",
            allowClearingUnmatchedNames = false
        )

        assertEquals(1, changed.size)
        assertEquals(1, changed.single().id)
        assertEquals("Secret Contact", changed.single().name)
        assertEquals("Private", changed.single().label)
    }

    @Test
    fun reResolveCallLogs_skipsWhenCacheColdOrNumberHidden() {
        val hidden = testCallRecord(
            id = 1,
            name = "Private",
            number = "",
            numberPresentation = CallLog.Calls.PRESENTATION_RESTRICTED
        )
        val normal = testCallRecord(
            id = 2,
            name = "+15550555",
            number = "+15550555"
        )
        val contact = testContact(name = "Saved", number = "+15550555")

        val coldResult = reResolveCallLogsWithContacts(
            records = listOf(hidden, normal),
            contactLookup = { if (it == "+15550555") contact else null },
            cnapLookup = { null },
            isContactCacheWarmed = false,
            unknownLabel = "Unknown"
        )
        assertTrue(coldResult.isEmpty())

        val warmedHiddenOnly = reResolveCallLogsWithContacts(
            records = listOf(hidden),
            contactLookup = { contact },
            cnapLookup = { "Carrier" },
            isContactCacheWarmed = true,
            unknownLabel = "Unknown"
        )
        assertTrue(warmedHiddenOnly.isEmpty())
    }

    @Test
    fun isSavedCallRecordContact_prefersMatchedContactAndRejectsCnapOrUnknown() {
        val rawRecord = testCallRecord(name = "+15550199", number = "+15550199")
        val cnapRecord = testCallRecord(name = "Acme Corp", number = "+15550199", isVerified = true)
        val cachedRecord = testCallRecord(name = "Old Name", number = "+15550199", isVerified = false)
        val unknownRecord = testCallRecord(name = "Unknown", number = "")
        val saved = testContact(name = "Alice", number = "+15550199")

        assertTrue(isSavedCallRecordContact("+15550199", rawRecord, saved))
        assertTrue(isSavedCallRecordContact("+15550199", cnapRecord, saved))
        assertFalse(isSavedCallRecordContact("+15550199", rawRecord, null))
        assertFalse(isSavedCallRecordContact("+15550199", cnapRecord, null))
        assertTrue(isSavedCallRecordContact("+15550199", cachedRecord, null))
        assertFalse(isSavedCallRecordContact("", unknownRecord, saved))
        assertFalse(isSavedCallRecordContact("+15550199", testCallRecord(name = "-1", number = "+15550199"), null))
    }
}
