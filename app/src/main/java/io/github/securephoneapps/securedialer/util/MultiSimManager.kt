/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.util

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.compose.runtime.Immutable
import io.github.securephoneapps.securedialer.R

@Immutable
data class SimAccountInfo(
    val slotIndex: Int,
    val subscriptionId: Int,
    val displayName: String,
    val carrierName: String,
    val number: String,
    val accountHandle: PhoneAccountHandle?,
    val isEmbedded: Boolean = false,
    val mccString: String = "",
    val mncString: String = "",
    val countryIso: String = ""
)

data class PhoneAccountMeta(
    val handle: PhoneAccountHandle,
    val label: String = "",
    val shortDescription: String = "",
    val isSimSubscription: Boolean = false,
    val resolvedSubscriptionId: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID
)

data class SimSubscriptionDescriptor(
    val slotIndex: Int,
    val subscriptionId: Int,
    val iccId: String = "",
    val displayName: String = "",
    val carrierName: String = ""
)

object MultiSimManager {

    @SuppressLint("MissingPermission")
    fun getActiveSimAccounts(context: Context): List<SimAccountInfo> {
        val simList = mutableListOf<SimAccountInfo>()
        try {
            val sm = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            val telephonyManager = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager

            val handles: List<PhoneAccountHandle> = try {
                tm?.callCapablePhoneAccounts ?: emptyList()
            } catch (_: SecurityException) {
                emptyList()
            } catch (_: Exception) {
                emptyList()
            }

            val accountMetas: List<PhoneAccountMeta> = handles.map { handle ->
                buildPhoneAccountMeta(tm, telephonyManager, handle)
            }

            val activeSubs: List<SubscriptionInfo> = try {
                sm?.activeSubscriptionInfoList ?: emptyList()
            } catch (_: SecurityException) {
                emptyList()
            } catch (_: Exception) {
                emptyList()
            }

            if (activeSubs.isNotEmpty()) {
                val descriptors = activeSubs.map { subInfo ->
                    SimSubscriptionDescriptor(
                        slotIndex = subInfo.simSlotIndex.coerceAtLeast(0),
                        subscriptionId = subInfo.subscriptionId,
                        iccId = safeIccId(subInfo),
                        displayName = subInfo.displayName?.toString().orEmpty(),
                        carrierName = subInfo.carrierName?.toString().orEmpty()
                    )
                }
                val matchedHandles = matchPhoneAccountsToSlots(descriptors, accountMetas)

                activeSubs.forEachIndexed { idx, subInfo ->
                    val hardwareSlot = subInfo.simSlotIndex.coerceAtLeast(0)
                    val handle = matchedHandles.getOrNull(idx)

                    val displayLabel = subInfo.displayName?.toString()?.takeIf { it.isNotBlank() }
                        ?: subInfo.carrierName?.toString()?.takeIf { it.isNotBlank() }
                        ?: context.getString(R.string.label_sim_slot, hardwareSlot + 1)
                    val carrier = subInfo.carrierName?.toString()?.takeIf { it.isNotBlank() }
                        ?: subInfo.displayName?.toString()?.takeIf { it.isNotBlank() }
                        ?: context.getString(R.string.label_default_carrier)

                    val isEmbedded = try {
                        subInfo.isEmbedded
                    } catch (_: Exception) { false }

                    val mcc = try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            subInfo.mccString ?: ""
                        } else {
                            @Suppress("DEPRECATION")
                            subInfo.mcc.toString().takeIf { it != "0" } ?: ""
                        }
                    } catch (_: Exception) { "" }

                    val mnc = try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            subInfo.mncString ?: ""
                        } else {
                            @Suppress("DEPRECATION")
                            subInfo.mnc.toString().takeIf { it != "0" } ?: ""
                        }
                    } catch (_: Exception) { "" }

                    val countryIso = try {
                        subInfo.countryIso ?: ""
                    } catch (_: Exception) { "" }

