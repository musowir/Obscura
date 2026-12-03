# Obscura Threat Model & Security Scope

## 1. Executive Summary

Obscura is an encrypted offline sanctuary engineered for Android to store sensitive photos and videos. It provides mathematical and architectural confidentiality when the device is locked, in transit, or inspected by unauthorized third parties.

Security is grounded in authenticated cryptography (AES-256-GCM AEAD), Android Keystore hardware protection (StrongBox/TEE), and strict filesystem isolation.

---

## 2. Adversary Scenarios & Defense Boundaries

### What Obscura Defends Against
1. **Device Theft / Locked Phone Seizure**:
   - An attacker possessing the locked phone cannot extract plaintext photos or video files.
   - Master keys reside only in ephemeral volatile memory while unlocked and are protected by Android Keystore hardware requiring biometric/passcode authorization.
2. **Opportunistic Snooping & Brief Physical Access**:
   - Immediate auto-lock on app backgrounding and `FLAG_SECURE` screen privacy prevents onlookers or casual snoopers from viewing vault contents in the recent-apps switcher or through quick device grabs.
3. **Malicious or Rogue Applications Installed on Device**:
   - Android's Linux sandbox restricts other applications from reading Obscura's internal storage (`context.filesDir/vault/blobs/`).
   - Blobs on disk are raw, extensionless authenticated ciphertexts (AES-256-GCM) with unique random 96-bit nonces. Even if another app bypasses permissions, it observes only indistinguishable random noise.
4. **Data Extraction & Copied-Off Application Directories**:
   - Extracting the raw `/data/data/com.obscura.gallery/` directory via backup tools, ADB, or physical flash dumps yields only encrypted blobs and SQLCipher databases. Without the user's master key and Keystore authorization, contents cannot be decrypted.
   - Cloud backup is strictly disabled (`allowBackup="false"`).
5. **Casual Coercion & Duress (Decoy Vault)**:
   - Entering an optional secondary 6-digit passcode opens a realistic, fully isolated decoy vault with decoy photos. The primary vault remains completely undiscovered and indistinguishable on disk.
6. **Network Exfiltration**:
   - `android.permission.INTERNET` is strictly absent from the Android manifest. The OS kernel enforces that no socket or HTTP traffic can leave the application.

---

### What Obscura Does NOT Defend Against
1. **Compromised Operating System / Kernel Root Malware**:
   - If the host Android operating system is rooted, infected with kernel-level malware, or compromised with an active keylogger while the vault is unlocked, the malware can inspect memory buffers or capture input.
2. **Laboratory-Grade Hardware Attacks on the Secure Element**:
   - Direct physical decapping, differential power analysis, or microscopic probing of the device's TEE/StrongBox silicon are outside the threat model.
3. **Coerced Biometric Unlock**:
   - Biometric unlock always targets the primary vault (with primary role verification) and must be disabled in Settings if you rely on plausible deniability under forced biometric unlock.
4. **Brief Video Capture Window (`cam_tmp`)**:
   - Recorded private videos stage temporarily in app-private `noBackupFilesDir/cam_tmp` while `MediaRecorder` finalizes before streaming into `StreamingContainerV2`. Startup and vault-lock sweeps remove any leftover files after an abrupt crash or kill.
5. **Android OS Disguise & Sensor Visibility**:
   - Launcher aliases change the home-screen icon and label plus unlock UI branding, but Android System Settings -> Apps still exposes the installed package entry.
   - Break-in camera capture triggers Android's system camera privacy indicator dot during capture.
6. **Screen Recording by a Rooted Supervisor**:
   - While `FLAG_SECURE` blocks standard user-space screen capture tools, root supervisors or customized malicious OS builds can hook the SurfaceFlinger compositor directly.

---

## 3. Mandatory Plain-Language Claims Policy

To maintain trust and technical honesty, Obscura adheres to strict communication guidelines regarding what may and may not be claimed.

### Prohibited Claims (Never State)
- **Do NOT claim "Unbreakable" or "Military-grade"**: Cryptography relies on probabilistic work factors, not absolutes.
- **Do NOT claim "Invisible to the OS"**: The Linux kernel and filesystem driver always see the storage blocks used by the app.
- **Do NOT claim "Impossible to track"**: The presence of the app package itself is discoverable by package managers unless an activity alias or system launcher disguise is applied.

### Permitted Claims (Accurate & Defensible)
- *"Encrypted with authenticated AES-256-GCM AEAD."*
- *"Keys are protected by Android Keystore hardware and never stored raw on persistent disk."*
- *"Zero internet access: android.permission.INTERNET is completely absent from the application manifest."*
- *"Media is decrypted in volatile memory only during active viewing."*
- *"Plausible deniability: independent decoy vault unlocks a separate space under duress."*
