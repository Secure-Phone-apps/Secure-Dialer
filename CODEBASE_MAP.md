# Codebase Architecture Map

> Fast-lookup architectural map for AI agents and engineers. Summarizes all source files, key configurations, and test suites in a compact format.

## Key Configuration & Build Files

- `AGENTS.md`: AI agent operating directives and strict repository preservation/navigation rules.
  - *Key Symbols:* Codebase Map Navigation Rule, Asset & Screenshot Preservation Rule

- `CODEBASE_MAP.md`: Compact architectural index and lookup map of all main source files, configs, and tests.
  - *Key Symbols:* Source map index, test suites appendix

- `build.gradle.kts`: Root Gradle build script defining repository management, global plugins, and project-wide clean lifecycle tasks.
  - *Key Symbols:* `plugins`, `clean` task

- `settings.gradle.kts`: Root Gradle settings declaring plugin repositories, dependency resolution rules, and project module inclusion.
  - *Key Symbols:* `pluginManagement`, `dependencyResolutionManagement`, `rootProject.name`, `include(":app")`

- `gradle.properties`: Gradle build daemon settings configuring JVM memory allocations, AndroidX migration flags, and R8 optimization options.
  - *Key Symbols:* `org.gradle.jvmargs`, `android.useAndroidX`, `android.nonTransitiveRClass`

- `gradle/libs.versions.toml`: Central Version Catalog declaring library dependencies, AndroidX plugins (`coreSplashscreen = "1.2.0"`, `profileinstaller = "1.4.1"`), and compiler versions (with `material-icons-extended` removed in favor of local `ui/icons/` registries).
  - *Key Symbols:* `[versions]`, `[libraries]`, `[plugins]`, `[bundles]`, `androidx-core-splashscreen`, `androidx-profileinstaller`, `androidx-compose-material-icons-core`

- `app/build.gradle.kts`: Application module build configuration defining SDK versions, real-device `ndk.abiFilters` (`arm64-v8a`, `armeabi-v7a` — emulator `x86`/`x86_64` stripped, single Universal APK output with no `splits.abi`), Jetpack Compose compiler, KSP `room.schemaLocation`, SQLCipher, Room, `androidx-profileinstaller`, hardened R8/resource shrinking release config, optional release signing (enforced with `-PrequireReleaseSigning=true`, unsigned fallback for F-Droid), and non-CI `copyDebugApkToBuildOutputs` helper hooked to `assembleDebug`.
  - *Key Symbols:* `android`, `defaultConfig`, `ndk`, `abiFilters`, `hasReleaseSigning`, `requireReleaseSigning`, `signingConfigs`, `buildTypes`, `copyDebugApkToBuildOutputs`, `compileOptions`, `composeOptions`, `ksp`, `dependencies`

- `app/src/main/AndroidManifest.xml`: Application manifest declaring `<profileable android:shell="true">` for Perfetto/Macrobenchmark tracing, Telecom InCallService, CallScreeningService, hardware permissions, and main activities.
  - *Key Symbols:* `<manifest>`, `<profileable>`, `<uses-permission>`, `MainActivity`, `InCallActivity`, `MyInCallService`, `SecureCallScreeningService`

- `metadata.json`: Google AI Studio platform project metadata controlling app title, description, and cloud capabilities.
  - *Key Symbols:* `name`, `description`, `majorCapabilities`

- `app/src/main/res/values/strings.xml`: Core string resources providing user-facing text, accessibility labels, and default English translations.
  - *Key Symbols:* `app_name`, call status labels, settings categories, dialog titles

- `app/src/main/res/values-ru/strings.xml`: Full Russian (`ru`) localization with idiomatic UX copy, exact English key/specifier parity, and Slavic CLDR plurals (`one`/`few`/`many`/`other`).
  - *Key Symbols:* Full `<string>` & 22 `<plurals>` parity with `values/strings.xml`

- `app/src/main/res/xml/locales_config.xml`: Android 13+ per-app locale configuration registering all 12 supported BCP-47 locales (`en`, `ar`, `de`, `es`, `fr`, `hi`, `ja`, `pl`, `pt`, `ru`, `tr`, `zh`).
  - *Key Symbols:* `<locale-config>`, `<locale>`

- `app/src/main/res/values/themes.xml`: Platform XML styles declaring edge-to-edge system window flags, Day/Night `Theme.SecureDialer.Starting` splash screen styles (`@drawable/ic_launcher_foreground` on `@color/splash_icon_bg`, `windowSplashScreenAnimationDuration = 0`), and `values-v31` post-splash `Theme.SecureDialer` attributes without duplicate `Starting` theme overrides.
  - *Key Symbols:* `Theme.SecureDialer`, `Theme.SecureDialer.Starting`

- `app/src/main/res/values/colors.xml`: Base platform color definitions for startup window surfaces (`startup_window_bg`) and branded splash icon badge (`splash_icon_bg`).
  - *Key Symbols:* `startup_window_bg`, `splash_icon_bg`

- `app/proguard-rules.pro`: Hardened R8/ProGuard keep rules stripping `android.util.Log` in release builds, preserving targeted Room `*_Impl`/DAO/Entity/Migration, `sqlcipher-android` 4.20.0 native bindings, Telecom entry points, `ProfileInstallReceiver`, and `ViewModel`/`AndroidViewModel` constructors only (allowing R8 method shrinking/inlining).
  - *Key Symbols:* `-assumenosideeffects`, Room/SQLCipher keeps, Telecom keeps, `ProfileInstallReceiver`, ViewModel constructor keeps

- `app/src/main/baseline-prof.txt`: Curated ART Baseline Profile targeting cold-start CUJ (`DialerApplication` → `MainActivity` → Splash dismissal → `DialerViewModel` → Recents tab rendered with Call Log rows → scroll), covering caches, Room/SQLCipher, `AppIcons`, Compose/Paging 3, SplashScreen, and ProfileInstaller.
  - *Key Symbols:* Baseline profile `HSPL` rules for `io.github.securephoneapps.securedialer` and AndroidX runtime packages

- `app/src/main/baselineProfiles/startup-prof.txt`: Focused Startup Profile consumed natively by AGP 9.1 / R8 DEX layout optimization to pack hot cold-start classes into primary `classes.dex` (concrete class descriptors only; `HSPL` wildcard rules remain in `baseline-prof.txt`).
  - *Key Symbols:* Startup class list for `DialerApplication`, `MainActivity`, `CallLogCache`, `AppDatabase`, `DialerViewModel`, `MainScreenKt`, `RecentsTabKt`, `AppIcons`, and theme classes

## Application Core & Telephony Lifecycle (`root`)

- `app/src/main/java/io/github/securephoneapps/securedialer/BaseDialerActivity.kt`: Abstract base activity providing locale override injection via `LocaleHelper.applyLocale`, reusing applied `resources.configuration.locales` in `onCreate`, voice-call volume stream binding, and `FLAG_SECURE` in release builds.
  - *Key Symbols:* `BaseDialerActivity`, `attachBaseContext`, `onCreate`

- `app/src/main/java/io/github/securephoneapps/securedialer/CallLogCache.kt`: Thread-safe in-memory and AES-256-GCM encrypted direct-boot cache for call log records using compact binary format (`CLB1`) with legacy JSON read fallback and background-precomputed `CachedDateSections` (`defaultDateSectionsFlow`) for zero-jank Frame 1 Recents rendering.
  - *Key Symbols:* `CallLogCache`, `CachedDateSections`, `defaultDateSectionsFlow`, `getCachedDefaultSectionsIfMatching`, `init`, `awaitDiskLoad`, `getSnapshot`, `update`, `prependRecord`, `removeRecord`, `clear`

- `app/src/main/java/io/github/securephoneapps/securedialer/CallManager.kt`: Singleton telephony manager coordinating native Telecom calls, simulated fake calls, audio state, caller identity source, and conference sessions.
  - *Key Symbols:* `CallManager`, `CallerIdentitySource`, `FakeCallOverlayState`, `FakeCallOverlayAction`, `currentCalls`, `activeCallState`, `callerIdentitySource`, `updateCallerIdentitySource`

- `app/src/main/java/io/github/securephoneapps/securedialer/CallManagerCallbackHelper.kt`: Telecom Call.Callback listener dispatching native state transitions, hold updates, and conference hierarchy changes to CallManager.
  - *Key Symbols:* `CallManagerCallbackHelper`, `createCallCallback`

- `app/src/main/java/io/github/securephoneapps/securedialer/ContactUtils.kt`: Thread-safe in-memory and AES-256-GCM encrypted direct-boot contact index snapshot and name format cache using compact binary format (`CCB1`) with legacy JSON read fallback for sub-millisecond dialpad and search lookups.
  - *Key Symbols:* `ContactCache`, `IndexSnapshot`, `ContactNameFormat`, `init`, `getSnapshotContacts`, `getSnapshotFavorites`

- `app/src/main/java/io/github/securephoneapps/securedialer/DialerApplication.kt`: Application entry point using structured concurrency on `Dispatchers.IO` to overlap `AppDatabase.preloadNativeSqlCipher()` with `DatabaseKeyManager.getDatabaseKey()`, fan out `CallLogCache.init` + DB warm-up once the key is cached, sequence `ContactCache.init` and `DirectBootPrefs.syncAllToDeviceProtectedStorage` after `CallLogCache` completes, launch post-unlock `syncCallLogs` and `syncContacts` concurrently, defer `DynamicIslandOverlayManager.startCallMonitoring` off Main when idle, wipe keys on `TRIM_MEMORY_BACKGROUND`, and create notification channels.
  - *Key Symbols:* `DialerApplication`, `onCreate`, `onTrimMemory`

- `app/src/main/java/io/github/securephoneapps/securedialer/DialerContactBatchOpsBuilder.kt`: Batch builder generating ContentProviderOperation lists for atomic Android ContactsContract inserts, updates, and raw contact links.
  - *Key Symbols:* `DialerContactBatchOpsBuilder`, `buildInsertContactOps`, `buildPrivateContactEntity`

