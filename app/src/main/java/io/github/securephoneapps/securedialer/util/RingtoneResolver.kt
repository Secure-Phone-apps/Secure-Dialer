/*
 * Copyright (C) 2026 MovStore
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.util

import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.BaseColumns
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.telecom.Call
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.LruCache
import androidx.annotation.VisibleForTesting
import androidx.core.os.BundleCompat
import io.github.securephoneapps.securedialer.R
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

data class IncomingCallSimInfo(
    val slot: Int?,
    val subscriptionId: Int?
)

data class ImportedRingtoneResult(
    val prefValue: String,
    val title: String
)

sealed class ResolvedRingtone {
    data object Silent : ResolvedRingtone()
    data class UriTarget(val uri: Uri, val fallbackUri: Uri?) : ResolvedRingtone()
    data class LocalFileTarget(val filePath: String, val fallbackUri: Uri?) : ResolvedRingtone()
}

/**
 * Resolves per-SIM ringtone configurations across all Android OEMs, ROMs, and API levels (28-36+).
 * Supports app-level per-SIM overrides (including custom audio files and Silent) stored in
 * Direct-Boot-safe preferences, and automatically probes OEM per-SIM system ringtone keys
 * when set to follow the device's system ringtone.
 */
object RingtoneResolver {

    const val PREF_SIM1_RINGTONE_URI = "sim_1_ringtone_uri"
    const val PREF_SIM2_RINGTONE_URI = "sim_2_ringtone_uri"
    const val PREF_SIM1_RINGTONE_TITLE = "sim_1_ringtone_title"
    const val PREF_SIM2_RINGTONE_TITLE = "sim_2_ringtone_title"

    const val RINGTONE_SILENT_SENTINEL = "SILENT"
    const val RINGTONE_LOCAL_FILE_PREFIX = "local_file:"

    private const val MAX_CUSTOM_RINGTONE_BYTES = 25L * 1024L * 1024L
    private const val RINGTONE_DIR_NAME = "ringtones"
    private const val URI_TITLE_CACHE_MAX_ENTRIES = 256
    private const val MEDIA_BATCH_CHUNK_SIZE = 100

    private val uriTitleCache = LruCache<String, String>(URI_TITLE_CACHE_MAX_ENTRIES)

    private val OEM_SIM2_TYPE_SAMSUNG = intArrayOf(128, 64, 8, 32)
    private val OEM_SIM2_TYPE_OPLUS = intArrayOf(64, 8, 32, 128)
    private val OEM_SIM2_TYPE_GENERIC = intArrayOf(8, 64, 128, 32)

    private val TOKEN_SPLIT_REGEX = Regex("[^A-Za-z0-9]+")
    private val ZERO_BASED_HANDLE_REGEX = Regex("(?:^|[\\W_])(?:sim|slot|sub)?[_-]?0(?:$|[\\W_])", RegexOption.IGNORE_CASE)
    private val ONE_BASED_SLOT2_REGEX = Regex("(?:^|[\\W_])(?:sim|slot|sub)[_-]?2(?:$|[\\W_])", RegexOption.IGNORE_CASE)
    private val ONE_BASED_SLOT1_REGEX = Regex("(?:^|[\\W_])(?:sim|slot|sub)[_-]?1(?:$|[\\W_])", RegexOption.IGNORE_CASE)
    private val ZERO_BASED_SLOT1_REGEX = Regex("(?:^|[\\W_])(?:sim|slot|sub)[_-]?1(?:$|[\\W_])", RegexOption.IGNORE_CASE)
    private val ZERO_BASED_SLOT0_REGEX = Regex("(?:^|[\\W_])(?:sim|slot|sub)[_-]?0(?:$|[\\W_])", RegexOption.IGNORE_CASE)

    fun prefKeyForSlot(simSlot: Int): String =
        if (simSlot == 2) PREF_SIM2_RINGTONE_URI else PREF_SIM1_RINGTONE_URI

    fun titlePrefKeyForSlot(simSlot: Int): String =
        if (simSlot == 2) PREF_SIM2_RINGTONE_TITLE else PREF_SIM1_RINGTONE_TITLE

