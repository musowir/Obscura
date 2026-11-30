#!/usr/bin/env bash
set -eo pipefail

echo "=================================================="
echo "    OBSCURA AUTOMATED SECURITY & RELEASE AUDIT    "
echo "=================================================="

PROJECT_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP_DIR="$PROJECT_ROOT/app"
MANIFEST="$APP_DIR/src/main/AndroidManifest.xml"

# Find release merged manifest if available, fallback to source manifest
RELEASE_MANIFEST="$APP_DIR/build/intermediates/merged_manifests/release/AndroidManifest.xml"
CHECK_MANIFEST="$MANIFEST"
if [ -f "$RELEASE_MANIFEST" ]; then
    CHECK_MANIFEST="$RELEASE_MANIFEST"
    echo "[+] Using merged release manifest: $CHECK_MANIFEST"
else
    echo "[+] Using source manifest: $CHECK_MANIFEST"
fi

ERRORS=0

echo "[1/6] Checking for INTERNET permission..."
if grep -E "<uses-permission[^>]*android:name=[\"']android\.permission\.INTERNET[\"']" "$CHECK_MANIFEST"; then
    echo "  [FAIL] INTERNET permission tag detected! Obscura must remain 100% air-gapped."
    ERRORS=$((ERRORS + 1))
else
    echo "  [PASS] Zero internet permissions found."
fi

echo "[2/6] Checking allowBackup..."
if grep -q 'android:allowBackup="false"' "$CHECK_MANIFEST"; then
    echo "  [PASS] allowBackup is strictly false."
else
    echo "  [FAIL] allowBackup must be false to prevent plaintext OS cloud leakage."
    ERRORS=$((ERRORS + 1))
fi

echo "[3/6] Checking release debuggable flag..."
if [ -f "$RELEASE_MANIFEST" ]; then
    if grep -q 'android:debuggable="true"' "$RELEASE_MANIFEST"; then
        echo "  [FAIL] android:debuggable is true in release build!"
        ERRORS=$((ERRORS + 1))
    else
        echo "  [PASS] Release manifest is not debuggable."
    fi
else
    echo "  [INFO] Merged release manifest not yet built; verifying source manifest..."
    if grep -q 'android:debuggable="true"' "$MANIFEST"; then
        echo "  [FAIL] android:debuggable is true in source manifest!"
        ERRORS=$((ERRORS + 1))
    else
        echo "  [PASS] Source manifest does not force debuggable."
    fi
fi

echo "[4/6] Checking usesCleartextTraffic..."
if grep -i 'usesCleartextTraffic="true"' "$CHECK_MANIFEST"; then
    echo "  [FAIL] usesCleartextTraffic must not be true."
    ERRORS=$((ERRORS + 1))
else
    echo "  [PASS] usesCleartextTraffic is not enabled."
fi

echo "[5/6] Checking for Log calls in crypto / keystore..."
LOG_CALLS=$(grep -rnE "\bLog\.[dievw]\(" "$APP_DIR/src/main/java/com/obscura/gallery/crypto" "$APP_DIR/src/main/java/com/obscura/gallery/core" 2>/dev/null || true)
if [ -n "$LOG_CALLS" ]; then
    echo "  [FAIL] Plaintext logging found in crypto/keystore modules:"
    echo "$LOG_CALLS"
    ERRORS=$((ERRORS + 1))
else
    echo "  [PASS] Zero Log.* calls in crypto and keystore modules."
fi

echo "[6/6] Checking for FLAG_SECURE setup..."
if grep -rn "FLAG_SECURE" "$APP_DIR/src/main/java/" >/dev/null; then
    echo "  [PASS] FLAG_SECURE screen privacy enforcement present."
else
    echo "  [FAIL] FLAG_SECURE screen privacy is missing from activity setup!"
    ERRORS=$((ERRORS + 1))
fi

echo "=================================================="
if [ "$ERRORS" -gt 0 ]; then
    echo "  AUDIT FAILED WITH $ERRORS ERROR(S)"
    echo "=================================================="
    exit 1
else
    echo "  AUDIT PASSED: ALL RELEASE CHECKS SATISFIED"
    echo "=================================================="
    exit 0
fi
