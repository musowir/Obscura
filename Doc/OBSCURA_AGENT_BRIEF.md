# Obscura: Agent Task Brief (Phase 0, Phase 1, UI Standard)

Read this whole file before touching code. It is the source of truth for the rebuild. If code, README, or an old comment disagrees with this file, this file wins.

## 1. What Obscura is

A genuinely encrypted private photo and video vault for Android. Not a conventional gallery-lock app. Everything imported or captured is encrypted immediately, decrypted only in memory while being viewed, and never exposed to other apps, the system gallery, or the file manager.

**Priority order (never reorder):**

1. Encryption correctness, key management, zero plaintext leakage. Non-negotiable.
2. Reliability of user data (no silent data loss).
3. UI polish, disguise, convenience. Second, but essential to feeling trustworthy and premium.

## 2. Decisions already made

- Encryption: AES-256-GCM, unique random key and unique nonces per file, authenticated.
- Keys: never stored raw on disk. Wrapped by Android Keystore keys that require biometric or device-credential authentication. Access is lost if the device lock screen is removed (intended).
- Metadata (albums, filenames, timestamps, thumbnails): encrypted SQLCipher database. Its passphrase is protected by Keystore.
- Decrypt only in memory. No decrypted files in cache or temp storage (one documented exception: video capture, section 5, task P2 note).
- Fully offline. No accounts, cloud, ads, analytics, trackers, or crash reporting. No `INTERNET` permission.
- Lock immediately when the app leaves the foreground. Show a privacy mask in the recents switcher.
- Separate app passcode on top of the Keystore gate (the decoy vault needs its own passcode).
- Decoy vault: second passcode opens a separate, realistic vault. Nothing on disk or in preferences reveals that a decoy exists.
- Export strips EXIF (GPS, device info) by default and happens only by explicit user action.
- Break-in detection: after a configurable number of failed unlocks, capture a front-camera image and log it, encrypted.
- Backup: encrypted file protected by a one-time recovery key shown once and never stored.
- Import: "Move" (delete originals after verified encrypted import) is the preferred default. Copy-only is secondary.
- In-app camera captures photos and videos directly into the vault, never via MediaStore.
- Disguise: no calculator or notes-app disguise. Use a discreet launcher label and neutral utility-style icon through an activity alias.
- Design: calm native Material 3, dynamic color, true-dark, restrained glass on sheets and lock screen only, short purposeful motion. See section 6.

## 3. Rules of engagement for agents

1. **No hand-rolled crypto primitives.** Use JCA/Keystore, Tink, libsodium, SQLCipher. Compose them; do not invent.
2. **`SecureRandom` only.** Never `Random` or `Math.random`.
3. **Tests first for anything in `crypto/` or `keystore/`.** A crypto change without a test does not merge.
4. **Never swallow a crypto or database failure.** No `catch (e: Exception) { return empty }`. A failure becomes an explicit error state. The old code did this and could erase a user's library; do not repeat it.
5. **Never write plaintext to disk**, including logs. No keys, passcodes, filenames, or media bytes in logcat, ever.
6. **No new dependency without an entry in `docs/DECISIONS.md`** (what, why, license, alternatives).
7. **No network code.** CI fails the build if `INTERNET` appears in the merged manifest.
8. **One task per pull request**, referencing its task ID. Small diffs. Each PR states how its acceptance criteria were verified.
9. **Do not write claims in the README that tests do not prove.** The old README claimed entropy numbers and "100% tests passed" without evidence.
10. **Deviation needs a note.** If a task cannot be done as written, stop, write the reason in `docs/DECISIONS.md`, and propose the closest safe alternative. Do not silently weaken security.
11. **Use real photographs in previews and screenshot tests**, not gradient placeholder squares (see section 6).

## 4. Phase 0: Reset and baseline (about 3 days)

**Goal:** a clean, buildable, tested foundation with an agreed threat model and design tokens. No feature work.

### P0-1 Freeze the prototype
- Tag the current code `v0-agent-prototype`. Create branch `rebuild`.
- Save screenshots of every current screen into `docs/reference/old-ui/` (for comparison only, not for copying).
- **Accept when:** tag exists, screenshots committed, `rebuild` builds.

