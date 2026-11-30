/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example

import android.Manifest
import android.app.Activity
import android.app.Application
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.DatabaseKeyManager
import com.example.model.BlockedNumber
import com.example.model.Contact
import com.example.model.LabeledAddress
import com.example.model.LabeledEmail
import com.example.model.LabeledNumber
import com.example.model.SpamNumber
import com.example.ui.viewmodel.DialerViewModel
import com.example.util.BiometricReLockGuard
import com.example.util.BlockedNumberContractManager
import com.example.util.CallAudioRecorder
import com.example.util.FakeCallAudioStorage
import com.example.util.FakeCallVoicePlayer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.security.ProviderException
import javax.crypto.AEADBadTagException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class P0FixesRobolectricTest {

    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun `call blocking matches formatted numbers, suffixes, and wildcards cleanly`() {
        assertTrue(BlockedNumberContractManager.matchesRule("+1 (555) 123-4567", "5551234567"))
        assertTrue(BlockedNumberContractManager.matchesRule("+44 20 7946 0958", "02079460958"))
        assertTrue(BlockedNumberContractManager.matchesRule("+18005550199", "+1800*"))
        assertTrue(BlockedNumberContractManager.matchesRule("18005550199", "*800*"))
        assertFalse(BlockedNumberContractManager.matchesRule("+15551234567", "+1800*"))
    }

    @Test
    fun `matchesAnyRule bypasses emergency numbers even with broad wildcard rules`() {
        val rules = listOf("*911*", "112", "5551234567")
        assertFalse(BlockedNumberContractManager.matchesAnyRule("911", rules, context))
        assertFalse(BlockedNumberContractManager.matchesAnyRule("112", rules, context))
        assertTrue(BlockedNumberContractManager.matchesAnyRule("+1-555-123-4567", rules, context))
    }

    @Test
    fun `room dao isBlockedSql escapes literal SQL wildcards and screens spam`() = runBlocking {
        val db = AppDatabase.getDatabase(context)
        val dao = db.dialerDao()

        dao.insertBlockedNumber(BlockedNumber(number = "+1800*"))
        dao.insertBlockedNumber(BlockedNumber(number = "100% legit"))
        dao.insertSpamNumber(SpamNumber(number = "+18889990000", label = "Telemarketer"))

        assertTrue(dao.isBlockedSql("+18005551234"))
        assertFalse(dao.isBlockedSql("100999 legit"))
        assertTrue(BlockedNumberContractManager.shouldBlockIncomingCall(context, "+18889990000", dao))
        assertTrue(BlockedNumberContractManager.shouldBlockIncomingCall(context, "+1 (800) 555-1234", dao))
        assertFalse(BlockedNumberContractManager.shouldBlockIncomingCall(context, "911", dao))
    }

    @Test
    fun `database key manager distinguishes transient errors from permanent invalidation`() {
        assertFalse(
            DatabaseKeyManager.isPermanentKeyInvalidation(
                ProviderException("TEE busy"),
                keyExistsInStore = true
            )
        )
        assertTrue(
            DatabaseKeyManager.isPermanentKeyInvalidation(
                AEADBadTagException("Tag mismatch"),
                keyExistsInStore = true
            )
        )
        assertTrue(
            DatabaseKeyManager.isPermanentKeyInvalidation(
                ProviderException("Alias gone"),
                keyExistsInStore = false
            )
        )
    }

    @Test
    fun `quarantineDatabaseFiles preserves corrupted db and sidecars as backup instead of deleting`() {
        val tempDir = File(context.cacheDir, "quarantine_test_${System.currentTimeMillis()}")
        tempDir.mkdirs()
        try {
            val dbFile = File(tempDir, "dialer_database")
            val walFile = File(tempDir, "dialer_database-wal")
            val shmFile = File(tempDir, "dialer_database-shm")
            dbFile.writeText("corrupt-db-bytes")
            walFile.writeText("corrupt-wal-bytes")
            shmFile.writeText("corrupt-shm-bytes")

            val backupName = AppDatabase.quarantineDatabaseFiles(dbFile)

            assertFalse("Original unreadable DB should be moved out", dbFile.exists())
            assertFalse("Original WAL should be moved out", walFile.exists())
            assertTrue("Quarantined backup DB must exist", File(tempDir, backupName).exists())
            assertTrue("Quarantined backup WAL must exist", File(tempDir, "$backupName-wal").exists())
            assertTrue("Quarantined backup SHM must exist", File(tempDir, "$backupName-shm").exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `structured name splitting and in-place contact update ops preserve non-edited rows`() {
        val repo = DialerRepository(context)

        assertEquals("Ada" to "Lovelace", repo.splitFullNameParts("Ada Lovelace"))
        assertEquals("Ada Augusta" to "Lovelace", repo.splitFullNameParts("Ada Augusta Lovelace"))
        assertEquals("Ada" to "Lovelace", repo.splitFullNameParts("Lovelace, Ada"))
        assertEquals("Cher" to "", repo.splitFullNameParts("Cher"))

        val ops = repo.buildUpdateContactOps(
            rawContactId = 42L,
            existingNameDataId = 101L,
            displayName = "Ada Lovelace",
            givenName = "Ada",
            familyName = "Lovelace",
            numbers = listOf(LabeledNumber("+15551234567", "Mobile", isPrimary = true)),
            emails = listOf(LabeledEmail("ada@example.com", "Work")),
            addresses = listOf(LabeledAddress("12 Analytical Engine Way", "Work"))
        )

        // Must never delete the RawContact itself
        assertTrue(ops.none { it.uri == ContactsContract.RawContacts.CONTENT_URI && it.isDelete })
        // First operation updates existing StructuredName Data row in place
        assertTrue(ops[0].isUpdate)
        // Scoped delete only targets Phone, Email, StructuredPostal
        val deleteOp = ops[1]
        assertTrue(deleteOp.isDelete)
        assertEquals(ContactsContract.Data.CONTENT_URI, deleteOp.uri)
        // Subsequent inserts correspond to the 1 phone + 1 email + 1 address
        assertEquals(5, ops.size)
        assertTrue(ops.drop(2).all { it.isInsert })
    }

    @Test
    fun `recording timestamp formatter converts legacy epoch strings and keeps formatted strings`() {
        val epochString = "1704067200000"
        val formatted = CallAudioRecorder.formatStoredTimestampForDisplay(context, epochString)
        assertFalse("Epoch string must be converted to human-readable date", formatted.all { it.isDigit() })
        assertTrue("Formatted timestamp should contain time separator", formatted.contains(":"))

        val alreadyFormatted = "Jan 1, 14:30"
        assertEquals(alreadyFormatted, CallAudioRecorder.formatStoredTimestampForDisplay(context, alreadyFormatted))
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.P])
    fun `android 9 requires runtime WRITE_EXTERNAL_STORAGE check before Downloads export`() {
        val shadowApp = Shadows.shadowOf(context)
        shadowApp.denyPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        assertFalse(CallAudioRecorder.hasLegacyStorageWritePermission(context))

        shadowApp.grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        assertTrue(CallAudioRecorder.hasLegacyStorageWritePermission(context))
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE])
    fun `android 14+ uses scoped MediaStore without legacy WRITE_EXTERNAL_STORAGE permission`() {
        assertTrue(CallAudioRecorder.hasLegacyStorageWritePermission(context))
    }

    @Test
    fun `P0-1 shouldCleanupAudioOnUiDispose keeps recording alive during minimized live call or active fake call`() {
        assertFalse(
            CallManager.shouldCleanupAudioOnUiDispose(
                hasLiveSystemCall = true,
                isFakeCall = false,
                isFakeActive = false
            )
        )
        assertFalse(
            CallManager.shouldCleanupAudioOnUiDispose(
                hasLiveSystemCall = false,
                isFakeCall = true,
                isFakeActive = true
            )
        )
        assertTrue(
            CallManager.shouldCleanupAudioOnUiDispose(
                hasLiveSystemCall = false,
                isFakeCall = false,
                isFakeActive = false
            )
        )
        assertTrue(
            CallManager.shouldCleanupAudioOnUiDispose(
                hasLiveSystemCall = false,
                isFakeCall = true,
                isFakeActive = false
            )
        )
    }

    @Test
    fun `P0-2 DialerRepository returns a single Application-scoped instance across contexts`() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val repoFromApp = DialerRepository.getInstance(context)
        val repoFromActivity = DialerRepository.getInstance(activity)
        val repoFromInvoke = DialerRepository(context)

        assertSame(repoFromApp, repoFromActivity)
        assertSame(repoFromApp, repoFromInvoke)
    }

    @Test
    fun `P0-3 BiometricReLockGuard bypasses re-lock once for external flows unless keyguard is locked`() {
        BiometricReLockGuard.clear()

        // Normal backgrounding without external flow MUST re-lock
        assertTrue(
            BiometricReLockGuard.shouldRequireReAuthOnStart(
                isBiometricEnabled = true,
                isFakeCallActive = false,
                wasAppStopped = true,
                isKeyguardLocked = false,
                nowMs = 1_000L
            )
        )

        // SAF picker / permission sheet flow bypasses once while keyguard stays unlocked
        BiometricReLockGuard.beginExternalFlow(nowMs = 10_000L)
        assertFalse(
            BiometricReLockGuard.shouldRequireReAuthOnStart(
                isBiometricEnabled = true,
                isFakeCallActive = false,
                wasAppStopped = true,
                isKeyguardLocked = false,
                nowMs = 15_000L
            )
        )
        // Second backgrounding after external flow consumed MUST re-lock
        assertTrue(
            BiometricReLockGuard.shouldRequireReAuthOnStart(
                isBiometricEnabled = true,
                isFakeCallActive = false,
                wasAppStopped = true,
                isKeyguardLocked = false,
                nowMs = 20_000L
            )
        )

        // Keyguard locked ALWAYS forces re-auth even with an external flow pending
        BiometricReLockGuard.beginExternalFlow(nowMs = 30_000L)
        assertTrue(
            BiometricReLockGuard.shouldRequireReAuthOnStart(
                isBiometricEnabled = true,
                isFakeCallActive = false,
                wasAppStopped = true,
                isKeyguardLocked = true,
                nowMs = 31_000L
            )
        )

        // Pause -> Resume without Stop (e.g., runtime dialog) clears pending flag cleanly
        BiometricReLockGuard.beginExternalFlow(nowMs = 40_000L)
        BiometricReLockGuard.onActivityPause()
        BiometricReLockGuard.onActivityResume()
        assertFalse(BiometricReLockGuard.isExternalFlowPendingForTesting())
    }

    @Test
    fun `P0-4 openEditContactForCallRecord resolves full Contact preserving secondary numbers, emails, addresses, and notes`() = runBlocking {
        val db = AppDatabase.getDatabase(context)
        val dao = db.dialerDao()
        dao.clearContacts()

        val fullContact = Contact(
            id = 77L,
            rawContactId = 701L,
            contactId = 7001L,
            number = "+1 (555) 222-3333",
            name = "Grace Hopper",
            label = "Work",
            favorite = true,
            avatarText = "GH",
            avatarBgValue = 1L,
            avatarTextColorValue = 2L,
            email = "grace@navy.mil",
            numbers = listOf(
                LabeledNumber("+1 (555) 222-3333", "Work", isPrimary = true),
                LabeledNumber("+1 (555) 999-8888", "Mobile")
            ),
            emails = listOf(
                LabeledEmail("grace@navy.mil", "Work"),
                LabeledEmail("grace@cobol.org", "Personal")
            ),
            addresses = listOf(LabeledAddress("123 Compiler Ave", "Work")),
            note = "COBOL pioneer"
        )
        dao.insertContacts(listOf(fullContact))
        ContactCache.init(emptyList(), emptyList())

        val viewModel = DialerViewModel(context)
        viewModel.openEditContactForCallRecord(number = "5552223333", fallbackName = "Grace Hopper")

        val deadline = System.currentTimeMillis() + 3_000L
        while (viewModel.oldContactToEdit.value == null && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(25)
        }

        val resolved = viewModel.oldContactToEdit.value
        assertNotNull("Expected full contact to be resolved from Room", resolved)
        assertEquals(77L, resolved?.id)
        assertEquals(7001L, resolved?.contactId)
        assertEquals(2, resolved?.getAllNumbers()?.size)
        assertEquals(2, resolved?.getAllEmails()?.size)
        assertEquals(1, resolved?.getAllAddresses()?.size)
        assertEquals("COBOL pioneer", resolved?.note)
        assertTrue(resolved?.favorite == true)
        assertTrue(viewModel.isEditContactDialogVisible.value)
    }

    @Test
    fun `P0-5 formatted call record number matches normalized and wildcard blocked rules`() {
        val rules = listOf("5551234567", "+1800*")
        assertTrue(BlockedNumberContractManager.matchesAnyRule("+1 (555) 123-4567", rules, context))
        assertTrue(BlockedNumberContractManager.matchesAnyRule("+1 800-555-0199", rules, context))
        assertFalse(BlockedNumberContractManager.matchesAnyRule("+1 (555) 000-1111", rules, context))
    }

    @Test
    fun `P0-6 FakeCallAudioStorage copies audio locally and FakeCallVoicePlayer stop restores MODE_NORMAL`(): Unit = runBlocking {
        val sourceFile = File(context.cacheDir, "picked_sample_${System.currentTimeMillis()}.m4a")
        sourceFile.writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
        val sourceUri = Uri.fromFile(sourceFile)

        val imported = FakeCallAudioStorage.importCustomAudio(context, sourceUri)
        assertNotNull("Picked fake audio must be copied into app-private storage", imported)
        val localFile = File(Uri.parse(imported!!.localUri).path ?: "")
        assertTrue(localFile.exists())
        assertEquals(8L, localFile.length())

        // Delete original source to verify app-private copy survives independently
        sourceFile.delete()
        assertTrue(localFile.exists())

        val audioManager = context.getSystemService(AudioManager::class.java)
        audioManager.mode = AudioManager.MODE_NORMAL
        @Suppress("DEPRECATION")
        audioManager.isSpeakerphoneOn = false

        FakeCallVoicePlayer.playVoice(
            context = context,
            voiceType = "OFFICE",
            isSpeakerOn = true
        )
        assertEquals(AudioManager.MODE_IN_COMMUNICATION, audioManager.mode)

        FakeCallVoicePlayer.stop(context)
        assertEquals(AudioManager.MODE_NORMAL, audioManager.mode)
        @Suppress("DEPRECATION")
        assertFalse(audioManager.isSpeakerphoneOn)

        localFile.delete()
    }

    @Test
    fun `P0-7 deleteContacts removes Room rows by id & contactId on first attempt and prevents tombstone bounce-back`() = runBlocking {
        val db = AppDatabase.getDatabase(context)
        val dao = db.dialerDao()
        dao.clearContacts()

        val contact = Contact(
            id = 401L,
            rawContactId = 801L,
            contactId = 9001L,
            number = "+1 555-321-7777",
            name = "Moto Edge User",
            label = "Mobile",
            avatarText = "ME",
            avatarBgValue = 0L,
            avatarTextColorValue = 0L
        )
        val linkedDuplicateRow = contact.copy(id = 402L, rawContactId = 802L, number = "+1 555-321-8888")
        val survivingContact = contact.copy(id = 403L, rawContactId = 803L, contactId = 9002L, name = "Keep Me")
        dao.insertContacts(listOf(contact, linkedDuplicateRow, survivingContact))

        val repo = DialerRepository.getInstance(context)
        val deleted = repo.deleteContacts(listOf(contact))
        assertEquals(1, deleted)

        val remainingIds = dao.getAllContactsList().map { it.contactId }
        assertFalse("Deleted contactId must be gone from Room on first attempt", 9001L in remainingIds)
        assertTrue("Unrelated contact must remain intact", 9002L in remainingIds)

        // Simulate lagging OEM provider still returning contactId 9001 during immediate sync
        val filteredWhileFresh = repo.filterRecentlyDeleted(
            contacts = listOf(contact, survivingContact),
            nowMs = System.currentTimeMillis()
        )
        assertEquals(listOf(9002L), filteredWhileFresh.map { it.contactId })

        // After tombstone TTL expires, normal filtering allows rows again
        val filteredAfterExpiry = repo.filterRecentlyDeleted(
            contacts = listOf(contact, survivingContact),
            nowMs = System.currentTimeMillis() + 5_000L
        )
        assertEquals(2, filteredAfterExpiry.size)
    }
}