- `app/src/main/java/io/github/securephoneapps/securedialer/DialerContactMutationHelper.kt`: Orchestrates contact additions, edits, deletions, and private vault movements between system providers and encrypted local storage.
  - *Key Symbols:* `DialerContactMutationHelper`, `addContactWithDetails`, `updateContactWithDetails`, `deleteContacts`

- `app/src/main/java/io/github/securephoneapps/securedialer/DialerContactProviderHelper.kt`: Low-level Android ContactsContract content resolver query helper reading raw contacts, phone numbers, and display names.
  - *Key Symbols:* `DialerContactProviderHelper`, `splitFullNameParts`, `buildPrivateContactEntity`

- `app/src/main/java/io/github/securephoneapps/securedialer/DialerObserverThrottling.kt`: Debounced and throttled ContentObserver controller coalescing rapid system contacts and call log changes to prevent UI jank.
  - *Key Symbols:* `ObserverThrottleController`, `ObserverThrottleScheduler`, `ChannelState`, `routeChangedUriToChannels`

- `app/src/main/java/io/github/securephoneapps/securedialer/DialerRepository.kt`: Primary repository exposing reactive Flow pipelines (with `getAllCallHistoryFlow()` collecting Room and updating `CallLogCache` on `Dispatchers.IO`), Room DAO operations, and reactive call-log re-resolution after contact cache updates.
  - *Key Symbols:* `DialerRepository`, `getInstance`, `awaitDao`, `getContactsPaged`, `getCallHistoryPaged`, `getAllCallHistoryFlow`

- `app/src/main/java/io/github/securephoneapps/securedialer/DialerRepositoryDelegates.kt`: Extension delegate methods bridging high-level DialerRepository queries directly to optimized Room DAO database methods.
  - *Key Symbols:* `DialerRepository` DAO extension delegates

- `app/src/main/java/io/github/securephoneapps/securedialer/DialerRepositorySystemSync.kt`: System ContactsContract synchronizer converting native Android contacts into encrypted Room database entities.
  - *Key Symbols:* `syncSystemContactsIncremental`, `readContactsFromCursor`

- `app/src/main/java/io/github/securephoneapps/securedialer/DialerSyncCoordinator.kt`: Background sync coordinator managing bounded top-10 metadata change detection for `syncCallLogs`, incremental contacts/call-log diff sync (preserving Private Vault entries in `ContactCache` and local `id < 0` manual records), and mutex-guarded local call-log re-resolution.
  - *Key Symbols:* `DialerSyncCoordinator`, `syncContacts`, `syncCallLogs`, `reResolveStoredCallLogs`, `insertManualCallRecord`

- `app/src/main/java/io/github/securephoneapps/securedialer/DialerSystemCallLogSync.kt`: System `CallLog.Calls` reader providing OEM-safe `querySystemCallLogBounded`, incremental call history sync into encrypted Room, and CNAP `isVerified` identity resolution/re-resolution.
  - *Key Symbols:* `querySystemCallLogBounded`, `syncSystemCallLogsIncremental`, `readCallRecordsFromCursor`, `resolveCallLogIdentity`, `ResolvedCallLogIdentity`, `isUnknownCallLogNumber`, `reResolveCallLogsWithContacts`

- `app/src/main/java/io/github/securephoneapps/securedialer/InCallActivity.kt`: Full-screen in-call activity displaying active call interface, DTMF keypad, ear proximity sensor blanking, and lockscreen controls.
  - *Key Symbols:* `InCallActivity`, `InCallPreferences`, `readIsNightMode`

- `app/src/main/java/io/github/securephoneapps/securedialer/MainActivity.kt`: Main launcher activity hosting Jetpack Compose navigation, unified Compat `installSplashScreen()` (`setKeepOnScreenCondition` <=100ms + Compat `setOnExitAnimationListener` instant `remove()`), read-only pre-Frame-1 preference lookup, single-shot `applyEdgeToEdge`, persisted `applied_app_night_mode` skipping redundant `UiModeManager` IPC, async `updateDefaultDialerStatus` via `Dispatchers.IO`, deferred plain-launcher intent handling (no eager `by viewModels()` before `setContent`), initial-resume sync skip (`hasCompletedInitialResume` delegating cold-start sync to `MainScreenLifecycleEffects`), TTID/TTFD reporting, and biometric gate.
  - *Key Symbols:* `MainActivity`, `applyAppNightMode`, `readSavedThemeMode`, `readIsNightMode`, `applyEdgeToEdge`, `updateDefaultDialerStatus`, `onCreate`, `reportMeaningfulContentDrawn`

- `app/src/main/java/io/github/securephoneapps/securedialer/MainActivityIntentHelper.kt`: Intent and hardware key event dispatcher gating eager pre-Compose handling (`requiresImmediateIntentHandling`) and routing dial intents, `tel:` URIs, fake calls, and physical dialpad presses into the dialer.
  - *Key Symbols:* `MainActivityIntentHelper`, `requiresImmediateIntentHandling`, `handleIntent`, `handleHardwareKeyEvent`

- `app/src/main/java/io/github/securephoneapps/securedialer/MyInCallService.kt`: Android Telecom InCallService implementation binding device calls, managing in-call foreground notifications, and audio routes.
  - *Key Symbols:* `MyInCallService`, `silence`, `registerScreenOffReceiver`

- `app/src/main/java/io/github/securephoneapps/securedialer/SecureCallScreeningService.kt`: Android Telecom CallScreeningService screening incoming calls against regex blocklists, spam databases, and hidden caller rules.
  - *Key Symbols:* `SecureCallScreeningService`, `onScreenCall`, `buildBlockResponse`

## Data Storage, SQLCipher & Persistence (`data`)

- `app/src/main/java/io/github/securephoneapps/securedialer/data/AppDatabase.kt`: Room database class with idempotent `preloadNativeSqlCipher()` for parallel startup library loading, SQLCipher raw-key fast path (zero PBKDF2 stretching for 256-bit random keys), and recovery fallback holding encrypted contacts, call records, settings, and blocked rules.
  - *Key Symbols:* `AppDatabase`, `DialerDao`, `preloadNativeSqlCipher`, `warmUpAsync`, `bumpGeneration`, `dismissIntegrityWarning`

- `app/src/main/java/io/github/securephoneapps/securedialer/data/BackupRestoreManager.kt`: Backup and restore orchestrator supporting AES-256-GCM encrypted JSON data archives and standard vCard (.vcf) bundles.
  - *Key Symbols:* `BackupRestoreManager`, `BackupPayloadFormat`, `detectBackupFormat`, `isBackupPayloadEncrypted`

- `app/src/main/java/io/github/securephoneapps/securedialer/data/DatabaseKeyManager.kt`: Manages SQLCipher cryptographic passphrases backed by AES-GCM hardware keys generated inside Android Keystore.
  - *Key Symbols:* `DatabaseKeyManager`, `TransientKeystoreException`, `getDatabaseKey`, `getOrCreateMasterKey`

- `app/src/main/java/io/github/securephoneapps/securedialer/data/DatabaseMigrationsAndConverters.kt`: Room type converters and database integrity status models supporting schema upgrades and safe type conversions.
  - *Key Symbols:* `DatabaseIntegrityStatus`, `Healthy`, `TransientKeystoreError`, `NativeCryptoLoadError`

- `app/src/main/java/io/github/securephoneapps/securedialer/data/DialerDao.kt`: Room Data Access Object defining binary index-aligned SQLite queries (`sortKeyFirst ASC` / `sortKeyLast ASC`), O(1) `getSystemCallLogCount()`, Flow streams, and batch upserts for contacts, recents, and settings.
  - *Key Symbols:* `DialerDao`, `getContactsPaged`, `getCallHistoryPaged`, `getSystemCallLogCount`, `getContactIndexEntries`

- `app/src/main/java/io/github/securephoneapps/securedialer/data/FastCacheCrypto.kt`: AES-256-GCM envelope helper encrypting direct-boot fast-load disk caches with Android Keystore-backed keys (and ephemeral test key in Robolectric).
  - *Key Symbols:* `FastCacheCrypto`, `isEncryptedEnvelope`, `encrypt`, `decrypt`

- `app/src/main/java/io/github/securephoneapps/securedialer/data/SqlCipherIntegrityHelper.kt`: Validates SQLite database header integrity, encodes 256-bit SQLCipher raw keys (`x'<64-hex>'`), performs one-time passphrase-to-raw-key and plaintext-to-raw-key migration with staging/verification, and quarantines corrupted DB files.
  - *Key Symbols:* `SqlCipherIntegrityHelper`, `toRawKeyBytes`, `isRawKeyEnabled`, `setRawKeyEnabled`, `ensureDatabaseIntegrity`, `migratePassphraseDatabaseToRawKey`, `quarantineDatabaseFiles`, `canOpenDatabase`

- `app/src/main/java/io/github/securephoneapps/securedialer/data/VcfBackupCoordinator.kt`: High-level coordinator handling contact vCard (.vcf) file import and export with batch processing and progress tracking.
  - *Key Symbols:* `VcfBackupCoordinator`, `exportContactsToVcf`, `importContactsFromVcf`, `parseVcfRecords`

- `app/src/main/java/io/github/securephoneapps/securedialer/data/VcfEncodingUtils.kt`: RFC 2426 vCard parser and serializer handling Quoted-Printable decoding, UTF-8 character sets, and structured address/name fields.
  - *Key Symbols:* `VcfEncodingUtils`, `splitVcfStructuredValue`, `decodeVcfFieldWithoutUnescape`

## Domain Entities & Models (`model`)

