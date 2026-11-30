#!/usr/bin/env bash
#
# Test harness for tools/leak_audit.sh
# Verifies that leak_audit.sh passes on clean directories and
# reliably fails when unencrypted media, EXIF headers, or passcodes are planted.
#
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
LEAK_AUDIT="$SCRIPT_DIR/leak_audit.sh"

TEST_SANDBOX=$(mktemp -d)
trap 'rm -rf "$TEST_SANDBOX"' EXIT

echo "[+] Initializing clean simulated app data sandbox in $TEST_SANDBOX..."
mkdir -p "$TEST_SANDBOX/cache"
mkdir -p "$TEST_SANDBOX/code_cache"
mkdir -p "$TEST_SANDBOX/shared_prefs"
mkdir -p "$TEST_SANDBOX/databases"
mkdir -p "$TEST_SANDBOX/no_backup/blobs/3a"

# Write dummy encrypted binary blob (random bytes without media signatures)
python3 -c "import os; open('$TEST_SANDBOX/no_backup/blobs/3a/3af1928374', 'wb').write(os.urandom(65536))"

# Write legitimate clean preferences file
cat <<EOF > "$TEST_SANDBOX/shared_prefs/obscura_prefs.xml"
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="is_anti_screenshot" value="true" />
    <int name="auto_lock_timeout" value="0" />
</map>
EOF

echo "--- Test 1: Baseline Clean Directory ---"
if bash "$LEAK_AUDIT" --dir "$TEST_SANDBOX"; then
    echo "  [PASS] Clean sandbox correctly passed leak audit."
else
    echo "  [FAIL] Clean sandbox unexpectedly failed leak audit."
    exit 1
fi

echo "--- Test 2: Deliberate Unencrypted JPEG Leak in Cache ---"
# Plant JPEG SOI marker (\xFF\xD8\xFF\xE0)
printf '\xff\xd8\xff\xe0\x00\x10JFIF\x00\x01\x01\x01\x00\x48\x00\x48\x00\x00' > "$TEST_SANDBOX/cache/leak_thumbnail.jpg"

set +e
output=$(bash "$LEAK_AUDIT" --dir "$TEST_SANDBOX" 2>&1)
exit_code=$?
set -e

if [[ $exit_code -ne 0 ]] && echo "$output" | grep -q "Found JPEG image"; then
    echo "  [PASS] Leaked JPEG was correctly caught by leak audit (failed with exit code $exit_code)."
else
    echo "  [FAIL] Leaked JPEG was NOT caught! (exit code: $exit_code)"
    exit 1
fi
rm -f "$TEST_SANDBOX/cache/leak_thumbnail.jpg"

echo "--- Test 3: Deliberate Plaintext Passcode Leak in Shared Preferences ---"
cat <<EOF > "$TEST_SANDBOX/shared_prefs/leaked_pref.xml"
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="user_pin">123456</string>
</map>
EOF

set +e
output=$(bash "$LEAK_AUDIT" --dir "$TEST_SANDBOX" --passcodes "123456" 2>&1)
exit_code=$?
set -e

if [[ $exit_code -ne 0 ]] && echo "$output" | grep -q "PASSCODE/SECRET LEAK"; then
    echo "  [PASS] Leaked passcode in shared_prefs was correctly caught (exit code $exit_code)."
else
    echo "  [FAIL] Leaked passcode was NOT caught! (exit code: $exit_code)"
    exit 1
fi
rm -f "$TEST_SANDBOX/shared_prefs/leaked_pref.xml"

echo "--- Test 4: Deliberate EXIF Header Leak ---"
printf 'Exif\x00\x00II*\x00\x08\x00\x00\x00' > "$TEST_SANDBOX/cache/exif_leak.bin"

set +e
output=$(bash "$LEAK_AUDIT" --dir "$TEST_SANDBOX" 2>&1)
exit_code=$?
set -e

if [[ $exit_code -ne 0 ]] && echo "$output" | grep -q "EXIF metadata header"; then
    echo "  [PASS] Leaked EXIF header was correctly caught (exit code $exit_code)."
else
    echo "  [FAIL] Leaked EXIF header was NOT caught! (exit code: $exit_code)"
    exit 1
fi
rm -f "$TEST_SANDBOX/cache/exif_leak.bin"

echo "--- Test 5: Deliberate Secret Leak in Logcat ---"
LOGCAT_DUMP="$TEST_SANDBOX/test_logcat.log"
cat <<EOF > "$LOGCAT_DUMP"
11-30 04:00:01.123 1024 1024 D Obscura: Starting activity
11-30 04:00:02.456 1024 1024 E Obscura: Plaintext passcode leak detected: TestPasscode123!
11-30 04:00:03.789 1024 1024 D Obscura: Activity stopped
EOF

set +e
output=$(bash "$LEAK_AUDIT" --dir "$TEST_SANDBOX" --logcat "$LOGCAT_DUMP" --passcodes "TestPasscode123!" 2>&1)
exit_code=$?
set -e

if [[ $exit_code -ne 0 ]] && echo "$output" | grep -q "LOGCAT LEAK"; then
    echo "  [PASS] Leaked passcode in logcat was correctly caught (exit code $exit_code)."
else
    echo "  [FAIL] Leaked logcat passcode was NOT caught! (exit code: $exit_code)"
    exit 1
fi
rm -f "$LOGCAT_DUMP"

echo "--- Test 6: Final Clean Verification ---"
if bash "$LEAK_AUDIT" --dir "$TEST_SANDBOX"; then
    echo "  [PASS] Clean sandbox verified clean."
else
    echo "  [FAIL] Final clean verification failed."
    exit 1
fi

echo "=================================================="
echo "    ALL LEAK AUDIT TEST HARNESS CHECKS PASSED     "
echo "=================================================="
