/*
 * Copyright (C) 2026 Secure-Phone-apps
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package io.github.securephoneapps.securedialer

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import androidx.annotation.VisibleForTesting
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.data.FastCacheCrypto
import io.github.securephoneapps.securedialer.model.AppSetting
import io.github.securephoneapps.securedialer.model.Contact
import io.github.securephoneapps.securedialer.model.LabeledAddress
import io.github.securephoneapps.securedialer.model.LabeledEmail
import io.github.securephoneapps.securedialer.model.LabeledNumber
import io.github.securephoneapps.securedialer.util.DebugLog
import io.github.securephoneapps.securedialer.util.PhoneFormatHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

object ContactCache {
    private const val CACHE_FILE_NAME = "contacts_fast_cache.json"
    private const val MAX_PERSISTED_CONTACTS = 300
    private val BINARY_MAGIC = byteArrayOf('C'.code.toByte(), 'C'.code.toByte(), 'B'.code.toByte(), '1'.code.toByte())
    private const val BINARY_VERSION = 1
    private const val MAX_STRING_BYTES = 65_536
    private const val MAX_CHILD_LIST_COUNT = 256

    private val diskLock = Any()
    private val diskExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ContactCache-IO").apply { isDaemon = true }
    }
    private val pendingSaveFuture = AtomicReference<Future<*>?>(null)
    private val initialized = AtomicBoolean(false)

    @Volatile
    private var isDiskLoaded = false

    private data class IndexSnapshot(
        val fullNumMap: Map<String, Contact>,
        val suffixMaps: Map<Int, Map<String, Contact>>,
        val cnapMap: Map<String, String>,
        val cnapSuffixMaps: Map<Int, Map<String, String>>,
        val contactsList: List<Contact> = emptyList(),
        val favoritesList: List<Contact> = emptyList()
    )

    @Volatile
    private var snapshot = IndexSnapshot(
        fullNumMap = emptyMap(),
        suffixMaps = (7..10).associateWith { emptyMap() },
        cnapMap = emptyMap(),
        cnapSuffixMaps = (7..10).associateWith { emptyMap() },
        contactsList = emptyList(),
        favoritesList = emptyList()
    )

    fun init(context: Context) {
        if (initialized.compareAndSet(false, true)) {
            awaitPendingDiskWrites()
            val loaded = loadFromDisk(context.applicationContext ?: context)
            if (loaded.isNotEmpty()) {
                indexContactsInternal(loaded, emptyList(), updateLists = true)
                isDiskLoaded = true
            }
        }
    }

    fun isWarmedUp(): Boolean = isDiskLoaded || snapshot.contactsList.isNotEmpty()

    fun getSnapshotContacts(): List<Contact> = snapshot.contactsList

    fun getSnapshotFavorites(): List<Contact> = snapshot.favoritesList

    @Synchronized
    fun updateContacts(contacts: List<Contact>, context: Context? = null, settings: List<AppSetting> = emptyList()) {
        indexContactsInternal(contacts, settings, updateLists = true)
        isDiskLoaded = true
        if (context != null && contacts.isNotEmpty()) {
            val toSave = if (contacts.size > MAX_PERSISTED_CONTACTS) contacts.take(MAX_PERSISTED_CONTACTS) else contacts
            scheduleSaveToDisk(context, toSave)
        }
    }

    private fun scheduleSaveToDisk(context: Context, contacts: List<Contact>) {
        val appContext = context.applicationContext ?: context
        synchronized(diskLock) {
            val future = diskExecutor.submit {
                saveToDisk(appContext, contacts)
            }
            pendingSaveFuture.set(future)
        }
    }

    private fun awaitPendingDiskWrites() {
        val future = synchronized(diskLock) { pendingSaveFuture.getAndSet(null) }
        try {
            future?.get()
        } catch (_: Throwable) {
        }
    }

    @Synchronized
    fun init(contacts: List<Contact>, settings: List<AppSetting>) {
        updateContacts(contacts, null, settings)
    }

    private fun indexContactsInternal(contacts: List<Contact>, settings: List<AppSetting>, updateLists: Boolean) {
        val newFull = HashMap<String, Contact>()
        val newSuffixes = mutableMapOf<Int, MutableMap<String, Contact>>()
        for (i in 7..10) newSuffixes[i] = HashMap()

        for (contact in contacts) {
            for (labeledNum in contact.getAllNumbers()) {
                val clean = labeledNum.number.filter { it.isDigit() }
                if (clean.isEmpty()) continue
                newFull[clean] = contact
                val len = clean.length
                for (i in 7..10) {
                    if (len >= i) {
                        newSuffixes[i]?.put(clean.takeLast(i), contact)
                    }
                }
            }
        }

        val newCnap = HashMap(snapshot.cnapMap)
        val newCnapSuffixes = (7..10).associateWith { len ->
            HashMap(snapshot.cnapSuffixMaps[len].orEmpty())
        }.toMutableMap()
        val prefix = "cnap_"

        for (setting in settings) {
            if (setting.key.startsWith(prefix)) {
                val cleanKey = setting.key.substring(prefix.length).filter { it.isDigit() }
                if (cleanKey.isNotEmpty()) {
                    val name = setting.value
                    if (name.isNotBlank() && !PhoneFormatHelper.isSameCallerNumberText(name, cleanKey)) {
                        newCnap[cleanKey] = name
                        val len = cleanKey.length
                        for (i in 7..10) {
                            if (len >= i) {
                                newCnapSuffixes[i]?.put(cleanKey.takeLast(i), name)
                            }
                        }
                    }
                }
            }
        }

        val updatedContacts = if (updateLists) contacts else snapshot.contactsList
        val updatedFavorites = if (updateLists) contacts.filter { it.favorite } else snapshot.favoritesList

        snapshot = IndexSnapshot(
            fullNumMap = newFull,
            suffixMaps = newSuffixes,
            cnapMap = newCnap,
            cnapSuffixMaps = newCnapSuffixes,
            contactsList = updatedContacts,
            favoritesList = updatedFavorites
        )
    }

    private fun getCacheFile(context: Context): File {
        val dir = try {
            context.createDeviceProtectedStorageContext().filesDir
        } catch (_: Throwable) {
            context.filesDir
        }
        return File(dir, CACHE_FILE_NAME)
    }

    private fun loadFromDisk(context: Context): List<Contact> {
        val file = getCacheFile(context)
        if (!file.exists() || file.length() == 0L) return emptyList()

        var plainBytes: ByteArray? = null
        return try {
            val rawBytes = file.readBytes()
            if (!FastCacheCrypto.isEncryptedEnvelope(rawBytes)) {
                // Purge legacy plaintext cache file immediately; Room/sync will repopulate encrypted
                runCatching { file.delete() }
                return emptyList()
            }
            val decrypted = FastCacheCrypto.decrypt(context, rawBytes) ?: return emptyList()
            plainBytes = decrypted
            if (hasBinaryHeader(decrypted)) {
                decodeContactsBinary(decrypted)
            } else {
                // Backward-compatible one-time read for legacy encrypted JSON cache
                val jsonStr = String(decrypted, Charsets.UTF_8)
                val jsonArray = JSONArray(jsonStr)
                val list = ArrayList<Contact>(jsonArray.length())
                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.optJSONObject(i) ?: continue
                    list.add(jsonToContact(obj))
                }
                list
            }
        } catch (e: Throwable) {
            DebugLog.w("ContactCache", "Failed reading contacts fast disk cache", e)
            emptyList()
        } finally {
            plainBytes?.fill(0)
        }
    }

    private fun saveToDisk(context: Context, contacts: List<Contact>) {
        var tempFile: File? = null
        try {
            val targetFile = getCacheFile(context)
            val parent = targetFile.parentFile
            if (parent != null && !parent.exists()) {
                parent.mkdirs()
            }
            val plainBytes = encodeContactsBinary(contacts)
            val encrypted = try {
                FastCacheCrypto.encrypt(context, plainBytes)
            } finally {
                plainBytes.fill(0)
            }
            if (encrypted == null) return

            val staging = File(parent, "$CACHE_FILE_NAME.tmp")
            tempFile = staging
            staging.writeBytes(encrypted)
            if (!staging.renameTo(targetFile)) {
                targetFile.delete()
                if (!staging.renameTo(targetFile)) {
                    runCatching { staging.delete() }
                }
            }
        } catch (e: Throwable) {
            tempFile?.let { runCatching { it.delete() } }
            DebugLog.w("ContactCache", "Failed writing contacts fast disk cache", e)
        }
    }

    private fun hasBinaryHeader(bytes: ByteArray): Boolean {
        if (bytes.size < BINARY_MAGIC.size) return false
        for (i in BINARY_MAGIC.indices) {
            if (bytes[i] != BINARY_MAGIC[i]) return false
        }
        return true
    }

    private fun writeString(dos: DataOutputStream, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        dos.writeInt(bytes.size)
        if (bytes.isNotEmpty()) {
            dos.write(bytes)
        }
    }

    private fun readString(dis: DataInputStream): String {
        val len = dis.readInt()
        if (len < 0 || len > MAX_STRING_BYTES) {
            throw IllegalStateException("Invalid cached string length: $len")
        }
        if (len == 0) return ""
        val buf = ByteArray(len)
        dis.readFully(buf)
        return String(buf, Charsets.UTF_8)
    }

    private fun encodeContactsBinary(contacts: List<Contact>): ByteArray {
        val baos = ByteArrayOutputStream(contacts.size * 192 + 16)
        DataOutputStream(baos).use { dos ->
            dos.write(BINARY_MAGIC)
            dos.writeInt(BINARY_VERSION)
            dos.writeInt(contacts.size)
            for (c in contacts) {
                dos.writeLong(c.id)
                dos.writeLong(c.rawContactId)
                dos.writeLong(c.contactId)
                writeString(dos, c.number)
                writeString(dos, c.name)
                writeString(dos, c.label)
                dos.writeBoolean(c.favorite)
                writeString(dos, c.avatarText)
                dos.writeLong(c.avatarBgValue)
                dos.writeLong(c.avatarTextColorValue)
                writeString(dos, c.t9Mapping)
                writeString(dos, c.email)
                writeString(dos, c.photoUri)
                writeString(dos, c.accountName)
                writeString(dos, c.accountType)
                writeString(dos, c.note)
                writeString(dos, c.normalizedNumber)
                writeString(dos, c.numberSuffix7)
                writeString(dos, c.sortKeyFirst)
                writeString(dos, c.sortKeyLast)
                dos.writeInt(c.numbers.size)
                for (n in c.numbers) {
                    writeString(dos, n.number)
                    writeString(dos, n.label)
                    dos.writeBoolean(n.isPrimary)
                }
                dos.writeInt(c.emails.size)
                for (e in c.emails) {
                    writeString(dos, e.email)
                    writeString(dos, e.label)
                }
                dos.writeInt(c.addresses.size)
                for (a in c.addresses) {
                    writeString(dos, a.address)
                    writeString(dos, a.label)
                }
            }
            dos.flush()
        }
        return baos.toByteArray()
    }

    private fun decodeContactsBinary(bytes: ByteArray): List<Contact> {
        DataInputStream(ByteArrayInputStream(bytes)).use { dis ->
            val magic = ByteArray(BINARY_MAGIC.size)
            dis.readFully(magic)
            if (!magic.contentEquals(BINARY_MAGIC)) return emptyList()
            val version = dis.readInt()
            if (version != BINARY_VERSION) return emptyList()
            val count = dis.readInt()
            if (count < 0 || count > MAX_PERSISTED_CONTACTS * 2) return emptyList()
            val list = ArrayList<Contact>(count)
            for (i in 0 until count) {
                val id = dis.readLong()
                val rawContactId = dis.readLong()
                val contactId = dis.readLong()
                val number = readString(dis)
                val name = readString(dis)
                val label = readString(dis)
                val favorite = dis.readBoolean()
                val avatarText = readString(dis)
                val avatarBgValue = dis.readLong()
                val avatarTextColorValue = dis.readLong()
                val t9Mapping = readString(dis)
                val email = readString(dis)
                val photoUri = readString(dis)
                val accountName = readString(dis)
                val accountType = readString(dis)
                val note = readString(dis)
                val normalizedNumber = readString(dis)
                val numberSuffix7 = readString(dis)
                val sortKeyFirst = readString(dis)
                val sortKeyLast = readString(dis)
                val numCount = dis.readInt()
                if (numCount < 0 || numCount > MAX_CHILD_LIST_COUNT) {
                    throw IllegalStateException("Invalid cached numbers count: $numCount")
                }
                val numbers = ArrayList<LabeledNumber>(numCount)
                for (j in 0 until numCount) {
                    numbers.add(
                        LabeledNumber(
                            number = readString(dis),
                            label = readString(dis),
                            isPrimary = dis.readBoolean()
                        )
                    )
                }
                val emailCount = dis.readInt()
                if (emailCount < 0 || emailCount > MAX_CHILD_LIST_COUNT) {
                    throw IllegalStateException("Invalid cached emails count: $emailCount")
                }
                val emails = ArrayList<LabeledEmail>(emailCount)
                for (j in 0 until emailCount) {
                    emails.add(
                        LabeledEmail(
                            email = readString(dis),
                            label = readString(dis)
                        )
                    )
                }
                val addrCount = dis.readInt()
                if (addrCount < 0 || addrCount > MAX_CHILD_LIST_COUNT) {
                    throw IllegalStateException("Invalid cached addresses count: $addrCount")
                }
                val addresses = ArrayList<LabeledAddress>(addrCount)
                for (j in 0 until addrCount) {
                    addresses.add(
                        LabeledAddress(
                            address = readString(dis),
                            label = readString(dis)
                        )
                    )
                }
                list.add(
                    Contact(
                        id = id,
                        rawContactId = rawContactId,
                        contactId = contactId,
                        number = number,
                        name = name,
                        label = label,
                        favorite = favorite,
                        avatarText = avatarText,
                        avatarBgValue = avatarBgValue,
                        avatarTextColorValue = avatarTextColorValue,
                        t9Mapping = t9Mapping,
                        email = email,
                        photoUri = photoUri,
                        accountName = accountName,
                        accountType = accountType,
                        numbers = numbers,
                        emails = emails,
                        addresses = addresses,
                        note = note,
                        normalizedNumber = normalizedNumber,
                        numberSuffix7 = numberSuffix7,
                        sortKeyFirst = sortKeyFirst,
                        sortKeyLast = sortKeyLast
                    )
                )
            }
            return list
        }
    }

    private fun jsonToContact(json: JSONObject): Contact {
        val numsList = mutableListOf<LabeledNumber>()
        val numsArr = json.optJSONArray("numbers")
        if (numsArr != null) {
            for (i in 0 until numsArr.length()) {
                val o = numsArr.optJSONObject(i) ?: continue
                numsList.add(
                    LabeledNumber(
                        number = o.optString("number", ""),
                        label = o.optString("label", "Mobile"),
                        isPrimary = o.optBoolean("isPrimary", false)
                    )
                )
            }
        }
        val emailsList = mutableListOf<LabeledEmail>()
        val emailsArr = json.optJSONArray("emails")
        if (emailsArr != null) {
            for (i in 0 until emailsArr.length()) {
                val o = emailsArr.optJSONObject(i) ?: continue
                emailsList.add(
                    LabeledEmail(
                        email = o.optString("email", ""),
                        label = o.optString("label", "Home")
                    )
                )
            }
        }
        val addressesList = mutableListOf<LabeledAddress>()
        val addsArr = json.optJSONArray("addresses")
        if (addsArr != null) {
            for (i in 0 until addsArr.length()) {
                val o = addsArr.optJSONObject(i) ?: continue
                addressesList.add(
                    LabeledAddress(
                        address = o.optString("address", ""),
                        label = o.optString("label", "Home")
                    )
                )
            }
        }
        return Contact(
            id = json.optLong("id", 0L),
            rawContactId = json.optLong("rawContactId", 0L),
            contactId = json.optLong("contactId", 0L),
            number = json.optString("number", ""),
            name = json.optString("name", ""),
            label = json.optString("label", "Mobile"),
            favorite = json.optBoolean("favorite", false),
            avatarText = json.optString("avatarText", ""),
            avatarBgValue = json.optLong("avatarBgValue", 0L),
            avatarTextColorValue = json.optLong("avatarTextColorValue", 0L),
            t9Mapping = json.optString("t9Mapping", ""),
            email = json.optString("email", ""),
            photoUri = json.optString("photoUri", ""),
            accountName = json.optString("accountName", ""),
            accountType = json.optString("accountType", ""),
            numbers = numsList,
            emails = emailsList,
            addresses = addressesList,
            note = json.optString("note", "")
        )
    }

    @VisibleForTesting
    fun awaitDiskPersistenceForTesting() {
        awaitPendingDiskWrites()
    }

    @VisibleForTesting
    fun resetForTesting() {
        awaitPendingDiskWrites()
        snapshot = IndexSnapshot(
            fullNumMap = emptyMap(),
            suffixMaps = (7..10).associateWith { emptyMap() },
            cnapMap = emptyMap(),
            cnapSuffixMaps = (7..10).associateWith { emptyMap() },
            contactsList = emptyList(),
            favoritesList = emptyList()
        )
        isDiskLoaded = false
        initialized.set(false)
    }

    @Synchronized
    fun initCnapFromSettings(settings: List<AppSetting>) {
        val current = snapshot
        val newCnap = HashMap(current.cnapMap)
        val newCnapSuffixes = (7..10).associateWith { len ->
            HashMap(current.cnapSuffixMaps[len].orEmpty())
        }
        val prefix = "cnap_"

        for (setting in settings) {
            if (setting.key.startsWith(prefix)) {
                val cleanKey = setting.key.substring(prefix.length).filter { it.isDigit() }
                if (cleanKey.isNotEmpty()) {
                    val name = setting.value
                    if (name.isNotBlank() && !PhoneFormatHelper.isSameCallerNumberText(name, cleanKey)) {
                        newCnap[cleanKey] = name
                        val len = cleanKey.length
                        for (i in 7..10) {
                            if (len >= i) {
                                newCnapSuffixes[i]?.put(cleanKey.takeLast(i), name)
                            }
                        }
                    }
                }
            }
        }

        snapshot = current.copy(cnapMap = newCnap, cnapSuffixMaps = newCnapSuffixes)
    }

    @Synchronized
    fun putCnapName(number: String, cnapName: String) {
        val clean = number.filter { it.isDigit() }
        if (clean.isEmpty() || cnapName.isBlank() || PhoneFormatHelper.isSameCallerNumberText(cnapName, number)) return

        val current = snapshot
        val newCnap = HashMap(current.cnapMap).apply { put(clean, cnapName) }
        val newCnapSuffixes = (7..10).associateWith { len ->
            HashMap(current.cnapSuffixMaps[len].orEmpty())
        }
        val len = clean.length
        for (i in 7..10) {
            if (len >= i) {
                newCnapSuffixes[i]?.put(clean.takeLast(i), cnapName)
            }
        }

        snapshot = current.copy(cnapMap = newCnap, cnapSuffixMaps = newCnapSuffixes)
    }

    fun getContact(number: String): Contact? {
        val clean = number.filter { it.isDigit() }
        if (clean.isEmpty()) return null
        val current = snapshot

        current.fullNumMap[clean]?.let { return it }
        val len = clean.length
        for (i in 10 downTo 7) {
            if (len >= i) {
                current.suffixMaps[i]?.get(clean.takeLast(i))?.let { return it }
            }
        }
        return null
    }

    fun getCnapName(number: String): String? {
        val clean = number.filter { it.isDigit() }
        if (clean.isEmpty()) return null
        val current = snapshot

        current.cnapMap[clean]?.takeUnless { PhoneFormatHelper.isSameCallerNumberText(it, number) }?.let { return it }
        val len = clean.length
        for (i in 10 downTo 7) {
            if (len >= i) {
                current.cnapSuffixMaps[i]?.get(clean.takeLast(i))
                    ?.takeUnless { PhoneFormatHelper.isSameCallerNumberText(it, number) }
                    ?.let { return it }
            }
        }
        return null
    }
}

fun getContactNameFromNumber(context: Context, number: String): String? {
    if (number.isBlank()) return null

    ContactCache.getContact(number)?.name?.let { return it }

    return try {
        val safeContext = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try { context.createAttributionContext("default") } catch (_: Exception) { context }
        } else {
            context
        }
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        safeContext.contentResolver.query(
            uri,
            arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    } catch (_: Exception) {
        null
    }
}

suspend fun getContactNameFromNumberAsync(context: Context, number: String): String? {
    if (number.isBlank()) return null
    ContactCache.getContact(number)?.name?.let { return it }
    return withContext(Dispatchers.IO) {
        getContactNameFromNumber(context, number)
    }
}

suspend fun getSavedCnapName(context: Context, number: String): String? {
    if (number.isBlank()) return null
    ContactCache.getCnapName(number)?.let { return it }

    return withContext(Dispatchers.IO) {
        try {
            val clean = number.filter { it.isDigit() }
            val db = AppDatabase.getDatabase(context)
            val direct = db.dialerDao().getSetting("cnap_$clean")
            if (!direct.isNullOrBlank()) {
                ContactCache.putCnapName(clean, direct)
                return@withContext direct
            }
            val settings = db.dialerDao().getAllSettingsList()
            ContactCache.initCnapFromSettings(settings)
            ContactCache.getCnapName(number)
        } catch (_: Exception) {
            null
        }
    }
}

fun getSavedCnapNameSync(
    @Suppress("UNUSED_PARAMETER") context: Context,
    number: String
): String? = getSavedCnapNameSync(number)

fun getSavedCnapNameSync(number: String): String? {
    if (number.isBlank()) return null
    return ContactCache.getCnapName(number)
}

enum class ContactNameFormat(val key: String) {
    FIRST_NAME_FIRST("FIRST_NAME_FIRST"),
    LAST_NAME_FIRST("LAST_NAME_FIRST")
}

private val WHITESPACE_SPLIT_REGEX = Regex("\\s+")
private val formattedNameCache: MutableMap<String, String> = java.util.Collections.synchronizedMap(
    object : java.util.LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 2048
    }
)

fun formatContactName(rawName: String, format: ContactNameFormat): String {
    val trimmed = rawName.trim()
    if (trimmed.isEmpty()) return ""

    val cacheKey = "${format.ordinal}|$trimmed"
    formattedNameCache[cacheKey]?.let { return it }

    val formatted = if (trimmed.contains(",")) {
        val parts = trimmed.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size >= 2) {
            val lastName = parts[0]
            val firstName = parts.drop(1).joinToString(" ")
            when (format) {
                ContactNameFormat.FIRST_NAME_FIRST -> "$firstName $lastName"
                ContactNameFormat.LAST_NAME_FIRST -> "$lastName, $firstName"
            }
        } else {
            trimmed
        }
    } else {
        val parts = trimmed.split(WHITESPACE_SPLIT_REGEX).filter { it.isNotEmpty() }
        if (parts.size <= 1) {
            trimmed
        } else {
            val firstName = parts.dropLast(1).joinToString(" ")
            val lastName = parts.last()
            when (format) {
                ContactNameFormat.FIRST_NAME_FIRST -> "$firstName $lastName"
                ContactNameFormat.LAST_NAME_FIRST -> "$lastName, $firstName"
            }
        }
    }

    formattedNameCache[cacheKey] = formatted
    return formatted
}

fun getContactSortKey(rawName: String, format: ContactNameFormat): String {
    val trimmed = rawName.trim()
    if (trimmed.isEmpty()) return ""
    return formatContactName(trimmed, format).uppercase(java.util.Locale.ROOT)
}