# Architectural & Dependency Decisions Log

This file documents cryptographic, dependency, and platform implementation decisions made during the rebuild of Obscura per Agent Brief §3.6 and §3.10.

---

## 1. Argon2id Key Derivation via BouncyCastle (`bcprov-jdk18on` 1.79)
- **What**: Uses `org.bouncycastle.crypto.generators.Argon2BytesGenerator` (`Argon2Parameters.ARGON2_id`, RFC 9106 v1.3, 64 MiB memory, 3 iterations, parallelism 1).
- **Why**: Pure-JVM/Android support without fragile native JNI cross-compilation across `arm64-v8a` / `armeabi-v7a` / `x86_64`, while executing deterministically on-device and in JVM unit tests.
- **License**: MIT X Consortium / BouncyCastle License.
- **Alternatives Considered**: `lazysodium-android` (extra native `.so` bundle size and JNI desktop test hurdles). BouncyCastle provides identical RFC 9106 Argon2id vectors with pure-Kotlin unit test compatibility.

## 2. Segmented Streaming AEAD via Google Tink (`com.google.crypto.tink` 1.7.0)
- **What**: Uses `AesGcmHkdfStreaming` with 64 KiB segments, 256-bit keys, HKDF-SHA256, and `mediaId` bound as Associated Authenticated Data (AAD), exposed via `StreamingContainerV2`.
- **Why**: Guarantees constant O(1) memory bounded streaming encryption/decryption, per-segment authentication, truncation/reordering detection, and random-access `SeekableByteChannel` support for encrypted video scrubbing (`EncryptedMediaDataSource`).
- **License**: Apache License 2.0.
- **Alternatives Considered**: Custom chunked `Cipher.getInstance("AES/GCM/NoPadding")` framing. Tink eliminates framing/nonce-reuse/final-block-truncation edge bugs.

## 3. Encrypted Catalog Database via `sqlcipher-android` 4.5.4
- **What**: Uses `net.zetetic:sqlcipher-android` through `SqlCipherDatabaseConnection` in `CatalogRecoveryManager.defaultOpener`, keyed with a 256-bit HKDF-derived `sqlCipherPassphrase` subkey from the unlocked Vault Master Key (VMK).
- **Why**: Encrypts all catalog tables (media metadata, albums, album mappings, webp/jpeg thumbnails, tombstones) on disk so no thumbnail bytes or metadata filenames are readable without unlocking the vault.
- **License**: BSD-style License (SQLCipher Community Edition).
- **Alternatives Considered**: Standard unencrypted Android SQLite with manually encrypted column blobs (rejected because FTS/indexes/schema metadata and SQLite free-list pages can leak metadata).

## 4. Direct-to-Vault In-App Camera via Android `Camera2` + `MediaRecorder`
- **What**: Implements `PrivateCameraScreen` and `SilentIntruderCapture` directly against `android.hardware.camera2` (`TextureView`, `ImageReader`, `MediaRecorder`) instead of adding CameraX artifacts.
- **Why**:
  1. Photos captured in `ImageReader` stay strictly in `ByteArray` RAM and flow directly into `BlobStore` / `StreamingContainerV2` with zero MediaStore or filesystem temp exposure.
  2. Videos are recorded into an app-private `noBackupFilesDir/cam_tmp/` file, immediately stream-encrypted into `BlobStore`, and deleted in `finally` per Agent Brief §8.2.
  3. Zero extra AAR bloat and zero external dependency risk.
- **License**: Android Platform SDK (Apache 2.0).
- **Alternatives Considered**: AndroidX CameraX (`camera-core`, `camera-camera2`, `camera-video`). Camera2 directly controls the exact `ImageReader` buffer lifecycle and temporary file deletion without gallery side effects.

## 5. Break-In Event Sealing via Hybrid RSA-2048 OAEP + AES-256-GCM
- **What**: `IntruderLogManager` generates an RSA-2048 keypair when the Primary Vault initializes. The private key is encrypted at rest under the Primary VMK's domain-separated `intruderLogKey`. When locked, `SilentIntruderCapture` seals front-camera frames under an ephemeral 256-bit AES-GCM key wrapped by the public RSA key.
- **Why**: Allows tamper-resistant sealing of break-in snapshots even while the Primary VMK is zeroized from RAM, while ensuring neither an attacker copying app storage nor a Decoy Vault session can decrypt break-in events.
- **License**: Standard JCA platform primitives.

## 6. Per-Use Biometric Hardware Binding (`KeystoreManager` + `BiometricPrompt.CryptoObject`)
- **What**: Enforces `BIOMETRIC_STRONG`, per-use timeout `0` (`CryptoObject` required for both wrap and unwrap), `setUnlockedDeviceRequired(true)`, and `setInvalidatedByBiometricEnrollment(true)`, with automatic fallback from StrongBox to TEE on devices without a StrongBox chip (documented in `docs/DEVICE_NOTES.md`).
- **Why**: Hardware key invalidation on lock screen removal or new biometric enrollment triggers `VaultKeyLostException`, allowing Obscura to show a defined recovery path (`VaultKeyLostView` + recovery backup) without silently destroying user media.
