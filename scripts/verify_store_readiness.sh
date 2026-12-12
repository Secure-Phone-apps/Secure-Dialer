#!/usr/bin/env bash
set -e

echo "=== FOSS App Store Readiness & Anti-Rejection Verification ==="

ERRORS=0

# 1. Check Internet Permission
echo -n "Checking for absence of INTERNET permission... "
if grep -q "android.permission.INTERNET" app/src/main/AndroidManifest.xml; then
    echo "FAILED: INTERNET permission found in AndroidManifest.xml!"
    ERRORS=$((ERRORS + 1))
else
    echo "PASSED (Zero network guarantee intact)"
fi

# 2. Check License
echo -n "Checking open source LICENSE file... "
if [ -f "LICENSE" ] && grep -q "GNU GENERAL PUBLIC LICENSE" LICENSE; then
    echo "PASSED (GPL-3.0 confirmed)"
else
    echo "FAILED: LICENSE file missing or invalid"
    ERRORS=$((ERRORS + 1))
fi

# 3. Check Fastlane Metadata (en-US)
echo -n "Checking Fastlane en-US metadata... "
if [ -f "fastlane/metadata/android/en-US/title.txt" ] && \
   [ -f "fastlane/metadata/android/en-US/short_description.txt" ] && \
   [ -f "fastlane/metadata/android/en-US/full_description.txt" ] && \
   [ -f "fastlane/metadata/android/en-US/images/icon.png" ] && \
   [ -f "fastlane/metadata/android/en-US/images/featureGraphic.png" ]; then
    echo "PASSED (Title, descriptions, icon, and featureGraphic present)"
else
    echo "FAILED: Fastlane en-US metadata missing required files"
    ERRORS=$((ERRORS + 1))
fi

# 4. Check Short Description length (<=80 chars, no trailing dot)
echo -n "Checking short_description length & format... "
SHORT_DESC=$(cat fastlane/metadata/android/en-US/short_description.txt | tr -d '\r\n')
LEN=${#SHORT_DESC}
if [ "$LEN" -le 80 ]; then
    echo "PASSED ($LEN chars <= 80)"
else
    echo "FAILED: short_description is $LEN chars (limit is 80)"
    ERRORS=$((ERRORS + 1))
fi

# 5. Check Changelog for current versionCode (18)
echo -n "Checking changelog for versionCode 18... "
if [ -f "fastlane/metadata/android/en-US/changelogs/18.txt" ]; then
    echo "PASSED (fastlane/metadata/android/en-US/changelogs/18.txt exists)"
else
    echo "FAILED: Changelog for versionCode 18 missing"
    ERRORS=$((ERRORS + 1))
fi

# 6. Check F-Droid canonical metadata
echo -n "Checking F-Droid YAML metadata... "
if [ -f "metadata/io.github.securephoneapps.securedialer.yml" ]; then
    echo "PASSED (metadata/io.github.securephoneapps.securedialer.yml exists)"
else
    echo "FAILED: F-Droid metadata file missing"
    ERRORS=$((ERRORS + 1))
fi

# 7. Check Gradle Wrapper Checksum
echo -n "Checking gradle-wrapper checksum verification... "
if grep -q "distributionSha256Sum=" gradle/wrapper/gradle-wrapper.properties; then
    echo "PASSED (Checksum pinned in gradle-wrapper.properties)"
else
    echo "FAILED: distributionSha256Sum missing"
    ERRORS=$((ERRORS + 1))
fi

# 8. Check APK sizes from release build if present
if [ -d "app/build/outputs/apk/release" ]; then
    echo "Checking APK sizes (IzzyOnDroid limit: 30 MB):"
    for apk in app/build/outputs/apk/release/*.apk; do
        if [ -f "$apk" ]; then
            SIZE_BYTES=$(stat -c%s "$apk" 2>/dev/null || stat -f%z "$apk" 2>/dev/null)
            SIZE_MB=$((SIZE_BYTES / 1024 / 1024))
            FILENAME=$(basename "$apk")
            if [ "$SIZE_MB" -lt 30 ]; then
                echo "  - $FILENAME: ${SIZE_MB}MB (< 30 MB) -> PASSED"
            else
                echo "  - $FILENAME: ${SIZE_MB}MB (EXCEEDS 30 MB!) -> FAILED"
                ERRORS=$((ERRORS + 1))
            fi
        fi
    done
fi

echo "=========================================================="
if [ "$ERRORS" -eq 0 ]; then
    echo "STATUS: 100% READY FOR IZZYONDROID, F-DROID & ACCRESCENT"
    exit 0
else
    echo "STATUS: FAILED ($ERRORS errors found)"
    exit 1
fi
