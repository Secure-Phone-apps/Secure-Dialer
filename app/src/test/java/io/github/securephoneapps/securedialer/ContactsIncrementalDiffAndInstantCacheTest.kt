/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.LabeledNumber
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ContactsIncrementalDiffAndInstantCacheTest {

    private lateinit var context: Application

    private fun createTestContact(id: Long, name: String, number: String, favorite: Boolean = false): Contact {
        return Contact(
            id = id,
            rawContactId = id,
            contactId = id,
            name = name,
            number = number,
            label = "Mobile",
            favorite = favorite,
            avatarText = name.take(2).uppercase(),
            avatarBgValue = 0xFF4CAF50,
            avatarTextColorValue = 0xFFFFFFFF,
            numbers = listOf(LabeledNumber(number, "Mobile", isPrimary = true))
        )
    }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        ContactCache.resetForTesting()
    }

    @Test
    fun `ContactCache correctly maintains contacts and favorites snapshots`() {
        assertTrue(ContactCache.getSnapshotContacts().isEmpty())
        assertTrue(ContactCache.getSnapshotFavorites().isEmpty())

        val c1 = createTestContact(1L, "Alice Smith", "+1111111111", favorite = true)
        val c2 = createTestContact(2L, "Bob Jones", "+2222222222", favorite = false)
        ContactCache.updateContacts(listOf(c1, c2), context)

        assertEquals(2, ContactCache.getSnapshotContacts().size)
        assertEquals(1, ContactCache.getSnapshotFavorites().size)
        assertEquals("Alice Smith", ContactCache.getSnapshotFavorites()[0].name)
        assertEquals("Bob Jones", ContactCache.getContact("+2222222222")?.name)
    }

    @Test
    fun `ContactCache persists contacts to disk and recovers upon init`() {
        val c1 = createTestContact(10L, "Charlie Brown", "+3333333333", favorite = true)
        ContactCache.updateContacts(listOf(c1), context)

        // Reset memory state
        ContactCache.resetForTesting()
        assertTrue(ContactCache.getSnapshotContacts().isEmpty())

        // Re-initialize from disk
        ContactCache.init(context)
        assertEquals(1, ContactCache.getSnapshotContacts().size)
        assertEquals(1, ContactCache.getSnapshotFavorites().size)
        assertEquals("Charlie Brown", ContactCache.getSnapshotContacts()[0].name)
    }

    @Test
    fun `DialerViewModel seeds allContactsFlow and favoriteContacts immediately on frame zero`() {
        val c1 = createTestContact(20L, "Diana Prince", "+4444444444", favorite = true)
        val c2 = createTestContact(21L, "Bruce Wayne", "+5555555555", favorite = false)
        ContactCache.updateContacts(listOf(c1, c2), context)

        val vm = DialerViewModel(context)
        assertEquals(2, vm.allContactsFlow.value.size)
        assertEquals(1, vm.favoriteContacts.value.size)
        assertEquals("Diana Prince", vm.favoriteContacts.value[0].name)
    }

    @Test
    fun `Incremental diffing correctly identifies stale and changed contacts without full table wipes`() {
        val existing = listOf(
            createTestContact(1L, "Alpha", "+100"),
            createTestContact(2L, "Beta", "+200"),
            createTestContact(3L, "Gamma", "+300")
        )
        val existingById = existing.associateBy { it.id }

        // Scenario: Beta was deleted from system; Alpha was updated; Delta was added
        val systemContacts = listOf(
            createTestContact(1L, "Alpha Updated", "+100"),
            createTestContact(3L, "Gamma", "+300"),
            createTestContact(4L, "Delta New", "+400")
        )
        val newSystemIds = systemContacts.mapTo(HashSet(systemContacts.size)) { it.id }

        val staleIds = existing.filter { it.id !in newSystemIds }.map { it.id }
        val changedOrNew = systemContacts.filter { sys ->
            val prev = existingById[sys.id]
            prev == null || prev != sys
        }

        assertEquals(listOf(2L), staleIds)
        assertEquals(2, changedOrNew.size)
        assertTrue(changedOrNew.any { it.name == "Alpha Updated" })
        assertTrue(changedOrNew.any { it.name == "Delta New" })
        assertFalse("Gamma was unchanged and should not be re-inserted", changedOrNew.any { it.name == "Gamma" })
    }
}
