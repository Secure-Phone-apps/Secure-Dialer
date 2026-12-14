/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.util

import android.telecom.PhoneAccountHandle
import android.telephony.SubscriptionManager

/**
 * Deterministic, pure slot-matching and SIM-preference resolution algorithms used by [MultiSimManager].
 */
internal object MultiSimSlotMatcher {

    private val ISOLATED_SIM_DIGIT_REGEX = Regex("\\b(?:sim|slot|sub|#)?\\s*([12])\\b", RegexOption.IGNORE_CASE)
    private val TOKEN_SPLIT_REGEX = Regex("[^A-Za-z0-9_]+")
    private val OEM_SLOT2_REGEX = Regex("(?:^|[\\W_])(?:sim|slot|sub)[_-]?2(?:$|[\\W_])", RegexOption.IGNORE_CASE)
    private val OEM_SLOT1_REGEX = Regex("(?:^|[\\W_])(?:sim|slot|sub)[_-]?1(?:$|[\\W_])", RegexOption.IGNORE_CASE)

    fun matchPhoneAccountsToSlots(
        subDescriptors: List<SimSubscriptionDescriptor>,
        accountMetas: List<PhoneAccountMeta>
    ): List<PhoneAccountHandle?> {
        if (subDescriptors.isEmpty()) return emptyList()
        if (accountMetas.isEmpty()) return List(subDescriptors.size) { null }

        val candidatePool = accountMetas.filter { it.isSimSubscription }.ifEmpty { accountMetas }
        val result = MutableList<PhoneAccountHandle?>(subDescriptors.size) { null }
        val usedHandles = HashSet<PhoneAccountHandle>()

        fun claim(index: Int, meta: PhoneAccountMeta?) {
            if (meta == null) return
            if (usedHandles.add(meta.handle)) {
                result[index] = meta.handle
            }
        }

        // Pass 1: Official TelephonyManager.getSubscriptionId(handle) mapping (API 30+)
        subDescriptors.forEachIndexed { index, sub ->
            if (sub.subscriptionId > 0) {
                val exactSub = candidatePool.firstOrNull {
                    it.handle !in usedHandles && it.resolvedSubscriptionId == sub.subscriptionId
                }
                claim(index, exactSub)
            }
        }

        // Pass 2: Handle ID exact subscriptionId match or long ICCID match (Pixel / AOSP / Qualcomm / Xiaomi)
        subDescriptors.forEachIndexed { index, sub ->
            if (result[index] != null) return@forEachIndexed
            val subIdStr = sub.subscriptionId.toString()
            val icc = sub.iccId
            val match = candidatePool.firstOrNull { meta ->
                if (meta.handle in usedHandles) return@firstOrNull false
                val id = meta.handle.id
                id == subIdStr ||
                    id == "sub_$subIdStr" ||
                    (icc.length >= 6 && (id == icc || id.startsWith(icc) || icc.startsWith(id)))
            }
            claim(index, match)
        }

        // Pass 3: PhoneAccount label / shortDescription matching SIM display or carrier name
        subDescriptors.forEachIndexed { index, sub ->
            if (result[index] != null) return@forEachIndexed
            val match = candidatePool.firstOrNull { meta ->
                if (meta.handle in usedHandles) return@firstOrNull false
                (sub.displayName.isNotBlank() &&
                    (meta.label.equals(sub.displayName, ignoreCase = true) ||
                        meta.shortDescription.equals(sub.displayName, ignoreCase = true))) ||
                    (sub.carrierName.isNotBlank() &&
                        (meta.label.equals(sub.carrierName, ignoreCase = true) ||
                            meta.shortDescription.equals(sub.carrierName, ignoreCase = true)))
            }
            claim(index, match)
        }

        // Pass 4: Exact MediaTek / Spreadtrum / vendor slot suffix tokens (strictly distinguishing 0-based vs 1-based)
        val hasZeroBasedSuffix = candidatePool.any { it.handle.id.endsWith("_0") || it.handle.id.equals("0") }
        subDescriptors.forEachIndexed { index, sub ->
            if (result[index] != null) return@forEachIndexed
            val hwSlot = sub.slotIndex.coerceAtLeast(0)
            val expectedSuffix = if (hasZeroBasedSuffix) "_$hwSlot" else "_${hwSlot + 1}"
            val expectedExact = if (hasZeroBasedSuffix) "$hwSlot" else "${hwSlot + 1}"
            val match = candidatePool.firstOrNull { meta ->
                if (meta.handle in usedHandles) return@firstOrNull false
                val id = meta.handle.id
                id.endsWith(expectedSuffix) ||
                    id.equals(expectedExact) ||
                    id.contains("slot_$hwSlot", ignoreCase = true) ||
                    id.contains("sim_${hwSlot + 1}", ignoreCase = true)
            }
            claim(index, match)
        }

        // Pass 5: Positional assignment from ONLY remaining unclaimed candidate handles (never reuse claimed handles!)
        subDescriptors.forEachIndexed { index, sub ->
            if (result[index] != null) return@forEachIndexed
            val remaining = candidatePool.filter { it.handle !in usedHandles }
            val fallback = remaining.getOrNull(sub.slotIndex) ?: remaining.firstOrNull()
            claim(index, fallback)
        }

        return result
    }