### P0-2 Toolchain and structure
- Update to latest stable: Android Gradle Plugin, Gradle, Kotlin 2.x with the Compose compiler plugin, Compose BOM, Material 3 (including current Expressive APIs), AndroidX libraries. Target and compile against the latest stable API level.
- `minSdk`: 29 (decided by the owner).
- Move to a version catalog with only the dependencies actually used. Remove unused entries (Room-without-use, ML Kit, WorkManager) until a task needs them.
- Enable R8 and resource shrinking for release. Keep rules minimal and documented.
- Package structure: `core/crypto`, `core/keystore`, `data/` (db, blobs), `domain/`, `feature/<name>/`, `ui/designsystem/`. Add dependency injection with Hilt (decided).
- **Accept when:** clean build on debug and release, zero lint errors, structure documented in `docs/ARCHITECTURE.md`.

### P0-3 CI and release checks
- CI runs build, lint, unit tests on every PR.
- A script `tools/release_check.sh` fails on: `INTERNET` permission present, `allowBackup` not false, `debuggable` true in release, `usesCleartextTraffic` set, any `Log.` call in `core/crypto` or `core/keystore`, missing `FLAG_SECURE` setup.
- **Accept when:** CI is green on `rebuild` and a deliberately bad manifest makes the check fail (test it once).

### P0-4 Threat model
- Write `docs/THREAT_MODEL.md`. It must state who Obscura defends against and who it does not.
  - Defends against: someone with the locked phone, a snooping person who gets briefly past the screen, other apps, a copied-off app data directory, a casual coercion attempt (decoy).
  - Does not defend against: a compromised OS or malware with root while the vault is unlocked, hardware attacks on the secure element, a user with a weak passcode and the device in hand, screen recording of an unlocked vault by a rooted device.
- Include plain-language wording for what the app may and may not claim (no "unbreakable", no "invisible to the OS").
- **Accept when:** owner has reviewed and approved.

### P0-5 Repository cleanup
- Remove the "Generate Test Photos" feature, the in-app calculator disguise screen, the Termux file path in the README, and the `Cyber*` / `Phosphor*` alias colors.
- Rewrite `README.md` to describe only what exists and what is tested.
- **Accept when:** a grep for those items returns nothing and README claims match reality.

### P0-6 Design tokens and component sandbox
- Implement the tokens from section 6 (color roles, type scale, shapes, motion specs) in `ui/designsystem/`.
- Build a debug-only "sandbox" screen that shows every component in light, dark, true-dark, and with dynamic color on and off, at default and large font sizes.
- Add screenshot tests for the sandbox.
- **Accept when:** sandbox runs, screenshot tests pass, the owner has reviewed screenshots and signed off on the look (see the review gate in section 6).

**Phase 0 gate:** builds on the current SDK, CI green, threat model approved, design tokens approved.

## 5. Phase 1: Secure core (about 2 weeks)

**Goal:** a cryptographic and storage core that is correct, tested, and leaks nothing. Only a minimal functional UI exists (setup, unlock, recovery state), built on the Phase 0 tokens.

### P1-1 Key hierarchy and key slots
- **Vault Master Key (VMK):** random 256-bit, generated once. Never derived from the passcode.
- **Key slots (like LUKS):** a small versioned header lists independent slots, each able to unwrap the VMK. Slot types: `passcode+keystore` (now), `recovery` (added in Phase 4). The structure must allow adding slots later without re-encrypting media.
- **Passcode slot:** passcode stretched with **Argon2id** (libsodium binding), parameters calibrated on-device (aim near 500 ms on a mid-range phone, memory at least 64 MiB where available) and stored in the slot header. The result is combined with a Keystore-protected key (HKDF) to wrap the VMK. Never use the 20,000-round PBKDF2 from the old code.
- **Derived keys (HKDF from VMK):** one for blob key wrapping, one for the SQLCipher passphrase, one for the intruder-log sealing. Domain-separated labels.
- **Per-file keys:** each file has its own random key, wrapped by the VMK-derived key.
- **Decoy vault:** a fully independent hierarchy (own VMK, catalog, blob folder). A decoy container is created at setup for every user, so its existence is not a signal.
- **Passcode policy:** at least 6 digits, or an alphanumeric passphrase. Show a strength hint. Reject trivially weak values (repeats, sequences).
- **Accept when:** unit tests cover wrap/unwrap round trips, wrong passcode fails, a changed passcode re-wraps only the slot (media untouched), decoy and primary cannot unlock each other, and the on-disk header contains no field that names a decoy.

