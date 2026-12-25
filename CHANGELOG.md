# Changelog

All notable changes, fixes, and release milestones for Secure Dialer are documented here.

## [2.0.1] - 2026-12-13

### F-Droid & Packaging Hygiene
- **Package & Namespace Alignment**: Refactored the internal Android `namespace`, Kotlin source packages, ProGuard keep rules, and internal intent action prefixes from legacy template names to `io.github.securephoneapps.securedialer` to match `applicationId` and eliminate F-Droid scanner legacy namespace label warnings.
- **Upgrade & Vault Compatibility**: Preserved all Room SQLCipher database names, Android KeyStore master key aliases (`DialerDbMasterKey`), and `DirectBootPrefs` storage keys for seamless in-place upgrades from `v2.0.0`.
- **Real-Device Universal APK**: Switched to a single real-device Universal APK (`arm64-v8a` + `armeabi-v7a`, emulator `x86`/`x86_64` ABIs removed) for smaller downloads and cleaner Obtainium/F-Droid installs.

## [2.0.0] - 2026-12-08

### Security, Privacy & Cryptographic Upgrades
- **Removal of Call Recording & `RECORD_AUDIO` Permission**: Removed local call recording and the `android.permission.RECORD_AUDIO` permission to uphold strict least-privilege standards across Android 9–16 (`DROP TABLE IF EXISTS call_recordings` in `MIGRATION_11_12`).
- **600,000 PBKDF2 Backup Encryption**: Upgraded password-protected JSON backups (`ENCRYPTED_V2`) to **PBKDF2WithHmacSHA256 at 600,000 iterations** with per-backup 16-byte `SecureRandom` salt and 12-byte IV (`AES/GCM/NoPadding`), while preserving backward-compatible decryption for legacy backups. Private contacts are excluded from unencrypted exports.
- **Direct Boot Device-Protected Key Storage**: Moved encrypted database passphrase storage into `createDeviceProtectedStorageContext()` backed by StrongBox HSM / TEE Android KeyStore master keys (`DialerDbMasterKey`), keeping calling, caller screening, and reminders operational after reboot before first unlock.
- **Lock-Screen Calling Control**: Added **Require Unlock to Answer Calls** toggle (alongside `android:showWhenLocked` without `DISABLE_KEYGUARD`) so users choose whether calls can be answered over the lock screen.

### Contacts Vault, Fake Call Simulator & UX Polish
- **Private Contacts Vault & Multi-Select Operations**: Added an isolated encrypted Private Contacts Vault in SQLCipher with batch multi-select actions (Move to Private Vault, Copy to Device, VCF Export, Batch Delete) and direct VCF import into either the Private Vault or a Device Account.
- **Fake Call Simulator Enhancements**: Added exact Date & Time scheduling (via `AlarmManager`), sequential call repeats, Call Waiting & multi-call simulation testing, and simulated incoming voice audio playback via offline TTS scripts (Office, Family, Friend) or user-selected local audio files.
- **Post-Call Actions, Call Log Analytics & Custom Themes**: Added Post-Call Quick Actions with configurable auto-dismiss countdown (`3s`, `5s`, `10s`, `Never`), interactive Call Log Summary Analytics, Custom HEX Accent Seed picker, Dual-SIM custom labels, and an OEM Battery & Autostart Survivability Guide.
- **Platform Baseline**: Raised `minSdk` to **28 (Android 9.0 Pie)** with `targetSdk` 36, `versionCode` 18, and 5-ABI release splits (`armeabi-v7a`, `arm64-v8a`, `x86`, `x86_64`, `universal`).

## [1.9.1] - 2026-11-23

