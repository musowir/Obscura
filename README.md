# Obscura — Ultra-Private Encrypted Media Vault

Obscura is an offline encrypted media sanctuary for Android. All imported assets are immediately encrypted with authenticated AES-256-GCM AEAD and stored as extensionless binary blobs in private internal storage.

---

## 1. Security Architecture

1. **Authenticated Encryption**: Assets are encrypted using AES-256-GCM with a unique 96-bit initialization vector (`SecureRandom`) per file and 128-bit authentication tag.
2. **Key Protection**: Master keys are kept in volatile memory only while unlocked and wrapped via hardware-backed Android Keystore keys requiring biometric authentication.
3. **Strictly Offline**: `android.permission.INTERNET` is completely absent from the manifest. Zero network traffic, zero analytics, zero telemetry.
4. **Zero Storage Permissions**: Import uses the modern Android Photo Picker (`GetMultipleContents`) and Storage Access Framework (SAF); broad external storage permissions are never requested.
5. **Zero Plaintext Disk Leakage**: Files are decrypted directly in memory during active viewing; buffers are wiped (`Arrays.fill(bytes, 0)`) when views are disposed.
6. **Screen Privacy**: `FLAG_SECURE` blocks external screenshots and blinds the OS recent-apps task switcher.
7. **Plausible Deniability**: Dual-vault architecture allows configuring a secondary decoy passcode that unlocks an isolated dummy vault.

---

## 2. Technical Specifications

- **Language & Runtime**: Kotlin 1.9+ with Jetpack Compose
- **Compile SDK**: 34 (Android 14)
- **Target SDK**: 34
- **Min SDK**: 29 (Android 10)
- **Code Optimization**: R8 shrinking and obfuscation enabled for release builds
- **Test Suite**: Automated unit tests for cryptographic primitives and key derivation (`CryptoEngineTest.kt`)
- **Release Verification**: `tools/release_check.sh` enforces manifest air-gapping, backup disabling, and zero-plaintext logging rules

---

## 3. Building and Testing

Run unit tests:
```bash
./gradlew testDebugUnitTest
```

Run security and release audit:
```bash
bash tools/release_check.sh
```

Build debug and release APKs:
```bash
./gradlew assembleDebug assembleRelease
```
