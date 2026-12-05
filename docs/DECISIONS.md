# Architectural & Dependency Decisions Log

This file documents cryptographic, platform, and owner-resolved decisions (`D1`–`D4`) implemented in Workstream A.

---

## 1. Argon2id Key Derivation via BouncyCastle (`bcprov-jdk18on` 1.79)
- **What**: `Argon2BytesGenerator` (`ARGON2_id`, RFC 9106 v1.3, 64 MiB default calibrated per device via `Argon2KeyDerivation.calibrate()`, `parallelism = 1`).
- **OOM Recovery**: Both calibration and unlock wrap `init`/`generateBytes` against `OutOfMemoryError` (`Argon2OutOfMemoryException`), zeroizing passcode bytes and reporting a recoverable error cleanly.
- **Verification**: `Argon2OomTest`, `KeySlotHierarchyTest`.

## 2. Segmented Streaming AEAD via Google Tink (`com.google.crypto.tink` 1.7.0)
- **What**: `AesGcmHkdfStreaming` (64 KiB segments, 256-bit keys, HKDF-SHA256, `mediaId` AAD, coarse 64 KiB padding) via `StreamingContainerV2`.
- **Verification**: `StreamingContainerV2Test`, `EncryptedMedia3DataSourceTest`, `ParserFuzzTest`.

## 3. Encrypted Catalog Database via `sqlcipher-android` 4.5.4
- **What**: SQLCipher database via `CatalogRecoveryManager.defaultOpener`, keyed from the VMK HKDF `sqlCipherPassphrase` subkey, with WAL truncation checkpointing before backup and atomic media/album/thumbnail transactions.
- **Verification**: `CatalogDatabaseTest`, `CatalogSqlCipherInstrumentedTest`, `BackupRestoreInstrumentedTest`.

## 4. Owner Decision D1 (A1): Device-Secret Keystore Binding (Option 1)
- **Decision**: Bind `obscura_device_secret_key_v3` to `AUTH_DEVICE_CREDENTIAL | AUTH_BIOMETRIC_STRONG` with a `30`s authentication window on API 30+ (and 30s credential validity + `KeyguardManager.isDeviceSecure` on API 29), with `setInvalidatedByBiometricEnrollment(false)` so fingerprint enrollment changes do not lock out passcodes while lock-screen removal destroys the key.
- **Verification**: `KeystoreManagerTest`, `KeystoreHardwareInstrumentedTest`, manual script `Test 3` in `docs/manual-tests.md`.

## 5. Owner Decision D2 (A2): Biometric & Decoy Mutual Exclusion + Identity Binding
- **Decision**: Configuring a user decoy passcode disables biometrics and wipes `DEFAULT_BIOMETRIC_KEY_ALIAS` + wrapped biometric prefs with an explicit warning; biometric enrollment is blocked while a user decoy is active (tracked via fixed-size AES-GCM `meta.enc` in both vault dirs for disk indistinguishability); removing the decoy restores biometric eligibility.
- **Vault Identity**: `wrapPrimaryBiometricSecret` / `unwrapPrimaryBiometricSecret` store and check `vault_0` inside both `VaultPreferences` and authenticated biometric payload ciphertext.
- **Verification**: `KeystoreManagerTest`, `VaultContainerManagerTest`.

## 6. Device-Bound Attempt Limiter Key (`A3`)
- **Decision**: Replaced the legacy constant key with `AttemptLimiter.deriveDeviceBoundHmacKey(deviceSecret)` using HKDF-SHA256 label `obscura:limiter:v1`, wrapped under `obscura_limiter_wrap_key_v1` for passive startup availability and preserving active v1 lockouts via one-time anti-downgrade migration (`STATE_VERSION = 2`).
- **Verification**: `AttemptLimiterTest`.

## 7. Owner Decision D4 (A4): Recovery Key Clipboard Removal & End-to-End Restore
- **Decision**: Removed the clipboard copy button from `BackupRestoreScreen`; retain QR display, PNG save, and PDF print, require partial recovery-key block verification (`Block 1` + `Block 16`) before export/exit, and package VMK + blobs + SQLCipher DB (thumbnails, albums, wrapped keys, trash state).
- **Verification**: `VaultBackupManagerTest`, `BackupRestoreInstrumentedTest`.

## 8. Owner Decision D3 (A5): Foreground WorkManager Import Durability
- **Decision**: Promote `MediaImportWorker` via `ForegroundInfo(FOREGROUND_SERVICE_DATA_SYNC)` using a `VISIBILITY_SECRET` neutral notification matching `LauncherAliasManager`, track integer progress only (`batchId:imported:total`) across kills without persisting URIs, and atomically roll back failed catalog writes so zero orphan blobs persist.
- **Verification**: `ImportBatchRegistryTest`, `MediaImportDurabilityTest`.
