# Obscura — Private Encrypted Media Vault

Obscura is an offline-only encrypted photo and video vault for Android built with Kotlin and Jetpack Compose. Imported or captured media is encrypted immediately into sharded extensionless containers under `noBackupFilesDir`, indexed in an encrypted SQLCipher catalog, and decrypted only in memory while unlocked.

> **Verification policy:** No doc claim is asserted as measured on physical hardware unless recorded after a real-device test run. Every cryptographic and security behavior below maps directly to automated JVM/Android tests or a pending physical-device checklist in [docs/manual-tests.md](docs/manual-tests.md).

---

## Implemented Security Properties & Verifying Tests

1. **Key Hierarchy, Argon2id Slots & OOM Recovery**:
   - Passcodes stretch via RFC 9106 Argon2id (64 MiB default calibrated via `Argon2KeyDerivation.calibrate()`, catching `OutOfMemoryError` into `Argon2OutOfMemoryException` on unlock as well as calibration) combined with HKDF-SHA256 to wrap a random 256-bit Vault Master Key (`VaultContainerManager`, `VaultKeyHeader`, `KeySlot`).
   - Verified by: `KeySlotHierarchyTest.kt`, `HkdfTest.kt`, `Argon2OomTest.kt`.
2. **OS Credential-Bound Device Secret & Lock-Screen Removal Policy (`D1` Option 1)**:
   - Device secret key (`obscura_device_secret_key_v3`) binds via Android Keystore `setUserAuthenticationParameters(30, AUTH_DEVICE_CREDENTIAL or AUTH_BIOMETRIC_STRONG)` on API 30+ (and 30s credential validity + `KeyguardManager.isDeviceSecure` on API 29) without invalidating on biometric enrollment changes (`setInvalidatedByBiometricEnrollment(false)`). Removing the OS lock screen destroys/invalidates the hardware key (`VaultKeyLostException`), refusing passcode unlock and directing the user to encrypted backup restore.
   - Biometric unlock (`obscura_vault_biometric_key_v2`) requires per-use `BIOMETRIC_STRONG` `CryptoObject` and stores/verifies target vault identity (`vault_0`) both adjacent to the wrapped key and inside authenticated GCM ciphertext. Configuring a decoy passcode disables and wipes biometrics (`D2`); enrollment is blocked while a user decoy is active, and removing the decoy restores eligibility.
   - Hardware security level (TEE vs StrongBox where hardware reports it) is probed dynamically at runtime via `KeystoreDiagnostic.runDiagnostic(context)` rather than assumed.
   - Verified by: `KeystoreManagerTest.kt`, `VaultContainerManagerTest.kt`, `KeystoreHardwareInstrumentedTest.kt` (`androidTest`), and `docs/manual-tests.md` (`Test 1–3`, physical iQOO Neo 9 Pro `pending device run`).
3. **Device-Bound Attempt Limiter (`obscura:limiter:v1`)**:
   - Escalating monotonic + wall-clock lockout delays are HMAC-SHA256 authenticated with a key derived via HKDF-SHA256 (`info = "obscura:limiter:v1"`) from the hardware device secret (`ObscuraApp`, `AttemptLimiter`). Legacy v1 state migrates cleanly preserving active lockouts, and tampering with `limiter.state` fails closed to maximum 3600s lockout.
   - Verified by: `AttemptLimiterTest.kt`.
4. **One-Time Recovery Key & Lossless Encrypted Backup (`D4`)**:
   - `VaultBackupManager` archives the VMK, blobs, SQLCipher database (including thumbnails, album memberships, wrapped per-file keys, favorites, tags, and trash state), and encrypted snapshots under a one-time 256-bit recovery key. Clipboard copying is omitted from the recovery key screen; users can print/PDF or save a QR image and must re-enter partial recovery-key blocks before exporting or leaving.
   - Verified by: `VaultBackupManagerTest.kt`, `BackupRestoreInstrumentedTest.kt` (`androidTest`, 200-item end-to-end wipe & clean restore; second-device run `pending device run`).
