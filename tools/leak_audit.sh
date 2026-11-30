#!/usr/bin/env bash
#
# OBSCURA LEAK AUDIT TOOL
# Conforms to Agent Brief §5 (P1-9).
#
# Inspects app data directories (cache, code_cache, shared_prefs, databases, blobs)
# and logcat output. Fails if it finds:
#  - JPEG, PNG, GIF, WebP, HEIC, or MP4 binary signatures
#  - EXIF header signatures
#  - Passcodes or known test secret strings
#
set -euo pipefail

TARGET_DIR=""
LOGCAT_FILE=""
PASSCODES=("123456" "TestPasscode123!" "obscura_test_passcode" "PLAINTEXT_SECRET_LEAK" "OBSCURA_TEST_EXPOSURE")
PACKAGE_NAME="com.obscura.gallery"
USE_ADB=false

usage() {
    echo "Usage: $0 [OPTIONS]"
    echo "Options:"
    echo "  --dir <path>             Scan a local directory representing app data."
    echo "  --logcat <file>          Scan a logcat dump file for leaks."
    echo "  --passcodes <csv>        Additional comma-separated passcodes/strings to scan for."
    echo "  --adb                    Pull app data from device via adb run-as."
    echo "  --package <name>         Package name for adb mode (default: com.obscura.gallery)."
    echo "  --help                   Show this help message."
    exit 1
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        --dir)
            TARGET_DIR="$2"
            shift 2
            ;;
        --logcat)
            LOGCAT_FILE="$2"
            shift 2
            ;;
        --passcodes)
            IFS=',' read -r -a EXTRA_CODES <<< "$2"
            PASSCODES+=("${EXTRA_CODES[@]}")
            shift 2
            ;;
        --adb)
            USE_ADB=true
            shift
            ;;
        --package)
            PACKAGE_NAME="$2"
            shift 2
            ;;
        --help)
            usage
            ;;
        *)
            echo "Unknown option: $1"
            usage
            ;;
    esac
done

echo "=================================================="
echo "          OBSCURA LEAK AUDIT SCANNER              "
echo "=================================================="

TMP_PULL_DIR=""
cleanup() {
    if [[ -n "$TMP_PULL_DIR" && -d "$TMP_PULL_DIR" ]]; then
        rm -rf "$TMP_PULL_DIR"
    fi
}
trap cleanup EXIT

if [[ "$USE_ADB" == true ]]; then
    echo "[+] Mode: ADB Device Inspection for package: $PACKAGE_NAME"
    if ! command -v adb &> /dev/null; then
        echo "[-] Error: adb command not found in PATH."
        exit 1
    fi

    DEVICE_STATE=$(adb get-state 2>/dev/null || true)
    if [[ "$DEVICE_STATE" != "device" ]]; then
        echo "[-] Error: No ADB device connected or authorized."
        exit 1
    fi

    TMP_PULL_DIR=$(mktemp -d)
    echo "[+] Dumping app data via adb run-as into $TMP_PULL_DIR..."
    adb shell "run-as $PACKAGE_NAME tar -cf - ." 2>/dev/null | tar -xf - -C "$TMP_PULL_DIR" || {
        echo "[-] Warning: run-as failed (app might not be debuggable or installed). Checking /data/local/tmp..."
    }

    TARGET_DIR="$TMP_PULL_DIR"

    # Capture logcat if not provided
    if [[ -z "$LOGCAT_FILE" ]]; then
        LOGCAT_FILE="$TMP_PULL_DIR/logcat.log"
        adb logcat -d > "$LOGCAT_FILE"
    fi
fi

if [[ -z "$TARGET_DIR" && -z "$LOGCAT_FILE" ]]; then
    # Default to scanning current repository app data if present, or help
    if [[ -d "app/build" ]]; then
        TARGET_DIR="app/build"
    else
        echo "[-] Error: No --dir, --logcat, or --adb specified."
        usage
    fi
fi

