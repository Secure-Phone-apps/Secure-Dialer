# Submission Templates & Checklists for FOSS Catalogs

---

## 1. Pre-Submission Trust & Compliance Checklist (F-Droid & IzzyOnDroid)

- [x] **Open-Source License:** `LICENSE` is GNU GPL-3.0 (`GPL-3.0-or-later`), SPDX headers included in source files.
- [x] **Zero Network / Tracker Guarantees:** `android.permission.INTERNET` and `android.permission.RECORD_AUDIO` physically omitted from `AndroidManifest.xml`.
- [x] **Zero Proprietary Dependencies & Reproducible Builds:** No Google Play Services, Firebase, closed-source analytics, or prebuilt proprietary binaries. `dependenciesInfo` disabled (`includeInApk = false`, `includeInBundle = false`), `vcsInfo { include = false }`, `ArtProfile` tasks disabled, `distributionSha256Sum` pinned in `gradle-wrapper.properties`, and 16 KB uncompressed `jniLibs` packaging enabled.
- [x] **Canonical Build Repositories:** `settings.gradle.kts` strictly uses `google()` and `mavenCentral()` (CI rate-limit mirror is isolated to `.github/central-mirror.gradle`).
- [x] **Fastlane Metadata Ready (11 Locales):** `/fastlane/metadata/android/` includes `en-US` plus 10 localized listings (`ar`, `de-DE`, `es-ES`, `fr-FR`, `hi-IN`, `ja-JP`, `pl-PL`, `pt-BR`, `tr-TR`, `zh-CN`) with `title.txt` (≤30 chars), `short_description.txt` (≤80 chars, no trailing period), `full_description.txt` (≤4000 chars), `changelogs/<versionCode>.txt` (≤500 chars), 512×512 `icon.png`, 1024×500 `featureGraphic.png`, and `phoneScreenshots/` (`960×1920`, aspect ratio 2.0:1).
- [x] **30 MB Per-APK Limit (IzzyOnDroid) & Certificate Pinning:** Per-ABI splits (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`) keep downloadable APKs compact; release workflow enforces real keystore secrets (`KEYSTORE_BASE64`, never `debug.keystore`) and publishes `signing-certificate-sha256.txt` for **AppVerifier**.
- [ ] **GitHub Release Tag:** Run **Android Release** GitHub Actions workflow (`v2.0.1`) after setting repository signing secrets.

---

## 2. IzzyOnDroid Status (Codeberg)

Tracker: https://codeberg.org/IzzyOnDroid/repodata (closed reference: `#361`)

> **Policy Note:** IzzyOnDroid enforces a strict **App Inclusion AI Policy** that declines apps whose source code was substantially or predominantly generated using LLM/AI tools (`llm` / `substantial` labels). Do not re-submit unless the codebase satisfies IzzyOnDroid's human-authored source policy. Distribute via **Official F-Droid (`fdroid/rfp`)**, **Obtainium**, **Accrescent**, and **GitHub Releases** instead.

```yaml
App Name: Secure Dialer
Application ID: io.github.securephoneapps.securedialer
License: GPL-3.0-or-later
Source Code Repo: https://github.com/Secure-Phone-apps/Secure-Dialer
Issue Tracker: https://github.com/Secure-Phone-apps/Secure-Dialer/issues
Website: https://secure-phone-apps.github.io/Secure-Dialer/
Changelog: https://github.com/Secure-Phone-apps/Secure-Dialer/releases
Fastlane Metadata: fastlane/metadata/android (en-US, ar, de-DE, es-ES, fr-FR, hi-IN, ja-JP, pl-PL, pt-BR, tr-TR, zh-CN)
AntiFeatures: None
Minimum SDK: 28 (Android 9.0)
Categories: Phone & SMS, Security
APK Source: GitHub Releases (per-ABI APKs under 30 MB; e.g., secure-dialer-v2.0.0-arm64-v8a.apk)
Reproducible Builds Notes:
  - Uses standard Gradle build (`gradle :app:assembleRelease`)
  - `dependenciesInfo` disabled (`includeInApk = false`, `includeInBundle = false`)
  - `vcsInfo { include = false }` and `ArtProfile` disabled for byte-for-byte determinism
  - `distributionSha256Sum` pinned in `gradle/wrapper/gradle-wrapper.properties`
  - Zero INTERNET permission, zero telemetry, zero proprietary SDKs
```

---

## 3. Official F-Droid (`rfp` / `fdroiddata`) Metadata Template

Submit an RFP at: https://gitlab.com/fdroid/rfp/-/issues/new (or open an MR against `fdroiddata`)

```yaml
Categories:
  - Phone & SMS
  - Security
License: GPL-3.0-or-later
AuthorName: Secure-Phone-apps
WebSite: https://secure-phone-apps.github.io/Secure-Dialer/
SourceCode: https://github.com/Secure-Phone-apps/Secure-Dialer
IssueTracker: https://github.com/Secure-Phone-apps/Secure-Dialer/issues
Changelog: https://github.com/Secure-Phone-apps/Secure-Dialer/blob/main/CHANGELOG.md

AutoName: Secure Dialer
Summary: 100% offline, zero-internet FOSS Android dialer & encrypted contacts manager

RepoType: git
Repo: https://github.com/Secure-Phone-apps/Secure-Dialer.git

Builds:
  - versionName: 2.0.1
    versionCode: 19
    commit: v2.0.1
    subdir: app
    gradle:
      - yes

AutoUpdateMode: Version
UpdateCheckMode: Tags
CurrentVersion: 2.0.1
CurrentVersionCode: 19
```

---

## 4. Accrescent Store Packaging (`.apks` APK Set)

Accrescent rejects monolithic `.apk` files and debug certificates; it requires a signed split `.apks` archive generated via `bundletool`, supporting 64-bit ABIs alongside 32-bit (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`), single-signer APK Signature Scheme v2/v3, and a `512x512` PNG icon (`fastlane/metadata/android/en-US/images/icon.png`):

```bash
# 1. Build clean Android App Bundle (.aab) — splits.abi is automatically skipped for bundle tasks
./gradlew :app:bundleRelease

# 2. Generate Accrescent-compatible split APK set (.apks) signed with your release keystore
bundletool build-apks \
  --bundle=app/build/outputs/bundle/release/app-release.aab \
  --output=secure-dialer-2.0.1.apks \
  --ks=my-upload-key.jks \
  --ks-pass=env:KEYSTORE_PASSWORD \
  --ks-key-alias="$KEY_ALIAS" \
  --key-pass=env:KEY_PASSWORD
```

* **Note on Permissions:** Secure Dialer uses only least-privilege telephony permissions (`InCallService`, `CallScreeningService`, optional `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, and `SCHEDULE_EXACT_ALARM`) with zero `INTERNET`, `RECORD_AUDIO`, or location permissions.

---

## 5. AppVerifier & Obtainium Cryptographic Pinning

Every GitHub Release attaches `signing-certificate-sha256.txt` alongside `checksums.txt`, and users can view and copy the live runtime certificate SHA-256 directly inside **Settings → About & License**.

---

## 6. Awesome-Android-FOSS & Awesome-Privacy Snippets

Add this line under the **Phone / Communication** section in relevant Awesome lists:

```markdown
- [Secure Dialer](https://github.com/Secure-Phone-apps/Secure-Dialer) - 100% offline, zero-internet-permission Android dialer and encrypted Private Contacts Vault with T9 search, offline spam blocking, SQLCipher + Direct Boot cryptography, and 600k PBKDF2 backups.
```
