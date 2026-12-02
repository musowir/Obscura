# Obscura — Private Encrypted Media Vault

Obscura is an offline-only encrypted photo and video vault for Android built with Kotlin and Jetpack Compose. Imported or captured media is encrypted immediately into sharded extensionless containers under `noBackupFilesDir`, indexed in an encrypted SQLCipher catalog, and decrypted only in memory while unlocked.

---

## Implemented Security & Feature Architecture

1. **Key Hierarchy & Argon2id Slots**: Passcodes stretch via RFC 9106 Argon2id (64 MiB memory, 3 iterations) combined with HKDF-SHA256 to wrap a random 256-bit Vault Master Key (`VaultContainerManager`, `VaultKeyHeader`, `KeySlot`). Primary (`vault_0`) and Decoy (`vault_1`) containers share identical disk layout with no decoy markers in headers or preferences.
2. **Hardware Keystore Binding**: Biometric unlock uses Android Keystore AES-256-GCM keys requiring per-use `BIOMETRIC_STRONG` `BiometricPrompt.CryptoObject` authorization, falling back gracefully from StrongBox to TEE (`KeystoreManager`, `KeystoreDiagnostic`). Lock-screen removal invalidation is handled explicitly via `VaultKeyLostException`.
3. **Segmented Streaming Encryption (`StreamingContainerV2`)**: Built on Google Tink `AesGcmHkdfStreaming` (64 KiB segments, AES-256-GCM per-segment authentication, AAD bound to `mediaId`, coarse bucket padding). Videos stream and scrub in O(1) memory through `EncryptedMediaDataSource`.
4. **Encrypted Catalog & Recovery**: Catalog tables, album links, and thumbnails reside inside a `sqlcipher-android` database keyed with an HKDF subkey derived from the VMK (`CatalogRecoveryManager`, `CatalogDatabase`), with encrypted snapshot fallback (`catalog.enc`, `albums.enc`) and 30-day Recently Deleted retention.
5. **Zero Network & Clean Privacy Surfaces**: No `INTERNET` permission in the merged manifest, `allowBackup="false"`, `FLAG_SECURE` + blank recent-apps privacy mask, immediate `onActivityStopped` VMK buffer zeroization (`VaultKeyMaterial`), and lossless EXIF/GPS/IPTC stripping on export (`ExifStripper`).
6. **Direct-to-Vault Camera & Privacy Utilities**: In-app Camera2 photo/video capture (`PrivateCameraScreen`), OS Move-on-import prompt, encrypted Break-In Detection (`SilentIntruderCapture`, `IntruderLogManager`), one-time 256-bit Recovery Key backup/restore (`VaultBackupManager`), and neutral launcher icon aliases (`LauncherAliasManager`).

---

## Automated Verification & Test Coverage

Unit tests under `app/src/test/` verify:
- Argon2id + HKDF key slot wrapping, passcode changes, and decoy isolation (`KeySlotHierarchyTest.kt`, `HkdfTest.kt`)
- `StreamingContainerV2` round trips, tamper/truncation/reordering failure, 4 GB streaming memory bounds, and random-access seek (`StreamingContainerV2Test.kt`)
- `BlobStore` atomic writes, crypto-erase, and orphan reconciliation (`BlobStoreTest.kt`)
- `CatalogDatabase` schema/recovery integrity (`CatalogDatabaseTest.kt`)
- `AttemptLimiter` monotonic + HMAC delay persistence (`AttemptLimiterTest.kt`)
- `VaultSessionManager` buffer zeroization and exemption tokens (`VaultSessionManagerTest.kt`)
- `PasscodePolicy` and `LegacyInstallDetector` (`PasscodePolicyTest.kt`, `LegacyInstallDetectorTest.kt`)
- `VaultBackupManager`, `IntruderLogManager`, and `ExifStripper` (`VaultBackupManagerTest.kt`, `IntruderLogManagerTest.kt`, `ExifStripperTest.kt`)

Android instrumentation tests under `app/src/androidTest/` cover SQLCipher encryption/wrong-key rejection (`CatalogSqlCipherInstrumentedTest.kt`), Keystore hardware diagnostics & key loss (`KeystoreHardwareInstrumentedTest.kt`), and background stop lock timing (`VaultSessionBackgroundLockInstrumentedTest.kt`).

### Build & Audit Commands

```bash
# Run JVM unit tests
./gradlew testDebugUnitTest

# Build debug, androidTest, and minified release artifacts
./gradlew assembleDebug compileDebugAndroidTestKotlin assembleRelease

# Run release manifest & security log audit
bash tools/release_check.sh

# Run leak audit scanner test harness
bash tools/test_leak_audit.sh
```