### P1-2 Keystore and authentication
- Create the Keystore key: AES-256-GCM, `setUserAuthenticationRequired(true)`, per-use authentication (timeout 0) with BiometricPrompt `CryptoObject`.
- On API 30 and later allow `BIOMETRIC_STRONG | DEVICE_CREDENTIAL` using `setUserAuthenticationParameters`. Below API 30, `DEVICE_CREDENTIAL` cannot be combined with a `CryptoObject`: handle this explicitly (strong biometrics only, or app passcode as the fallback factor) and document it.
- Prefer StrongBox (`setIsStrongBoxBacked(true)`), fall back to TEE on `StrongBoxUnavailableException`. Record which one is in use. **First thing to do:** add a debug-only diagnostic that reports, on the owner's iQOO Neo 9 Pro, whether StrongBox is available, the security level of the key (software, TEE, StrongBox), and whether strong biometrics are enrolled. Put the result in `docs/DEVICE_NOTES.md`.
- `setUnlockedDeviceRequired(true)`. Keep invalidation on new biometric enrollment.
- Handle `KeyPermanentlyInvalidatedException` and key deletion after lock-screen removal as a defined **"vault key lost"** state: clear explanation, one path forward (restore from a recovery-key backup), no crash and no silent reset.
- **Accept when:** instrumented tests on a real device cover successful auth, cancelled auth, lock-screen removal (manual test script in `docs/manual-tests.md`), and the key-lost state. The wrapped key is unusable without auth.

### P1-3 Attempt limiting
- Persist a failed-attempt counter protected with a Keystore HMAC key. Escalating delays (for example 30 s, 5 min, 1 h). Use a monotonic clock so changing the system time does not reset a delay.
- Optional wipe-after-N-failures setting, **off by default**.
- Emit an `UnlockFailed(count)` event that the Phase 4 break-in feature will subscribe to. Do not build the camera part now.
- **Accept when:** tests show delays survive process death and clock changes.

### P1-4 Streaming container format v2
- Write `docs/FORMAT_V2.md` first, then implement. Use **Tink streaming AEAD** (AES-256-GCM with HKDF, segmented) if it meets the needs below. If you choose a custom framing instead, justify it in `docs/DECISIONS.md`.
- Requirements: constant memory regardless of file size, **random access** (seek to any segment so video can scrub), per-segment authentication, truncation detection (final-segment flag), header bound as associated data, unique nonce per segment, no known magic bytes or file extension.
- Provide `InputStream`/`SeekableByteChannel` for reading and `OutputStream` for writing. No API may require the full plaintext in a `ByteArray`.
- Thumbnails and preview images are separate small encrypted records, so the grid never reads full files.
- Pad blob sizes to coarse buckets to hide exact file sizes.
- **Accept when:** known-answer and round-trip tests pass; flipping any single byte anywhere causes an authentication failure; truncated and reordered segments fail; a synthetic 4 GB file encrypts and decrypts while heap use stays under 64 MB; seeking to the middle of a large file reads only the needed segments.

### P1-5 Encrypted catalog
- Room with SQLCipher (`sqlcipher-android` through a Room `SupportOpenHelperFactory`). Passphrase comes from the derived key, never stored.
- Schema: `media` (id, blob id, type, mime, width, height, duration, taken_at, added_at, size, favorite, deleted_at), `albums`, `album_media`, `thumbnails` (small encrypted-in-database blobs), `tombstones` for Recently Deleted. Indexes for date, album, type, favorite.
- WAL mode, schema migrations with tests, integrity check on open.
- **Never overwrite the catalog on a failed open.** On failure show a recovery state; keep a rolling set of encrypted snapshots (last few days) to restore from.
- **Accept when:** migration tests pass, killing the process during a write never corrupts the catalog, and a deliberately corrupted file produces the recovery state and loses nothing.

### P1-6 Blob store
- Store blobs under `noBackupFilesDir`, random names, sharded folders, no extensions.
- Write to a temporary name in the same folder, then atomic rename. Orphan scanner that reconciles blobs against the catalog on unlock (reports, does not auto-delete without confirmation).
- **Delete = crypto-erase:** remove the file and destroy its key record. Do not rely on overwriting (it is unreliable on flash). Remove the old "overwrite 64 KB with zeros" code.
- **Accept when:** kill-during-write tests leave no partial blobs referenced by the catalog; deleted items cannot be decrypted even if the file is later recovered.