### Incoming Call Display Controls & Screen-Off Notification Race Fix
- **Separate Active vs. Screen-Off Incoming Call Display Modes**: Added two persisted preferences in **Settings > Sound & Gestures > Incoming Call Display** (`When Screen is Active` defaulting to `Notification Banner`; `When Screen is Off / Locked` defaulting to `Full Screen`), synced across `SharedPreferences`, Room `app_settings`, `DialerViewModel`, and `GeneralSettings` search.
- **Eliminated Duplicate Banner on Screen-Off Wake**: Fixed `MyInCallService.presentAllowedCall()` acquiring `SCREEN_BRIGHT_WAKE_LOCK` before evaluating `PowerManager.isInteractive` and `KeyguardManager.isKeyguardLocked`. Ringing calls now capture true screen/keyguard state first, launch full-screen `InCallActivity` only when selected, wake the screen only when `wakeScreen` is active, and route active full-screen call notifications through a dedicated non-HUN shade channel (`incoming_call_shade_channel_v1`) without competing `fullScreenIntent` banners.
- **Simulated Call & State Alignment**: Aligned `FakeCallReceiver` `fullScreenIntent` attachment and `MyInCallService` active/dialing/connecting/holding lockscreen guards (`STATE_NEW` / `STATE_SELECT_PHONE_ACCOUNT` excluded) with user display preferences.
- **11-Language String Parity & Automated Verification**: Added 13 localized keys across all 11 supported locales (`909` keys/locale), verified layout on `320dp` at `1.5x` fontScale, cleaned up `InCallAudioAndProximityTest` activity teardown, and verified all **41 test suites / 265 tests** pass cleanly.

## [1.9.0] - 2026-11-22

### Security, Call Screening & Privacy Hardening
- **Block Unknown & Private Calls**: Added a new Call Blocking toggle (`PREF_BLOCK_UNKNOWN_PRIVATE`) screening hidden, restricted, unknown, payphone, and blank presentations across `CallScreeningService` and `MyInCallService`, with emergency numbers strictly exempt.
- **Broadcast & Device-Transfer Hardening**: Protected `MissedCallNotificationReceiver` with `MODIFY_PHONE_STATE`, scoped missed-call dial intents, clamped badge counts, excluded `dialer_database-wal`, journal files, and `dialer_prefs.xml` from `<device-transfer>`, and added an auth loop guard (`suppressAutoAuthUntilStop`) for biometric/keyguard prompts.
- **Runtime Mic & WakeLock Safeguards**: Enforced `RECORD_AUDIO` runtime permission checks before Dynamic Island and fake-call auto-recording triggers, and added a 6-hour safety timeout to active-call CPU WakeLocks.

### Telephony, Call Recording & Storage Reliability
- **MediaRecorder & ToneGenerator Lifecycle**: Fixed `MediaRecorder` handle leaks during audio-source fallback retries, synced notification stop-recording with Downloads Vault auto-export & deduplication, released `ToneGenerator` cleanly on call teardown, and capped cached `cnap_*` database rows.
- **Call Log & Recording Vault Integrity**: Preserved negative-ID manual call records and caller metadata during system call log sync/clear, and moved bulk recording "Export All" and "Cleanup" operations to async background execution with UI busy guards.

### 11-Language Localization, Regional Accuracy & System Time
- **Per-App Language Support & 896-Key Parity**: Registered all 11 supported BCP-47 locales (`en`, `ar`, `de`, `es`, `fr`, `hi`, `ja`, `pl`, `pt`, `tr`, `zh`) via `locales_config.xml`, extracted hardcoded Kotlin strings (Settings Search, Biometric, Post-Call, USSD, Notifications, Audio Profiles) into `strings.xml`, fixed Japan CLIR prefix (`184`) and DE/FR/AR/JA/ZH translation defects, and replaced placeholder voicemail sample copy with an offline carrier notice.
- **System 12h/24h Clock & Locale-Independent States**: Unified Recordings, Scheduled Reminders, Call Notes, and Fake Call pickers with system 12h/24h formatting, and replaced English-prefix USSD loading detection with a structured `isLoading` boolean.

### Compose Performance, Adaptive Layout & Accessibility
- **120 FPS & Crash Hardening**: Hoisted per-row StateFlow and Telephony binder calls out of `RecentCallRow`, made `InCallActivity` and `DynamicIslandOverlayManager` reactive to theme/AMOLED/accent preference changes, eliminated UI `!!` force-unwraps, and deleted unused `DisplayAndSoundSettings`.
- **Adaptive Layout & TalkBack Polish**: Fixed `PrivacyAndBackupSettings` narrow (`320dp`) / `1.5x` font-scale tab measure looping with a single-pass horizontal tab strip, aligned `ContactsTab` A–Z scroller with sorted visible contacts, computed contrast-safe `onPrimary` for bright custom accent seeds, and updated TalkBack labels and touch targets across compact recording and call rows.

## [1.8.0] - 2026-11-03

