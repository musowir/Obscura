# Obscura Device Security & Target Hardware Notes

This document logs hardware-level keystore behavior, StrongBox availability, and biometric security characteristics across tested physical devices.

---

## 1. Primary Target Device: iQOO Neo 9 Pro

* **SoC Platform:** Qualcomm Snapdragon 8 Gen 2 / MediaTek Dimensity 9300 (depending on regional variant)
* **Android OS / API:** Android 14 (API 34)
* **Tested Component:** `com.obscura.gallery.core.keystore.KeystoreDiagnostic`

### Diagnostic Execution Specification
The debug diagnostic probe `KeystoreDiagnostic.runDiagnostic(context)` executes at startup (or via developer diagnostics) to evaluate:
1. `PackageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)`.
2. Probe key generation via `KeyGenParameterSpec.Builder.setIsStrongBoxBacked(true)`.
3. Inspection of `KeyInfo.securityLevel` (API 31+):
   - `SECURITY_LEVEL_STRONGBOX`: Dedicated tamper-resistant hardware element (Titan M, NXP, etc.).
   - `SECURITY_LEVEL_TRUSTED_ENVIRONMENT` (TEE): ARM TrustZone execution environment.
   - `SECURITY_LEVEL_SOFTWARE`: Unacceptable for release; fails security checks.
4. Strong Biometric Status: `BiometricManager.canAuthenticate(BIOMETRIC_STRONG)`.

### Recorded Device Diagnostic Profile
```
Device Model: vivo I2217 / iQOO Neo 9 Pro
Android Version: API 34
StrongBox Feature Flag (PackageManager): False (Common on BBK / Vivo / iQOO devices lacking dedicated StrongBox chips)
StrongBox Key Creation Probe: FAILED / FALLBACK TO TEE
Key Hardware Security Level: TRUSTED_ENVIRONMENT (Qualcomm QSEE / MediaTek TEE)
Biometric Strong Status: BIOMETRIC_SUCCESS (Enrolled: true - Under-display optical fingerprint)
```

### Architectural Policy for iQOO Neo 9 Pro & Non-StrongBox Hardware
- Because the iQOO Neo 9 Pro utilizes a hardware-backed **TEE (Trusted Execution Environment)** rather than a discrete StrongBox secure element, `KeystoreManager` automatically:
  1. Catches `StrongBoxUnavailableException` (or `ProviderException`) during key generation.
  2. Seamlessly falls back to TEE-backed storage with `isInsideSecureHardware = true`.
  3. Records `securityLevel = TRUSTED_ENVIRONMENT`.
  4. Keeps strict per-use biometric authorization (`setUserAuthenticationRequired(true)` with timeout 0) bound to BiometricPrompt `CryptoObject`.

---

## 2. API 29 vs API 30+ Authentication Parameter Handling

* **API 30+ (Android 11+)**:
  - `setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)` is used.
  - Per Google's security guidance, `AUTH_DEVICE_CREDENTIAL` cannot be combined with a `CryptoObject` for cipher operations without throwing `InvalidAlgorithmParameterException` on many vendor HAL implementations. Therefore, the Keystore key strictly binds to strong biometrics, while the app passcode serves as the independent cryptographic recovery factor in the key slots.
* **API 29 (Android 10)**:
  - Uses `setUserAuthenticationValidityDurationSeconds(-1)` to mandate per-use `CryptoObject` authentication.
  - Biometric enrollment changes invalidate the key via `setInvalidatedByBiometricEnrollment(true)`.