    @SuppressLint("MissingPermission")
    fun resolveIncomingCallSimInfo(context: Context, call: Call?): IncomingCallSimInfo {
        if (call == null) return IncomingCallSimInfo(slot = null, subscriptionId = null)

        val details = try { call.details } catch (_: Throwable) { null }
        val extras = try { details?.extras } catch (_: Throwable) { null }
        val intentExtras = try { details?.intentExtras } catch (_: Throwable) { null }

        val accountHandle: PhoneAccountHandle? = try {
            details?.accountHandle
                ?: extras?.let { BundleCompat.getParcelable(it, TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, PhoneAccountHandle::class.java) }
                ?: intentExtras?.let { BundleCompat.getParcelable(it, TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, PhoneAccountHandle::class.java) }
        } catch (_: Throwable) {
            details?.accountHandle
        }

        val simAccounts = try {
            MultiSimManager.getActiveSimAccounts(context)
        } catch (_: Throwable) {
            emptyList()
        }

        val tm = try { context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager } catch (_: Throwable) { null }
        val sm = try { context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager } catch (_: Throwable) { null }
        val telecom = try { context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager } catch (_: Throwable) { null }

        var resolvedSubId: Int? = null

        if (accountHandle != null) {
            // 1. Official TelephonyManager.getSubscriptionId(handle) on Android 11+ (API 30+)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && tm != null) {
                val subId = try {
                    tm.getSubscriptionId(accountHandle)
                } catch (_: Throwable) {
                    SubscriptionManager.INVALID_SUBSCRIPTION_ID
                }
                if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && subId > 0) {
                    resolvedSubId = subId
                    simAccounts.find { it.subscriptionId == subId }?.let {
                        return IncomingCallSimInfo(slot = it.slotIndex + 1, subscriptionId = subId)
                    }
                    val activeSubSlot = try {
                        sm?.getActiveSubscriptionInfo(subId)?.simSlotIndex
                    } catch (_: Throwable) {
                        null
                    }
                    if (activeSubSlot != null && activeSubSlot in 0..1) {
                        return IncomingCallSimInfo(slot = activeSubSlot + 1, subscriptionId = subId)
                    }
                }
            }

            // 2. Direct PhoneAccountHandle match against active SIM accounts
            simAccounts.find {
                it.accountHandle == accountHandle ||
                    (it.accountHandle?.id == accountHandle.id && it.accountHandle?.componentName == accountHandle.componentName)
            }?.let {
                return IncomingCallSimInfo(
                    slot = it.slotIndex + 1,
                    subscriptionId = resolvedSubId ?: it.subscriptionId.takeIf { id -> id > 0 }
                )
            }

            // 3. PhoneAccount label / shortDescription match
            val phoneAccount = try { telecom?.getPhoneAccount(accountHandle) } catch (_: Throwable) { null }
            val accountLabel = phoneAccount?.label?.toString()?.trim().orEmpty()
            val accountDesc = phoneAccount?.shortDescription?.toString()?.trim().orEmpty()
            if (accountLabel.isNotBlank() || accountDesc.isNotBlank()) {
                val labelMatches = simAccounts.filter { sim ->
                    (accountLabel.isNotBlank() &&
                        (sim.displayName.equals(accountLabel, ignoreCase = true) ||
                            sim.carrierName.equals(accountLabel, ignoreCase = true))) ||
                        (accountDesc.isNotBlank() &&
                            (sim.displayName.equals(accountDesc, ignoreCase = true) ||
                                sim.carrierName.equals(accountDesc, ignoreCase = true)))
                }
                if (labelMatches.size == 1) {
                    val matched = labelMatches.first()
                    return IncomingCallSimInfo(
                        slot = matched.slotIndex + 1,
                        subscriptionId = resolvedSubId ?: matched.subscriptionId.takeIf { id -> id > 0 }
                    )
                }
            }