    fun resolveSystemDefaultVoiceSim(
        userSelectedHandle: PhoneAccountHandle?,
        defaultVoiceSubId: Int,
        simAccounts: List<SimAccountInfo>
    ): SimAccountInfo? {
        if (simAccounts.isEmpty()) return null
        if (userSelectedHandle != null) {
            val handleMatch = simAccounts.find {
                it.accountHandle == userSelectedHandle ||
                    (it.accountHandle?.id == userSelectedHandle.id &&
                        it.accountHandle?.componentName == userSelectedHandle.componentName)
            }
            if (handleMatch != null) return handleMatch
        }
        if (defaultVoiceSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && defaultVoiceSubId > 0) {
            simAccounts.find { it.subscriptionId == defaultVoiceSubId }?.let { return it }
        }
        return null
    }

    fun resolvePreferredSimTarget(
        preferredSim: String,
        simAccounts: List<SimAccountInfo>,
        systemDefaultSim: SimAccountInfo? = null
    ): Pair<SimAccountInfo?, Int> {
        val trimmed = preferredSim.trim()
        if (trimmed.isEmpty() ||
            trimmed.equals("Ask", ignoreCase = true) ||
            trimmed.equals("System Default", ignoreCase = true) ||
            trimmed.equals("Default", ignoreCase = true)
        ) {
            val single = simAccounts.singleOrNull()
            if (single != null) return single to (single.slotIndex + 1)
            if (systemDefaultSim != null) return systemDefaultSim to (systemDefaultSim.slotIndex + 1)
            val fallback = simAccounts.firstOrNull()
            return fallback to ((fallback?.slotIndex ?: 0) + 1)
        }

        if (trimmed.equals("SIM 1", ignoreCase = true) || trimmed == "1") {
            val slot0Account = simAccounts.find { it.slotIndex == 0 }
            if (slot0Account != null) return slot0Account to 1
            val soleActive = simAccounts.singleOrNull()
            if (soleActive != null) return soleActive to (soleActive.slotIndex + 1)
            val fallback = simAccounts.firstOrNull()
            return fallback to ((fallback?.slotIndex ?: 0) + 1)
        }
        if (trimmed.equals("SIM 2", ignoreCase = true) || trimmed == "2") {
            val slot1Account = simAccounts.find { it.slotIndex == 1 }
            if (slot1Account != null) return slot1Account to 2
            val soleActive = simAccounts.singleOrNull()
            if (soleActive != null) return soleActive to (soleActive.slotIndex + 1)
            val fallback = simAccounts.getOrNull(1)
            return fallback to ((fallback?.slotIndex ?: 1) + 1)
        }

        val exactByLabel = simAccounts.find {
            it.displayName.equals(trimmed, ignoreCase = true) ||
                it.carrierName.equals(trimmed, ignoreCase = true)
        }
        if (exactByLabel != null) {
            return exactByLabel to (exactByLabel.slotIndex + 1)
        }

        val digitMatch = ISOLATED_SIM_DIGIT_REGEX.find(trimmed)
        if (digitMatch != null) {
            val slot = digitMatch.groupValues[1].toIntOrNull() ?: 1
            val account = simAccounts.find { it.slotIndex == (slot - 1) }
                ?: simAccounts.singleOrNull()
                ?: simAccounts.getOrNull(slot - 1)
            return account to (account?.let { it.slotIndex + 1 } ?: slot)
        }

        val fallback = simAccounts.singleOrNull() ?: systemDefaultSim ?: simAccounts.firstOrNull()
        return fallback to ((fallback?.slotIndex ?: 0) + 1)
    }

    fun resolveCallLogSimSlot(
        trackedSimSlot: Int?,
        phoneAccountId: String,
        subIdToSlotMap: Map<String, Int>,
        defaultIfUnknown: Int? = 1
    ): Int {
        if (trackedSimSlot != null && trackedSimSlot in 1..2) return trackedSimSlot
        val rawId = phoneAccountId.trim()
        if (rawId.isEmpty()) return defaultIfUnknown ?: 1

        // 1. Exact key match (case-sensitive, then case-insensitive)
        subIdToSlotMap[rawId]?.let { return it }
        subIdToSlotMap.entries.firstOrNull { it.key.equals(rawId, ignoreCase = true) }?.let { return it.value }

        // 2. Tokenized exact match on delimiters (handles "tel:12", "sub_12", "12, 1", "E12;slot1")
        val tokens = TOKEN_SPLIT_REGEX.split(rawId).filter { it.isNotBlank() }
        for (token in tokens) {
            subIdToSlotMap[token]?.let { return it }
            subIdToSlotMap.entries.firstOrNull { it.key.equals(token, ignoreCase = true) }?.let { return it.value }
        }

        // 3. Substring / prefix match ONLY for long unique identifiers (e.g., ICCIDs length >= 6)
        val longKeyMatch = subIdToSlotMap.entries
            .filter { it.key.length >= 6 }
            .sortedByDescending { it.key.length }
            .firstOrNull { (key, _) -> rawId.contains(key, ignoreCase = true) }
        if (longKeyMatch != null) return longKeyMatch.value

        // 4. Standardized OEM slot patterns
        if (OEM_SLOT2_REGEX.containsMatchIn(rawId) ||
            rawId.contains(", 2,") ||
            rawId.endsWith("_1") ||
            (rawId == "1" && !subIdToSlotMap.containsKey("1"))
        ) {
            return 2
        }

        if (OEM_SLOT1_REGEX.containsMatchIn(rawId) ||
            rawId.contains(", 1,") ||
            rawId == "0" ||
            rawId.endsWith("_0")
        ) {
            return 1
        }

        return defaultIfUnknown ?: 1
    }
}