- `app/src/main/java/io/github/securephoneapps/securedialer/model/DialerModels.kt`: Core immutable data models representing contacts, call records, call types, dashboard metrics, and avatar shapes.
  - *Key Symbols:* `ContactIndexEntry`, `CallRecord`, `CallType`, `CallDashboardStats`, `getAvatarShape`

- `app/src/main/java/io/github/securephoneapps/securedialer/model/ScheduledFakeCall.kt`: Data model and JSON serializer representing scheduled synthetic incoming calls with delay and caller personality metadata.
  - *Key Symbols:* `ScheduledFakeCall`, `toJson`, `fromJson`

- `app/src/main/java/io/github/securephoneapps/securedialer/model/ThemeMode.kt`: Theme mode enum defining Light, Dark, System Auto, and AMOLED Pitch Black theme configurations.
  - *Key Symbols:* `ThemeMode`, `fromString`

## Presentation Scaffolding & Main Screen (`ui`)

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/MainScreen.kt`: Root Compose screen coordinating the dialer scaffold, bottom navigation, active call banners, overlay sheets, and visibility-guarded, deduplicated RECENTS/ON_RESUME missed-call notification clearing.
  - *Key Symbols:* `MainScreen`, `playDtmf`, `initiateCall`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/MainScreenCallHelper.kt`: Decision engine resolving outgoing calls across multi-SIM slots, CLIR privacy prefixes, and tel: protocol validation.
  - *Key Symbols:* `OutgoingCallUiDecision`, `resolveOutgoingCallUiDecision`, `initiateMainScreenCall`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/MainScreenContactDialogs.kt`: Compose dialog controller rendering contact creation sheets, contact editing, and multi-select deletion confirmations.
  - *Key Symbols:* `MainScreenContactDialogs`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/MainScreenEffects.kt`: Lifecycle and side-effect listener handling runtime permissions, default dialer onboarding, and background sync triggers.
  - *Key Symbols:* `MainScreenLifecycleEffects`, `buildOnboardingPermissionsList`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/MainScreenOverlays.kt`: Top-level Compose overlay layer hosting full-screen in-call modals, incoming fake calls, and biometric lock screens.
  - *Key Symbols:* `MainScreenActiveCallOverlay`, `cleanupAndEndFakeCall`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/MainScreenTabsAndChrome.kt`: Main navigation tab pager (offloading `isLowRamDevice` IPC to `Dispatchers.IO` after Frame 1 and delaying `beyondViewportPageCount = 1` by 250ms), bottom navigation bar, and minimized ongoing call banner composables.
  - *Key Symbols:* `MainScreenTabContentPager`, `MainScreenMinimizedCallBanner`, `MainScreenProminentDisclosureDialog`

## Local Icon Registries (`ui/icons`)

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/icons/AppIcons.kt`: Lazy `ImageVector` registry for startup, Recents, Contacts, Dialpad, and shared chrome icons extracted from Material Filled/Outlined to replace `material-icons-extended`.
  - *Key Symbols:* `buildMaterialIcon`, `AppIcons` (`AccountCircleOutlined`, `Backspace`, `Block`, `CallMade`, `CallMissed`, `CallReceived`, `Chat`, `Contacts`, `Dialpad`, `History`, `LockPerson`, `Message`, `PersonAdd`, `PersonOutline`, `PhoneDisabled`, `SearchOff`, `Shield`, `SortByAlpha`, `StarBorder`, `VerifiedUser`, `Voicemail`, `WarningAmber`)

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/icons/AppSettingsIcons.kt`: Lazy `ImageVector` registry for Settings, security, ringtone, backup, theme, and permission icons loaded only when Settings or guides open.
  - *Key Symbols:* `AppSettingsIcons` (`AdminPanelSettings`, `AudioFile`, `AutoAwesome`, `Backup`, `BatteryChargingFull`, `ChatBubble`, `Fingerprint`, `Palette`, `PrivacyTip`, `ScreenLockPortrait`, `Security`, `SettingsBackupRestore`, `Speed`, `Visibility`, `VisibilityOff`, etc.)

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/icons/AppTelephonyIcons.kt`: Lazy `ImageVector` registry for in-call, Dynamic Island, call detail, and fake-call icons loaded only when telephony/detail UIs compose.
  - *Key Symbols:* `AppTelephonyIcons` (`AccessTime`, `Bluetooth`, `CallEnd`, `CallMerge`, `ContentCopy`, `FlashlightOn`, `Groups`, `Mic`, `MicOff`, `Pause`, `PhoneCallback`, `PhoneForwarded`, `PhoneInTalk`, `PhonePaused`, `SimCard`, `Sms`, `VolumeUp`, etc.)

## Design System, Shapes & Theme (`ui/theme`)

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/theme/AdaptiveLayout.kt`: Responsive window measurement engine calculating container width/height classes and layout adaptations for foldables and tablets.
  - *Key Symbols:* `ContainerWidthClass`, `ContainerHeightClass`, `AdaptiveLayoutMetrics`, `computeAdaptiveLayoutMetrics`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/theme/AppShapes.kt`: Design token engine implementing continuous superellipse squircle geometries and corner radii tokens.
  - *Key Symbols:* `SquircleShape`, `ShapeStyle`, `UnifiedShapeTokens`, `AppShapes`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/theme/Color.kt`: Color palette definitions, Material 3 dynamic color schemes, and deterministic contact avatar gradient pairings.
  - *Key Symbols:* `AvatarPalette`, `colorPairFor`, light and dark color schemes

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/theme/MotionTokens.kt`: Kinetic spring animation physics specifications, identity crossfade tokens, and tactile scale press feedback composables.
  - *Key Symbols:* `MotionTokens`, `callerIdentityCrossfade`, `avatarIdentityTransition`, `rememberTactilePressScale`, `tactileKeySpring`, `expressivePopSpring`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/theme/Theme.kt`: Material 3 theme composable applying dynamic light, dark, and AMOLED color palettes with call status color tokens.
  - *Key Symbols:* `SecureDialerTheme`, `getMissedCallColor`, `getCallGreenColor`, `getWhatsAppAccentColor`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/theme/ThemePalettes.kt`: Color math utilities calculating WCAG AA contrast ratios, dynamic surface tints, and accessible on-color foregrounds.
  - *Key Symbols:* `contrastRatio`, `ensureWcagOnColor`, `compositeOver`, `parseHexColor`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/theme/Type.kt`: Material 3 typography definitions featuring tabular number figures for clear phone numbers and call timers.
  - *Key Symbols:* `DialerTypography`

## MVI State Management & Coordinators (`ui/viewmodel`)

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/viewmodel/DialerContactsCoordinator.kt`: Coordinates concurrent call-log and contacts synchronization with 1.5s non-forced per-channel coalescing, account filtering, favorite toggling, and multi-select batch operations.
  - *Key Symbols:* `DialerContactsCoordinator`, `startDataSyncAndObservation`, `stopObserving`, `refreshAvailableAccounts`, `syncData`, `syncContacts`, `syncCallLogs`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/viewmodel/DialerDialpadDialogCoordinator.kt`: Manages dialpad text editing state, digit insertion, backspaces, and quick-add unsaved number dialogs.
  - *Key Symbols:* `DialerDialpadDialogCoordinator`, `computeInsertDigit`, `computeBackspace`, `openAddContactWithNumber`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/viewmodel/DialerDialpadMatchEngine.kt`: High-speed T9 numeric and alphabetic contact matching engine with LRU query caching for zero-latency autocomplete.
  - *Key Symbols:* `DialerDialpadMatchEngine`, `normalizeText`, `extractDialable`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/viewmodel/DialerPreferenceActionHelper.kt`: Handles user preference persistence, custom SIM slot labels, and battery warning dialog dismissals.
  - *Key Symbols:* `DialerPreferenceActionHelper`, `readCustomSimLabels`, `updateSimCustomLabel`, `persistBatteryWarningPreference`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/viewmodel/DialerSettingsCoordinator.kt`: Manages user settings state mutations, theme changes (syncing Android 12+ `MainActivity.applyAppNightMode`), ringtone selections, and speed dial configurations.
  - *Key Symbols:* `DialerSettingsCoordinator`, `updateSettingString`, `updateSettingBoolean`, `updateThemeMode`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/viewmodel/DialerSettingsHydrator.kt`: Hydrates in-memory settings state from Room database and DirectBoot preferences during app startup and syncs Android 12+ per-app night mode.
  - *Key Symbols:* `DialerSettingsHydrator`, `hydrateFromRoom`, `stageString`, `stageBoolean`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/viewmodel/DialerSimulationCoordinator.kt`: Drives synthetic incoming call scheduling, simulated call waiting injection, and fake call state transitions.
  - *Key Symbols:* `DialerSimulationCoordinator`, `triggerSimulatedCallWaiting`, `answerSimulatedWaitingCall`, `swapSimulatedCalls`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/viewmodel/DialerSpamAndBackupCoordinator.kt`: Coordinates spam database CSV/JSON imports, blocked number rule compilation, and encrypted backup file exports.
  - *Key Symbols:* `DialerSpamAndBackupCoordinator`, `exportBlockedNumbers`, `importBlockedNumbers`, `writeTextToUri`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/viewmodel/DialerViewModel.kt`: Central ViewModel reading only minimal Frame-1 prefs via `readPrefs` synchronously (lazy `prefs`/`settingsCoordinator` and deferred secondary settings), exposing cached async system permission state (`canUseFullScreenIntent`, `canDrawOverlays`, `isIgnoringBatteryOptimizations`, `systemPermissionsEvaluated`), eager Recents flows, lazy non-Recents Paging/Room StateFlows, separate `syncCallLogs`/`syncContacts` delegates, and settings/call coordinator actions.
  - *Key Symbols:* `DialerViewModel`, `contactsPaged`, `callHistoryPaged`, `allCallHistoryFlow`, `blockedNumbersFlow`, `speedDialFlow`, `autoRouteBluetoothEnabled`, `systemPermissionsEvaluated`, `refreshSystemPermissionStatuses`, `syncData`, `syncContacts`, `syncCallLogs`, `updateAutoRouteBluetoothEnabled`, `openSettingsToTab`, `updateSimCustomLabel`, `hydrateSettingsFromRoom`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/viewmodel/DialerViewModelHelpers.kt`: Reactive Flow combiners, Paging data stream factories, and off-Main-thread `initializeViewModel` secondary-preference hydration powering recents, contacts, and alphabet index scrollers.
  - *Key Symbols:* `DialerViewModelHelpers`, `initializeViewModel`, `initialSelectedTabIndex`, `createContactsPagedFlow`, `createFavoriteContactsFlow`, `createContactIndexEntriesFlow`

