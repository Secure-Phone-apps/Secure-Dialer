/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer

import android.Manifest
import android.app.Application
import android.app.LocaleManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.LocaleList
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.PhoneAccountHandle
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.data.AppDatabase
import io.github.securephoneapps.securedialer.model.CallRecord
import io.github.securephoneapps.securedialer.model.CallType
import io.github.securephoneapps.securedialer.model.ContactAccount
import io.github.securephoneapps.securedialer.model.PrivateContact
import io.github.securephoneapps.securedialer.ui.components.CallGroup
import io.github.securephoneapps.securedialer.ui.components.InCallHeader
import io.github.securephoneapps.securedialer.ui.components.RecentCallRow
import io.github.securephoneapps.securedialer.ui.theme.MyApplicationTheme
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerContactsCoordinator
import io.github.securephoneapps.securedialer.ui.viewmodel.DialerViewModel
import io.github.securephoneapps.securedialer.util.LocaleHelper
import io.github.securephoneapps.securedialer.util.MultiSimManager
import io.github.securephoneapps.securedialer.util.SimAccountInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w320dp-h640dp-port-hdpi", sdk = [34])
class P1P2AuditHardeningTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var savedDefaultLocale: Locale

    @Before
    fun setUp() {
        savedDefaultLocale = Locale.getDefault()
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("secure_dialer_locale", Context.MODE_PRIVATE).edit().clear().commit()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                app.getSystemService(LocaleManager::class.java)?.applicationLocales =
                    LocaleList.getEmptyLocaleList()
            } catch (_: Throwable) {}
        }
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.WRITE_CONTACTS,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.WRITE_CALL_LOG,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_PHONE_STATE
        )
    }

    @After
    fun tearDown() {
        Locale.setDefault(savedDefaultLocale)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                app.getSystemService(LocaleManager::class.java)?.applicationLocales =
                    LocaleList.getEmptyLocaleList()
            } catch (_: Throwable) {}
        }
        DialerRepository.resetForTesting()
        AppDatabase.resetForTesting()
    }

    // -------------------------------------------------------------------------
    // 1. Room Migration SQL Coverage (v1 -> v11, v8 -> v11, idempotency)
    // -------------------------------------------------------------------------

    private fun createLegacySqliteDatabase(
        dbName: String,
        startVersion: Int,
        seedBlock: (SupportSQLiteDatabase) -> Unit
    ) {
        val dbFile = app.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val callback = object : SupportSQLiteOpenHelper.Callback(startVersion) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `contacts` (
                        `id` INTEGER NOT NULL,
                        `number` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `label` TEXT NOT NULL,
                        `favorite` INTEGER NOT NULL,
                        `avatarText` TEXT NOT NULL,
                        `avatarBgValue` INTEGER NOT NULL,
                        `avatarTextColorValue` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `call_history` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `number` TEXT NOT NULL,
                        `label` TEXT NOT NULL,
                        `timestamp` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `avatarText` TEXT NOT NULL,
                        `avatarBgValue` INTEGER NOT NULL,
                        `avatarTextColorValue` INTEGER NOT NULL,
                        `duration` INTEGER NOT NULL,
                        `hasVoicemail` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE TABLE IF NOT EXISTS `blocked_numbers` (`number` TEXT NOT NULL, PRIMARY KEY(`number`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `speed_dial` (`key` INTEGER NOT NULL, `number` TEXT NOT NULL, `name` TEXT NOT NULL, PRIMARY KEY(`key`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `quick_responses` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `message` TEXT NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `app_settings` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`key`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `call_notes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `number` TEXT NOT NULL, `note` TEXT NOT NULL, `lastUpdated` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `call_recordings` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `number` TEXT NOT NULL, `name` TEXT NOT NULL, `timestamp` TEXT NOT NULL, `duration` INTEGER NOT NULL, `filePath` TEXT NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `spam_numbers` (`number` TEXT NOT NULL, PRIMARY KEY(`number`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `call_reminders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `number` TEXT NOT NULL, `name` TEXT NOT NULL, `reminderTime` INTEGER NOT NULL, `isCompleted` INTEGER NOT NULL)")
                seedBlock(db)
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val config = SupportSQLiteOpenHelper.Configuration.builder(app)
            .name(dbName)
            .callback(callback)
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        helper.writableDatabase.close()
        helper.close()
    }

    @Test
    fun roomMigration_fromLegacyV8ToV12_preservesUserDataAndPassesSchemaValidation() = runBlocking {
        val dbName = "test_migration_v8_to_v12.db"
        try {
            createLegacySqliteDatabase(dbName, startVersion = 8) { db ->
                db.execSQL(
                    "INSERT INTO `contacts` VALUES (42, '+15551234', 'Alice Legacy', 'Mobile', 1, 'AL', 0, 0)"
                )
                db.execSQL(
                    "INSERT INTO `call_history` (`id`, `name`, `number`, `label`, `timestamp`, `type`, `avatarText`, `avatarBgValue`, `avatarTextColorValue`, `duration`, `hasVoicemail`) VALUES (7, 'Alice Legacy', '+15551234', 'Mobile', 'Yesterday', 'INCOMING', 'AL', 0, 0, 95, 0)"
                )
                db.execSQL("INSERT INTO `blocked_numbers` VALUES ('+15559999')")
                db.execSQL("INSERT INTO `spam_numbers` VALUES ('+15558888')")
                db.execSQL("INSERT INTO `call_recordings` (`id`, `number`, `name`, `timestamp`, `duration`, `filePath`) VALUES (3, '+15551234', 'Alice Legacy', 'Yesterday', 30, '/tmp/rec.m4a')")
                db.execSQL("INSERT INTO `call_reminders` (`id`, `number`, `name`, `reminderTime`, `isCompleted`) VALUES (5, '+15551234', 'Alice Legacy', 1700000000000, 0)")
            }

            val migratedDb = Room.databaseBuilder(app, AppDatabase::class.java, dbName)
                .addMigrations(*AppDatabase.ALL_MIGRATIONS)
                .allowMainThreadQueries()
                .build()
            try {
                val dao = migratedDb.dialerDao()
                val contacts = dao.getAllContactsList()
                assertEquals(1, contacts.size)
                assertEquals("Alice Legacy", contacts.first().name)

                val logs = dao.getAllCallLogsList()
                assertEquals(1, logs.size)
                assertEquals("+15551234", logs.first().number)
                assertEquals(1, logs.first().simSlot)
                assertEquals(1, logs.first().numberPresentation)
                assertEquals(0, logs.first().blockReason)
                assertEquals("", logs.first().callScreeningAppName)

                val spam = dao.getAllSpamNumbersList()
                assertEquals("Spam", spam.first().label)

                val vaultId = dao.insertPrivateContact(
                    PrivateContact(
                        number = "+15550001",
                        name = "Vault Contact",
                        label = "Work",
                        avatarText = "VC",
                        avatarBgValue = 0L,
                        avatarTextColorValue = 0L
                    )
                )
                assertTrue(vaultId > 0L)
            } finally {
                migratedDb.close()
            }
        } finally {
            app.getDatabasePath(dbName).delete()
        }
    }

    @Test
    fun roomMigration_fromV1ToV12_andIdempotentColumnReentry_succeeds() = runBlocking {
        val dbName = "test_migration_v1_to_v12.db"
        try {
            createLegacySqliteDatabase(dbName, startVersion = 1) { db ->
                db.execSQL("INSERT INTO `speed_dial` VALUES (2, '+15552222', 'Bob Speed')")
                db.execSQL("INSERT INTO `app_settings` VALUES ('theme_mode', 'dark')")
            }

            val migratedDb = Room.databaseBuilder(app, AppDatabase::class.java, dbName)
                .addMigrations(*AppDatabase.ALL_MIGRATIONS)
                .allowMainThreadQueries()
                .build()
            try {
                val dao = migratedDb.dialerDao()
                assertEquals(1, dao.getSpeedDialList().size)
                assertEquals("dark", dao.getSetting("theme_mode"))

                // Re-running MIGRATION_10_11 on already-migrated schema must be a safe no-op
                val rawDb = migratedDb.openHelper.writableDatabase
                AppDatabase.MIGRATION_10_11.migrate(rawDb)
            } finally {
                migratedDb.close()
            }
        } finally {
            app.getDatabasePath(dbName).delete()
        }
    }

    // -------------------------------------------------------------------------
    // 2. Call-Log & Contacts Observer Throttling
    // -------------------------------------------------------------------------

    @Test
    fun observerUriRouting_separatesCallLogFromContacts() {
        assertEquals(listOf(CHANNEL_CALL_LOG), routeChangedUriToChannels(CallLog.Calls.CONTENT_URI))
        assertEquals(listOf(CHANNEL_CONTACTS), routeChangedUriToChannels(ContactsContract.Contacts.CONTENT_URI))
        assertEquals(listOf(CHANNEL_CONTACTS, CHANNEL_CALL_LOG), routeChangedUriToChannels(null))
    }

    @Test
    fun observerThrottleController_coalescesBurstsAndEnforcesMaxWaitAndCooldown() {
        var virtualNowMs = 1_000L
        data class ScheduledItem(val id: Int, val runAtMs: Long, val action: Runnable, var cancelled: Boolean = false)
        val queue = mutableListOf<ScheduledItem>()
        var nextId = 1

        val scheduler = object : ObserverThrottleScheduler {
            override fun postDelayed(delayMs: Long, action: Runnable): Any {
                val item = ScheduledItem(nextId++, virtualNowMs + delayMs, action)
                queue.add(item)
                return item
            }

            override fun cancel(token: Any) {
                (token as? ScheduledItem)?.cancelled = true
            }
        }

        fun advanceTo(targetMs: Long) {
            while (true) {
                val next = queue.filter { !it.cancelled && it.runAtMs <= targetMs }
                    .minByOrNull { it.runAtMs } ?: break
                queue.remove(next)
                virtualNowMs = maxOf(virtualNowMs, next.runAtMs)
                next.action.run()
            }
            virtualNowMs = maxOf(virtualNowMs, targetMs)
        }

        val controller = ObserverThrottleController(
            scheduler = scheduler,
            nowMsProvider = { virtualNowMs },
            debounceMs = 450L,
            maxWaitMs = 2_000L,
            minIntervalMs = 1_000L
        )

        var callLogFlushes = 0
        var contactsFlushes = 0
        controller.registerChannel(CHANNEL_CALL_LOG) { callLogFlushes++ }
        controller.registerChannel(CHANNEL_CONTACTS) { contactsFlushes++ }

        // Continuous 200ms burst over 2200ms -> anti-starvation maxWaitMs triggers at +2000ms
        repeat(11) { step ->
            controller.onSignal(CHANNEL_CALL_LOG)
            advanceTo(1_000L + (step + 1) * 200L)
        }
        assertEquals(1, callLogFlushes)
        assertEquals(0, contactsFlushes)

        // Advance past final debounce + minIntervalMs cooldown
        advanceTo(5_000L)
        val flushesBeforeBurst = callLogFlushes

        // Rapid 50ms micro-burst settles into 1 flush after debounce
        repeat(10) { i ->
            controller.onSignal(CHANNEL_CALL_LOG)
            advanceTo(5_000L + i * 50L)
        }
        advanceTo(6_000L)
        assertEquals(flushesBeforeBurst + 1, callLogFlushes)

        // Cooldown prevents immediate double-flush within minIntervalMs (1000ms)
        val afterFirstFlush = virtualNowMs
        controller.onSignal(CHANNEL_CALL_LOG)
        advanceTo(afterFirstFlush + 500L)
        assertEquals(flushesBeforeBurst + 1, callLogFlushes)
        advanceTo(afterFirstFlush + 1_100L)
        assertEquals(flushesBeforeBurst + 2, callLogFlushes)

        // cancelAll suppresses pending scheduled callbacks
        controller.onSignal(CHANNEL_CONTACTS)
        controller.cancelAll()
        advanceTo(afterFirstFlush + 5_000L)
        assertEquals(0, contactsFlushes)
    }

    @Test
    fun dialerContactsCoordinator_stopObservingResetsRegistrationGuard() {
        val repo = DialerRepository.getInstance(app)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        try {
            val coordinator = DialerContactsCoordinator(
                repository = repo,
                scope = scope,
                availableAccounts = mutableListOf<ContactAccount>(),
                defaultAccountName = { "" },
                defaultAccountType = { "" }
            )
            coordinator.startDataSyncAndObservation()
            coordinator.stopObserving()
            coordinator.startDataSyncAndObservation()
            coordinator.stopObserving()
        } finally {
            scope.cancel()
        }
    }

    // -------------------------------------------------------------------------
    // 3. Dual-SIM Default Handling
    // -------------------------------------------------------------------------

    private fun fakeHandle(id: String): PhoneAccountHandle {
        return PhoneAccountHandle(
            ComponentName("com.android.phone", "com.android.services.telephony.TelephonyConnectionService"),
            id
        )
    }

    @Test
    fun dualSim_systemDefaultResolutionAndSingleActiveSlotFallback() {
        val h1 = fakeHandle("sub_101")
        val h2 = fakeHandle("sub_202")
        val sim1 = SimAccountInfo(0, 101, "Personal", "CarrierA", "111", h1)
        val sim2 = SimAccountInfo(1, 202, "Work", "CarrierB", "222", h2)
        val dualSims = listOf(sim1, sim2)

        // userSelectedHandle takes precedence over defaultVoiceSubId
        val chosen = MultiSimManager.resolveSystemDefaultVoiceSim(
            userSelectedHandle = h2,
            defaultVoiceSubId = 101,
            simAccounts = dualSims
        )
        assertEquals(sim2, chosen)

        // Falls back to defaultVoiceSubId when Telecom userSelectedHandle is null
        val fallbackBySub = MultiSimManager.resolveSystemDefaultVoiceSim(
            userSelectedHandle = null,
            defaultVoiceSubId = 202,
            simAccounts = dualSims
        )
        assertEquals(sim2, fallbackBySub)

        // "System Default" & "Ask" route to OS default SIM 2 when dual-SIM
        val (sysDefAcc, sysDefSlot) = MultiSimManager.resolvePreferredSimTarget("System Default", dualSims, chosen)
        assertEquals(h2, sysDefAcc?.accountHandle)
        assertEquals(2, sysDefSlot)

        val (askAcc, askSlot) = MultiSimManager.resolvePreferredSimTarget("Ask", dualSims, chosen)
        assertEquals(h2, askAcc?.accountHandle)
        assertEquals(2, askSlot)

        // Single active SIM in slot 0 when preference is "SIM 2" falls back to sole active SIM 1
        val onlySlot0 = listOf(sim1)
        val (f1, s1) = MultiSimManager.resolvePreferredSimTarget("SIM 2", onlySlot0, null)
        assertNotNull(f1)
        assertEquals(h1, f1?.accountHandle)
        assertEquals(1, s1)

        // Single active SIM in slot 1 when preference is "SIM 1" falls back to sole active SIM 2
        val onlySlot1 = listOf(sim2)
        val (f2, s2) = MultiSimManager.resolvePreferredSimTarget("SIM 1", onlySlot1, null)
        assertNotNull(f2)
        assertEquals(h2, f2?.accountHandle)
        assertEquals(2, s2)

        // "Ask" on single-SIM device picks sole active SIM directly
        val (askSingle, askSingleSlot) = MultiSimManager.resolvePreferredSimTarget("Ask", onlySlot1, null)
        assertEquals(h2, askSingle?.accountHandle)
        assertEquals(2, askSingleSlot)
    }

    // -------------------------------------------------------------------------
    // 4. Multi-API Localization Parity, Service Locale Binding & RTL Isolation
    // -------------------------------------------------------------------------

    @Test
    @Config(sdk = [28])
    fun localeHelper_api28_appliesArabicRtlAndRevertsToSystemDefault() {
        LocaleHelper.setPersistedLanguageTag(app, "ar")
        assertEquals("ar", LocaleHelper.getPersistedLanguageTag(app))

        val arCtx = LocaleHelper.applyLocale(app)
        assertEquals("ar", arCtx.resources.configuration.locales[0].language)
        assertEquals(View.LAYOUT_DIRECTION_RTL, arCtx.resources.configuration.layoutDirection)
        assertTrue(LocaleHelper.isRtlLocale(arCtx.resources.configuration.locales[0]))
        assertEquals("\u2066+1 555-0199\u2069", LocaleHelper.formatLtrIsolate("+1 555-0199", forceIsolate = true))
        // Idempotent LTR isolate wrapping
        assertEquals(
            "\u2066+1 555-0199\u2069",
            LocaleHelper.formatLtrIsolate("\u2066+1 555-0199\u2069", forceIsolate = true)
        )

        // Revert to System Default
        LocaleHelper.setPersistedLanguageTag(app, "")
        assertEquals("", LocaleHelper.getPersistedLanguageTag(app))
        val revertedCtx = LocaleHelper.applyLocale(app)
        assertNotEquals("ar", revertedCtx.resources.configuration.locales[0].language)
    }

    @Test
    @Config(sdk = [34])
    fun localeHelper_api34_syncsLocaleManagerAndBindsMyInCallServiceLocale() {
        LocaleHelper.setPersistedLanguageTag(app, "de-DE")
        assertEquals("de", LocaleHelper.getPersistedLanguageTag(app))

        val lm = app.getSystemService(LocaleManager::class.java)
        assertFalse(lm.applicationLocales.isEmpty)
        assertEquals("de", lm.applicationLocales[0].language)

        val controller = Robolectric.buildService(MyInCallService::class.java).create()
        val service = controller.get()
        try {
            assertEquals("de", service.resources.configuration.locales[0].language)
        } finally {
            controller.destroy()
        }

        // Clearing back to System Default clears LocaleManager.applicationLocales too
        LocaleHelper.setPersistedLanguageTag(app, "")
        assertTrue(lm.applicationLocales.isEmpty)
        assertEquals("", LocaleHelper.getPersistedLanguageTag(app))
    }

    private fun loadStringMap(relativePath: String): Map<String, String> {
        val file = File(relativePath)
        assertTrue("Expected file at $relativePath", file.exists())
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val map = LinkedHashMap<String, String>(nodes.length)
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as Element
            map[el.getAttribute("name")] = el.textContent ?: ""
        }
        return map
    }

    @Test
    fun translationAuditFixes_arePresentLocalizedAndSpecifierSafe() {
        val de = loadStringMap("src/main/res/values-de/strings.xml")
        val es = loadStringMap("src/main/res/values-es/strings.xml")
        val fr = loadStringMap("src/main/res/values-fr/strings.xml")
        val pl = loadStringMap("src/main/res/values-pl/strings.xml")
        val pt = loadStringMap("src/main/res/values-pt/strings.xml")

        assertEquals("%1\$s\\nFehlercode: %2\$s", de["ussd_failed_message"])
        LocaleHelper.setPersistedLanguageTag(app, "de")
        val deCtx = LocaleHelper.applyLocale(app)
        assertEquals(
            "Verbindungsfehler\nFehlercode: 42",
            deCtx.getString(R.string.ussd_failed_message, "Verbindungsfehler", "42")
        )
        assertEquals("Geschäftlich", de["whatsapp_business_label"])
        assertEquals("Webseite: ", de["website_colon_prefix"])
        assertEquals("Empresa", es["whatsapp_business_label"])
        val frDoc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/values-fr/strings.xml"))
        val frPlurals = frDoc.getElementsByTagName("plurals")
        var frTimerOne = ""
        var frTimerOther = ""
        for (i in 0 until frPlurals.length) {
            val el = frPlurals.item(i) as Element
            if (el.getAttribute("name") == "timer_seconds_format") {
                val items = el.getElementsByTagName("item")
                for (j in 0 until items.length) {
                    val itemEl = items.item(j) as Element
                    when (itemEl.getAttribute("quantity")) {
                        "one" -> frTimerOne = itemEl.textContent ?: ""
                        "other" -> frTimerOther = itemEl.textContent ?: ""
                    }
                }
            }
        }
        assertEquals("%1\$d s", frTimerOne)
        assertEquals("%1\$d s", frTimerOther)
        assertEquals("Professionnel", fr["whatsapp_business_label"])
        assertEquals("Firma", pl["whatsapp_business_label"])
        assertEquals("Comercial", pt["whatsapp_business_label"])
    }

    // -------------------------------------------------------------------------
    // 5. RTL & Compact 320dp @ 1.5x Overflow Verification for RecentCallRow & InCallHeader
    // -------------------------------------------------------------------------

    private fun collectTextOverflows(): List<String> {
        val overflows = mutableListOf<String>()
        val nodes = composeRule.onAllNodes(
            SemanticsMatcher("HasTextLayoutResult") { node ->
                SemanticsActions.GetTextLayoutResult in node.config
            },
            useUnmergedTree = true
        ).fetchSemanticsNodes(atLeastOneRootRequired = false)

        val rootRight = try {
            composeRule.onRoot().fetchSemanticsNode().boundsInRoot.right
        } catch (_: Throwable) {
            Float.MAX_VALUE
        }

        for (node in nodes) {
            val label = if (SemanticsProperties.Text in node.config) {
                node.config[SemanticsProperties.Text].joinToString(" ") { it.text }
            } else {
                ""
            }.ifBlank { continue }

            val results = mutableListOf<TextLayoutResult>()
            val ok = node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results) == true
            if (ok) {
                for (layout in results) {
                    val hasEllipsis = (0 until layout.lineCount).any { layout.isLineEllipsized(it) }
                    if (hasEllipsis || layout.multiParagraph.didExceedMaxLines) {
                        overflows.add("OVERFLOW '$label' (ellipsis=$hasEllipsis, maxLinesExceeded=${layout.multiParagraph.didExceedMaxLines})")
                    }
                }
            }
            var parent: SemanticsNode? = node
            var scrollable = false
            while (parent != null) {
                if (SemanticsProperties.HorizontalScrollAxisRange in parent.config) {
                    scrollable = true
                    break
                }
                parent = parent.parent
            }
            val bounds = node.boundsInRoot
            if (!scrollable && bounds.width > 0f && (bounds.left < -2f || bounds.right > rootRight + 2f)) {
                overflows.add("CLIP '$label' (left=${bounds.left}, right=${bounds.right}, rootRight=$rootRight)")
            }
        }
        return overflows
    }

    @Test
    @Config(qualifiers = "ar-w320dp-h640dp-port-hdpi", sdk = [34])
    fun arabicRtl_compact320_font150_recentCallRowAndInCallHeader_zeroOverflow() {
        Locale.setDefault(Locale.forLanguageTag("ar"))
        val viewModel = DialerViewModel(app)
        val record = CallRecord(
            id = 10,
            name = "Unknown",
            number = "+1 555-0148-2910",
            label = "Mobile",
            timestamp = "منذ ٥ دقائق",
            type = CallType.BLOCKED,
            avatarText = "؟",
            avatarBgValue = 0L,
            avatarTextColorValue = 0L,
            duration = 42L,
            hasVoicemail = false,
            simSlot = 2,
            numberPresentation = CallLog.Calls.PRESENTATION_ALLOWED,
            isVerified = true,
            callScreeningAppName = "SecureDialer"
        )

        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = 1.5f),
                LocalLayoutDirection provides LayoutDirection.Rtl
            ) {
                MyApplicationTheme(darkTheme = false) {
                    Box(modifier = Modifier.requiredWidth(320.dp)) {
                        RecentCallRow(
                            group = CallGroup(primary = record, calls = listOf(record)),
                            onCallClick = {},
                            onDeleteRecord = {},
                            getHistory = { emptyList() },
                            viewModel = viewModel,
                            onHistoryClick = {},
                            physicalSimCount = 2
                        )
                    }
                }
            }
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()
        val overflows = collectTextOverflows()
        assertTrue(
            "Arabic RTL RecentCallRow overflowed at 320dp @ 1.5x:\n${overflows.joinToString("\n")}",
            overflows.isEmpty()
        )
    }

    @Test
    @Config(qualifiers = "de-w320dp-h640dp-port-hdpi", sdk = [34])
    fun germanCompact320_font150_inCallHeaderHeldCard_zeroOverflow() {
        Locale.setDefault(Locale.forLanguageTag("de"))
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = 1.5f)
            ) {
                MyApplicationTheme(darkTheme = false) {
                    Box(modifier = Modifier.requiredWidth(320.dp)) {
                        InCallHeader(
                            isOnHold = false,
                            callState = Call.STATE_ACTIVE,
                            participants = emptyList(),
                            preferredSim = "System Default",
                            contactName = "Dr. Maximilian",
                            contactNumber = "+49 30 901820-441",
                            formattedTime = "03:18",
                            heldCall = null,
                            contacts = emptyList(),
                            onMerge = {},
                            simulatedHeldName = "Anna-Lena",
                            simulatedHeldNumber = "+49 170 5550192"
                        )
                    }
                }
            }
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()
        val overflows = collectTextOverflows()
        assertTrue(
            "German InCallHeader overflowed at 320dp @ 1.5x:\n${overflows.joinToString("\n")}",
            overflows.isEmpty()
        )
    }
}