                    val phoneNum = try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            sm?.getPhoneNumber(subInfo.subscriptionId) ?: ""
                        } else {
                            @Suppress("DEPRECATION")
                            subInfo.number ?: ""
                        }
                    } catch (_: Exception) {
                        ""
                    }

                    simList.add(
                        SimAccountInfo(
                            slotIndex = hardwareSlot,
                            subscriptionId = subInfo.subscriptionId,
                            displayName = displayLabel,
                            carrierName = carrier,
                            number = phoneNum,
                            accountHandle = handle,
                            isEmbedded = isEmbedded,
                            mccString = mcc,
                            mncString = mnc,
                            countryIso = countryIso
                        )
                    )
                }
            } else if (accountMetas.isNotEmpty()) {
                // FALLBACK: TelecomManager PhoneAccounts (Essential for eSIM & Delayed Permission states)
                val simOnlyMetas = accountMetas.filter { it.isSimSubscription }.ifEmpty { accountMetas }
                simOnlyMetas.forEachIndexed { index, meta ->
                    val label = meta.label.ifBlank { context.getString(R.string.label_sim_slot, index + 1) }
                    val subId = if (meta.resolvedSubscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && meta.resolvedSubscriptionId > 0) {
                        meta.resolvedSubscriptionId
                    } else {
                        index + 1
                    }
                    simList.add(
                        SimAccountInfo(
                            slotIndex = index,
                            subscriptionId = subId,
                            displayName = label,
                            carrierName = meta.shortDescription.ifBlank { label.ifBlank { context.getString(R.string.label_mobile_network) } },
                            number = "",
                            accountHandle = meta.handle,
                            isEmbedded = false
                        )
                    )
                }
            }

            // GUARANTEE: If hardware has multi-SIM capabilities or telephony phoneCount > 1, provide distinct slots
            val phoneCount = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    telephonyManager?.activeModemCount ?: 1
                } else {
                    @Suppress("DEPRECATION")
                    telephonyManager?.phoneCount ?: 1
                }
            } catch (_: SecurityException) {
                1
            } catch (_: Exception) {
                1
            }

            if (simList.size < 2 && phoneCount >= 2) {
                val claimedHandles = simList.mapNotNull { it.accountHandle }.toHashSet()
                val existingSlots = simList.map { it.slotIndex }.toHashSet()
                var nextSlot = 0
                while (simList.size < 2) {
                    while (nextSlot in existingSlots) nextSlot++
                    val spareHandle = handles.firstOrNull { it !in claimedHandles }
                    if (spareHandle != null) claimedHandles.add(spareHandle)
                    val slotLabel = context.getString(R.string.label_sim_slot, nextSlot + 1)
                    simList.add(
                        SimAccountInfo(
                            slotIndex = nextSlot,
                            subscriptionId = nextSlot + 1,
                            displayName = slotLabel,
                            carrierName = slotLabel,
                            number = "",
                            accountHandle = spareHandle,
                            isEmbedded = false
                        )
                    )
                    existingSlots.add(nextSlot)
                    nextSlot++
                }
            }
        } catch (_: Exception) {}

        return simList.sortedBy { it.slotIndex }
    }

    @SuppressLint("MissingPermission")
    private fun buildPhoneAccountMeta(
        tm: TelecomManager?,
        telephonyManager: TelephonyManager?,
        handle: PhoneAccountHandle
    ): PhoneAccountMeta {
        val account = try {
            tm?.getPhoneAccount(handle)
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }

        val resolvedSubId = resolveSubscriptionIdForHandle(telephonyManager, handle)
        val isSim = account?.hasCapabilities(PhoneAccount.CAPABILITY_SIM_SUBSCRIPTION) ?: false
        return PhoneAccountMeta(
            handle = handle,
            label = account?.label?.toString()?.trim().orEmpty(),
            shortDescription = account?.shortDescription?.toString()?.trim().orEmpty(),
            isSimSubscription = isSim,
            resolvedSubscriptionId = resolvedSubId
        )
    }

    @SuppressLint("MissingPermission")
    private fun resolveSubscriptionIdForHandle(
        telephonyManager: TelephonyManager?,
        handle: PhoneAccountHandle
    ): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && telephonyManager != null) {
            try {
                return telephonyManager.getSubscriptionId(handle)
            } catch (_: Throwable) {}
        }
        return SubscriptionManager.INVALID_SUBSCRIPTION_ID
    }

    private fun safeIccId(subInfo: SubscriptionInfo): String {
        val raw = try {
            subInfo.iccId?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }
        // Ignore redacted/placeholder ICCIDs on Android 10+ (e.g. "FFFFFFFFFFFFFFFF")
        if (raw.length < 4 || raw.all { it == 'F' || it == 'f' || it == '0' }) return ""
        return raw
    }

    /**
     * Deterministically and exclusively maps OS [PhoneAccountHandle]s onto SIM subscription slots.
     * Guarantees two subscriptions never collide onto the same [PhoneAccountHandle].
     */
    fun matchPhoneAccountsToSlots(
        subDescriptors: List<SimSubscriptionDescriptor>,
        accountMetas: List<PhoneAccountMeta>
    ): List<PhoneAccountHandle?> =
        MultiSimSlotMatcher.matchPhoneAccountsToSlots(subDescriptors, accountMetas)

    @SuppressLint("MissingPermission")
    fun getSystemDefaultVoiceSim(
        context: Context,
        simAccounts: List<SimAccountInfo> = getActiveSimAccounts(context)
    ): SimAccountInfo? {
        if (simAccounts.isEmpty()) return null
        val userSelectedHandle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                tm?.userSelectedOutgoingPhoneAccount
            } catch (_: SecurityException) {
                null
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }

        val defaultVoiceSubId = try {
            SubscriptionManager.getDefaultVoiceSubscriptionId()
        } catch (_: Exception) {
            SubscriptionManager.INVALID_SUBSCRIPTION_ID
        }

        resolveSystemDefaultVoiceSim(userSelectedHandle, defaultVoiceSubId, simAccounts)?.let {
            return it
        }

        if (userSelectedHandle != null) {
            val telephonyManager = try {
                context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            } catch (_: Exception) {
                null
            }
            val subFromHandle = resolveSubscriptionIdForHandle(telephonyManager, userSelectedHandle)
            if (subFromHandle != SubscriptionManager.INVALID_SUBSCRIPTION_ID && subFromHandle > 0) {
                simAccounts.find { it.subscriptionId == subFromHandle }?.let { return it }
            }
        }

        return null
    }

    fun resolveSystemDefaultVoiceSim(
        userSelectedHandle: PhoneAccountHandle?,
        defaultVoiceSubId: Int,
        simAccounts: List<SimAccountInfo>
    ): SimAccountInfo? =
        MultiSimSlotMatcher.resolveSystemDefaultVoiceSim(userSelectedHandle, defaultVoiceSubId, simAccounts)

    /**
     * Resolves a user preference ("SIM 1", "SIM 2", "System Default", "O2", "Tele2", custom display label)
     * to a concrete [SimAccountInfo] and 1-based slot number without falling prey to carrier-name
     * substring bugs like `"O2".contains("2")` or orphaned handles when only one SIM slot is active.
     */
    fun resolvePreferredSimTarget(
        preferredSim: String,
        simAccounts: List<SimAccountInfo>,
        systemDefaultSim: SimAccountInfo? = null
    ): Pair<SimAccountInfo?, Int> =
        MultiSimSlotMatcher.resolvePreferredSimTarget(preferredSim, simAccounts, systemDefaultSim)

    @SuppressLint("MissingPermission")
    fun inferSlotFromPhoneAccountHandle(
        handle: PhoneAccountHandle?,
        context: Context,
        simAccounts: List<SimAccountInfo>
    ): Int? {
        if (handle == null) return null

        val directMatch = simAccounts.find {
            it.accountHandle == handle ||
                (it.accountHandle?.id == handle.id && it.accountHandle?.componentName == handle.componentName)
        }
        if (directMatch != null) return directMatch.slotIndex + 1

        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        val resolvedSubId = resolveSubscriptionIdForHandle(tm, handle)
        if (resolvedSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && resolvedSubId > 0) {
            simAccounts.find { it.subscriptionId == resolvedSubId }?.let { return it.slotIndex + 1 }
        }

        val subMap = simAccounts.associate { it.subscriptionId.toString() to (it.slotIndex + 1) }
        if (handle.id.isNotBlank()) {
            return resolveCallLogSimSlot(
                trackedSimSlot = null,
                phoneAccountId = handle.id,
                subIdToSlotMap = subMap,
                defaultIfUnknown = null
            )
        }
        return null
    }

    /**
     * Resolves 1-based SIM slot (1 or 2) from tracked call data and CallLog.Calls.PHONE_ACCOUNT_ID.
     * Avoids short-key substring collisions such as `"12".contains("1")`.
     */
    fun resolveCallLogSimSlot(
        trackedSimSlot: Int?,
        phoneAccountId: String,
        subIdToSlotMap: Map<String, Int>,
        defaultIfUnknown: Int? = 1
    ): Int =
        MultiSimSlotMatcher.resolveCallLogSimSlot(trackedSimSlot, phoneAccountId, subIdToSlotMap, defaultIfUnknown)

    @Volatile
    private var cachedPhysicalSimCount: Int? = null

    fun getCachedPhysicalSimCountOrDefault(default: Int = 1): Int = cachedPhysicalSimCount ?: default

    @SuppressLint("MissingPermission")
    fun getPhysicalSimCount(context: Context): Int {
        val count = try {
            val sm = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            val subCount = try {
                (sm?.activeSubscriptionInfoList ?: emptyList()).size
            } catch (_: SecurityException) { 0 } catch (_: Exception) { 0 }
            if (subCount > 0) {
                subCount
            } else {
                val telephonyManager = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    telephonyManager?.activeModemCount ?: 1
                } else {
                    @Suppress("DEPRECATION")
                    telephonyManager?.phoneCount ?: 1
                }
            }
        } catch (_: Exception) {
            1
        }
        cachedPhysicalSimCount = count
        return count
    }
}