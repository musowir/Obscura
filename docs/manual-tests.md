# Obscura Manual Security & Biometric Test Scripts

These test procedures verify the hardware-backed Android Keystore and biometric security lifecycle on physical devices (such as the iQOO Neo 9 Pro) per Agent Brief §5 (P1-2).

---

## Test 1: Successful Biometric Authentication (Happy Path)

### Objective
Verify that biometric authentication successfully authorizes the Keystore `CryptoObject` to unwrap the secondary master key factor and opens the vault.

### Preconditions
- Device has at least one strong biometric enrolled (fingerprint or Class 3 3D face unlock).
- Obscura is installed and initial vault setup is complete.

### Procedure
1. Launch Obscura.
2. When the aperture iris lock screen appears, observe the biometric prompt triggering automatically (or tap the biometric button).
3. Present an enrolled fingerprint.
4. Verify the prompt dismisses, the iris blade animation unlocks smoothly (<450 ms), and the timeline appears.

### Expected Result
- Biometric authentication succeeds.
- `CryptoObject` decrypts the wrapped slot secret without error.
- App displays the unlocked vault.

---

## Test 2: Cancelled Biometric Auth & App Passcode Fallback

### Objective
Ensure that cancelling biometric authentication does not lock out the user, does not crash, and allows immediate fallback to the primary app passcode.

### Procedure
1. Launch Obscura.
2. When the biometric prompt appears, tap **Cancel** or tap outside the dialog.
3. Observe the lock screen returns to the standard pinpad / aperture iris state.
4. Enter the primary 6-digit app passcode.

### Expected Result
- The app handles `BiometricPrompt.ERROR_USER_CANCELED` cleanly without crashing.
- Entering the valid app passcode successfully unwraps Slot 0 and unlocks the vault.

---

## Test 3: Lock-Screen Removal & "Vault Key Lost" State Recovery (A1 / D1 Option 1)

### Objective
Verify that removing or modifying the Android OS lock screen permanently invalidates the credential-bound device-secret Keystore key (`AUTH_DEVICE_CREDENTIAL | AUTH_BIOMETRIC_STRONG`, 30s auth window), and that Obscura presents the defined **"Vault Key Lost"** state without offering a broken passcode bypass.

### Preconditions
- Vault initialized with OS screen lock active (PIN/Pattern/Password) and contains imported media.
- Encrypted backup + recovery key saved beforehand for restoration test.

### Procedure
1. Launch Obscura, enter passcode, and verify the OS credential prompt (`Confirm your device screen lock`) authorizes `obscura_device_secret_key_v3` before unlocking the vault.
2. Exit Obscura and navigate to Android OS **Settings > Security > Screen lock**.
3. Change the screen lock to **None** or **Swipe** (removing OS credential security destroys Keystore keys bound to `AUTH_DEVICE_CREDENTIAL | AUTH_BIOMETRIC_STRONG`).
4. Re-launch Obscura and submit the passcode (or trigger biometric prompt).
5. Observe `KeystoreManager.unwrapOrCreateDeviceSecret`:
   - `KeyPermanentlyInvalidatedException`, `UnrecoverableKeyException`, or `!isDeviceSecure` triggers `VaultKeyLostException`.
   - The app transitions into the **Vault Key Lost** state with `allowPasscodeFallback = false`.
6. Verify the screen displays:
   - Clear explanation that removing the lock screen permanently destroyed the hardware device-secret key.
   - Action button **"Restore from backup"** opening the recovery screen.

### Expected Result
- No unhandled exceptions or crashes.
- Passcode path refuses to open after lock-screen removal.
- Re-enabling a screen lock + restoring encrypted backup with recovery key cleanly recovers all items.

### Observed Result (iQOO Neo 9 Pro)
`pending device run`

---

## Test 4: Background Lock (<1s), Recents Privacy Mask, and Exemption Tokens (P1-7)

### Objective
Verify that leaving the app locks the vault and wipes keys from memory in less than one second, that the recent-apps switcher shows only a blank neutral privacy mask, and that external photo pickers / camera are properly exempted via tokens.

### Preconditions
- Vault setup complete, app unlocked.

### Procedure
1. **Immediate Background Lock:**
   - With the vault open, press the **Home** button or gesture to return to the Android home screen.
   - Observe in `logcat` or memory inspector: `VaultSessionManager.lock()` fires immediately on `onActivityStopped`, key buffers in `VaultKeyMaterial` are wiped with zeroes, and memory caches are evicted.
   - Re-launch Obscura from the launcher: verify the app immediately presents the aperture lock screen and is locked.
2. **Recents Privacy Mask & FLAG_SECURE:**
   - While Obscura is running, open the Android Recent Apps / Overview switcher.
   - Verify that the app preview snapshot is completely blank (neutral OLED dark canvas with zero thumbnails, zero metadata, and zero logo).
   - Attempt to take a screenshot or screen recording while in Obscura: verify Android blocks the capture with `"Can't take screenshot due to security policy"` (`FLAG_SECURE`).
3. **Exemption Tokens (Photo Picker & Camera):**
   - Tap **Import** to launch the Android Photo Picker (`ActivityResultContracts.GetMultipleContents`).
   - Notice Obscura transitions to `onStop()` behind the system picker dialog.
   - Select a photo or cancel the picker.
   - Verify Obscura returns to the foreground still unlocked, without requiring a passcode re-entry, because the system picker holds an active `ExemptionToken`.
   - Now press **Home**: verify the token was released and the app immediately locks.

---

## Test 5: Android 14/15 Screen Exposure, Dialog FLAG_SECURE & Import Notification Checklist (A7 / D3)

### Objective
Verify that screenshots, screen recording, recents snapshots, dialogs, camera, QR recovery screen, accessibility scraping, and foreground import notifications do not expose any vault content on Android 14/15.

### Checklist
- [ ] **LockScreen & Passphrase entry (`FLAG_SECURE`):** Screenshots and screen recordings blocked (even if Privacy toggle is changed).
- [ ] **Camera screen (`PrivateCameraScreen`):** Screenshots and screen recordings blocked while camera preview is visible.
- [ ] **QR & Recovery Key (`BackupRestoreScreen`):** Screenshots and screen recordings blocked on QR bitmap and recovery key text; no clipboard copy button present (`D4`).
- [ ] **Dialogs & Sheets:** Open Change Passcode, Configure Decoy, Move Album, Delete Confirmation, Metadata Bottom Sheet — verify system screenshot is blocked while each overlay has focus (`SecureFlagPolicy.SecureOn`).
- [ ] **Recents privacy mask:** Switch to Recent Apps overview — verify snapshot shows neutral mask with no thumbnails or metadata.
- [ ] **Discreet import notification (`D3`):** Trigger an import under System Tools / Local Cache alias and check lock screen + shade — verify notification uses neutral text with zero filenames, vault wording, or sensitive previews (`VISIBILITY_SECRET`).
- [ ] **Accessibility data sensitivity (Android 14+):** Verify third-party non-accessibility-tool inspectors cannot read passcode fields or vault views (`ACCESSIBILITY_DATA_SENSITIVE_YES`).

### Observed Result (iQOO Neo 9 Pro)
`pending device run`
