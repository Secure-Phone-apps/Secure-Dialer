/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import io.github.securephoneapps.securedialer.util.DebugLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReliabilityRefactorTest {

    @Test
    fun testDebugLogPiiScrubbingForNumbers() {
        val rawMessage = "Failed to process call for number +1 (555) 123-4567 and contact John Doe with ICCID 891234567890123456F"
        val scrubbed = DebugLog.sanitizeMessage(rawMessage)
        assertTrue("Phone number should be scrubbed", !scrubbed.contains("555"))
        assertTrue("Contact name should be scrubbed", !scrubbed.contains("John Doe"))
        assertTrue("ICCID should be scrubbed", !scrubbed.contains("891234567890123456F"))
    }

    @Test
    fun testDebugLogPiiScrubbingForEmailAndUri() {
        val rawMessage = "Error connecting user@example.com at content://contacts/people/42 with key abc123xyz"
        val scrubbed = DebugLog.sanitizeMessage(rawMessage)
        assertTrue("Email should be scrubbed", !scrubbed.contains("user@example.com"))
        assertTrue("URI should be scrubbed", !scrubbed.contains("content://"))
    }
}