5. **Foreground WorkManager Import & Atomic Catalog/Blob Consistency (`D3`)**:
   - `MediaImportWorker` promotes to a `dataSync` foreground service with a `VISIBILITY_SECRET` neutral notification matching the active launcher alias (`LauncherAliasManager`), persists integer-only batch counts across interruption (`"N of M imported, reselect the remaining"` without writing URIs to disk), sweeps stale `.tmp` blobs, and rolls back blobs transactionally if SQLCipher writes fail.
   - Verified by: `ImportBatchRegistryTest.kt`, `MediaImportDurabilityTest.kt` (`androidTest`).
6. **Segmented Streaming AEAD & Bounded Image Memory**:
   - `StreamingContainerV2` (Tink `AesGcmHkdfStreaming`, 64 KiB segments, `mediaId` AAD binding, coarse 64 KiB padding), `EncryptedMediaDataSource` for Media3 video scrubbing, streaming EXIF/PNG metadata removal (`ExifStripper.stripMetadataStream`), downsampled decode + `BitmapRegionDecoder`, and streaming image edits (`ImageEditEngine.renderEditedToStream`, `VaultRepository.applyEditsStreaming`).
   - Verified by: `StreamingContainerV2Test.kt`, `EncryptedMedia3DataSourceTest.kt`, `BlobStoreTest.kt`, `ExifStripperTest.kt`, `StreamingImageAndExifInstrumentedTest.kt` (`androidTest`).
7. **Passcode Buffers, `FLAG_SECURE` & Accessibility Privacy**:
   - Passcode & recovery fields use wipeable `CharArray` buffers (`SecureSecretBuffer` / `SecurePasscodeInputField` with `IME_FLAG_NO_PERSONALIZED_LEARNING` and zero immutable `String` state). `FLAG_SECURE` + `SecureFlagPolicy.SecureOn` cover activities, dialogs, bottom sheets, camera, QR, and recovery UI; API 34+ views mark `ACCESSIBILITY_DATA_SENSITIVE_YES`.
   - Verified by: `LockScreenSecurityTest.kt`, `VaultSessionManagerTest.kt`, `VaultSessionBackgroundLockInstrumentedTest.kt` (`androidTest`), and `docs/manual-tests.md` (`Test 4–5`, physical iQOO Neo 9 Pro `pending device run`).
8. **Parser Fuzz Safety & Release Audits**:
   - Bounded untrusted-input parsers (`VaultKeyHeader.deserialize`, `StreamingContainerV2`, `VaultBackupManager.restoreEncryptedBackup`, `EncryptedMedia.parseCatalogSnapshotJson`) reject hostile length prefixes and malformed structures across 100,000 mutated inputs per parser.
   - Offline release manifest & leak checks verify no `INTERNET` permission, `allowBackup="false"`, and zero sensitive logging.
   - Verified by: `ParserFuzzTest.kt`, `CatalogSnapshotFuzzInstrumentedTest.kt` (`androidTest`), `CatalogDatabaseTest.kt`, `CatalogSqlCipherInstrumentedTest.kt` (`androidTest`), `PasscodePolicyTest.kt`, `IntruderLogManagerTest.kt`, `DuplicateDetectorTest.kt`, `tools/release_check.sh`, and `tools/test_leak_audit.sh`.

---

## Build & Audit Commands

```bash
# Run JVM unit tests (includes 400,000-input fuzz suite and OOM tests)
sh gradlew testDebugUnitTest --offline

# Build debug, androidTest, lint, and minified release artifacts
sh gradlew lintDebug assembleDebug compileDebugAndroidTestKotlin assembleRelease --offline

# Run release manifest & security log audit
bash tools/release_check.sh

# Run leak audit scanner test harness
bash tools/test_leak_audit.sh

# Install strict commit hooks and verify commit policy
bash tools/install_hooks.sh
bash tools/validate_commit.sh --all
```

See [docs/COMMIT_RULES.md](docs/COMMIT_RULES.md) for the enforced commit format, scope rules, and trailer requirements.
