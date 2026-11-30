# Obscura Architecture & Module Structure

## 1. Overview & Architectural Boundaries

Obscura is engineered with strict separation of concerns, zero network connectivity, and an explicit defense-in-depth model. All media imports and captures are encrypted into extensionless, high-entropy binary blobs before reaching persistent storage. Plaintext media is never cached on disk.

```
                              +---------------------------------------+
                              |         UI & Features Layer           |
                              |  (feature/lock, gallery, albums, etc) |
                              +---------------------------------------+
                                                  |
                                                  v
                              +---------------------------------------+
                              |             Domain Layer              |
                              |     (Contracts, Models, Use Cases)    |
                              +---------------------------------------+
                                                  |
                                                  v
                              +---------------------------------------+
                              |              Data Layer               |
                              |    (Blobs, DB/Catalog, Preferences)   |
                              +---------------------------------------+
                                                  |
                                                  v
                              +---------------------------------------+
                              |              Core Layer               |
                              |  (core/crypto, core/keystore, memory) |
                              +---------------------------------------+
```

---

## 2. Package Topology

The repository follows an idiomatic, feature-sliced, domain-centric package structure under `com.obscura.gallery`:

### `core/`
Fundamental platform and cryptographic engines that have no dependency on UI or higher-level business logic.
- **`core/crypto/`**:
  - `CryptoEngine.kt`: Authenticated AEAD encryption (AES-256-GCM) with random nonces and envelope wrapping.
  - `KeyDerivation.kt`: Key stretching via PBKDF2/Argon2id and cryptographically secure salt generation (`SecureRandom`).
  - `SecureMemory.kt`: Memory zeroization routines for raw key arrays and buffers (`Arrays.fill(bytes, 0)`).
  - `VaultContainerFormat.kt`: Encrypted binary container serialization and micro-thumbnail packaging.
- **`core/keystore/`**:
  - `BiometricKeyManager.kt`: Hardware-backed Android Keystore master key wrapping requiring biometric or device credential authentication.

### `data/`
Persistent data access, blob lifecycle management, and catalog handling.
- **`data/blobs/`**: Sharded, extensionless encrypted blob filesystem management in `noBackupFilesDir`.
- **`data/db/`**: Catalog representation (SQLCipher encrypted database, schemas, migrations, indexes).
- **`data/model/`**: Pure data entities (`EncryptedMedia`, `Album`, `VaultSession`).
- **`data/repository/`**: `VaultRepository` (blob and catalog orchestration) and `VaultPreferences` (tamper and configuration flags).

### `domain/`
Use cases and business rules governing session state, authentication policies, and vault boundaries.

### `feature/<name>/`
Autonomous, isolated feature modules encapsulating screens, viewmodels, and local UI logic:
- **`feature/lock/`**: Aperture lock screen, passcode entry, biometric unlock triggers.
- **`feature/gallery/`**: 3-column timeline, multi-selection, and photo picker integration.
- **`feature/albums/`**: 1:1 aspect ratio album covers, custom album CRUD, and photo routing.
- **`feature/viewer/`**: Decrypted full-screen viewer, gesture pan/zoom, EXIF-scrubbed export, cryptographic shredding.
- **`feature/search/`**: Real-time filtering by MIME type, favorites, and metadata.
- **`feature/settings/`**: Grouped configuration for locking, screen privacy, decoy vault, and audit logs.

### `ui/designsystem/`
Pure presentation system conforming to the Obscura 2026 UI Standard (Section 6 of Agent Brief):
- Color tokens (Dynamic color support with Material Color Utilities fallback seed `#5B7F7A`, True-dark `#000000`).
- Typography (Editorial weight contrast, tabular numerals for counts and dates).
- Shapes (Controlled radii for thumbnails, sheets, and toolbars).
- Restrained glassmorphic components (sheets and lock overlay only).

---

## 3. Toolchain Specifications

- **Build System**: Gradle with Kotlin DSL / Groovy, Version Catalog (`gradle/libs.versions.toml`).
- **Android Gradle Plugin**: 8.1+
- **Compile SDK**: 34 (Android 14)
- **Target SDK**: 34
- **Min SDK**: 29 (Android 10 - guarantees native BiometricPrompt and Android Keystore AES-GCM support).
- **Kotlin**: 1.9+ with Compose Compiler.
- **Release Optimization**: R8 code shrinking (`minifyEnabled = true`), resource shrinking (`shrinkResources = true`), strict ProGuard rules preserving cryptographic interfaces.
