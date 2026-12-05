# Obscura Threat Model & Security Scope

## 1. Executive Summary

Obscura is an offline-only encrypted photo and video vault for Android. Its protections rest on authenticated encryption (AES-256-GCM AEAD via Tink `AesGcmHkdfStreaming`), SQLCipher database encryption, RFC 9106 Argon2id passcode stretching, and Android Keystore hardware-backed key wrapping (TEE, or StrongBox only when explicitly confirmed at runtime by `KeystoreDiagnostic`).

> Every property stated in Sections 2 and 3 is linked to its verification test; physical device checks pending hardware execution on the iQOO Neo 9 Pro are tracked in [docs/manual-tests.md](manual-tests.md) and [docs/DEVICE_NOTES.md](DEVICE_NOTES.md).

---

## 2. Adversary Scenarios & Defense Boundaries

### Defenses Backed by Code & Tests
1. **Device Theft / Locked Phone Seizure**:
   - Imported blobs and SQLCipher catalog tables remain encrypted at rest under a 256-bit VMK wrapped by Argon2id + a Keystore-protected device secret (`AUTH_DEVICE_CREDENTIAL | AUTH_BIOMETRIC_STRONG`, 30s validity window on API 30+, `D1` Option 1).
   - Removing the Android OS screen lock invalidates the hardware device-secret key (`VaultKeyLostException`), blocking passcode unlock until encrypted backup restoration (`KeystoreManagerTest`, `VaultContainerManagerTest`, `CatalogSqlCipherInstrumentedTest`, manual script `Test 3` in `docs/manual-tests.md`).
2. **Brute-Force / Limiter State Tampering**:
   - Failed attempts are tracked with monotonic + wall-clock timers signed with an HKDF key (`obscura:limiter:v1`) derived from the device secret; any modification to `limiter.state` fails HMAC verification into maximum 3600s lockout (`AttemptLimiterTest`).
3. **Opportunistic Snooping, Screenshots & Accessibility Scraping**:
   - `onActivityStopped` locks sessions and zeroes `VaultKeyMaterial`; `FLAG_SECURE` + `SecureFlagPolicy.SecureOn` cover all activities, dialogs, sheets, camera, QR, and recovery views; API 34+ views set `ACCESSIBILITY_DATA_SENSITIVE_YES`; passcodes reside in wipeable `CharArray` buffers (`VaultSessionManagerTest`, `VaultSessionBackgroundLockInstrumentedTest`, `LockScreenSecurityTest`, manual scripts `Test 4–5`).
4. **Coercion & Decoy Isolation (`D2`)**:
   - Configuring a secondary decoy passcode (`vault_1`) disables and clears Keystore biometric key material (`vault_0` identity binding) with identical directory layouts across both vaults, and biometrics cannot be re-enabled while a decoy is active (`KeystoreManagerTest`, `VaultContainerManagerTest`).
5. **Malformed / Hostile File & Catalog Inputs**:
   - Key headers, segmented streams, encrypted backups, and catalog JSON snapshots enforce size/depth caps and validate AEAD tags before allocation or execution (`ParserFuzzTest`, `CatalogSnapshotFuzzInstrumentedTest`, `StreamingContainerV2Test`).
6. **Network Exfiltration & Export Leaks**:
   - `android.permission.INTERNET` is absent from merged manifests, `allowBackup="false"` is enforced, and image exports stream through `ExifStripper.stripMetadataStream` (`tools/release_check.sh`, `tools/test_leak_audit.sh`, `ExifStripperTest`).

### Explicit Non-Goals & Residual Risks
1. **Compromised OS / Root Malware / Kernel Keylogger**: An attacker with root or compromised OS privileges while the app is actively unlocked can read volatile memory or intercept rendered frames.
2. **Hardware Silicon Extraction**: Invasive physical attacks against the device TEE or StrongBox hardware element are out of scope.
3. **System Picker URI Loss on Process Kill (`A5` / `D3`)**: Android revokes temporary picker URI grants across OS process kills, so interrupted batches stop safely without orphan blobs (`MediaImportDurabilityTest`) and prompt `"N of M imported, reselect the remaining"`.
4. **Transient Video Recording Buffer (`cam_tmp`)**: In-app recorded videos stage briefly inside `noBackupFilesDir/cam_tmp` during `MediaRecorder` finalization before `StreamingContainerV2` ingestion and cleanup in `finally` plus startup sweep.
5. **OS Launcher Package Visibility & Camera Dot**: Discreet aliases (`LauncherAliasManager`) disguise the launcher icon and foreground import notifications (`D3`), while Android Settings -> Apps still lists the installed package and Android's privacy dot triggers during break-in front-camera capture.

---

## 3. Honesty & Terminology Rules

- Never claim an app is `"bug free"`, `"secure"`, `"unbreakable"`, or `"StrongBox-backed"` generically: cite exact hardware probe telemetry (`KeystoreDiagnostic`) and actual test runs only.
- Report physical iQOO Neo 9 Pro and second-device results only after executing them; mark unexecuted hardware gates `pending device run`.