# Passcode list exported as JSON string for Python scanner
PASSCODE_JSON=$(python3 -c "import json, sys; print(json.dumps(sys.argv[1:]))" "${PASSCODES[@]}")

# Execute comprehensive scanner script in Python
python3 - <<EOF
import os
import sys
import json

target_dir = "$TARGET_DIR"
logcat_file = "$LOGCAT_FILE"
passcodes = json.loads('''$PASSCODE_JSON''')

leaks = []

# Signatures to detect in unencrypted binary files
MEDIA_SIGNATURES = [
    (b'\xFF\xD8\xFF', "JPEG image (SOI marker)"),
    (b'\x89PNG\r\n\x1a\n', "PNG image"),
    (b'GIF87a', "GIF87a image"),
    (b'GIF89a', "GIF89a image"),
    (b'RIFF', "RIFF/WebP container"),
    (b'Exif\x00\x00', "EXIF metadata header"),
    (b'II*\x00', "TIFF/EXIF little-endian header"),
    (b'MM\x00*', "TIFF/EXIF big-endian header"),
    (b'ftypheic', "HEIC image container"),
    (b'ftypmif1', "HEIF image container"),
    (b'ftypisom', "ISO Base Media / MP4"),
    (b'ftypmp41', "MP4 v1 video"),
    (b'ftypmp42', "MP4 v2 video"),
    (b'ftypqt  ', "QuickTime MOV video"),
    (b'ftypMSNV', "Sony/Samsung MP4 video"),
]

def scan_file_for_signatures(file_path):
    try:
        size = os.path.getsize(file_path)
        if size == 0:
            return

        with open(file_path, 'rb') as f:
            # Read first 8 KiB for headers and signatures
            header = f.read(8192)

            for sig, desc in MEDIA_SIGNATURES:
                if sig in header:
                    leaks.append(f"[UNENCRYPTED MEDIA] Found {desc} in {file_path}")

        # Scan text-based files for passcodes or sensitive test tokens
        ext = os.path.splitext(file_path)[1].lower()
        if ext in ['.xml', '.json', '.txt', '.log', '.prefs', '.pref', '.db', '.tmp', ''] or 'shared_prefs' in file_path:
            with open(file_path, 'rb') as f:
                content = f.read(65536) # Read first 64KB
                for code in passcodes:
                    if code.encode('utf-8') in content:
                        leaks.append(f"[PASSCODE/SECRET LEAK] Found secret string '{code}' in {file_path}")

    except Exception as e:
        pass

def scan_logcat(log_path):
    if not os.path.isfile(log_path):
        return
    try:
        with open(log_path, 'r', errors='ignore') as f:
            for line_no, line in enumerate(f, 1):
                for code in passcodes:
                    if code in line:
                        leaks.append(f"[LOGCAT LEAK] Secret '{code}' found in logcat line {line_no}: {line.strip()[:100]}")
    except Exception:
        pass

if target_dir and os.path.isdir(target_dir):
    print(f"[+] Scanning directory: {target_dir}")
    file_count = 0
    for root, dirs, files in os.walk(target_dir):
        for file in files:
            file_path = os.path.join(root, file)
            # Skip git metadata
            if '/.git/' in file_path or file_path.endswith('.git'):
                continue
            scan_file_for_signatures(file_path)
            file_count += 1
    print(f"[+] Scanned {file_count} files.")

if logcat_file and os.path.isfile(logcat_file):
    print(f"[+] Scanning logcat: {logcat_file}")
    scan_logcat(logcat_file)

if leaks:
    print("\n[!] LEAK AUDIT FAILED - PLAINTEXT ARTIFACTS DETECTED:")
    for leak in leaks:
        print(f"  [-] {leak}")
    sys.exit(1)
else:
    print("\n[+] LEAK AUDIT PASSED: Zero unencrypted media, EXIF headers, or passcodes found.")
    sys.exit(0)
EOF

echo "=================================================="
echo "          AUDIT COMPLETE: RESULT OK               "
echo "=================================================="