### P1-7 Session, lock, and memory hygiene
- Rewrite the session holder. Hold key material in an object you control and zero the **actual buffers** on lock (the old code zeroed a copy returned by `SecretKey.encoded`, which does nothing).
- Lock immediately when the activity stops, with explicit exemption tokens for the system picker and the camera only. Timeout lock as an additional option.
- `FLAG_SECURE` on by default, plus `setRecentsScreenshotEnabled(false)`. Show a blank privacy mask (neutral, no logo) in the recents switcher.
- Clear caches and decoded bitmaps on lock. Cancel in-flight decryption jobs on lock.
- **Accept when:** a manual and an instrumented test confirm the app is locked and keys cleared within one second of backgrounding, and recents shows only the mask.

### P1-8 Prototype data (decided: start fresh)
- The owner confirmed no test data needs to be kept. **Do not build a v1-to-v2 migration.** Delete the v1 container and catalog code paths.
- If an old v1 install is detected, the first run offers to erase it and set up a new vault.
- **Accept when:** v1 code is removed, and an old install upgrades to a clean first-run setup without crashing.

### P1-9 Leak audit tooling
- Script `tools/leak_audit.sh`: after a scripted session (setup, import a sample, view, lock), inspect the app data directory (via `run-as` on a debug build), cache, `code_cache`, `shared_prefs`, databases, and logcat. Fail if it finds JPEG, PNG, HEIC, MP4, or EXIF signatures, the passcode, or known test strings.
- Run it in CI on an emulator for each PR touching crypto, storage, or session code.
- **Accept when:** the audit passes on the current build and fails when a deliberately leaked file is planted.

### P1-10 Minimal functional screens
- Setup (choose passcode, explain what happens if the lock screen is removed and what the recovery key will be later), unlock (passcode and biometric), vault-key-lost state, locked-out state with the delay countdown, and an empty vault screen that proves import-then-view works end to end with one test image.
- Built on the Phase 0 tokens and the writing rules in section 6. Functional and correct, not final polish.
- **Accept when:** the full flow works on a real device and passes the leak audit.

**Phase 1 gate (all must pass before Phase 2):**
- Round-trip, tamper, truncation, wrong-passcode, lockout, and process-death tests green.
- 4 GB synthetic file encrypts and decrypts with bounded memory.
- Leak audit green.
- Release check green (no `INTERNET`, backups off, R8 on).
- Threat model unchanged or updated with approval.
- Owner has manually tested setup, unlock, lock-on-background, and the key-lost state on a real device.

## 6. UI standard (applies to all UI work, enforced from Phase 0)

The owner does not want Obscura to look AI-generated. Treat this as a hard requirement with a review gate, not a suggestion.

### 6.1 Concept
"Obscura" comes from the camera obscura: a dark room, light through a small opening. The identity comes from the **aperture** and the **darkroom**, used with restraint. The photos are the colour in the app; the interface recedes around them.

