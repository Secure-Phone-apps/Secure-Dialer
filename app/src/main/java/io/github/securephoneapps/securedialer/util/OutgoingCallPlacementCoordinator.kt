/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.util

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telecom.Call
import android.telecom.TelecomManager
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.core.content.ContextCompat
import io.github.securephoneapps.securedialer.R

internal object OutgoingCallPlacementCoordinator {
    private const val TAG = "OutgoingCallPlacement"

    fun formatOutgoingNumberWithClir(
        number: String,
        isHideCallerId: Boolean,
        clirPrefix: String,
        appContext: Context?
    ): String {
        if (!isHideCallerId || number.isBlank() || isEmergencyNumber(number, appContext)) return number
        val clir = clirPrefix.trim().ifBlank { "#31#" }
        return if (number.startsWith(clir)) number else "$clir$number"
    }

    fun isEmergencyNumber(number: String, context: Context? = null): Boolean {
        val trimmed = number.trim()
        if (trimmed.isBlank()) return false
        if (UssdManager.isMmiOrUssdCode(trimmed)) return false
        if (!trimmed.contains('*') && !trimmed.contains('#')) {
            val digits = trimmed.filter { it.isDigit() }
            val standardEmergency = setOf("911", "112", "999", "000", "108", "110", "119", "995", "100", "101", "102")
            if (digits in standardEmergency) return true
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && context != null) {
            try {
                val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                if (tm?.isEmergencyNumber(trimmed) == true) return true
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed checking emergency number via TelephonyManager", e)
            }
        }

        @Suppress("DEPRECATION")
        return try {
            PhoneNumberUtils.isEmergencyNumber(trimmed)
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed checking emergency number via PhoneNumberUtils", e)
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun placeCall(
        context: Context,
        number: String,
        preferredSim: String,
        currentCall: Call?,
        disconnectCoordinator: OutgoingCallDisconnectCoordinator,
        onSimSlotResolved: (Int) -> Unit,
        preResolvedActiveSims: List<SimAccountInfo>? = null
    ) {
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.let { imm ->
            (context as? Activity)?.currentFocus?.windowToken?.let { imm.hideSoftInputFromWindow(it, 0) }
        }

        val isEmergency = isEmergencyNumber(number, context)
        val activeSims = preResolvedActiveSims ?: MultiSimManager.getActiveSimAccounts(context)
        val systemDefaultSim = MultiSimManager.getSystemDefaultVoiceSim(context, activeSims)
        val (matchedAccount, targetSlot) = MultiSimManager.resolvePreferredSimTarget(
            preferredSim = preferredSim,
            simAccounts = activeSims,
            systemDefaultSim = systemDefaultSim
        )
        onSimSlotResolved(targetSlot)
        SimCallTracker.recordOutgoingCall(context, number, targetSlot)

        val prefs = DirectBootPrefs.getPrefs(context, "dialer_prefs")
        val hideId = prefs.getBoolean("is_hide_caller_id_enabled", false)
        val clirPrefix = prefs.getString("clir_prefix", "#31#") ?: "#31#"
        val dialedNumber = formatOutgoingNumberWithClir(number, hideId, clirPrefix, context)

        val uri = Uri.fromParts("tel", dialedNumber, null)
        val extras = Bundle()

        val shouldBindExplicitAccount = !isEmergency &&
            (!preferredSim.equals("Ask", ignoreCase = true) || activeSims.size == 1)
        if (shouldBindExplicitAccount) {
            if (matchedAccount?.accountHandle != null) {
                // Official AOSP Telecom binding
                extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, matchedAccount.accountHandle)

                // Inject OEM-specific Multi-SIM extras so Samsung, Xiaomi, and MediaTek modems don't drop back to SIM 1
                extras.putInt("android.telephony.extra.SUBSCRIPTION_INDEX", matchedAccount.subscriptionId)
                extras.putInt("subscription", matchedAccount.subscriptionId)
                extras.putInt("phone_subscription", matchedAccount.subscriptionId)
                extras.putInt("slot", matchedAccount.slotIndex)
                extras.putInt("simSlot", matchedAccount.slotIndex)
                extras.putInt("com.android.phone.extra.slot", matchedAccount.slotIndex)
                extras.putInt("sim_slot", matchedAccount.slotIndex)
            }
        }

        // Only hold an active call when placement does not await an interactive "Ask" SIM prompt;
        // if "Ask" shows Telecom's chooser, Telecom holds upon SIM confirmation rather than stranding
        // the live call if the user cancels the prompt.
        val activeCallToHold = if (shouldBindExplicitAccount || isEmergency || activeSims.size <= 1) {
            currentCall?.takeIf { it.compatState() == Call.STATE_ACTIVE }
        } else {
            null
        }
        var didHoldActiveCall = false
        if (activeCallToHold != null) {
            try {
                activeCallToHold.hold()
                didHoldActiveCall = true
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed holding active call before placing outgoing call", e)
                didHoldActiveCall = false
            }
        }

        disconnectCoordinator.onOutgoingCallPlaced()

        val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        val hasCallPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        var placedSuccessfully = false
        if (tm != null && hasCallPermission) {
            try {
                tm.placeCall(uri, extras)
                placedSuccessfully = true
            } catch (e: Exception) {
                DebugLog.w(TAG, "TelecomManager.placeCall failed", e)
                placedSuccessfully = false
            }
        }

        if (!placedSuccessfully && hasCallPermission) {
            try {
                val callIntent = Intent(Intent.ACTION_CALL, uri).apply {
                    if (extras.size() > 0) putExtras(extras)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(callIntent)
                placedSuccessfully = true
            } catch (e: Exception) {
                DebugLog.w(TAG, "ACTION_CALL fallback failed", e)
                placedSuccessfully = false
            }
        }

        if (!placedSuccessfully) {
            disconnectCoordinator.clearPlacementWindow()
            if (didHoldActiveCall) {
                try {
                    activeCallToHold?.unhold()
                } catch (e: Exception) {
                    DebugLog.w(TAG, "Failed unholding active call after placement failure", e)
                }
            }
            try {
                val dialIntent = Intent(Intent.ACTION_DIAL, uri).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(dialIntent)
            } catch (e: Exception) {
                DebugLog.w(TAG, "ACTION_DIAL fallback failed", e)
            }
        }
    }

    fun rejectCallWithMessage(
        context: Context,
        number: String,
        textMessage: String,
        currentCall: Call?
    ) {
        if (currentCall != null && currentCall.compatState() == Call.STATE_RINGING) {
            try {
                currentCall.reject(true, textMessage)
                Toast.makeText(context, context.getString(R.string.sms_sent), Toast.LENGTH_SHORT).show()
                return
            } catch (e: Exception) {
                DebugLog.w(TAG, "Call.reject with message failed", e)
            }
        }

        currentCall?.disconnect()
        try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).apply {
                putExtra("sms_body", textMessage)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            DebugLog.w(TAG, "SMS fallback intent failed", e)
            Toast.makeText(context, context.getString(R.string.sms_failed), Toast.LENGTH_SHORT).show()
        }
    }
}
