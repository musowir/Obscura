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

## Test 3: Lock-Screen Removal & "Vault Key Lost" State Recovery

### Objective
Verify that removing or modifying the Android OS lock screen permanently invalidates the Keystore key, and that Obscura presents the defined **"Vault Key Lost"** state with an actionable recovery path rather than crashing or silently wiping.

### Preconditions
- Vault contains imported media.
- Device has lock screen security active (PIN/Pattern + Biometric).

### Procedure
1. Exit Obscura and navigate to Android OS **Settings > Security > Screen lock**.
2. Change the screen lock to **None** or **Swipe** (this removes the Keystore master keys and all enrolled biometric templates).
3. Re-launch Obscura.
4. When Obscura attempts to access the Keystore key:
   - `KeyPermanentlyInvalidatedException` or `UnrecoverableKeyException` is caught by `KeystoreManager`.
   - The app transitions into the **Vault Key Lost** state.
5. Verify the screen displays:
   - Clear, plain-language explanation: *"The device lock screen was removed or changed, which permanently destroyed the hardware encryption key."*
   - One actionable button: **"Restore with Recovery Key"** or **"Enter App Passcode"** (which unwraps the VMK via Slot 0 using pure Argon2id without Keystore dependency if configured).

### Expected Result
- No unhandled exceptions or crashes.
- No silent vault erasure.
- Clear guidance explaining hardware invalidation and providing the recovery path.
