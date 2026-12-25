/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.Icon
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.data.BackupRestoreManager
import io.github.securephoneapps.securedialer.model.BlockedNumber
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.LabeledNumber
import io.github.securephoneapps.securedialer.model.PrivateContact
import io.github.securephoneapps.securedialer.ui.components.AddContactPhoneInputRow
import io.github.securephoneapps.securedialer.ui.components.ContactRowExpandedDetails
import io.github.securephoneapps.securedialer.ui.components.ContactsTabContent
import io.github.securephoneapps.securedialer.ui.components.PhoneInputState
import io.github.securephoneapps.securedialer.ui.components.SquircleIconButton
import io.github.securephoneapps.securedialer.ui.theme.MyApplicationTheme
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiPerfTouchTargetsBackupAndContactsDecouplingTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        val db = AppDatabase.getDatabase(app)
        db.clearAllTables()
        DialerRepository.resetForTesting()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-port-hdpi", sdk = [34])
    fun `squircleIconButton and contact detail action controls enforce 48dp minimum touch targets`() {
        val sampleContact = Contact(
            id = 42L,
            number = "+15550101",
            name = "Touch Target Tester",
            label = "Mobile",
            favorite = false,
            avatarText = "TT",
            avatarBgValue = 0xFF1E88E5,
            avatarTextColorValue = 0xFFFFFFFF
        )
        val numbers = listOf(
            LabeledNumber("+15550101", "Mobile", isPrimary = true),
            LabeledNumber("+15550102", "Work", isPrimary = false)
        )

        composeRule.setContent {
            MyApplicationTheme {
                Box(modifier = Modifier.requiredSize(360.dp, 800.dp)) {
                    Column {
                        SquircleIconButton(
                            onClick = {},
                            modifier = Modifier.testTag("squircle_default_btn")
                        ) {
                            Icon(Icons.Default.Call, contentDescription = "Default Call")
                        }

                        ContactRowExpandedDetails(
                            contact = sampleContact,
                            allNumbers = numbers,
                            allEmails = emptyList(),
                            allAddresses = emptyList(),
                            onCallClick = {},
                            onEditContact = {},
                            onDeleteContact = {},
                            onMoveToPrivateVault = {},
                            onExportPrivateToSystem = {},
                            onOpenNumberPicker = {},
                            onUpdateContactNumbers = { _, _ -> }
                        )

                        AddContactPhoneInputRow(
                            context = app,
                            index = 0,
                            phoneItem = PhoneInputState("+15550199", "Mobile", isPrimary = false),
                            fieldShape = io.github.securephoneapps.securedialer.ui.theme.AppShapes.Button,
                            expressiveFieldColors = androidx.compose.material3.TextFieldDefaults.colors(),
                            onNumberChange = {},
                            onLabelChange = {},
                            onSetPrimary = {},
                            onRemoveOrClear = {}
                        )
                    }
                }
            }
        }

        composeRule.waitForIdle()

        composeRule.onNodeWithTag("squircle_default_btn")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)

        composeRule.onNodeWithTag("contact_default_btn_+15550101")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)

        composeRule.onNodeWithTag("contact_default_btn_+15550102")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)

        val whatsappDesc = app.getString(R.string.label_whatsapp)
        val whatsappNodes = composeRule.onAllNodesWithContentDescription(whatsappDesc)
        assertTrue(whatsappNodes.fetchSemanticsNodes().isNotEmpty())
        for (i in whatsappNodes.fetchSemanticsNodes().indices) {
            whatsappNodes[i].assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        }

        val copyDesc = app.getString(R.string.dialpad_copy)
        val copyNodes = composeRule.onAllNodesWithContentDescription(copyDesc)
        assertTrue(copyNodes.fetchSemanticsNodes().isNotEmpty())
        for (i in copyNodes.fetchSemanticsNodes().indices) {
            copyNodes[i].assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        }

        val deleteDesc = app.getString(R.string.btn_delete)
        val deleteNodes = composeRule.onAllNodesWithContentDescription(deleteDesc)
        assertTrue(deleteNodes.fetchSemanticsNodes().isNotEmpty())
        for (i in deleteNodes.fetchSemanticsNodes().indices) {
            deleteNodes[i].assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        }
        composeRule.onNodeWithText(app.getString(R.string.label_default_number))
            .assertHeightIsAtLeast(16.dp)
    }

    @Test
    fun `backupRestore importBackup rolls back all Room tables atomically on mid-import failure`() = runBlocking {
        val db = AppDatabase.getDatabase(app)
        val dao = db.dialerDao()
        db.clearAllTables()
        dao.insertBlockedNumber(BlockedNumber("5550009999"))

        // Malformed payload: valid blocked_numbers, spam_numbers, and app_settings precede a corrupt
        // call_reminders entry missing required "reminderTime", causing an exception mid-transaction.
        val corruptMidImportPayload = """
            {
              "version": 3,
              "blocked_numbers": ["5559990001"],
              "spam_numbers": ["5559990002"],
              "app_settings": [
                { "key": "atomic_rollback_probe", "value": "corrupt_commit" }
              ],
              "call_reminders": [
                { "number": "5559990003", "contactName": "Broken" }
              ]
            }
        """.trimIndent()

        val result = BackupRestoreManager.importBackup(app, corruptMidImportPayload, "")
        assertFalse("Corrupt mid-import payload must return false", result)

        val blocked = dao.getBlockedNumbersList().map { it.number }
        assertEquals(listOf("5550009999"), blocked)
        assertTrue("Spam table writes must be rolled back", dao.getAllSpamNumbersList().isEmpty())
        assertNull("Settings write must be rolled back", dao.getSetting("atomic_rollback_probe"))
        assertTrue("Reminders table must remain empty", dao.getAllRemindersList().isEmpty())

        // Verify importBlockedNumbers commits cleanly in a transaction and deduplicates existing rules
        val importedCount = BackupRestoreManager.importBlockedNumbers(
            app,
            "5550009999\n5551112233\n5551114455\n"
        )
        assertEquals(2, importedCount)
        assertEquals(3, dao.getBlockedNumbersList().size)
    }

    @Test
    fun `dialerRepository hydrates mixed system and private contacts by id and searches index entries`() = runBlocking {
        val repo = DialerRepository.getInstance(app)
        val dao = repo.awaitDao()
        dao.insertContacts(
            listOf(
                Contact(
                    id = 101L,
                    number = "+15551000101",
                    name = "Alice Public",
                    label = "Mobile",
                    favorite = false,
                    avatarText = "AP",
                    avatarBgValue = 0xFF1E88E5,
                    avatarTextColorValue = 0xFFFFFFFF,
                    sortKeyFirst = "Alice Public"
                ),
                Contact(
                    id = 102L,
                    number = "+15551000102",
                    name = "Bob Archive",
                    label = "Work",
                    favorite = false,
                    avatarText = "BA",
                    avatarBgValue = 0xFF43A047,
                    avatarTextColorValue = 0xFFFFFFFF,
                    sortKeyFirst = "Bob Archive"
                )
            )
        )
        val privId = dao.insertPrivateContact(
            PrivateContact(
                number = "+15552000201",
                name = "Charlie Vault",
                label = "Mobile",
                avatarText = "CV",
                avatarBgValue = 0xFF663399L,
                avatarTextColorValue = 0xFFFFFFFFL,
                sortKeyFirst = "Charlie Vault"
            )
        )

        val hydrated = repo.getContactsByIds(listOf(-privId, 102L))
        assertEquals(2, hydrated.size)
        assertEquals("Charlie Vault", hydrated[0].name)
        assertEquals(-privId, hydrated[0].id)
        assertEquals("Bob Archive", hydrated[1].name)

        val searched = repo.searchContactIndexEntries("Vault")
        assertEquals(1, searched.size)
        assertEquals("Charlie Vault", searched.first().name)
        assertEquals(-privId, searched.first().id)
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-port-hdpi", sdk = [34])
    fun `contactsTab operates solely on Paging3 and index entries without subscribing to allContactsFlow`() {
        val contactsTabSource = File("src/main/java/io/github/securephoneapps/securedialer/ui/components/ContactsTab.kt").readText()
        assertFalse(
            "ContactsTab.kt must not collect unpaged allContactsFlow",
            contactsTabSource.contains("allContactsFlow")
        )

        val dao = AppDatabase.getDatabase(app).dialerDao()
        runBlocking {
            dao.insertPrivateContact(
                PrivateContact(
                    name = "Delta Paged",
                    number = "5553330001",
                    label = "Mobile",
                    avatarText = "DP",
                    avatarBgValue = 0xFF1E88E5,
                    avatarTextColorValue = 0xFFFFFFFF
                )
            )
            dao.insertPrivateContact(
                PrivateContact(
                    name = "Echo Paged",
                    number = "5553330002",
                    label = "Work",
                    avatarText = "EP",
                    avatarBgValue = 0xFF43A047,
                    avatarTextColorValue = 0xFFFFFFFF
                )
            )
        }
        shadowOf(Looper.getMainLooper()).idle()

        val viewModel = DialerViewModel(app)
        composeRule.mainClock.autoAdvance = true
        composeRule.setContent {
            MyApplicationTheme {
                Box(modifier = Modifier.requiredSize(360.dp, 800.dp)) {
                    val paged = viewModel.contactsPaged.collectAsLazyPagingItems()
                    ContactsTabContent(
                        viewModel = viewModel,
                        contactsPaged = paged,
                        favoriteContacts = emptyList(),
                        onCallClick = {},
                        onAddContactClick = {},
                        onToggleFavorite = {},
                        hasPermission = false,
                        isLoading = false
                    )
                }
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithText("Delta Paged").fetchSemanticsNodes().isNotEmpty()
        }

        // Filter via searchQuery -> Paging 3 + searchContactIndexEntries serve results without allContactsFlow
        viewModel.onSearchQueryChange("Echo")
        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idleFor(50, java.util.concurrent.TimeUnit.MILLISECONDS)
            composeRule.onAllNodesWithText("Delta Paged").fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithText("Echo Paged").fetchSemanticsNodes().isNotEmpty()
        }

        // Clear search and verify Select All + Delete works via Paging 3 + IndexEntries
        viewModel.onSearchQueryChange("")
        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithText("Delta Paged").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("multi_select_toggle_btn").performClick()
        composeRule.onNodeWithTag("multi_select_all_btn").performClick()
        composeRule.onNodeWithTag("multi_select_delete_btn").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText(app.getString(R.string.btn_delete)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("confirm_delete_contacts_btn").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            runBlocking { dao.getPrivateContactsCount() == 0 }
        }
        assertEquals(0, runBlocking { dao.getPrivateContactsCount() })
    }
}
