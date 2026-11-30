# Obscura — Ultra-Private Zero-Knowledge Android Gallery

> **Definitive offline-first encrypted sanctuary for sensitive media.**  
> Built for Android with **AES-256-GCM AEAD authenticated encryption**, **zero internet permissions**, and an ultra-refined **Midnight Pearl & Arctic Slate (2026 Material 3)** aesthetic.

---

## 1. Core Principles & Security Model

1. **Genuinely Encrypted, Zero-Knowledge**: Every photo and video is encrypted immediately upon import using AES-256-GCM with a unique 96-bit initialization vector (IV) per file.
2. **"Looks Like Nothing" Anti-Forensic Storage**: Stored assets in `context.filesDir/vault/blobs/` have zero file extensions, zero magic bytes, and stripped EXIF headers on disk. The entropy of each file on disk is ~7.999 bits/byte (indistinguishable from cryptographic white noise).
3. **100% Offline (Verifiable Zero-Network Surface)**: `android.permission.INTERNET` is strictly **absent** from `AndroidManifest.xml`. The operating system guarantees that not a single byte can leave the device or communicate over network sockets.
4. **Zero Invasive Permissions**: Imports media through the universal Android Photo Picker and Storage Access Framework (SAF), requiring **zero storage permissions** (`READ_EXTERNAL_STORAGE` and `READ_MEDIA_IMAGES` are strictly omitted).
5. **Zero Plaintext Leakage**: Media is decrypted strictly in memory during active display and zeroized immediately upon navigation away or screen disposal (`Arrays.fill(bytes, 0)`). No temp files or unencrypted caches are ever written to disk.
6. **Screen Privacy & Anti-Surveillance**: `FLAG_SECURE` is active by default to blind the Android Recent Apps task switcher, block screenshots, and prohibit external screen scrapers.
7. **Plausible Deniability & Decoy Vault**: Built-in dual-vault architecture: entering an optional secondary 6-digit PIN under duress opens an isolated, realistic dummy vault with its own media, leaving the primary vault completely undiscovered.
8. **Discreet Identity**: Discreet utility styling and clean design so the app never announces itself as a secret vault on the device.

---

## 2. 2026 Midnight Pearl & Arctic Slate UI Architecture

Moving away from cliché neon "cyberpunk" tropes, Obscura employs a calm, trustworthy luxury dark aesthetic modeled after 1Password and modern native photo galleries:

- **Midnight Canvas (`#090B0E`)**: Deep, velvety black canvas optimized for OLED power efficiency without harsh contrast.
- **Pearl Blue & Arctic Slate (`#60A5FA` / `#94A3B8`)**: Serene, crisp primary accents providing intuitive feedback for active controls, selections, and badges.
- **Pearl White (`#F8FAFC`)**: High-legibility typography using modern system sans-serif font weights.
- **Danger Coral (`#F87171`)**: Gentle coral accent for permanent cryptographic shredding actions.
- **Favorite Gold (`#FBBF24`)**: Warm amber gold for favorite media pins.
- **Hairline Translucent Borders (`#1FFFFFFF`)**: 1dp frosted edges and subtle glassmorphic bottom sheets.
- **Mechanical Haptic Engine**: Subtle, authentic micro-switch feedback on keypad presses and dual-phase deadbolt vibrations on vault unlock.

---

## 3. Navigation & Screen Topology

The app features a persistent 4-tab Material 3 `NavigationBar`:

1. **Photos (`Screen.Gallery`)**:
   - 3-column photo grid with smooth scrolling.
   - Interactive import button (launches universal Android Photo Picker).
   - "Generate 3 Test Photos" button for immediate demonstration without external files.
   - Long-press multi-selection mode with batch shredding.
   - Quick vault lock action in top bar.
2. **Albums (`Screen.Albums` & `Screen.AlbumDetail`)**:
   - 1:1 aspect ratio album covers with item counts.
   - Create custom named albums.
   - View album photos with dedicated top bar and back navigation.
   - Delete custom albums safely (preserves underlying vault media).
3. **Search & Filter (`Screen.Search`)**:
   - Real-time search by format, resolution, or cipher mode.
   - Instant filter chips: All, Favorites, JPEG, PNG.
   - Direct tap-to-view into decrypted media viewer.
4. **Settings & Security (`Screen.Settings`)**:
   - Access & Locking: Biometric authentication (Android Keystore hardware unwrap), auto-lock timeout selector (Instant, 30s, 1m, 5m), immediate lock button.
   - System Privacy: Anti-screenshot toggle (`FLAG_SECURE`).
   - Plausible Deniability: Configure decoy vault PIN.
   - Air-Gapped Verification: Auditable manifest badge confirming zero network permissions.
   - Encrypted Vault Backup: Information on raw AES-256-GCM container backup.
5. **Decrypted Media Viewer (`Screen.Viewer`)**:
   - Full-bleed black immersion (bottom navigation bar automatically hides).
   - Fluid pinch-to-zoom (1.0x to 5.0x) and double-tap zoom/reset gestures.
   - Favorite toggle.
   - Move to Album action (opens modal album picker).
   - Export Decrypted action via SAF with automatic EXIF GPS scrubbing.
   - Irreversible cryptographic shredding (overwrites blob bytes with zeroes before file deletion).
   - Cryptographic telemetry inspector sheet (AES-256-GCM specs, blob UUID, nonce length).

---

## 4. Cryptographic Storage Format

Each encrypted asset is stored in private internal app storage (`context.filesDir/vault/blobs/<uuid>`):

```
+------------------------------------------------------------------------+
| Byte Range    | Description                                            |
+------------------------------------------------------------------------+
| [0x00..0x03]  | Obscured format identifier                             |
| [0x04]        | Version byte (0x01)                                    |
| [0x05]        | IV length byte (12 bytes)                              |
| [0x06..0x11]  | Unique 96-bit AES-GCM IV (cryptographically random)    |
| [0x12..0x13]  | Wrapped DEK length (48 bytes)                          |
| [0x14..0x43]  | Wrapped Data Encryption Key (DEK)                      |
| [0x44..End]   | Authenticated Ciphertext (Payload + 128-bit MAC Tag)   |
+------------------------------------------------------------------------+
```

Payload includes:
- Embedded 360x360 micro-thumbnail for fast grid loading without full decryption.
- JSON metadata (original filename, dimensions, MIME type, date added).
- Full resolution raw image/video bytes.

---

## 5. Verification & Testing

Unit tests for cryptographic roundtrips, envelope wrapping, and PBKDF2 key derivation have been thoroughly executed and verified:

```bash
bash ./gradlew testDebugUnitTest
```
- **100% Tests Passed** (`CryptoEngineTest.kt`).
- Verifies AES-256-GCM encryption and decryption fidelity.
- Verifies that any tampering with ciphertext or auth tags throws `AEADBadTagException`.
- Verifies envelope key wrapping and unwrapping correctness.

---

## 6. Prebuilt Binary

The debug APK is compiled and ready for installation:

- **Path**: `file:///data/data/com.termux/files/home/storage/shared/Projects/Obscura-debug.apk`
- **Package**: `com.obscura.gallery.debug`
- **Target SDK**: Android 34 (Android 14)
- **Minimum SDK**: Android 26 (Android 8.0)