### WhatsApp Multi-Account & Contacts Integration
- **Contacts Screen WhatsApp Actions**: Integrated WhatsApp messaging shortcuts on expanded contact cards and beside individual phone number rows.
- **Intelligent Package Auto-Detection**: Auto-detects whether standard WhatsApp (`com.whatsapp`), WhatsApp Business (`com.whatsapp.w4b`), or both are installed on device, launching single installations instantly without unnecessary prompt dialogs.
- **In-App Account Chooser**: Displays a dedicated Material 3 choice dialog with optional "Remember choice" preferences when both WhatsApp Personal and Business apps are present.
- **Default WhatsApp Account Settings**: Reconfigurable Default WhatsApp Account control added to Settings > Advanced Tools (`Always Ask`, `WhatsApp`, `Business`).
- **10-Language Parity & Package Visibility**: Full localized translation parity across all 10 supported languages and AndroidManifest `<queries>` declarations for Android 11+ package visibility.

---

## [1.7.0] - 2026-10-19

### Cross-OEM Call Waiting & Telephony Reliability
- **Universal Call-Waiting Notification Fix**: Resolved cross-device issue where tapping incoming call-waiting (second incoming call while already in an active call) notifications redirected to Google Dialer or OEM dialer instead of Secure Dialer. Configured call-waiting notifications to use a standard high-priority `BigTextStyle` notification builder with explicit pending intents and `FLAG_ACTIVITY_REORDER_TO_FRONT`, preventing third-party dialer hijacking across all Android ROMs and device manufacturers (Samsung, Xiaomi, Pixel, OnePlus, Motorola).
- **Direct Telephony In-App Routing**: Tapping a call-waiting banner cleanly raises Secure Dialer to the foreground with seamless swap, hold, merge, or dismiss actions.
- **Obtainium & Release Metadata Parity**: Bumped app `versionCode` to 15 and `versionName` to 1.7.0 with matching release pipeline targets for seamless Obtainium auto-updates and direct APK distribution.

---

## [1.6.0] - 2026-09-28

### Outgoing Caller ID (CLIR) Privacy
- **Outgoing Number Masking (CLIR)**: Added a master toggle to withhold Caller ID on outgoing calls so recipients see Private/Unknown number.
- **Carrier Standards & Custom Prefix**: Built-in support for global carrier prefixes including `#31#` (GSM standard), `*67` (US & Canada), `141` (UK), `1831` (Japan), and full custom prefix input.
- **Hardware SIM Settings Direct Shortcut**: Added a direct launcher button to open Android's native SIM Calling Accounts screen for hardware-level carrier caller ID configuration.
- **Emergency Number Safety Guarantee**: Automated bypass protocol ensures emergency service calls (`911`, `112`, `999`, etc.) are never prepended with carrier codes and always broadcast subscriber telemetry to first responders.

### Call Recording Engine Hardening
- **Idempotent Recording Lifecycle**: Implemented atomic state tracking (`AtomicBoolean`) preventing race condition crashes between UI disposal and telephony teardown.
- **Decoupled Database Persistence**: Decoupled Room database insertion from `InCallService` lifecycle, ensuring finished recordings are 100% saved even after rapid call teardown.
- **Safe Container Finalization**: Added graceful MediaRecorder buffer flushes before storage auto-deletion checks to prevent ghost or truncated recordings.
- **Self-Healing Storage Recovery**: Opening Call Recordings settings automatically discovers and indexes any orphaned `.m4a` files on disk with zero data loss.
- **Runtime Audio Permission Flow**: Explicit Android microphone permission orchestration with non-intrusive user prompts.

---

## [1.5.0] - 2026-09-09

### Localization & Multi-Language Parity
- **100% Multi-Language Coverage**: Full 1:1 translation synchronization across all 8 supported languages (English, Polish, German, Spanish, French, Hindi, Japanese, Portuguese, Arabic).
- **String Format Specifier Precision**: Standardized all positional tokens (`%1$s`, `%1$d`) across all locales for rock-solid runtime stability.

### Contacts & Detail Improvements
- **Storage Account Badges**: Visual indicators on contact cards displaying account origin (Google Account, Phone Local, or SIM card).
- **Contact Actions**: Quick copy phone number to clipboard, open address in Maps, and one-tap direct email actions.
- **Multiple Phone Numbers**: Contact summaries now display multi-number counts and labels clearly.

### Call Experience & Reliability
- **Call Ended Notification & Status**: Clear status indicators when remote parties disconnect.
- **Call Notes Counter**: Dynamic count badges on contacts with saved call notes.
- **Flip to Silence**: Improved proximity sensor handling and call silencing stability.

---

## [1.4.0] - 2026-08-24