### 6.2 What carries the identity
Because dynamic color is on by default (it follows the user's wallpaper), identity cannot rely on a fixed accent. It lives in:

- **One signature moment:** the **aperture unlock**. The lock screen shows a thin iris ring. Each passcode digit tightens the blades slightly; a correct unlock opens the iris and reveals the timeline; locking closes it. Short (under 500 ms), springy, skipped entirely when the user has reduced animations on. This is the only large decorative animation in the app. Everything else is quiet.
- **Shape language:** derived from the aperture. Controlled, not uniform: small radii on photo thumbnails and tiles, larger radii on sheets and the floating toolbar, a distinct squircle for the app mark. Different elements get different radii because they play different roles.
- **Typography:** one family, used with real weight and size contrast, with tabular numerals for counts and dates. Proposed: Schibsted Grotesk (open license; verify before bundling) with the system font as the fallback so other scripts render correctly. A designer may substitute a better-fitting open-licensed family if the review gate agrees. Type scale follows the Material scale with a custom large "title" and a compact "label" for metadata.
- **Colour:**
  - Dynamic color on by default.
  - Fallback seed for devices or users without it: an oxidized teal (`#5B7F7A` as the Material Color Utilities seed). Generate the tonal palette with Material Color Utilities. **Do not hand-pick accent colors.**
  - True-dark theme: pure black base (`#000000`) for OLED, with Material surface-tone elevation above it.
  - One functional red for destructive actions. One warm tone for favorites. Nothing else is accent-colored.

### 6.3 Where glass is allowed
Bottom sheets, the lock screen, and the floating toolbar only. Real blur with a solid fallback where blur is unavailable. Not on cards, list rows, or the grid.

### 6.4 Patterns to avoid (the usual AI-generated tells)
- Content chopped into identical rounded cards with the same soft shadow.
- Gradient washes, glows, or neon accents as decoration.
- A near-black screen with one bright accent as the whole personality.
- Uppercase tracked-out labels above every heading; meta text joined with middle dots; arrows appended to every button.
- Shield-and-padlock clichés in the logo, icon, or empty states.
- Emoji used as icons or in copy.
- Fade-and-slide-up entrance animations on every item, hover or press effects that do nothing.
- Placeholder gradient squares standing in for photos in previews and screenshots.
- Generic copy such as "Welcome to your secure vault".

### 6.5 Screen direction (built in Phase 3; tokens first)
- **Timeline:** edge-to-edge grid with thin gaps and small radii. Sticky date headers in sentence case with item counts. Pinch to change density (2 to 6 columns) with smooth interpolation. Fast scroller with a month marker. Drag-to-select. A floating toolbar (Photos, Albums, Search, Settings) and one expressive add button (Import, Camera, New album).
- **Viewer:** true black, controls fade after a tap. Shared-element transition from the tile to the full image. Swipe down to dismiss. Details sheet slides up with metadata and encryption status. Video has a proper scrubber.
- **Albums:** covers of varying size (a large lead plus smaller tiles) rather than a uniform grid. Reorder by drag.
- **Search:** results appear as you type, with date and type filters.
- **Settings:** grouped into Security, Privacy, Storage, Appearance, About. A plain-language status card at the top, for example "Locked when you leave the app. Hardware-protected key in use. No network access."

### 6.6 Writing rules
- Sentence case everywhere. Plain verbs. No filler, no exclamation marks.
- Buttons say exactly what happens ("Move to Obscura", "Delete forever"). An action keeps the same name in the button, the confirmation, and the result message.
- Errors say what happened and what to do next, with no apology and no vague wording. Empty screens invite one clear action.
- Never put filenames or media details in accessibility labels or notifications.
- User-facing text avoids technical terms (no "AES", "nonce", "DEK") except on an optional details sheet.

### 6.7 Quality floor
Edge-to-edge with correct insets, predictive back, 48 dp minimum touch targets, large-font support, contrast checked in every theme, TalkBack labels, reduced-motion support, light and dark and true-dark, and RTL layouts.

### 6.8 Process for any UI task
1. Write a short design note for the screen: layout sketch (ASCII is fine), tokens used, what is unusual about it. Compare it against 6.4. If it reads like a generic template, revise before coding.
2. Build with real photographs in previews and screenshot tests (keep a licensed test set in `docs/reference/photos/`, including portrait, panorama, low-light, screenshots, and a video).
3. Check against reference apps for quality bar and gestures (Google Photos, Samsung Gallery), then deliberately differ in identity.
4. Take screenshots in every theme and at large font. Remove one decorative element before submitting.
5. **Review gate:** the owner approves screenshots of each screen before merge. Screens do not merge on code review alone.

## 7. Definition of done (every task)

- Acceptance criteria met and listed in the PR.
- Tests added and passing; CI green; leak audit green if storage, crypto, or session code changed.
- No new warnings, no secrets in logs.
- Docs updated (`ARCHITECTURE.md`, `FORMAT_V2.md`, `DECISIONS.md`, `THREAT_MODEL.md` as relevant).
- For UI: design note and owner-approved screenshots attached.

## 8. Open decisions (ask the owner, do not guess)

1. Final typeface and fallback seed colour, after the Phase 0 design review.
2. Video capture: 1.0 uses a private temporary file that is encrypted and erased immediately (small, documented plaintext exposure). Streaming encrypted capture is a post-1.0 upgrade.
3. Real-device gates: the owner tests on an iQOO Neo 9 Pro. Whether it has StrongBox is unknown; see P1-2. A second device without StrongBox, or the emulator, covers the other path.

## 9. After Phase 1 (for context only; do not start)

Phase 2 media pipeline (import with Move, in-app camera, thumbnails, encrypted video playback, Recently Deleted), Phase 3 screens and transitions, Phase 4 decoy polish, discreet launcher alias, panic lock, break-in log, and recovery-key backup, Phase 5 hardening and release.
