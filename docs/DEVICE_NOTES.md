# Obscura Device Security & Target Hardware Notes

This document describes how `KeystoreDiagnostic` and `Argon2KeyDerivation` probe and adapt to physical Android hardware.

> **Important:** Hardware profiles must be recorded by running `KeystoreDiagnostic.runDiagnostic(context)` directly on the target device (never assumed from device marketing specs).

---

## 1. Hardware Diagnostic Probe Specification

`com.obscura.gallery.core.keystore.KeystoreDiagnostic.runDiagnostic(context)` executes at runtime to evaluate:
1. `PackageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)`.
2. Key creation probe via `KeyGenParameterSpec.Builder.setIsStrongBoxBacked(true)`.
3. Inspection of `KeyInfo.securityLevel` (API 31+):
   - `SECURITY_LEVEL_STRONGBOX`: Dedicated tamper-resistant hardware element.
   - `SECURITY_LEVEL_TRUSTED_ENVIRONMENT` (TEE): Hardware execution environment (e.g., TrustZone / QSEE).
   - `SECURITY_LEVEL_SOFTWARE`: Rejected for hardware-backed claims.
4. Strong biometric enrollment status via `BiometricManager.canAuthenticate(BIOMETRIC_STRONG)`.

### Pending Physical Device Runs
* **Target Device:** iQOO Neo 9 Pro / physical test phone — run Settings -> Security / `ComponentSandboxScreen` or instrumentation test on the hardware and append the live `DiagnosticResult.toMarkdown()` output below:

```text
[Pending hardware run on physical device via KeystoreDiagnostic.runDiagnostic(context)]
```

### Fallback Policy for TEE Devices
When StrongBox is absent or throws `StrongBoxUnavailableException` / `ProviderException`, `KeystoreManager` falls back cleanly to TEE-backed AES-256-GCM keys while preserving:
1. Non-biometric hardware device secret wrapping (`setUnlockedDeviceRequired(true)`) bound to all passcode key slots (`S-01`).
2. Strict per-use biometric authorization (`AUTH_BIOMETRIC_STRONG`, timeout `0`) bound to BiometricPrompt `CryptoObject` (`DEFAULT_BIOMETRIC_KEY_ALIAS`).
3. On-device calibrated Argon2id parameters stored per slot (`Argon2KeyDerivation.calibrate()`).

---

## 2. API 29 vs API 30+ Authentication Parameter Handling

* **API 30+ (Android 11+)**:
  - `setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)` is used.
  - Per Google's security guidance, `AUTH_DEVICE_CREDENTIAL` cannot be combined with a `CryptoObject` for cipher operations without throwing `InvalidAlgorithmParameterException` on many vendor HAL implementations. Therefore, the Keystore key strictly binds to strong biometrics, while the app passcode serves as the independent cryptographic recovery factor in the key slots.
* **API 29 (Android 10)**:
  - Uses `setUserAuthenticationValidityDurationSeconds(-1)` to mandate per-use `CryptoObject` authentication.
  - Biometric enrollment changes invalidate the key via `setInvalidatedByBiometricEnrollment(true)`.