## Telephony, Sensors & System Utilities (`util`)

- `app/src/main/java/io/github/securephoneapps/securedialer/util/BiometricReLockGuard.kt`: Auto-lock watchdog re-locking the private contacts vault when the app is backgrounded or after an idle timeout.
  - *Key Symbols:* `BiometricReLockGuard`, `beginExternalFlow`, `onActivityPause`, `onActivityResume`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/BlockedNumberContractManager.kt`: Evaluates caller numbers against regex rules, prefix matches, and Android system blocked number tables with caching.
  - *Key Symbols:* `BlockedNumberContractManager`, `CompiledRule`, `invalidateCaches`, `isNumberBlocked`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/BootCompletedReceiver.kt`: BroadcastReceiver restoring scheduled fake calls and callback reminder alarms after device reboots.
  - *Key Symbols:* `BootCompletedReceiver`, `onReceive`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/CallAudioRouteCoordinator.kt`: Telecom audio route coordinator managing Earpiece, Speakerphone, Wired Headset, guarded Bluetooth auto-routing, reconnect-safe BT presence tracking, active BT endpoint naming, truthful Speaker-off labeling, preferred BT endpoint matching, and SCO disconnect recovery.
  - *Key Symbols:* `CallAudioRouteCoordinator`, `BluetoothPresenceState`, `Api34EndpointBridge`, `noteUserRequestedRoute`, `resolveDefaultFallbackRoute`, `resolveDefaultNonSpeakerRoute`, `shouldAutoRouteToBluetooth`, `updateBluetoothPresence`, `canResetAutoBluetoothOnReconnect`, `shouldLabelSpeakerOffAsBluetooth`, `countBluetoothEndpoints`, `resolveActiveBluetoothEndpointName`, `hasActiveCommunicationBluetoothDevice`, `isAutoRouteBluetoothEnabled`, `getPreferredBluetoothId`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/CallDisconnectOrchestrator.kt`: Orchestrates primary ringing call answering, waiting call transitions, and active/held call line swapping.
  - *Key Symbols:* `CallDisconnectOrchestrator`, `answerPrimaryRingingCall`, `answerWaitingCallAction`, `swapHeldAndActiveCalls`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/CallDtmfToneCoordinator.kt`: Manages ToneGenerator instances for playing low-latency standard DTMF audio feedback during number dialing.
  - *Key Symbols:* `CallDtmfToneCoordinator`, `hasActiveToneGenerator`, `releaseToneGenerator`, `getToneType`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/CallGestureSensorManager.kt`: Hardware sensor listener using accelerometer and proximity data to trigger flip-to-silence and raise-to-answer gestures.
  - *Key Symbols:* `CallGestureSensorManager`, `startListening`, `stopListening`, `onSensorChanged`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/CallManagerHelper.kt`: Inspects Telecom call instances to extract immediate caller snapshots, multi-call states, and call direction flags.
  - *Key Symbols:* `CallManagerHelper`, `ImmediateCallerSnapshot`, `CallsUiSnapshot`, `evaluateCallsSnapshot`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/CallScreenPermissionHelper.kt`: Helper validating Default Dialer status, Call Screening permissions, and detecting OEM manufacturer families.
  - *Key Symbols:* `CallScreenPermissionHelper`, `findActivity`, `detectOemFamily`, `getOemDisplayName`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/DateTimeFormatHelper.kt`: Thread-safe localized date and relative time formatting engine utilizing ThreadLocal formatter caches, including 2-digit year (`yy`) call log formatting (`formatCallLogDateTime`).
  - *Key Symbols:* `DateTimeFormatHelper`, `getCachedPattern`, `getThreadFormatter`, `formatShortDateTime`, `formatCallLogDateTime`, `formatFullDateTime`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/DebugLog.kt`: Sanitized logging utility redacting phone numbers and sensitive PII to prevent data leaks in system logs.
  - *Key Symbols:* `DebugLog`, `isLoggingEnabled`, `sanitizeMessage`, `formatSafeMessage`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/DirectBootPrefs.kt`: Dual-sync SharedPreferences providing CE/DE storage access, lightweight `getReadOnlyPrefs` for pre-Frame-1 Main Thread reads (zero `DualSync` allocation or background executor dispatch), and idempotent `syncAllToDeviceProtectedStorage(force)` skipping already-synced files on cold start.
  - *Key Symbols:* `DirectBootPrefs`, `getReadOnlyPrefs`, `getPrefs`, `syncAllToDeviceProtectedStorage`, `DualSyncSharedPreferences`, `DualSyncEditor`, `getDeviceProtectedContext`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/DynamicIslandOverlayManager.kt`: WindowManager overlay manager monitoring calls on `Dispatchers.Default` (short-circuiting Binder/prefs IPC when idle and dispatching `showOverlay`/`hideOverlay` on `Dispatchers.Main.immediate`) to render floating pill call timers and quick controls.
  - *Key Symbols:* `DynamicIslandOverlayManager`, `RealOverlaySnapshot`, `computeTopSafeInsetPx`, `readOverlayThemePrefs`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/FakeCallAudioStorage.kt`: Internal storage manager importing, saving, and pruning custom synthetic voice audio files for fake incoming calls.
  - *Key Symbols:* `FakeCallAudioStorage`, `ImportedFakeAudio`, `importCustomAudio`, `cleanupUnusedFiles`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/FakeCallManager.kt`: Persistent manager storing scheduled synthetic incoming calls in SharedPreferences and coordinating AlarmManager alarms.
  - *Key Symbols:* `FakeCallManager`, `getScheduledCalls`, `saveScheduledCalls`, `rescheduleAllPendingCalls`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/FakeCallReceiver.kt`: BroadcastReceiver triggered by AlarmManager to instantiate simulated incoming calls with synthetic caller data.
  - *Key Symbols:* `FakeCallReceiver`, `onReceive`, `scheduleFakeCall`, `cancelFakeCall`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/FakeCallVoicePlayer.kt`: MediaPlayer manager streaming simulated incoming voice conversations through the in-call audio stream.
  - *Key Symbols:* `FakeCallVoicePlayer`, `isVoicePlaying`, `playVoice`, `playCustomAudio`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/FlashLightManager.kt`: CameraManager flashlight strobe controller flashing device LED notification patterns during incoming calls.
  - *Key Symbols:* `FlashLightManager`, `startFlashing`, `stopFlashing`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/InCallNotificationCoordinator.kt`: Creates and manages ongoing in-call notifications (with truthful Bluetooth speaker-off action labels and active Bluetooth endpoint destination text) and high-priority heads-up banners.
  - *Key Symbols:* `InCallNotificationCoordinator`, `initNotificationChannels`, `buildIncomingCallNotification`, `showIncomingCallNotification`, `buildActiveCallNotification`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/InCallServiceAudioCoordinator.kt`: Monitors audio device changes, guarded one-time-per-call Bluetooth auto-routing with reconnect-safe reset, live notification refresh on endpoint updates, transient-safe SCO state transitions, and wired headset plugs during active phone calls.
  - *Key Symbols:* `InCallServiceAudioCoordinator`, `maybeAutoRouteToBluetoothIfReady`, `onAudioDevicesRemoved`, `clearAudioRouteAndEndpointCaches`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/InCallServiceCallCoordinator.kt`: Manages foreground service lifecycle state requirements for ongoing phone calls (Android 14+) and a presentation-aware, multi-call-safe missed-call fallback timer.
  - *Key Symbols:* `InCallServiceCallCoordinator`, `startIncomingForeground`, `startInCallForeground`, `scheduleMissedCallFallbackIfNeeded`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/LocaleHelper.kt`: App-level locale configurator applying in-app language overrides via `DirectBootPrefs.getReadOnlyPrefs` without triggering pre-Frame-1 DE mirroring.
  - *Key Symbols:* `LocaleHelper`, `SupportedLanguage`, `getPersistedLanguageTag`, `readSystemConfigurationLocale`, `normalizeToSupportedTag`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/LockScreenCallPolicy.kt`: Determines incoming call presentation mode (full-screen activity vs floating heads-up banner) based on screen/lock status.
  - *Key Symbols:* `LockScreenCallPolicy`, `IncomingCallDisplayMode`, `IncomingCallPresentationDecision`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/MissedCallNotificationReceiver.kt`: BroadcastReceiver validating Telecom missed-call broadcasts against `CallLog.Calls` (with Direct Boot lock guards), unifying unknown/restricted number handling via `isUnknownCallLogNumber`, and asynchronously marking unread missed calls read (`NEW = 0, IS_READ = 1`) when clearing.
  - *Key Symbols:* `MissedCallNotificationReceiver`, `UnreadMissedCallsSnapshot`, `queryUnreadMissedCalls`, `markMissedCallsReadInCallLog`, `cancelTelecomMissedCallsOnly`, `clearMissedCallNotifications`, `ensureMissedCallChannel`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/MultiSimManager.kt`: Wraps Telecom PhoneAccountHandle and SubscriptionManager to query dual-SIM carrier names, slot IDs, and active SIMs.
  - *Key Symbols:* `MultiSimManager`, `SimAccountInfo`, `PhoneAccountMeta`, `getActiveSimAccounts`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/MultiSimSlotMatcher.kt`: Maps system phone account handles to physical hardware SIM slots (SIM 1 / SIM 2) and identifies default voice accounts.
  - *Key Symbols:* `MultiSimSlotMatcher`, `matchPhoneAccountsToSlots`, `resolveSystemDefaultVoiceSim`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/OemBackgroundSettingsHelper.kt`: Identifies aggressive OEM background process killers (MIUI, EMUI, ColorOS) and directs users to battery settings.
  - *Key Symbols:* `OemBackgroundSettingsHelper`, `OemFamily`, `detectOemFamily`, `getOemDisplayName`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/OutgoingCallDisconnectCoordinator.kt`: Defensively coordinates outgoing call hangup requests during the pre-connection telecom handshake window.
  - *Key Symbols:* `OutgoingCallDisconnectCoordinator`, `TelecomCallHandle`, `PlatformTelecomCallHandle`, `disconnectCall`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/OutgoingCallPlacementCoordinator.kt`: Validates dial strings, checks emergency numbers, applies CLIR prefix codes, and initiates native TelecomManager calls.
  - *Key Symbols:* `OutgoingCallPlacementCoordinator`, `formatOutgoingNumberWithClir`, `isEmergencyNumber`, `placeCall`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/PhoneFormatHelper.kt`: Phone number formatting engine supporting E.164 normalization, country codes, duplicate number-text detection (`isSameCallerNumberText`), and Compose visual transformations.
  - *Key Symbols:* `PhoneFormatHelper`, `getCountryIso`, `formatDisplayNumber`, `createVisualTransformation`, `isSameCaller`, `isSameCallerNumberText`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/ReminderAlarmReceiver.kt`: BroadcastReceiver posting notification alerts when scheduled callback reminders expire.
  - *Key Symbols:* `ReminderAlarmReceiver`, `onReceive`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/ReminderScheduler.kt`: Schedules and cancels callback reminder alarms using Android AlarmManager with exact alarm permissions.
  - *Key Symbols:* `ReminderScheduler`, `schedule`, `cancel`, `rescheduleAllPending`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/RichHapticEngine.kt`: Tactile vibration engine delivering rich haptic feedback for dialpad clicks, call connects, and gesture detents.
  - *Key Symbols:* `RichHapticEngine`, `HapticStyle`, `setHapticsEnabled`, `isHapticsEnabled`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/RingtoneResolver.kt`: Resolves system, per-SIM slot, or custom ringtone audio URIs and manages playback previews.
  - *Key Symbols:* `RingtoneResolver`, `IncomingCallSimInfo`, `ImportedRingtoneResult`, `resolveIncomingCallSimInfo`, `getFastDisplayTitleForSlot`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/SimCallTracker.kt`: Tracks outgoing call SIM usage in memory to automatically recommend the historically preferred SIM for each contact.
  - *Key Symbols:* `SimCallTracker`, `recordOutgoingCall`, `hashNumber`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/StartupTracer.kt`: Zero-PII cold-start observability helper emitting `android.os.Trace` sync/async spans and monotonic `SystemClock.elapsedRealtime()` deltas via `DebugLog` across Application, Keystore, `CallLogCache`, SQLCipher, `MainActivity`, `DialerViewModel`, Compose Frame 1 / Recents visibility, and call log sync phases.
  - *Key Symbols:* `StartupTracer`, `onAppCreateStart`, `onAppCreateEnd`, `beginDatabaseKeyGet`, `endDatabaseKeyGet`, `beginCallLogCacheInit`, `endCallLogCacheInit`, `beginSqlCipherLoad`, `endSqlCipherLoad`, `markAppDatabaseFirstOpenReady`, `onMainActivityCreateStart`, `onMainActivityCreateEnd`, `markSplashKeepStart`, `markSplashKeepReleased`, `beginHandleIntent`, `endHandleIntent`, `onViewModelCreateStart`, `onViewModelCreateEnd`, `markComposeFrame1Committed`, `markCallLogCacheVisible`, `markCallLogPagingPage1Visible`, `markFullyDrawn`, `beginSyncCallLogsMetadataCheck`, `endSyncCallLogsMetadataCheck`, `beginFetchSystemCallLogs`, `endFetchSystemCallLogs`, `resetForTesting`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/T9HighlightHelper.kt`: Annotates matched text spans in contact names and phone numbers corresponding to T9 keypad search queries.
  - *Key Symbols:* `T9HighlightHelper`, `Api29HanTransliterator`, `transliterate`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/UssdManager.kt`: Parses USSD and MMI string codes, sends telecom requests, and surfaces interactive network response dialogs.
  - *Key Symbols:* `UssdManager`, `UssdDialogData`, `dismissDialog`, `isMmiOrUssdCode`, `handleUssdOrMmi`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/VaultBiometricAuthHelper.kt`: Wraps AndroidX BiometricPrompt providing fingerprint and face authentication gates for the private contacts vault.
  - *Key Symbols:* `VaultBiometricAuthHelper`, `AuthPath`, `selectAuthPath`, `authenticate`