### Settings, Features & UI Improvements
- **Improved Settings & UI Appearance**: Refined settings navigation, visual hierarchy, and Material 3 design layout for a cleaner, modern look.
- **Contact Source Selection**: Added full support for selecting and managing contact sources (Device Contacts, Custom Secure Contacts, or both).
- **Enhanced Existing Features & Security**: Upgraded core call handling mechanisms, data encryption controls, and local privacy safeguards.
- **Expanded Feature Controls**: Introduced granular configuration toggles and enhanced controls across application preferences and call management features.

---

## [1.3.0] - 2026-08-06

### Architecture & APK Splits
- **Multi-ABI APK Splits**: Added architecture-specific splits (`arm64-v8a`, `armeabi-v7a`, `x86_64`, and universal) to keep download sizes tiny, fast to install, and optimized for different phone processors.

### Navigation & Back-Gesture Polish
- **Predictive System Back Support**: Added Compose `BackHandler` hooks across active calls, call log details, and settings sub-menus so swiping back navigates cleanly step-by-step without accidentally closing the app.

### Button Contrast & Dynamic Theming
- **High-Contrast Call Controls**: Redesigned calling and call-answer buttons in a clean, recognizable green, and hang-up / decline buttons in a crisp red.
- **Adaptive Contrast Engine**: Tuned button luminance so actions remain clear and readable across Light mode, AMOLED Dark mode, and Material You dynamic color themes.

---

## [1.2.0] - 2026-07-25

### Material 3 Expressive & UI Polish
- **Material 3 Expressive Design**: Upgraded typography, rounded container cards, and subtle elevation surfaces for a modern, fluid experience.
- **Clean Avatar Initials**: Replaced heavy image placeholders with lightweight, high-contrast typography initials for fast visual scanning.
- **Larger, Comfortable Dialpad**: Increased touch target sizes and fine-tuned keypad ergonomics for comfortable one-handed dialing.

### Multi-Language Support
- **7 Complete Translations**: Added full localization for English, Spanish, German, Hindi, Arabic, Portuguese, and Japanese with native RTL layout handling.

### Search & Filtering
- **Recents Filter Chips**: Filter call history by **All**, **Missed**, **Dialed**, and **Received** calls with one tap.
- **Contacts & Starred Contacts**: Quick filter tabs for All Contacts and Favorites.
- **In-Dialpad Search**: Real-time T9 name and number search directly as you type numbers on the dialpad.
- **CNAP Carrier Name Delivery**: Display carrier-provided caller names for incoming and active calls.

### Smooth 120Hz Scrolling & Fluid Animations
- **Optimized LazyLists**: Set explicit `contentType` keys across call logs and contacts for stutter-free 120Hz scrolling on high refresh rate screens.
- **Spring Navigation Physics**: Tuned bottom navigation bar tab transitions with natural spring physics.

---

## [1.1.0] - 2026-07-15

### Enhancements
- **Keyboard Auto-Dismissal**: Automatically hide the on-screen soft keyboard the moment an outgoing call is placed to keep the call screen clean and unobstructed.
- **Screen Guard Stability**: Smooth transition between locked screen overlays and active in-call screens.

---

## [1.0.2] - 2026-07-10

### Added
- **Favorites Tab**: Dedicated bottom bar tab for quickly calling starred and frequent contacts.
- **Call Log Sync & Deletion**: Fixed call log deletion so clearing an item deletes it from both internal encrypted storage and the system call log resolver without ghost reappearing entries.
- **Accurate Call Notifications**: Fixed active notification tags so incoming call banners only fire during `STATE_RINGING`.

---

## [1.0.1] - 2026-07-09

### Improvements & Fixes
- **Call Timer Accuracy**: Call duration timer now starts ticking only after the call is actually answered (`STATE_ACTIVE`), not while ringing or dialing.
- **Sticky Date Headers**: Grouped recent calls into clean "Today", "Yesterday", and "Older" date buckets.
- **Alphabet Fast Scroller**: Added vertical alphabet drag scroller with tactile haptics to quickly jump through long contact lists.

---

## [1.0.0] - 2026-07-09

### Initial Release
- Built from scratch using modern Kotlin & Jetpack Compose (Material 3).
- Full InCallService and Telecom integration as default phone handler.
- 100% offline architecture with zero internet permissions.
- SQLCipher AES-256 encrypted local database with Android KeyStore master key.
- Offline spam call blocking using native CallScreeningService.
- Built-in Fake Call simulator for escaping awkward situations.
