/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.telecom.Call
import android.telecom.TelecomManager
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.CallType
import io.github.securephoneapps.securedialer.ui.components.isHiddenOrUnknownCallerNumber
import io.github.securephoneapps.securedialer.ui.components.isSavedCallLogEntry
import io.github.securephoneapps.securedialer.ui.components.shouldShowCallerIdentityBadge
import io.github.securephoneapps.securedialer.util.PhoneFormatHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallerIdentitySourceTest {

    @After
    fun tearDown() {
        CallManager.updateCallerIdentitySource(CallerIdentitySource.UNKNOWN_UNSAVED, allowDowngrade = true)
    }

    @Test
    fun updateCallerIdentitySource_upgradesOnlyUnlessDowngradeAllowed() {
        CallManager.updateCallerIdentitySource(CallerIdentitySource.UNKNOWN_UNSAVED, allowDowngrade = true)
        assertEquals(CallerIdentitySource.UNKNOWN_UNSAVED, CallManager.callerIdentitySource.value)

        CallManager.updateCallerIdentitySource(CallerIdentitySource.CARRIER_ID)
        assertEquals(CallerIdentitySource.CARRIER_ID, CallManager.callerIdentitySource.value)

        CallManager.updateCallerIdentitySource(CallerIdentitySource.UNKNOWN_UNSAVED)
        assertEquals(CallerIdentitySource.CARRIER_ID, CallManager.callerIdentitySource.value)

        CallManager.updateCallerIdentitySource(CallerIdentitySource.SAVED_CONTACT)
        assertEquals(CallerIdentitySource.SAVED_CONTACT, CallManager.callerIdentitySource.value)

        CallManager.updateCallerIdentitySource(CallerIdentitySource.CARRIER_ID)
        assertEquals(CallerIdentitySource.SAVED_CONTACT, CallManager.callerIdentitySource.value)

        CallManager.updateCallerIdentitySource(CallerIdentitySource.UNKNOWN_UNSAVED, allowDowngrade = true)
        assertEquals(CallerIdentitySource.UNKNOWN_UNSAVED, CallManager.callerIdentitySource.value)
    }

    @Test
    fun isHiddenOrUnknownCallerNumber_detectsHiddenVariantsAndAllowsRealNumbers() {
        assertTrue(isHiddenOrUnknownCallerNumber(""))
        assertTrue(isHiddenOrUnknownCallerNumber("   "))
        assertTrue(isHiddenOrUnknownCallerNumber("-1"))
        assertTrue(isHiddenOrUnknownCallerNumber("-2"))
        assertTrue(isHiddenOrUnknownCallerNumber("-3"))
        assertTrue(isHiddenOrUnknownCallerNumber("Private"))
        assertTrue(isHiddenOrUnknownCallerNumber("Private Number"))
        assertTrue(isHiddenOrUnknownCallerNumber("Restricted"))
        assertTrue(isHiddenOrUnknownCallerNumber("Anonymous"))
        assertTrue(isHiddenOrUnknownCallerNumber("Unknown"))
        assertTrue(isHiddenOrUnknownCallerNumber("Unbekannt", unknownLabel = "Unbekannt"))
        assertFalse(isHiddenOrUnknownCallerNumber("+1 555-0199"))
        assertFalse(isHiddenOrUnknownCallerNumber("18005551234"))
    }

    @Test
    fun shouldShowCallerIdentityBadge_showsAcrossRingingDialingAndActiveCalls() {
        val visibleStates = listOf(
            Call.STATE_RINGING,
            Call.STATE_DIALING,
            Call.STATE_CONNECTING,
            Call.STATE_ACTIVE,
            Call.STATE_HOLDING
        )
        for (state in visibleStates) {
            assertTrue(
                "Badge should be visible in state $state",
                shouldShowCallerIdentityBadge(
                    contactNumber = "+15550199",
                    unknownLabel = "Unknown",
                    isConference = false,
                    participantsSize = 1,
                    callState = state,
                    numberPresentation = TelecomManager.PRESENTATION_ALLOWED
                )
            )
        }
        // Unset 0 presentation (common in OEMs / unit tests) should still allow visible badge
        assertTrue(
            shouldShowCallerIdentityBadge(
                contactNumber = "+15550199",
                unknownLabel = "Unknown",
                isConference = false,
                participantsSize = 1,
                callState = Call.STATE_RINGING,
                numberPresentation = 0
            )
        )
    }

    @Test
    fun shouldShowCallerIdentityBadge_hidesForEndedConferenceEmergencyAndHiddenNumbers() {
        assertFalse(
            shouldShowCallerIdentityBadge("+15550199", "Unknown", isConference = false, participantsSize = 1, callState = Call.STATE_DISCONNECTED)
        )
        assertFalse(
            shouldShowCallerIdentityBadge("+15550199", "Unknown", isConference = false, participantsSize = 1, callState = Call.STATE_DISCONNECTING)
        )
        assertFalse(
            shouldShowCallerIdentityBadge("+15550199", "Unknown", isConference = true, participantsSize = 1, callState = Call.STATE_ACTIVE)
        )
        assertFalse(
            shouldShowCallerIdentityBadge("+15550199", "Unknown", isConference = false, participantsSize = 2, callState = Call.STATE_ACTIVE)
        )
        assertFalse(
            shouldShowCallerIdentityBadge("911", "Unknown", isConference = false, participantsSize = 1, callState = Call.STATE_DIALING, isEmergency = true)
        )
        assertFalse(
            shouldShowCallerIdentityBadge("", "Unknown", isConference = false, participantsSize = 1, callState = Call.STATE_RINGING)
        )
        assertFalse(
            shouldShowCallerIdentityBadge(
                "+15550199",
                "Unknown",
                isConference = false,
                participantsSize = 1,
                callState = Call.STATE_RINGING,
                numberPresentation = TelecomManager.PRESENTATION_RESTRICTED
            )
        )
        assertFalse(
            shouldShowCallerIdentityBadge(
                "+15550199",
                "Unknown",
                isConference = false,
                participantsSize = 1,
                callState = Call.STATE_RINGING,
                numberPresentation = TelecomManager.PRESENTATION_UNKNOWN
            )
        )
        assertFalse(
            shouldShowCallerIdentityBadge(
                "+15550199",
                "Unknown",
                isConference = false,
                participantsSize = 1,
                callState = Call.STATE_RINGING,
                numberPresentation = TelecomManager.PRESENTATION_PAYPHONE
            )
        )
    }

    @Test
    fun resolveCallLogIdentity_staleCachedNameDoesNotSuppressVerifiedWhenContactsWarmed() {
        val result = resolveCallLogIdentity(
            rawNumber = "+15550199",
            cachedName = "Old Stale Name",
            isUnknownNum = false,
            matchingContactName = null,
            matchingCnapName = "Acme Corp",
            isContactCacheWarmed = true,
            unknownLabel = "Unknown"
        )
        assertFalse(result.isSavedContact)
        assertTrue(result.isVerified)
        assertEquals("Acme Corp", result.name)
    }

    @Test
    fun resolveCallLogIdentity_cachedNameMatchingCnapDoesNotSuppressVerifiedEvenWhenCacheCold() {
        val result = resolveCallLogIdentity(
            rawNumber = "+15550199",
            cachedName = "  acme corp ",
            isUnknownNum = false,
            matchingContactName = null,
            matchingCnapName = "Acme Corp",
            isContactCacheWarmed = false,
            unknownLabel = "Unknown"
        )
        assertFalse(result.isSavedContact)
        assertTrue(result.isVerified)
        assertEquals("Acme Corp", result.name)
    }

    @Test
    fun resolveCallLogIdentity_savedContactTakesPriorityAndSuppressesVerified() {
        val result = resolveCallLogIdentity(
            rawNumber = "+15550199",
            cachedName = "Acme Corp",
            isUnknownNum = false,
            matchingContactName = "Alice",
            matchingCnapName = "Acme Corp",
            isContactCacheWarmed = true,
            unknownLabel = "Unknown"
        )
        assertTrue(result.isSavedContact)
        assertFalse(result.isVerified)
        assertEquals("Alice", result.name)
    }

    @Test
    fun resolveCallLogIdentity_coldCacheFallsBackToDistinctCachedName() {
        val result = resolveCallLogIdentity(
            rawNumber = "+15550199",
            cachedName = "Alice",
            isUnknownNum = false,
            matchingContactName = null,
            matchingCnapName = "Acme Corp",
            isContactCacheWarmed = false,
            unknownLabel = "Unknown"
        )
        assertTrue(result.isSavedContact)
        assertFalse(result.isVerified)
        assertEquals("Alice", result.name)
    }

    @Test
    fun resolveCallLogIdentity_handlesUnknownAndUnsavedWithoutCnap() {
        val unknown = resolveCallLogIdentity(
            rawNumber = "",
            cachedName = "Stale",
            isUnknownNum = true,
            matchingContactName = null,
            matchingCnapName = null,
            isContactCacheWarmed = true,
            unknownLabel = "Unknown"
        )
        assertFalse(unknown.isSavedContact)
        assertFalse(unknown.isVerified)
        assertEquals("Unknown", unknown.name)

        val unsaved = resolveCallLogIdentity(
            rawNumber = "+15550199",
            cachedName = "+15550199",
            isUnknownNum = false,
            matchingContactName = null,
            matchingCnapName = null,
            isContactCacheWarmed = true,
            unknownLabel = "Unknown"
        )
        assertFalse(unsaved.isSavedContact)
        assertFalse(unsaved.isVerified)
        assertEquals("+15550199", unsaved.name)
    }

    @Test
    fun isSameCallerNumberText_catchesPrefixedDuplicatesAndKeepsAlphanumericNames() {
        assertTrue(PhoneFormatHelper.isSameCallerNumberText("9876543210", "+919876543210"))
        assertTrue(PhoneFormatHelper.isSameCallerNumberText("09876543210", "+91 98765-43210"))
        assertTrue(PhoneFormatHelper.isSameCallerNumberText("\u2066+91 9876543210\u2069", "9876543210"))
        assertTrue(PhoneFormatHelper.isSameCallerNumberText("tel:9876543210", "+919876543210"))
        assertFalse(PhoneFormatHelper.isSameCallerNumberText("Bank 1800-555-0199", "18005550199"))
        assertFalse(PhoneFormatHelper.isSameCallerNumberText("Alice", "+919876543210"))
        assertFalse(PhoneFormatHelper.isSameCallerNumberText("9876543210", "+919999999999"))
    }

    @Test
    fun resolveCallLogIdentity_rejectsTenDigitCnapAndCachedNameMatchingPrefixedNumber() {
        val result = resolveCallLogIdentity(
            rawNumber = "+919876543210",
            cachedName = "9876543210",
            isUnknownNum = false,
            matchingContactName = null,
            matchingCnapName = "9876543210",
            isContactCacheWarmed = false,
            unknownLabel = "Unknown"
        )
        assertFalse(result.isSavedContact)
        assertFalse(result.isVerified)
        assertEquals("+919876543210", result.name)

        val alphaCnap = resolveCallLogIdentity(
            rawNumber = "+9118005550199",
            cachedName = "",
            isUnknownNum = false,
            matchingContactName = null,
            matchingCnapName = "Bank 1800-555-0199",
            isContactCacheWarmed = true,
            unknownLabel = "Unknown"
        )
        assertFalse(alphaCnap.isSavedContact)
        assertTrue(alphaCnap.isVerified)
        assertEquals("Bank 1800-555-0199", alphaCnap.name)
    }

    @Test
    fun isSavedCallLogEntry_distinguishesSavedContactsFromCarrierIdAndEchoedNumbers() {
        val saved = CallRecord(
            id = 1,
            name = "Mom",
            number = "+919876543210",
            label = "Mobile",
            timestamp = "",
            type = CallType.INCOMING,
            avatarText = "M",
            avatarBgValue = 0L,
            avatarTextColorValue = 0L,
            duration = 0L,
            hasVoicemail = false,
            isVerified = false
        )
        val carrierId = saved.copy(id = 2, name = "Acme Corp", isVerified = true)
        val echoedTenDigit = saved.copy(id = 3, name = "9876543210", isVerified = false)
        val unknown = saved.copy(id = 4, name = "Unknown", number = "")

        assertTrue(isSavedCallLogEntry(saved))
        assertFalse(isSavedCallLogEntry(carrierId))
        assertFalse(isSavedCallLogEntry(echoedTenDigit))
        assertFalse(isSavedCallLogEntry(unknown))
    }
}