- `app/src/main/java/io/github/securephoneapps/securedialer/util/WhatsAppHelper.kt`: Detects installed WhatsApp / WhatsApp Business packages and generates direct chat and call intent actions.
  - *Key Symbols:* `WhatsAppHelper`, `WhatsAppFlavor`, `WhatsAppChooserRequest`, `fromKey`, `fromPackage`

## UI Components, Sheets & Dialogs (`ui/components`)

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/ActiveCall.kt`: Active call screen container managing in-call headers, audio routing chips, DTMF keypad overlays, and action buttons.
  - *Key Symbols:* `ActiveCallScreen`, `FakeCallAudioLifecycleEffects`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/AddContactAccountPicker.kt`: Account destination picker card allowing users to target Device Storage, Google Account, SIM, or Encrypted Private Vault.
  - *Key Symbols:* `AddContactAccountSelectorCard`, `resolveDefaultContactSaveAccount`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/AddContactDialog.kt`: Full contact creation dialog allowing entry of display names, multiple phone numbers, emails, addresses, and private notes.
  - *Key Symbols:* `AddContactDialog`, `PhoneInputState`, `EmailInputState`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/AddContactFieldInputs.kt`: Reusable composable rows for dynamic multi-phone number and multi-email field entry with type labels.
  - *Key Symbols:* `AddContactPhoneInputRow`, `AddContactEmailInputRow`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/AddToExistingContactSheet.kt`: Bottom sheet modal enabling users to attach an unsaved dialpad number to a pre-existing contact entry.
  - *Key Symbols:* `AddToExistingContactSheet`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/AdvancedFeaturesSettings.kt`: Settings screen configuring USSD actions, fake call simulation, in-call recording notices, and developer options.
  - *Key Symbols:* `AdvancedFeaturesSettings`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/AppearanceSettings.kt`: Settings section managing Light/Dark/AMOLED theme modes, custom accent colors, and in-app language overrides.
  - *Key Symbols:* `AppearanceSettings`, `openSystemAppLanguageSettings`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/BatterySurvivabilitySettings.kt`: Diagnostic card explaining OEM battery optimization hazards and providing shortcuts to system whitelist screens.
  - *Key Symbols:* `BatterySurvivabilitySettings`, `BatteryExplanationItem`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/BlockListSettings.kt`: Settings interface for viewing blocked numbers, creating custom regex rules, and importing spam blocklists.
  - *Key Symbols:* `BlockListSettings`, `getFreshTimestamp`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/BluetoothDevicePickerSheet.kt`: Bottom sheet modal presenting available Bluetooth audio devices and SCO endpoints for call audio routing.
  - *Key Symbols:* `BluetoothDevicePickerSheet`, `AudioDeviceItem`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/CallBlockingSettings.kt`: Settings card configuring automated call rejection policies for anonymous callers, private numbers, and spammers.
  - *Key Symbols:* `CallBlockingSettings`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/CallHistoryDetailsHeaderAndActions.kt`: Header bar and primary action controls (Call, Message, Video, Share) on the call log detail screen with live `matchedContact` overlay support.
  - *Key Symbols:* `CallHistoryDetailsTopBar`, `CallHistoryCallerProfileHeader`, `CallHistoryQuickActionsRow`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/CallHistoryDetailsNotesAndReminder.kt`: Private note editor and callback reminder scheduling section embedded within the call history detail screen.
  - *Key Symbols:* `CallHistoryNotesSection`, `CallHistoryReminderCardSection`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/CallHistoryDetailsScreen.kt`: Comprehensive call history screen listing all past incoming, outgoing, and missed calls for a specific number, reflecting live `matchedContact` updates.
  - *Key Symbols:* `CallHistoryDetailsScreen`, `deleteAllLogsWithNumber`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/CallLogSummaryDashboard.kt`: Analytics card computing total talk time, incoming vs outgoing call distribution, and missed call statistics.
  - *Key Symbols:* `CallLogSummaryDashboard`, `SummaryTimeRange`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/CallNotesSettings.kt`: Preference settings for post-call note prompts, private vault encryption, and note backup behavior.
  - *Key Symbols:* `CallNotesSettings`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/CallSystemPermissionsCard.kt`: Alert card rendering from async `DialerViewModel` permission states (`canUseFullScreenIntent`, `canDrawOverlays`, `isIgnoringBatteryOptimizations`, `isDefaultDialer`, `systemPermissionsEvaluated`) refreshed via `LaunchedEffect` / `ON_RESUME` on `Dispatchers.IO` with one-tap system grant actions.
  - *Key Symbols:* `CallSystemPermissionsCard`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/CallbackReminderDialog.kt`: Modal dialog enabling users to schedule timed callback reminder notifications for contacts or phone numbers.
  - *Key Symbols:* `CallbackReminderDialog`, `ReminderUnit`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/CallingAccountsClirAndVoicemail.kt`: Preference card for carrier voicemail numbers and outgoing Caller ID restriction (CLIR prefix) settings.
  - *Key Symbols:* `VoicemailCallingAccountsRow`, `CallerIdClirCard`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/CallingAccountsSettings.kt`: Telecom calling accounts settings managing multi-SIM preferences, SIP accounts, and system dialer redirects.
  - *Key Symbols:* `CallingAccountsSettings`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/CommonComponents.kt`: Shared UI elements including the universal search bar, navigation tab icons, and contact avatar badges.
  - *Key Symbols:* `HeaderSearchBar`, `NavTabIcon`, `NavTabMeta`, `resolveNavTabMeta`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/ConferenceParticipantManagementSheet.kt`: In-call bottom sheet enabling callers to view, mute, disconnect, or separate individual conference participants.
  - *Key Symbols:* `ConferenceParticipantManagementSheet`, `findConferenceParticipantCall`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/ContactRow.kt`: Standard contact list row composable displaying contact avatar, display name, and fast-call action button.
  - *Key Symbols:* `ContactRow`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/ContactRowDetailsSection.kt`: Expandable contact detail section displaying associated phone numbers, emails, addresses, and call history links.
  - *Key Symbols:* `ContactRowExpandedDetails`, `NumberPickerAction`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/ContactRowDialogs.kt`: Modal dialogs for picking specific phone numbers and selecting contact context actions (Edit, Share, Delete).
  - *Key Symbols:* `ContactNumberPickerDialog`, `ContactActionItem`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/ContactsAlphabetScroller.kt`: Fast-scrolling vertical alphabet rail and sticky letter header composable for large contact lists.
  - *Key Symbols:* `ContactListEntryWithHeader`, `AlphabetLetterPill`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/ContactsAndDataBackupDialogs.kt`: Password entry dialogs for password-protected AES backups and destination selectors for VCF file imports.
  - *Key Symbols:* `ExportBackupPasswordDialog`, `RestorePasswordPromptDialog`, `VcfImportDestinationDialog`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/ContactsAndDataDialogs.kt`: Settings dialogs for filtering visible contact accounts, default save accounts, and name display order.
  - *Key Symbols:* `ContactsToDisplayDialog`, `DefaultAccountDialog`, `NameFormatDialog`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/ContactsAndDataSettings.kt`: Settings section for VCF contact import/export, encrypted database backups, and contact deduplication.
  - *Key Symbols:* `ContactsAndDataSettings`, `getFreshTimestamp`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/ContactsTab.kt`: Main Contacts tab hosting snapshot-first rendering while Paging 3 loads (`fallbackContacts`), cold-start progress indicator, favorite contacts carousel, alphabet scroller, and batch tools.
  - *Key Symbols:* `ContactsTabContent`, `toggleSelectionFor`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/ContactsTabBars.kt`: Top action bars for contacts permission warnings, multi-select batch deletion/export, and account filters.
  - *Key Symbols:* `ContactsPermissionBanner`, `ContactsMultiSelectBar`, `ContactsFilterActionBar`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/DefaultDialerGuideDialog.kt`: Visual walkthrough dialog guiding users through OEM-specific steps to set the app as default phone handler.
  - *Key Symbols:* `DefaultDialerGuideDialog`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/DefaultDialerWarningCard.kt`: Persistent alert banner displayed when the app lacks default dialer role with a direct promotion action.
  - *Key Symbols:* `DefaultDialerWarningCard`, `GuideStepCard`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/DefaultStartupTabCard.kt`: Settings dropdown card allowing users to configure which tab (Dialpad, Recents, Contacts) opens on app launch.
  - *Key Symbols:* `DefaultStartupTabCard`, `TabSlotDropdown`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/DetailActionItem.kt`: Rounded squircle action button used on call detail and contact profile screens for Call, SMS, and WhatsApp.
  - *Key Symbols:* `DetailActionItem`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/DetailHistoryItem.kt`: Single call history log row displaying call type icon, guarded Carrier ID / Contact / Unknown badges, dynamic `yy` timestamp from `timestampMs`, duration, and SIM slot badge.
  - *Key Symbols:* `DetailHistoryItem`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/Dialpad.kt`: Full-screen dialpad tab composable featuring number input display, T9 numeric keys, and instant contact matches.
  - *Key Symbols:* `DialpadTabContent`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/DialpadMatchesList.kt`: Live contact match list embedded above the dialpad updating reactively with T9 text search results.
  - *Key Symbols:* `DialpadMatchesSection`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/DialpadOverlay.kt`: Slide-up bottom sheet dialpad overlay allowing users to dial numbers without leaving Recents or Contacts tabs.
  - *Key Symbols:* `DialpadOverlay`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/DialpadOverlayCallBar.kt`: Action button bar at the bottom of the dialpad overlay offering dual-SIM call initiation and contact actions.
  - *Key Symbols:* `DualSimCallButton`, `DialpadOverlayCallBar`, `resolveSimDisplayLabel`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/DialpadSharedComponents.kt`: Shared dialpad key button composables, squircle button backgrounds, and unsaved number action chips.
  - *Key Symbols:* `DialpadActionChip`, `DialpadUnsavedNumberActions`, `rememberDialKeyContainerColor`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/DynamicIslandActions.kt`: Action controls and animated audio equalizer bars embedded inside the floating Dynamic Island call pill.
  - *Key Symbols:* `EqualizerBars`, `DynamicIslandMinimizedDot`, `DynamicIslandActionButton`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/DynamicIslandExpandedContent.kt`: Expanded card view of the Dynamic Island overlay presenting caller details, duration, and mute/hangup controls.
  - *Key Symbols:* `DynamicIslandExpandedCard`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/DynamicIslandPill.kt`: Floating pill-shaped ongoing call overlay pinned to the top screen edge with spring gesture expansion.
  - *Key Symbols:* `DynamicIslandPill`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/ExpandableSettingsCard.kt`: Generic reusable M3 card composable supporting animated expansion, header icons, and collapsible content bodies.
  - *Key Symbols:* `ExpandableSettingsCard`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/FakeCallConfigCards.kt`: Configuration cards for simulated caller audio voices, sequential repeat rings, and fake call waiting tests.
  - *Key Symbols:* `FakeCallVoiceOptionsCard`, `FakeCallSequentialRepeatCard`, `FakeCallWaitingTestingCard`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/FakeCallScheduleCards.kt`: Caller identity inputs (name, number, avatar) and countdown timer pickers for scheduling fake incoming calls.
  - *Key Symbols:* `FakeCallCallerIdentityCard`, `FakeCallTimingSelectionCard`, `FakeCallScheduleMode`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/FakeCallSettings.kt`: Settings dashboard for managing synthetic incoming calls, pre-recorded caller voices, and quick triggers.
  - *Key Symbols:* `FakeCallSettings`, `FakeCallDelayUnit`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/FakeCallUpcomingListSection.kt`: List section showing pending scheduled fake calls with cancel actions and countdown indicators.
  - *Key Symbols:* `FakeCallUpcomingListSection`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/GeneralSettings.kt`: Top-level settings screen hosting settings search, preference category cards, and navigation links.
  - *Key Symbols:* `GeneralSettings`, `SettingsSearchBar`, `SettingsSearchItem`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/GeneralSettingsSupportCard.kt`: Support card displaying app version, open-source GPL-3.0 license info, and GitHub repository links.
  - *Key Symbols:* `GeneralSettingsSupportCard`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/InCallAddCallDialog.kt`: Modal dialog allowing users to dial a secondary phone number while an existing call is placed on hold.
  - *Key Symbols:* `InCallAddCallDialog`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/InCallAvatarDisplay.kt`: Caller avatar composable featuring animated pulse rings for active, ringing, and holding call states.
  - *Key Symbols:* `InCallAvatarDisplay`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/InCallBottomBar.kt`: Bottom in-call action bar hosting the prominent red hang-up button and quick-action decline toggles.
  - *Key Symbols:* `InCallBottomBar`, `HangUpActionCallButton`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/InCallButton.kt`: Standardized round in-call action button with tactile press feedback, state tinting, optional multi-device badge dot, and label text.
  - *Key Symbols:* `InCallButton`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/InCallControlGrid.kt`: In-call action grid holding Mute, Keypad, Speaker, Add Call, Hold, and Bluetooth (with optional live device name and multi-device dot badge) buttons.
  - *Key Symbols:* `InCallControlGrid`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/InCallHeader.kt`: In-call header showing caller display name, phone number, Contact/Carrier ID/Not in contacts badge, carrier SIM slot label, and live elapsed timer.
  - *Key Symbols:* `InCallHeader`, `CallDurationText`, `CallerIdentityBadge`, `shouldShowCallerIdentityBadge`, `isHiddenOrUnknownCallerNumber`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/InCallKeypad.kt`: In-call DTMF numeric keypad drawer overlay enabling callers to navigate automated IVR phone trees.
  - *Key Symbols:* `InCallKeypad`, `InCallKeypadButton`, `KeypadItem`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/InCallNoteDialog.kt`: Modal dialog enabling users to type encrypted call notes during an ongoing conversation.
  - *Key Symbols:* `InCallNoteDialog`, `performSaveAndDismiss`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/InCallProximityAndPocketOverlay.kt`: Sensor-driven black overlay turning off display backlight when ear proximity or pocket state is detected.
  - *Key Symbols:* `InCallProximityAndGestureEffects`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/InCallQuickDeclineSheet.kt`: Modal bottom sheet offering canned SMS quick-response messages to reject an incoming phone call.
  - *Key Symbols:* `InCallQuickDeclineSheet`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/InCallResponsiveLayout.kt`: Adaptive in-call layout container optimizing control layouts for portrait, landscape, foldables, and tablets.
  - *Key Symbols:* `InCallScreenAdaptiveBody`, `InCallCenterMode`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/InCallWaitingCallDialog.kt`: Alert dialog notifying user of a secondary incoming call with Answer & Hold or Reject options.
  - *Key Symbols:* `InCallWaitingCallDialog`, `dismissAndSilenceWaitingCall`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/MainActivityOverlays.kt`: Root activity overlay composable rendering SQLCipher database integrity warnings and biometric lock gates.
  - *Key Symbols:* `IntegrityAlertDialog`, `MainActivityIntegrityDialogs`, `MainActivityBiometricLockScreen`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/MinimizedCallBanner.kt`: Compact floating bar displaying ongoing call status when navigating away from the active call screen.
  - *Key Symbols:* `MinimizedCallBanner`, `BannerPulseIndicator`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/PostCallSheet.kt`: Transient post-call sheet offering quick actions to add notes, set callback reminders, or save unsaved numbers.
  - *Key Symbols:* `PostCallSheet`, `PostCallActionChip`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/PrivacySecurityAboutSettings.kt`: Settings section reporting SQLCipher encryption status, biometric vault locks, and license disclosures.
  - *Key Symbols:* `PrivacySecurityAboutSettings`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/QuickResponsesSettings.kt`: Settings screen allowing users to create, edit, and reorder quick-decline SMS message templates.
  - *Key Symbols:* `QuickResponsesSettings`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/RecentCallCallerActionsDialog.kt`: Context menu dialog for a recent call item offering Call, Message, Copy, Edit, and Block Number options.
  - *Key Symbols:* `RecentCallCallerActionsDialog`, `openSmsComposer`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/RecentCallRow.kt`: Single call log item row composable showing animated caller name/avatar transitions, call type badge, guarded Carrier ID / saved Contact chips, duplicate-number suppression, dynamic `yy` timestamp from `timestampMs`, and duration.
  - *Key Symbols:* `RecentCallRow`, `RecentAvatarContentState`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/RecentCallRowExpandedActions.kt`: Expandable drawer beneath a recent call row offering direct Call, Message, Call History, and live contact-aware Edit/Add Contact actions with prefix-safe duplicate-number detection.
  - *Key Symbols:* `RecentCallRowExpandedActions`, `isSavedCallLogEntry`, `isSavedCallRecordContact`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/RecentCallRowSwipeWrapper.kt`: Swipeable row container enabling swipe-to-call and swipe-to-SMS gestures on recent call log entries.
  - *Key Symbols:* `RecentCallRowSwipeWrapper`, `RecentActionItem`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/RecentsFilterAndEmptyComponents.kt`: Filter chips (All / Missed Calls) and empty-state placeholders for the Recents call history tab.
  - *Key Symbols:* `RecentsDateSectionHeader`, `RecentsDetailsPlaceholder`, `RecentsPermissionRequiredCard`, `RecentsFilterItem`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/RecentsGroupingEngine.kt`: Grouping and sorting algorithm categorizing raw call log entries into chronological date buckets (Today, Yesterday, Older).
  - *Key Symbols:* `RecentsFilter`, `CallDateBucket`, `isUnknownOrPrivateRecord`, `normalizePhoneNumberKey`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/RecentsSkeleton.kt`: Animated shimmer skeleton placeholder displaying while recent call logs are loading from disk.
  - *Key Symbols:* `RecentsSkeleton`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/RecentsTab.kt`: Main Recents tab composable unifying snapshot, list, and Paging 3 rendering onto consistent date headers, grouped `CallGroup` rows, and item keys with precomputed `CallLogCache` sections on Frame 1, off-Main `Dispatchers.Default` grouping, blank-flash retention across handoff, scroll-tail Paging 3 prefetching, search, filter chips, and Frame-2 SQLite dashboard binding.
  - *Key Symbols:* `RecentsTabContent`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/RingtoneSettingsSection.kt`: Settings section configuring per-SIM slot ringtones and allowing users to select custom audio files.
  - *Key Symbols:* `RingtoneSettingsSection`, `buildSlotRingtoneTitle`, `RingtoneSlotRow`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/ScheduledRemindersSettings.kt`: Settings screen displaying all pending callback reminders with one-tap cancel and reschedule actions.
  - *Key Symbols:* `ScheduledRemindersSettings`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/Settings.kt`: Core settings layout scaffolding, category cards, toggle switches, and searchable settings containers.
  - *Key Symbols:* `SettingsPanel`, `HighlightableCard`, `SettingsRowToggle`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/SettingsDialogs.kt`: Dialog composables for About app details, Privacy disclosures, and custom SIM slot renaming.
  - *Key Symbols:* `AboutDialog`, `PrivacyDialog`, `SimRenameDialog`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/SettingsPreferredSimRow.kt`: Settings dropdown row allowing users to set default outgoing SIM (Always Ask, SIM 1, or SIM 2).
  - *Key Symbols:* `SettingsPreferredSimRow`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/SimSelectDialog.kt`: Modal dialog prompting users to select SIM 1 or SIM 2 before initiating an outgoing call.
  - *Key Symbols:* `SimSelectDialog`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/SoundAndGesturesSettings.kt`: Settings panel for DTMF keypad tones, haptic feedback intensity, flip-to-silence gestures, and auto-route to Bluetooth toggle.
  - *Key Symbols:* `SoundAndGesturesSettings`, `IncomingDisplayModeSelectorCard`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/SpamDatabaseSettings.kt`: Settings interface for importing offline spam caller databases and toggling automatic call screening.
  - *Key Symbols:* `SpamDatabaseSettings`, `getFreshTimestamp`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/SpeedDialAndQuickResponsesSettings.kt`: Combined settings row providing access to Speed Dial key assignments and Quick Response SMS templates.
  - *Key Symbols:* `SpeedDialAndQuickResponsesSettings`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/SpeedDialSettings.kt`: Speed dial configuration screen assigning favorite contacts to long-press numeric keys 1–9.
  - *Key Symbols:* `SpeedDialSettings`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/SquircleControls.kt`: Custom-drawn Apple-style squircle interactive controls including switches, radio buttons, and checkboxes.
  - *Key Symbols:* `SquircleSwitch`, `SquircleRadioButton`, `SquircleCheckbox`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/ThemeColorPicker.kt`: Interactive color palette selector generating harmonious Material 3 dynamic color themes from seed colors.
  - *Key Symbols:* `ThemeColorPicker`, `PaletteSeedItem`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/UssdDialog.kt`: Interactive network response dialog for USSD and MMI codes with numeric response input fields.
  - *Key Symbols:* `UssdResponseDialog`

- `app/src/main/java/io/github/securephoneapps/securedialer/ui/components/WhatsAppAccountChooserDialog.kt`: Modal chooser dialog prompting users to select standard WhatsApp or WhatsApp Business when initiating a chat.
  - *Key Symbols:* `WhatsAppAccountChooserDialog`

## Appendix: Unit & Robolectric Test Suites (`app/src/test/java`)

- `app/src/test/java/io/github/securephoneapps/securedialer/AlwaysOnAndDynamicIslandDeepTest.kt`: Tests Dynamic Island overlay expansion, spring animations, overlay safe insets, and gesture triggers.
- `app/src/test/java/io/github/securephoneapps/securedialer/AmoledThemeAuditTest.kt`: Tests AMOLED pitch-black theme rendering, WCAG AA contrast compliance, and theme switching persistence.
- `app/src/test/java/io/github/securephoneapps/securedialer/Api35To37VerificationMatrixTest.kt`: Tests Android 15–17 (API 35–37) edge-to-edge window insets, Telecom audio callbacks, and background restrictions.
- `app/src/test/java/io/github/securephoneapps/securedialer/BaseDialerActivityTest.kt`: Tests BaseDialerActivity locale wrapping, dynamic system bar handling, and lifecycle event propagation.
- `app/src/test/java/io/github/securephoneapps/securedialer/Batch1P0CrashesAndDbSafetyTest.kt`: Tests SQLCipher integrity recovery, null-safety guards, and database crash prevention mechanisms.
- `app/src/test/java/io/github/securephoneapps/securedialer/Batch2ManifestAndPermissionsTest.kt`: Tests Android manifest permission declarations, runtime permission flows, and intent filter resolution.
- `app/src/test/java/io/github/securephoneapps/securedialer/Batch3TelephonyAudioAndRecordingTest.kt`: Tests Telecom audio routing, speakerphone toggles, wired headset detection, and DTMF tones.
- `app/src/test/java/io/github/securephoneapps/securedialer/Batch4LocalizationAndClirTest.kt`: Tests multi-language string resolution, CLIR prefix dialing formatting, and caller ID privacy modes.
- `app/src/test/java/io/github/securephoneapps/securedialer/Batch5LocalizationExtractionAndDateFormatTest.kt`: Tests extracted localization string integrity, localized date/time formatting, and RTL layout support.
- `app/src/test/java/io/github/securephoneapps/securedialer/Batch6PerformanceNullSafetyAndReleaseTest.kt`: Tests Compose recomposition bounds, memory leak prevention, and release build hardening flags.
- `app/src/test/java/io/github/securephoneapps/securedialer/Batch7SecurityDirectBootAndContrastTest.kt`: Tests Direct Boot encrypted SharedPreferences, biometric vault lock state, and WCAG AA contrast.
- `app/src/test/java/io/github/securephoneapps/securedialer/BatteryWarningAndGuideTest.kt`: Tests OEM battery optimization detection, user warning banners, and step-by-step guidance dialogs.
- `app/src/test/java/io/github/securephoneapps/securedialer/BluetoothAutoRouteTest.kt`: Tests guarded Bluetooth auto-routing, reconnect-safe presence tracking, active BT endpoint naming, truthful Speaker-off notification labeling, transient SCO blip protection, preferred BT endpoint selection, and Speaker-off routing.
- `app/src/test/java/io/github/securephoneapps/securedialer/CallLogCacheAndInstantRecentsTest.kt`: Tests in-memory CallLogCache warm-up latency, query speed, and cache invalidation on new calls.
- `app/src/test/java/io/github/securephoneapps/securedialer/CallScreenPermissionsTest.kt`: Tests default dialer role verification, call screening permissions, and system intent handling.
- `app/src/test/java/io/github/securephoneapps/securedialer/CallerIdentitySourceTest.kt`: Tests `CallerIdentitySource` upgrade-only state transitions, `InCallHeader` badge visibility rules, and `resolveCallLogIdentity` Recents `Verified` badge logic.
- `app/src/test/java/io/github/securephoneapps/securedialer/CallerIdClirPrivacyTest.kt`: Tests caller ID blocking (CLIR *67 / #31#), anonymous caller detection, and privacy dial rules.
- `app/src/test/java/io/github/securephoneapps/securedialer/ColdStartAndInstantLaunchTest.kt`: Tests cold launch startup, branded splash icon config, SQLCipher 67-byte raw-key encoding, binary `ContactCache` round-trip, and instant UI hydration.
- `app/src/test/java/io/github/securephoneapps/securedialer/ConferenceCallHandlingTest.kt`: Tests multi-party conference calls, merging lines, separating participants, and conference child states.
- `app/src/test/java/io/github/securephoneapps/securedialer/ContactNameFormatAndSearchTest.kt`: Tests contact display name ordering (First/Last vs Last/First) and T9 alphabetic search matching.
- `app/src/test/java/io/github/securephoneapps/securedialer/ContactsIncrementalDiffAndInstantCacheTest.kt`: Tests incremental contact sync, SQLite cursor diffing, and instantaneous contact cache retrieval.
- `app/src/test/java/io/github/securephoneapps/securedialer/ContactsVaultVcfMultiSelectTest.kt`: Tests multi-select contact actions, encrypted VCF file exports, and private vault transfers.
- `app/src/test/java/io/github/securephoneapps/securedialer/DefaultDialerFlowTest.kt`: Tests default dialer role request flows, system dialog triggers, and fallback phone intent routing.
- `app/src/test/java/io/github/securephoneapps/securedialer/DialerBackupIntegrityTest.kt`: Tests AES-256-GCM encrypted JSON and VCF backup archives, checksum verification, and restore safety.
- `app/src/test/java/io/github/securephoneapps/securedialer/DialerEmergencyRoutingTest.kt`: Tests emergency number detection (911, 112, 999), bypassing biometric locks, and direct Telecom routing.
- `app/src/test/java/io/github/securephoneapps/securedialer/DialerPerformanceAuditTest.kt`: Tests scroll performance in recents and contacts, layout measure times, and GC allocation limits.
- `app/src/test/java/io/github/securephoneapps/securedialer/DialerRobustnessTest.kt`: Tests extreme inputs, malformed phone numbers, rapid-fire keypad taps, and process recreation safety.
- `app/src/test/java/io/github/securephoneapps/securedialer/DialerScreenshotTest.kt`: Robolectric screenshot testing suite verifying pixel-perfect visual layouts across themes and orientations.
- `app/src/test/java/io/github/securephoneapps/securedialer/DialerViewModelTest.kt`: Tests DialerViewModel MVI state emissions, user intent reductions, and one-shot UI side effects.
- `app/src/test/java/io/github/securephoneapps/securedialer/DialpadOverlayAndInCallKeypadVisualAuditTest.kt`: Tests dialpad overlay rendering, layout bounds, and keypad key contrast across compact and foldable screens.
- `app/src/test/java/io/github/securephoneapps/securedialer/ExampleRobolectricTest.kt`: Baseline Robolectric smoke test validating application context and Room database initialization.
- `app/src/test/java/io/github/securephoneapps/securedialer/FakeCallSimulatorTest.kt`: Tests scheduled fake call alarms, synthetic caller audio playback, and fake incoming call UI transitions.
- `app/src/test/java/io/github/securephoneapps/securedialer/FullOverhaulPerformanceAndCorrectnessTest.kt`: End-to-end integration test validating system sync, call lifecycle states, and DAO transaction integrity.
- `app/src/test/java/io/github/securephoneapps/securedialer/GlobalHardeningPassTest.kt`: Global regression test suite covering telephony state synchronization, observer throttling, and error recovery.
- `app/src/test/java/io/github/securephoneapps/securedialer/InCallAudioAndProximityTest.kt`: Tests ear proximity sensor screen blanking, pocket mode rejection, and audio routing endpoints.
- `app/src/test/java/io/github/securephoneapps/securedialer/IncomingCallDisplayPolicyTest.kt`: Tests full-screen activity vs heads-up notification display policy based on lock screen state.
- `app/src/test/java/io/github/securephoneapps/securedialer/IncomingCallRoutingHardeningTest.kt`: Tests incoming Telecom call broadcasts, heads-up notifications, and per-SIM ringtone triggering.
- `app/src/test/java/io/github/securephoneapps/securedialer/LiveThemeColorContrastHardeningTest.kt`: Tests dynamic palette seed generation, M3 color tokens, and WCAG AA accessible on-color contrast.
- `app/src/test/java/io/github/securephoneapps/securedialer/LocalizationIntegrityTest.kt`: Tests string resource key completeness and parity across all supported language XML locale catalogs.
- `app/src/test/java/io/github/securephoneapps/securedialer/LockScreenCallBehaviorTest.kt`: Tests showWhenLocked and turnScreenOn window flags during incoming calls on locked devices.
- `app/src/test/java/io/github/securephoneapps/securedialer/MultiLanguageOverflowAuditTest.kt`: Tests text truncation, layout elasticity, and font-scale 150% rendering across German, Turkish, Arabic, and Japanese.
- `app/src/test/java/io/github/securephoneapps/securedialer/Option1LocalizationOverhaulTest.kt`: Tests localized string bundle extraction, localized date-time formatters, and plural string formatting.
- `app/src/test/java/io/github/securephoneapps/securedialer/Option1TelephonyHardeningTest.kt`: Tests defensive telephony state transitions, audio focus management, and Telecom disconnect codes.
- `app/src/test/java/io/github/securephoneapps/securedialer/OutgoingCallDisconnectTest.kt`: Tests outgoing call early disconnects, pre-connection cancelation windows, and hang-up race conditions.
- `app/src/test/java/io/github/securephoneapps/securedialer/P0FixesRobolectricTest.kt`: Tests critical P0 fixes including background service stability and SQLite transaction bounds.
- `app/src/test/java/io/github/securephoneapps/securedialer/P0P1SecurityAndTelephonyHardeningTest.kt`: Tests Android Keystore key generation, SQLCipher passphrase management, and telecom callbacks.
- `app/src/test/java/io/github/securephoneapps/securedialer/P1OemTelephonyTest.kt`: Tests OEM-specific telephony quirks (Samsung, Xiaomi, Huawei, Transsion) and SIM slot mapping.
- `app/src/test/java/io/github/securephoneapps/securedialer/P1P2AuditHardeningTest.kt`: Tests edge cases in multi-SIM subscription handling, missed call alerts, and contact updates.
- `app/src/test/java/io/github/securephoneapps/securedialer/P2AdaptiveLayoutTest.kt`: Tests adaptive layouts across compact, foldable, and tablet window size classes.
- `app/src/test/java/io/github/securephoneapps/securedialer/PerSimRingtoneTest.kt`: Tests per-SIM ringtone assignment, URI resolution, and fallback system default tones.
- `app/src/test/java/io/github/securephoneapps/securedialer/PhoneNumberNormalizationAndPhotoMatchTest.kt`: Tests E.164 phone number normalization, national formatting, and contact photo matching.
- `app/src/test/java/io/github/securephoneapps/securedialer/RecentsContactReResolutionTest.kt`: Tests reactive local call-log re-resolution for add, rename, delete, Private Vault, cold cache, hidden numbers, and `isSavedCallRecordContact`.
- `app/src/test/java/io/github/securephoneapps/securedialer/RecentsPagingAndDashboardHardeningTest.kt`: Tests recents list paging, date bucket grouping, and call statistics calculation.
- `app/src/test/java/io/github/securephoneapps/securedialer/ReleaseHardeningAuditTest.kt`: Tests ProGuard/R8 rules preservation, release build flags, and baseline profiles.
- `app/src/test/java/io/github/securephoneapps/securedialer/ReliabilityRefactorTest.kt`: Tests repository refactoring, flow sharing, and background sync worker lifecycle.
- `app/src/test/java/io/github/securephoneapps/securedialer/RichHapticEngineTest.kt`: Tests vibration motor effects, waveform fallback, and tactile button clicks.
- `app/src/test/java/io/github/securephoneapps/securedialer/T9HighlightHelperTest.kt`: Tests T9 keypad digit-to-letter matching, Latin and CJK transliteration, and text highlighting.
- `app/src/test/java/io/github/securephoneapps/securedialer/TaskerScreeningAndMissedCallTest.kt`: Tests call screening service blocklists, silent rejection, `CallLog.Calls`-verified missed-call broadcasts, phantom reboot/locked `count=0` suppression, Direct Boot lock guard, two-stage post-unlock recovery (zero and genuine `count=1`), `READ_CALL_LOG` denied & null-cursor fail-closed handling, async `clearMissedCallNotifications` cleanup, and unified unknown/restricted callback suppression.
- `app/src/test/java/io/github/securephoneapps/securedialer/TelephonyEnhancementsTest.kt`: Tests supplementary telephony services (USSD codes, MMI parsing, call waiting notifications).
- `app/src/test/java/io/github/securephoneapps/securedialer/ThemeModeSystemThemingHardeningTest.kt`: Tests dark/light/AMOLED theme mode persistence and system night mode synchronization.
- `app/src/test/java/io/github/securephoneapps/securedialer/Turn1P0HardeningTest.kt`: Tests initial turn P0 security, Keystore exception recovery, and memory safety.
- `app/src/test/java/io/github/securephoneapps/securedialer/UiPerfTouchTargetsBackupAndContactsDecouplingTest.kt`: Tests 48dp touch targets across all interactive UI components and backup decoupling.