            // 4. Deterministic handle ID / token / OEM slot pattern match
            val allHandles = try { telecom?.callCapablePhoneAccounts ?: emptyList() } catch (_: Throwable) { emptyList() }
            resolveSlotFromHandleId(accountHandle.id, simAccounts, allHandles)?.let { slot ->
                val matchedSub = simAccounts.find { it.slotIndex + 1 == slot }?.subscriptionId?.takeIf { it > 0 }
                return IncomingCallSimInfo(slot = slot, subscriptionId = resolvedSubId ?: matchedSub)
            }
        }

        // 5. Fallback: inspect Call.Details extras for subscription/slot metadata
        for (bundle in listOfNotNull(extras, intentExtras)) {
            for (subKey in listOf("android.telephony.extra.SUBSCRIPTION_INDEX", "subscription_id", "sub_id")) {
                val subVal = readIntOrStringInt(bundle, subKey)
                if (subVal != null && subVal > 0) {
                    resolvedSubId = resolvedSubId ?: subVal
                    simAccounts.find { it.subscriptionId == subVal }?.let {
                        return IncomingCallSimInfo(slot = it.slotIndex + 1, subscriptionId = subVal)
                    }
                    val slotIdx = try { sm?.getActiveSubscriptionInfo(subVal)?.simSlotIndex } catch (_: Throwable) { null }
                    if (slotIdx != null && slotIdx in 0..1) {
                        return IncomingCallSimInfo(slot = slotIdx + 1, subscriptionId = subVal)
                    }
                }
            }
            for (slotKey in listOf("sim_slot", "slot_id", "phone_id")) {
                val rawSlot = readIntOrStringInt(bundle, slotKey)
                if (rawSlot != null && rawSlot in 0..1) {
                    val slot = rawSlot + 1
                    val matchedSub = simAccounts.find { it.slotIndex + 1 == slot }?.subscriptionId?.takeIf { it > 0 }
                    return IncomingCallSimInfo(slot = slot, subscriptionId = resolvedSubId ?: matchedSub)
                }
            }
        }

        return IncomingCallSimInfo(slot = null, subscriptionId = resolvedSubId)
    }

    private fun readIntOrStringInt(bundle: android.os.Bundle, key: String): Int? {
        return try {
            if (!bundle.containsKey(key)) return null
            @Suppress("DEPRECATION")
            when (val value = bundle.get(key)) {
                is Int -> value
                is Long -> value.toInt()
                is String -> value.trim().toIntOrNull()
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
    }

    @VisibleForTesting
    internal fun resolveSlotFromHandleId(
        handleId: String,
        simAccounts: List<SimAccountInfo>,
        allHandles: List<PhoneAccountHandle> = emptyList()
    ): Int? {
        val rawId = handleId.trim()
        if (rawId.isEmpty()) return null

        val subIdToSlotMap = simAccounts
            .filter { it.subscriptionId > 0 }
            .associate { it.subscriptionId.toString() to (it.slotIndex + 1) }

        subIdToSlotMap[rawId]?.let { return it }

        val tokens = TOKEN_SPLIT_REGEX.split(rawId).filter { it.isNotBlank() }
        for (token in tokens) {
            subIdToSlotMap[token]?.let { return it }
        }

        // Long ICCID/unique-id substring match
        val longKeyMatch = subIdToSlotMap.entries
            .filter { it.key.length >= 6 }
            .sortedByDescending { it.key.length }
            .firstOrNull { (key, _) -> rawId.contains(key, ignoreCase = true) }
        if (longKeyMatch != null) return longKeyMatch.value

        val usesZeroBased = allHandles.any {
            val id = it.id.trim()
            id == "0" || id.endsWith("_0") || ZERO_BASED_HANDLE_REGEX.containsMatchIn(id)
        } || rawId == "0" || rawId.endsWith("_0") || ZERO_BASED_SLOT0_REGEX.containsMatchIn(rawId)

        if (usesZeroBased) {
            if (rawId == "1" || rawId.endsWith("_1") || ZERO_BASED_SLOT1_REGEX.containsMatchIn(rawId)) return 2
            if (rawId == "0" || rawId.endsWith("_0") || ZERO_BASED_SLOT0_REGEX.containsMatchIn(rawId)) return 1
        } else {
            if (ONE_BASED_SLOT2_REGEX.containsMatchIn(rawId) || rawId.endsWith("_2") || rawId == "2") return 2
            if (ONE_BASED_SLOT1_REGEX.containsMatchIn(rawId) || rawId.endsWith("_1") || rawId == "1") return 1
        }

        return null
    }

    fun resolveRingtoneForIncomingCall(context: Context, call: Call?): ResolvedRingtone {
        val simInfo = resolveIncomingCallSimInfo(context, call)
        val effectiveSlot = simInfo.slot ?: 1
        return resolveRingtoneForSlot(context, effectiveSlot, simInfo.subscriptionId)
    }

    fun resolveRingtoneForSlot(
        context: Context,
        simSlot: Int,
        subscriptionId: Int? = null
    ): ResolvedRingtone {
        val prefs = DirectBootPrefs.getPrefs(context, "dialer_prefs")
        val saved = prefs.getString(prefKeyForSlot(simSlot), "")?.trim().orEmpty()
        val primaryFallback = resolvePrimarySystemRingtoneUri(context)

        if (saved == RINGTONE_SILENT_SENTINEL) {
            return ResolvedRingtone.Silent
        }

        if (saved.startsWith(RINGTONE_LOCAL_FILE_PREFIX)) {
            val fileName = saved.removePrefix(RINGTONE_LOCAL_FILE_PREFIX).trim()
            if (fileName.isNotEmpty() && !fileName.contains('/') && !fileName.contains("..")) {
                val targetFile = File(getRingtoneStorageDir(context), fileName)
                if (targetFile.exists() && targetFile.isFile && targetFile.length() > 0L) {
                    val slotFallback = resolveSystemRingtoneUriForSlot(context, simSlot, subscriptionId) ?: primaryFallback
                    return ResolvedRingtone.LocalFileTarget(
                        filePath = targetFile.absolutePath,
                        fallbackUri = slotFallback
                    )
                }
            }
        } else if (saved.isNotBlank()) {
            val parsed = parseValidRingtoneUri(saved)
            if (parsed != null) {
                val slotFallback = resolveSystemRingtoneUriForSlot(context, simSlot, subscriptionId) ?: primaryFallback
                return ResolvedRingtone.UriTarget(uri = parsed, fallbackUri = slotFallback)
            }
        }

        val systemUri = resolveSystemRingtoneUriForSlot(context, simSlot, subscriptionId) ?: primaryFallback
        return if (systemUri != null) {
            ResolvedRingtone.UriTarget(uri = systemUri, fallbackUri = primaryFallback)
        } else {
            ResolvedRingtone.Silent
        }
    }

    fun resolvePrimarySystemRingtoneUri(context: Context): Uri? {
        return try {
            RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        } catch (_: Throwable) {
            try {
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            } catch (_: Throwable) {
                null
            }
        }
    }

    fun resolveSystemRingtoneUriForSlot(
        context: Context,
        simSlot: Int,
        subscriptionId: Int? = null
    ): Uri? {
        return resolveSystemRingtoneUriForSlot(
            context = context,
            simSlot = simSlot,
            subscriptionId = subscriptionId,
            manufacturer = Build.MANUFACTURER.orEmpty(),
            brand = Build.BRAND.orEmpty(),
            systemSettingReader = { key ->
                try {
                    Settings.System.getString(context.contentResolver, key)
                } catch (_: Throwable) {
                    null
                }
            },
            ringtoneManagerUriReader = { type ->
                try {
                    RingtoneManager.getActualDefaultRingtoneUri(context, type)
                } catch (_: Throwable) {
                    null
                }
            }
        )
    }

    @VisibleForTesting
    internal fun resolveSystemRingtoneUriForSlot(
        context: Context,
        simSlot: Int,
        subscriptionId: Int?,
        manufacturer: String,
        brand: String,
        systemSettingReader: (String) -> String?,
        ringtoneManagerUriReader: (Int) -> Uri?
    ): Uri? {
        val mfg = "${manufacturer.lowercase(Locale.ROOT)} ${brand.lowercase(Locale.ROOT)}"

        if (simSlot == 2) {
            val sim2Keys = buildOrderedSim2SettingKeys(mfg, subscriptionId)
            for (key in sim2Keys) {
                val parsed = parseValidRingtoneUri(systemSettingReader(key))
                if (parsed != null) return parsed
            }

            val oemTypes = when {
                mfg.contains("samsung") -> OEM_SIM2_TYPE_SAMSUNG
                mfg.contains("oneplus") || mfg.contains("oppo") || mfg.contains("realme") -> OEM_SIM2_TYPE_OPLUS
                else -> OEM_SIM2_TYPE_GENERIC
            }
            for (oemType in oemTypes) {
                val uri = ringtoneManagerUriReader(oemType)
                if (uri != null && uri.toString().isNotBlank() && !uri.toString().equals("null", ignoreCase = true)) {
                    return uri
                }
            }
        } else {
            val primary = ringtoneManagerUriReader(RingtoneManager.TYPE_RINGTONE)
            if (primary != null && primary.toString().isNotBlank()) return primary

            val sim1Keys = buildList {
                if (mfg.contains("xiaomi") || mfg.contains("redmi") || mfg.contains("poco")) {
                    add("ringtone_sound_slot_1")
                }
                add("ringtone_sim1")
                add("ringtone_1")
                add("ringtone_sound_slot_1")
                if (subscriptionId != null && subscriptionId > 0) {
                    add("ringtone_sub_$subscriptionId")
                    add("ringtone_$subscriptionId")
                }
                add(Settings.System.RINGTONE)
            }
            for (key in sim1Keys) {
                val parsed = parseValidRingtoneUri(systemSettingReader(key))
                if (parsed != null) return parsed
            }
        }

        return ringtoneManagerUriReader(RingtoneManager.TYPE_RINGTONE) ?: try {
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        } catch (_: Throwable) {
            null
        }
    }

    private fun buildOrderedSim2SettingKeys(mfgLower: String, subscriptionId: Int?): List<String> {
        val ordered = LinkedHashSet<String>()
        when {
            mfgLower.contains("oneplus") || mfgLower.contains("oppo") || mfgLower.contains("realme") -> {
                ordered.addAll(listOf(
                    "ringtone_sim2",
                    "oplus_customize_ringtone_sim2",
                    "oppo_ringtone_2",
                    "ringtone_2",
                    "ringtone2",
                    "ringtone_slot_2",
                    "ringtone_slot2",
                    "ringtone_sound_slot_2"
                ))
            }
            mfgLower.contains("samsung") -> {
                ordered.addAll(listOf(
                    "ringtone_2",
                    "ringtone2",
                    "ringtone_sim2",
                    "ringtone_slot_2",
                    "ringtone_slot2",
                    "ringtone_sound_slot_2"
                ))
            }
            mfgLower.contains("xiaomi") || mfgLower.contains("redmi") || mfgLower.contains("poco") -> {
                ordered.addAll(listOf(
                    "ringtone_sound_slot_2",
                    "ringtone_2",
                    "ringtone_sim2",
                    "ringtone2",
                    "ringtone_slot_2",
                    "ringtone_slot2"
                ))
            }
            mfgLower.contains("vivo") || mfgLower.contains("iqoo") -> {
                ordered.addAll(listOf(
                    "ringtone_sim2",
                    "ringtone_2",
                    "ringtone2",
                    "ringtone_slot_2",
                    "ringtone_slot2",
                    "ringtone_sound_slot_2"
                ))
            }
            mfgLower.contains("huawei") || mfgLower.contains("honor") -> {
                ordered.addAll(listOf(
                    "ringtone2",
                    "ringtone_2",
                    "ringtone_sim2",
                    "ringtone_slot_2",
                    "ringtone_slot2",
                    "ringtone_sound_slot_2"
                ))
            }
            else -> {
                ordered.addAll(listOf(
                    "ringtone_2",
                    "ringtone_sim2",
                    "ringtone_sound_slot_2",
                    "ringtone2",
                    "ringtone_slot_2",
                    "ringtone_slot2"
                ))
            }
        }
        if (subscriptionId != null && subscriptionId > 0) {
            ordered.add("ringtone_sub_$subscriptionId")
            ordered.add("ringtone_$subscriptionId")
        }
        return ordered.toList()
    }

    internal fun parseValidRingtoneUri(raw: String?): Uri? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return null
        val parsed = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
        val scheme = parsed.scheme?.lowercase(Locale.ROOT).orEmpty()
        if (scheme != "content" && scheme != "file" && scheme != "android.resource") return null
        return parsed
    }

    fun getRingtoneStorageDir(context: Context): File {
        val deCtx = DirectBootPrefs.getDeviceProtectedContext(context)
        return File(deCtx.filesDir, RINGTONE_DIR_NAME).apply {
            if (!exists()) mkdirs()
        }
    }

    fun importCustomRingtoneAudio(
        context: Context,
        simSlot: Int,
        sourceUri: Uri
    ): ImportedRingtoneResult? {
        return try {
            val resolver = context.contentResolver
            var displayName = ""
            var reportedSize = -1L

            resolver.query(sourceUri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx != -1) {
                        displayName = cursor.getString(nameIdx)?.trim().orEmpty()
                    }
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx != -1 && !cursor.isNull(sizeIdx)) {
                        reportedSize = cursor.getLong(sizeIdx)
                    }
                }
            }

            if (reportedSize > MAX_CUSTOM_RINGTONE_BYTES) {
                return null
            }

            val dir = getRingtoneStorageDir(context)
            val prefix = "sim_${simSlot}_custom_"
            val destFile = File(dir, "$prefix${System.currentTimeMillis()}.audio")

            val input = resolver.openInputStream(sourceUri) ?: return null
            var totalRead = 0L
            var exceededCap = false
            input.use { stream ->
                FileOutputStream(destFile).use { out ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val read = stream.read(buffer)
                        if (read == -1) break
                        totalRead += read
                        if (totalRead > MAX_CUSTOM_RINGTONE_BYTES) {
                            exceededCap = true
                            break
                        }
                        out.write(buffer, 0, read)
                    }
                    out.flush()
                }
            }

            if (exceededCap || totalRead == 0L) {
                runCatching { destFile.delete() }
                return null
            }

            // Delete older custom ringtone files for this slot after the new one succeeds
            dir.listFiles()?.forEach { existing ->
                if (existing.name.startsWith(prefix) && existing.name != destFile.name) {
                    runCatching { existing.delete() }
                }
            }

            val cleanTitle = displayName
                .ifBlank { sourceUri.lastPathSegment?.substringAfterLast('/').orEmpty() }
                .ifBlank { context.getString(R.string.ringtone_custom_audio) }

            ImportedRingtoneResult(
                prefValue = "$RINGTONE_LOCAL_FILE_PREFIX${destFile.name}",
                title = cleanTitle
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun deleteCustomRingtoneFileForSlot(context: Context, simSlot: Int) {
        try {
            val dir = getRingtoneStorageDir(context)
            val prefix = "sim_${simSlot}_custom_"
            dir.listFiles()?.forEach { file ->
                if (file.name.startsWith(prefix)) {
                    runCatching { file.delete() }
                }
            }
        } catch (_: Throwable) {}
    }

    private fun isValidRingtoneTitle(context: Context, title: String): Boolean {
        if (title.isBlank()) return false
        val localizedUnknown = context.getString(R.string.unknown)
        return !title.equals("Unknown", ignoreCase = true) &&
            !title.equals("Unknown ringtone", ignoreCase = true) &&
            !title.equals(localizedUnknown, ignoreCase = true)
    }

    fun resolveUriTitle(context: Context, uri: Uri): String {
        val uriKey = uri.toString()
        uriTitleCache.get(uriKey)?.let { return it }

        val queryParamTitle = try {
            uri.getQueryParameter("title")?.trim().orEmpty()
        } catch (_: Throwable) {
            ""
        }
        if (isValidRingtoneTitle(context, queryParamTitle)) {
            uriTitleCache.put(uriKey, queryParamTitle)
            return queryParamTitle
        }

        val resolved = resolveMediaTitleDirectly(context, uri).ifBlank {
            try {
                val r = RingtoneManager.getRingtone(context, uri)
                val title = r?.getTitle(context)?.trim().orEmpty()
                if (isValidRingtoneTitle(context, title)) title else ""
            } catch (_: Throwable) {
                ""
            }
        }

        if (resolved.isNotBlank()) {
            uriTitleCache.put(uriKey, resolved)
        }
        return resolved
    }

    private fun resolveMediaTitleDirectly(context: Context, uri: Uri): String {
        if (!uri.scheme.equals("content", ignoreCase = true)) return ""
        val authority = uri.authority.orEmpty()
        if (authority != MediaStore.AUTHORITY) return ""
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.TITLE, MediaStore.MediaColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use ""
                val titleVal = cursor.getString(0)?.trim().orEmpty()
                if (isValidRingtoneTitle(context, titleVal)) {
                    titleVal
                } else {
                    val displayVal = cursor.getString(1)?.trim().orEmpty().substringBeforeLast('.')
                    if (isValidRingtoneTitle(context, displayVal)) displayVal else ""
                }
            }.orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    fun getFastDisplayTitleForSlot(
        context: Context,
        configuredValue: String,
        cachedTitle: String
    ): String {
        val trimmed = configuredValue.trim()
        if (trimmed == RINGTONE_SILENT_SENTINEL) {
            return context.getString(R.string.ringtone_silent)
        }
        if (trimmed.startsWith(RINGTONE_LOCAL_FILE_PREFIX)) {
            return cachedTitle.ifBlank { context.getString(R.string.ringtone_custom_audio) }
        }
        if (trimmed.isNotBlank()) {
            if (cachedTitle.isNotBlank()) return cachedTitle
            val cachedUriTitle = uriTitleCache.get(trimmed).orEmpty()
            return cachedUriTitle.ifBlank { context.getString(R.string.ringtone_custom_selected) }
        }
        return context.getString(R.string.ringtone_system_default)
    }

    fun getDisplayTitleForSlot(
        context: Context,
        simSlot: Int,
        configuredValue: String,
        cachedTitle: String,
        subscriptionId: Int? = null
    ): String {
        val trimmed = configuredValue.trim()
        if (trimmed == RINGTONE_SILENT_SENTINEL) {
            return context.getString(R.string.ringtone_silent)
        }
        if (trimmed.startsWith(RINGTONE_LOCAL_FILE_PREFIX)) {
            return cachedTitle.ifBlank { context.getString(R.string.ringtone_custom_audio) }
        }
        if (trimmed.isNotBlank()) {
            val parsed = parseValidRingtoneUri(trimmed)
            val resolved = if (cachedTitle.isNotBlank()) cachedTitle else parsed?.let { resolveUriTitle(context, it) }.orEmpty()
            return resolved.ifBlank { context.getString(R.string.ringtone_custom_selected) }
        }

        val systemUri = resolveSystemRingtoneUriForSlot(context, simSlot, subscriptionId)
        val sysTitle = systemUri?.let { resolveUriTitle(context, it) }.orEmpty()
        return if (sysTitle.isNotBlank()) {
            context.getString(R.string.ringtone_system_default_with_name, sysTitle)
        } else {
            context.getString(R.string.ringtone_system_default)
        }
    }

    fun loadAvailableSystemRingtones(context: Context): List<Pair<String, Uri>> {
        val entries = mutableListOf<Pair<Uri, String>>()
        try {
            val rm = RingtoneManager(context).apply {
                setType(RingtoneManager.TYPE_RINGTONE)
            }
            rm.cursor?.use { cursor ->
                val seen = HashSet<String>()
                for (pos in 0 until cursor.count) {
                    val uri = try { rm.getRingtoneUri(pos) } catch (_: Throwable) { null } ?: continue
                    val uriKey = uri.toString()
                    if (!seen.add(uriKey)) continue

                    val rawTitle = try {
                        if (cursor.position != pos && !cursor.moveToPosition(pos)) {
                            ""
                        } else {
                            cursor.getString(RingtoneManager.TITLE_COLUMN_INDEX)?.trim().orEmpty()
                        }
                    } catch (_: Throwable) {
                        ""
                    }
                    val preResolved = if (isValidRingtoneTitle(context, rawTitle)) {
                        rawTitle
                    } else {
                        uriTitleCache.get(uriKey).orEmpty()
                    }
                    entries.add(uri to preResolved)
                }
            }
        } catch (_: Throwable) {}

        if (entries.isEmpty()) return emptyList()

        val missingUris = entries.mapNotNull { (uri, title) -> if (title.isBlank()) uri else null }
        val batchResolved = if (missingUris.isNotEmpty()) {
            batchResolveMediaTitles(context, missingUris)
        } else {
            emptyMap()
        }

        val fallbackTitle = context.getString(R.string.ringtone_custom_selected)
        return entries.map { (uri, cursorTitle) ->
            val uriKey = uri.toString()
            val resolved = cursorTitle.ifBlank {
                batchResolved[uriKey].orEmpty()
            }.ifBlank {
                if (uri.isHierarchical) {
                    try {
                        uri.getQueryParameter("title")?.trim().orEmpty().takeIf { isValidRingtoneTitle(context, it) }.orEmpty()
                    } catch (_: Throwable) {
                        ""
                    }
                } else {
                    ""
                }
            }.ifBlank {
                uri.lastPathSegment?.takeIf { seg -> seg.any { it.isLetter() } && isValidRingtoneTitle(context, seg) }.orEmpty()
            }
            if (resolved.isNotBlank()) {
                uriTitleCache.put(uriKey, resolved)
                resolved to uri
            } else {
                fallbackTitle to uri
            }
        }
    }

    private fun batchResolveMediaTitles(context: Context, uris: List<Uri>): Map<String, String> {
        val resolved = HashMap<String, String>(uris.size)
        val groupedByBase = LinkedHashMap<String, MutableList<Pair<Long, String>>>()

        for (uri in uris) {
            if (!uri.scheme.equals("content", ignoreCase = true)) continue
            val id = try { ContentUris.parseId(uri) } catch (_: Throwable) { -1L }
            if (id <= 0L) continue
            val uriStr = uri.toString()
            val baseStr = uriStr.substringBefore('?').substringBeforeLast('/', "")
            if (baseStr.isBlank()) continue
            groupedByBase.getOrPut(baseStr) { mutableListOf() }.add(id to uriStr)
        }

        val projection = arrayOf(
            BaseColumns._ID,
            MediaStore.MediaColumns.TITLE,
            MediaStore.MediaColumns.DISPLAY_NAME
        )

        for ((baseStr, items) in groupedByBase) {
            val baseUri = runCatching { Uri.parse(baseStr) }.getOrNull() ?: continue
            val idToOriginalUris = items.groupBy({ it.first }, { it.second })
            items.map { it.first }.distinct().chunked(MEDIA_BATCH_CHUNK_SIZE).forEach { idChunk ->
                val placeholders = idChunk.joinToString(",") { "?" }
                val args = idChunk.map { it.toString() }.toTypedArray()
                try {
                    context.contentResolver.query(
                        baseUri,
                        projection,
                        "${BaseColumns._ID} IN ($placeholders)",
                        args,
                        null
                    )?.use { cursor ->
                        val idIdx = cursor.getColumnIndex(BaseColumns._ID)
                        val titleIdx = cursor.getColumnIndex(MediaStore.MediaColumns.TITLE)
                        val displayIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                        while (cursor.moveToNext()) {
                            if (idIdx == -1) continue
                            val rowId = cursor.getLong(idIdx)
                            val titleVal = if (titleIdx != -1) cursor.getString(titleIdx)?.trim().orEmpty() else ""
                            val displayVal = if (displayIdx != -1) {
                                cursor.getString(displayIdx)?.trim().orEmpty().substringBeforeLast('.')
                            } else {
                                ""
                            }
                            val best = when {
                                isValidRingtoneTitle(context, titleVal) -> titleVal
                                isValidRingtoneTitle(context, displayVal) -> displayVal
                                else -> ""
                            }
                            if (best.isNotBlank()) {
                                idToOriginalUris[rowId]?.forEach { origUri ->
                                    resolved[origUri] = best
                                }
                            }
                        }
                    }
                } catch (_: Throwable) {}
            }
        }
        return resolved
    }
}
