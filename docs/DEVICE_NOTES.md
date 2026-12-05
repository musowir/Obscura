# Obscura Device Security & Target Hardware Notes

This document records hardware keystore capabilities and authentication behavior probed on target Android devices via `KeystoreDiagnostic.runDiagnostic(context)`.

> **Honesty Rule:** Never assume or assert hardware security levels (such as StrongBox) until verified by a live diagnostic run on that exact physical device.

---

## 1. Runtime Hardware Probe (`KeystoreDiagnostic`)

`com.obscura.gallery.core.keystore.KeystoreDiagnostic.runDiagnostic(context)` checks at runtime:
1. `PackageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)`.
2. Ephemeral `KeyGenParameterSpec` StrongBox generation probe, falling back cleanly to TEE on `StrongBoxUnavailableException` / `ProviderException`.
3. `KeyInfo.securityLevel` (`STRONGBOX`, `TRUSTED_ENVIRONMENT`, or `SOFTWARE`).
4. `BiometricManager.canAuthenticate(BIOMETRIC_STRONG)`.

### iQOO Neo 9 Pro Diagnostic Run
`pending device run` — install APK built from `rebuild`, run Settings -> Security / Diagnostics or `KeystoreHardwareInstrumentedTest`, and paste `DiagnosticResult.toMarkdown()` here.

```text
pending device run
```

### Second-Device Restore & Lock-Screen Test Run
`pending device run` — run `BackupRestoreInstrumentedTest` and `docs/manual-tests.md` (`Test 3`, `Test 5`) on secondary physical hardware / emulator and record observed output here.

---

## 2. Keystore Authentication Configuration (A1 / D1 Option 1 & A2 / D2)

- **Biometric key (`obscura_vault_biometric_key_v2`)**:
  - `AUTH_BIOMETRIC_STRONG`, per-use timeout `0`, `BiometricPrompt.CryptoObject`, `setUnlockedDeviceRequired(true)`, `setInvalidatedByBiometricEnrollment(true)`.
  - Stores and verifies `vault_0` identity inside authenticated payload ciphertext; automatically wiped when a decoy passcode is configured (`D2`).
- **Device-secret key (`obscura_device_secret_key_v3`)**:
  - **API 30+**: `setUserAuthenticationParameters(30, KeyProperties.AUTH_DEVICE_CREDENTIAL or KeyProperties.AUTH_BIOMETRIC_STRONG)`, `setUnlockedDeviceRequired(true)`, `setInvalidatedByBiometricEnrollment(false)`.
  - **API 29**: `setUserAuthenticationValidityDurationSeconds(30)` paired with explicit `KeyguardManager.isDeviceSecure` enforcement.
  - Removing OS screen lock permanently invalidates/blocks the key (`VaultKeyLostException`), transitioning `LockScreen` to `VaultKeyLostView` (`allowPasscodeFallback = false`) requiring encrypted backup restoration.
