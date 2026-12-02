# Obscura Architecture & Module Structure

## 1. Overview & Architectural Boundaries

Obscura is an offline-only encrypted photo and video vault for Android. Every imported or captured media asset is encrypted into extensionless, sharded 64 KiB segmented AEAD blobs inside `noBackupFilesDir`, indexed inside an encrypted SQLCipher database, and decrypted only in volatile memory while unlocked.

```
+-------------------------------------------------------+
|                   UI & Feature Layer                  |
|  Lock / Gallery / Viewer / Camera / Albums / Security |
+-------------------------------------------------------+
                           |
                           v
+-------------------------------------------------------+
|                      Data Layer                       |
|  VaultRepository / CatalogDatabase / BlobStore / Prefs|
+-------------------------------------------------------+
                           |
                           v
+-------------------------------------------------------+
|                  Core Security Layer                  |
|  core/crypto (Argon2id, HKDF, KeySlots, Tink V2,      |
|               VaultBackupManager, IntruderLogManager, |
|               EncryptedMediaDataSource, AttemptLimiter|
|  core/keystore (KeystoreManager, KeystoreDiagnostic)  |
|  core/session (VaultSessionManager, VaultKeyMaterial) |
+-------------------------------------------------------+
```

---

## 2. Package Topology (`com.obscura.gallery`)

### `core/crypto/`
Cryptographic primitives, key hierarchy, segmented containers, backup/restore, and tamper-resistant lockouts:
- `Argon2KeyDerivation.kt`: RFC 9106 Argon2id passcode stretching (64 MiB, 3 iterations, 1 thread).
- `Hkdf.kt` & `KeyHierarchy.kt`: HKDF-SHA256 derivation splitting the 256-bit Vault Master Key (VMK) into domain-separated `blobWrapKey`, `sqlCipherPassphrase`, `intruderLogKey`, and deterministic per-file keys.
- `KeySlot.kt`, `VaultKeyHeader.kt`, `VaultContainerManager.kt`: LUKS-style multi-slot headers isolating Primary (`vaults/vault_0/`) and Decoy (`vaults/vault_1/`) containers with identical on-disk layout and zero decoy indicators.
- `StreamingContainerV2.kt`: Google Tink `AesGcmHkdfStreaming` (64 KiB segments, per-segment GCM authentication, AAD binding to `mediaId`, coarse bucket padding).
- `EncryptedMediaDataSource.kt`: Random-access `MediaDataSource` over Tink `SeekableByteChannel` for encrypted video playback and scrubbing without temp files.
- `VaultBackupManager.kt`: One-time 256-bit Recovery Key backup archive export and full vault restoration.
- `IntruderLogManager.kt`: Hybrid RSA-2048 OAEP + AES-256-GCM sealing for locked break-in detection captures.
- `AttemptLimiter.kt`: Monotonic + wall-clock HMAC-protected failed unlock delay enforcer.
- `PasscodePolicy.kt`: Minimum length and weak sequence/repetition rejection.

### `core/keystore/` & `core/session/`
- `KeystoreManager.kt`: Hardware-backed AES-256-GCM biometric wrapper (`BIOMETRIC_STRONG`, per-use `CryptoObject`, StrongBox with TEE fallback, invalidation handling via `VaultKeyLostException`).
- `KeystoreDiagnostic.kt`: Runtime probe for StrongBox, TEE security level, and strong biometric enrollment.
- `VaultSessionManager.kt` & `VaultKeyMaterial.kt`: Volatile buffer container zeroizing raw keys on `onActivityStopped` while honoring explicit `ExemptionToken`s for Photo Picker / SAF.

### `data/`
- `blobs/BlobStore.kt`: Sharded extensionless file storage (`blobs/xx/<blobId>`), atomic write-and-rename, crypto-erase, orphan scanning.
- `db/CatalogDatabase.kt` & `CatalogRecoveryManager.kt`: Real SQLCipher-encrypted database (`SqlCipherDatabaseConnection`), rolling snapshots, integrity verification (`PRAGMA integrity_check`), and 30-day soft-delete tombstones.
- `repository/VaultRepository.kt` & `VaultPreferences.kt`: Primary/Decoy vault isolation, encrypted metadata snapshots (`catalog.enc`, `albums.enc`), image & streaming video import, EXIF-stripped export.

### `ui/`
- `ui/designsystem/`: Material 3 dynamic color tokens, oxidized teal (`#5B7F7A`) fallback palette, Light / Dark / True-Black (`#000000` OLED) themes, tabular numerals typography, aperture shapes, and reduced-motion-aware motion specs.
- `ui/screens/`:
  - `lock/`: Biometric `CryptoObject` prompt, 9-blade Aperture Iris indicator, 6-digit keypad + alphanumeric passphrase toggle, lockout countdown, and `VaultKeyLostView`.
  - `gallery/`: Floating bottom toolbar navigation shell (`MainActivity`), pinch-to-zoom & toolbar grid density (`2–6` columns), quick filter chips, sort menu (`Newest`, `Oldest`, `Largest`), fast timeline date scrubber, long-press + drag-to-select, Move-on-import integration.
  - `viewer/`: Gradient scrim HUD, true-black horizontal pager, interactive thumbnail filmstrip, slideshow mode, zoom/pan image view, streaming encrypted video player with scrub bar, swipe-down dismiss, editable private notes/tags (`MetadataSheet`), EXIF-stripped export.
  - `editor/`: Private in-RAM photo editor (`PhotoEditorScreen`, `ImageEditEngine`) supporting crop aspect presets & handles, 90° rotate/flip, ColorMatrix brightness/contrast/saturation adjustments, and privacy censor redaction brush saved straight into encrypted containers without plaintext temp files.
  - `camera/`: Direct-to-vault Camera2 photo/video capture (`PrivateCameraScreen`).
  - `albums/` & `search/`: Custom albums with rename, custom album cover selection, direct `+` import into album, multi-select actions, Favorites, 30-day Recently Deleted manager, and instant filtering across private notes, `#tags`, dimensions, orientation, and format.
  - `settings/` & `security/`: Material 3 grouped inset containers, security diagnostics card, passcode change, decoy config, discreet launcher alias switcher, Break-In Log viewer, Recovery Backup & Restore.

### `util/`
- `ExifStripper.kt`: Lossless removal of JPEG (`APP1`, `APP13`, `COM`) and PNG (`eXIf`, `tEXt`, `zTXt`, `iTXt`, `tIME`) metadata prior to export.
- `SilentIntruderCapture.kt`: Offscreen Camera2 front-camera capture when failed attempts exceed configured threshold.
- `LauncherAliasManager.kt`: Manifest `<activity-alias>` switcher (`Obscura`, `System Tools`, `Local Cache`).
- `DebugLogger.kt`: In-app ring-buffer trace viewer restricted to debug builds.

---

## 3. Toolchain & Verification

- **AGP / Kotlin**: AGP 8.1.1, Kotlin 1.9.0, Compose BOM 2024.02.00
- **SDK Levels**: `minSdk 29`, `compileSdk 34`, `targetSdk 34`
- **Security Checks**:
  - `tools/release_check.sh` verifies merged release manifest (`no INTERNET`, `allowBackup=false`, non-debuggable, no cleartext traffic, zero `Log.` in `core/crypto` and `core/keystore`, `FLAG_SECURE`).
  - `tools/test_leak_audit.sh` validates leak detection patterns.
