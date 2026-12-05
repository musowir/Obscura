package com.obscura.gallery.core.keystore

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import android.security.keystore.UserNotAuthenticatedException
import androidx.biometric.BiometricPrompt
import java.security.KeyFactory
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore key management and biometric authorization conforming to Agent Brief §5 (P1-2).
 *
 * Enforces per-use hardware authentication (timeout 0) via BiometricPrompt.CryptoObject,
 * device unlock requirements, biometric invalidation, and explicit handling of
 * KeyPermanentlyInvalidatedException as a recoverable "Vault Key Lost" state.
 */
class KeystoreManager(
    private val keyStoreProvider: String = ANDROID_KEYSTORE
) {

    companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_BIOMETRIC_KEY_ALIAS = "obscura_vault_biometric_key_v2"
        const val DEFAULT_DEVICE_SECRET_ALIAS = "obscura_device_secret_key_v2"
        const val DEFAULT_DEVICE_SECRET_ALIAS_V3 = "obscura_device_secret_key_v3"
        const val DEFAULT_LIMITER_WRAP_ALIAS = "obscura_limiter_wrap_key_v1"
        const val DEVICE_SECRET_AUTH_WINDOW_SECONDS = 30
        const val GCM_TAG_LENGTH_BITS = 128
        const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val DEVICE_SECRET_BYTES = 32
        private const val BIOMETRIC_ROLE_PRIMARY: Byte = 0x01
        const val DEFAULT_PRIMARY_VAULT_IDENTITY = "vault_0"

        /**
         * Returns the platform authentication policy for the credential-bound device secret key (D1 Option 1).
         */
        @JvmStatic
        fun deviceSecretAuthPolicy(apiLevel: Int = Build.VERSION.SDK_INT): DeviceSecretAuthPolicy {
            return if (apiLevel >= Build.VERSION_CODES.R) {
                DeviceSecretAuthPolicy(
                    requireUserAuth = true,
                    timeoutSeconds = DEVICE_SECRET_AUTH_WINDOW_SECONDS,
                    allowDeviceCredential = true,
                    allowBiometricStrong = true,
                    invalidateOnBiometricEnrollment = false
                )
            } else {
                DeviceSecretAuthPolicy(
                    requireUserAuth = true,
                    timeoutSeconds = DEVICE_SECRET_AUTH_WINDOW_SECONDS,
                    allowDeviceCredential = true,
                    allowBiometricStrong = false,
                    invalidateOnBiometricEnrollment = false
                )
            }
        }
    }

    enum class KeyAuthMode {
        PER_USE_BIOMETRIC,
        TIMED_DEVICE_CREDENTIAL,
        UNLOCKED_DEVICE_ONLY
    }

    data class DeviceSecretAuthPolicy(
        val requireUserAuth: Boolean,
        val timeoutSeconds: Int,
        val allowDeviceCredential: Boolean,
        val allowBiometricStrong: Boolean,
        val invalidateOnBiometricEnrollment: Boolean
    )

    /**
     * Information regarding a generated hardware key.
     */
    data class KeyMetadata(
        val alias: String,
        val isStrongBox: Boolean,
        val securityLevel: KeystoreDiagnostic.SecurityLevel,
        val requiresAuth: Boolean
    )

    /**
     * Data wrapper for secrets protected by the Android Keystore biometric key.
     */
    data class WrappedKeystoreSecret(
        val iv: ByteArray,
        val ciphertext: ByteArray
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false
            other as WrappedKeystoreSecret
            if (!iv.contentEquals(other.iv)) return false
            return ciphertext.contentEquals(other.ciphertext)
        }

        override fun hashCode(): Int {
            var result = iv.contentHashCode()
            result = 31 * result + ciphertext.contentHashCode()
            return result
        }
    }

    /**
     * Thrown when the biometric hardware key has been invalidated due to lock screen removal,
     * credential reset, or new biometric enrollment.
     */
    class VaultKeyLostException(
        message: String = "The vault hardware key has been permanently invalidated. " +
                "This occurs when device lock screen credentials are removed or modified.",
        cause: Throwable? = null
    ) : SecurityException(message, cause)

    /**
     * Thrown when the timed OS credential window for the device-secret key has expired
     * and the user must confirm the OS screen lock / strong biometric before unwrapping.
     */
    class DeviceCredentialRequiredException(
        message: String = "Confirm your device screen lock to access the hardware vault key.",
        cause: Throwable? = null
    ) : SecurityException(message, cause)

    /**
     * Thrown when the device does not have a secure lock screen configured (PIN/pattern/password).
     */
    class DeviceLockScreenNotSetException(
        message: String = "Set a device screen lock (PIN, pattern, or password) in Android Settings before creating a vault.",
        cause: Throwable? = null
    ) : SecurityException(message, cause)

    private val keyStore: KeyStore by lazy {
        KeyStore.getInstance(keyStoreProvider).apply { load(null) }
    }

    /**
     * Generates or retrieves an AES-256-GCM hardware key configured with per-use biometric authorization.
     * Prefers StrongBox dedicated hardware, falling back gracefully to TEE if StrongBox is unavailable.
     */
    fun getOrCreateBiometricKey(alias: String = DEFAULT_BIOMETRIC_KEY_ALIAS): KeyMetadata {
        if (keyStore.containsAlias(alias)) {
            val key = getSecretKey(alias)
            return inspectKey(alias, key)
        }

        // Try StrongBox first if supported on device (API 28+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val key = generateKeyInternal(alias, isStrongBox = true, authMode = KeyAuthMode.PER_USE_BIOMETRIC)
                return inspectKey(alias, key)
            } catch (_: Exception) {
                // StrongBoxUnavailableException or ProviderException fallback
            }
        }

        // Fallback to standard TEE
        val key = generateKeyInternal(alias, isStrongBox = false, authMode = KeyAuthMode.PER_USE_BIOMETRIC)
        return inspectKey(alias, key)
    }

    /**
     * Retrieves or generates a credential-bound hardware Keystore AES-256-GCM key for protecting
     * the persistent device secret used in passcode key slots (D1 Option 1).
     */
    fun getOrCreateDeviceSecretKey(alias: String = DEFAULT_DEVICE_SECRET_ALIAS_V3): KeyMetadata {
        if (keyStore.containsAlias(alias)) {
            val key = getSecretKey(alias)
            return inspectKey(alias, key)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val key = generateKeyInternal(alias, isStrongBox = true, authMode = KeyAuthMode.TIMED_DEVICE_CREDENTIAL)
                return inspectKey(alias, key)
            } catch (_: StrongBoxUnavailableException) {
                // Fallback to standard TEE
            } catch (e: Exception) {
                val msg = e.message.orEmpty()
                if (msg.contains("lock screen", ignoreCase = true) || msg.contains("Secure lock screen", ignoreCase = true)) {
                    throw DeviceLockScreenNotSetException(cause = e)
                }
            }
        }

        val key = try {
            generateKeyInternal(alias, isStrongBox = false, authMode = KeyAuthMode.TIMED_DEVICE_CREDENTIAL)
        } catch (e: Exception) {
            val msg = e.message.orEmpty()
            if (msg.contains("lock screen", ignoreCase = true) || msg.contains("Secure lock screen", ignoreCase = true)) {
                throw DeviceLockScreenNotSetException(cause = e)
            }
            throw e
        }
        return inspectKey(alias, key)
    }

    private fun generateKeyInternal(
        alias: String,
        isStrongBox: Boolean,
        authMode: KeyAuthMode = KeyAuthMode.PER_USE_BIOMETRIC
    ): SecretKey {
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, keyStoreProvider)
        val specBuilder = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(authMode != KeyAuthMode.UNLOCKED_DEVICE_ONLY)

        when (authMode) {
            KeyAuthMode.PER_USE_BIOMETRIC -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    specBuilder.setUserAuthenticationParameters(
                        0,
                        KeyProperties.AUTH_BIOMETRIC_STRONG
                    )
                } else {
                    @Suppress("DEPRECATION")
                    specBuilder.setUserAuthenticationValidityDurationSeconds(-1)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    specBuilder.setInvalidatedByBiometricEnrollment(true)
                }
            }
            KeyAuthMode.TIMED_DEVICE_CREDENTIAL -> {
                val policy = deviceSecretAuthPolicy(Build.VERSION.SDK_INT)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    specBuilder.setUserAuthenticationParameters(
                        policy.timeoutSeconds,
                        KeyProperties.AUTH_DEVICE_CREDENTIAL or KeyProperties.AUTH_BIOMETRIC_STRONG
                    )
                } else {
                    @Suppress("DEPRECATION")
                    specBuilder.setUserAuthenticationValidityDurationSeconds(policy.timeoutSeconds)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    specBuilder.setInvalidatedByBiometricEnrollment(policy.invalidateOnBiometricEnrollment)
                }
            }
            KeyAuthMode.UNLOCKED_DEVICE_ONLY -> {
                // Available immediately at app startup while device is unlocked so passive lockout UI
                // and biometric failure counters can seal/verify limiter state with hardware protection.
            }
        }

        // Device must be unlocked to decrypt hardware secret
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            specBuilder.setUnlockedDeviceRequired(true)
        }

        // StrongBox preference
        if (isStrongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            specBuilder.setIsStrongBoxBacked(true)
        }

        keyGenerator.init(specBuilder.build())
        return keyGenerator.generateKey()
    }

    @Suppress("DEPRECATION")
    private fun inspectKey(alias: String, secretKey: SecretKey): KeyMetadata {
        return try {
            val factory = KeyFactory.getInstance(secretKey.algorithm, keyStoreProvider)
            val keyInfo = factory.getKeySpec(secretKey, KeyInfo::class.java) as KeyInfo

            val securityLevel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                when (keyInfo.securityLevel) {
                    KeyProperties.SECURITY_LEVEL_STRONGBOX -> KeystoreDiagnostic.SecurityLevel.STRONGBOX
                    KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> KeystoreDiagnostic.SecurityLevel.TRUSTED_ENVIRONMENT
                    KeyProperties.SECURITY_LEVEL_SOFTWARE -> KeystoreDiagnostic.SecurityLevel.SOFTWARE
                    else -> KeystoreDiagnostic.SecurityLevel.UNKNOWN
                }
            } else {
                if (keyInfo.isInsideSecureHardware) {
                    KeystoreDiagnostic.SecurityLevel.TRUSTED_ENVIRONMENT
                } else {
                    KeystoreDiagnostic.SecurityLevel.SOFTWARE
                }
            }

            KeyMetadata(
                alias = alias,
                isStrongBox = securityLevel == KeystoreDiagnostic.SecurityLevel.STRONGBOX,
                securityLevel = securityLevel,
                requiresAuth = keyInfo.isUserAuthenticationRequired
            )
        } catch (_: Exception) {
            KeyMetadata(
                alias = alias,
                isStrongBox = false,
                securityLevel = KeystoreDiagnostic.SecurityLevel.UNKNOWN,
                requiresAuth = true
            )
        }
    }

    fun getSecretKey(alias: String): SecretKey {
        return try {
            val entry = keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry
                ?: throw IllegalStateException("Key alias '$alias' does not exist in Keystore")
            entry.secretKey
        } catch (e: KeyPermanentlyInvalidatedException) {
            throw VaultKeyLostException(cause = e)
        } catch (e: UnrecoverableKeyException) {
            throw VaultKeyLostException("Hardware key is unrecoverable (lock screen was likely modified)", e)
        }
    }

    /**
     * Initializes a Cipher in ENCRYPT mode wrapped into a BiometricPrompt.CryptoObject.
     */
    fun createEncryptCryptoObject(alias: String = DEFAULT_BIOMETRIC_KEY_ALIAS): BiometricPrompt.CryptoObject {
        try {
            val secretKey = getSecretKey(alias)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            return BiometricPrompt.CryptoObject(cipher)
        } catch (e: KeyPermanentlyInvalidatedException) {
            throw VaultKeyLostException(cause = e)
        } catch (e: UnrecoverableKeyException) {
            throw VaultKeyLostException(cause = e)
        }
    }

    /**
     * Initializes a Cipher in DECRYPT mode with the given IV, wrapped into a BiometricPrompt.CryptoObject.
     */
    fun createDecryptCryptoObject(
        iv: ByteArray,
        alias: String = DEFAULT_BIOMETRIC_KEY_ALIAS
    ): BiometricPrompt.CryptoObject {
        try {
            val secretKey = getSecretKey(alias)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, spec)
            return BiometricPrompt.CryptoObject(cipher)
        } catch (e: KeyPermanentlyInvalidatedException) {
            throw VaultKeyLostException(cause = e)
        } catch (e: UnrecoverableKeyException) {
            throw VaultKeyLostException(cause = e)
        }
    }

    /**
     * Wraps secret bytes using an authenticated Cipher from an authorized CryptoObject.
     */
    fun wrapSecret(authenticatedCipher: Cipher, secret: ByteArray): WrappedKeystoreSecret {
        val iv = authenticatedCipher.iv
        val ciphertext = authenticatedCipher.doFinal(secret)
        return WrappedKeystoreSecret(iv = iv, ciphertext = ciphertext)
    }

    /**
     * Unwraps secret bytes using an authenticated Cipher from an authorized CryptoObject.
     */
    fun unwrapSecret(authenticatedCipher: Cipher, ciphertext: ByteArray): ByteArray {
        return authenticatedCipher.doFinal(ciphertext)
    }

    /**
     * Wraps the Primary vault VMK together with an explicit primary-vault role tag byte
     * and the target vault directory identity inside Keystore-protected AES-GCM ciphertext
     * so biometric unlock can never mis-open decoy or load a VMK into the wrong vault directory (A2 / D2).
     */
    fun wrapPrimaryBiometricSecret(
        authenticatedCipher: Cipher,
        primaryVmk: ByteArray,
        vaultIdentity: String = DEFAULT_PRIMARY_VAULT_IDENTITY
    ): WrappedKeystoreSecret {
        require(primaryVmk.size == 32) { "VMK must be 32 bytes" }
        require(vaultIdentity == DEFAULT_PRIMARY_VAULT_IDENTITY) {
            "Biometrics can only be bound to the primary vault directory"
        }
        val idBytes = vaultIdentity.toByteArray(Charsets.UTF_8)
        val payload = ByteArray(33 + idBytes.size)
        System.arraycopy(primaryVmk, 0, payload, 0, 32)
        payload[32] = BIOMETRIC_ROLE_PRIMARY
        System.arraycopy(idBytes, 0, payload, 33, idBytes.size)
        return try {
            wrapSecret(authenticatedCipher, payload)
        } finally {
            Arrays.fill(payload, 0.toByte())
        }
    }

    /**
     * Unwraps and verifies both the primary-vault role tag and target vault identity
     * from biometric ciphertext.
     */
    fun unwrapPrimaryBiometricSecret(
        authenticatedCipher: Cipher,
        ciphertext: ByteArray,
        expectedVaultIdentity: String = DEFAULT_PRIMARY_VAULT_IDENTITY
    ): ByteArray {
        val payload = unwrapSecret(authenticatedCipher, ciphertext)
        return try {
            if (!isValidPrimaryBiometricPayload(payload, expectedVaultIdentity)) {
                throw SecurityException("Biometric payload vault identity/role mismatch or invalid VMK length")
            }
            payload.copyOfRange(0, 32)
        } finally {
            Arrays.fill(payload, 0.toByte())
        }
    }

    internal fun isValidPrimaryBiometricPayload(
        payload: ByteArray,
        expectedVaultIdentity: String = DEFAULT_PRIMARY_VAULT_IDENTITY
    ): Boolean {
        val expectedIdBytes = expectedVaultIdentity.toByteArray(Charsets.UTF_8)
        if (expectedIdBytes.isEmpty() || payload.size != 33 + expectedIdBytes.size) {
            return false
        }
        if (payload[32] != BIOMETRIC_ROLE_PRIMARY) {
            return false
        }
        val actualIdBytes = payload.copyOfRange(33, payload.size)
        return actualIdBytes.contentEquals(expectedIdBytes)
    }

    /**
     * Retrieves or provisions a hardware-wrapped 256-bit device secret so passcode slots
     * remain bound to this device's Keystore and OS screen lock credential (S-01, D1 Option 1).
     */
    fun unwrapOrCreateDeviceSecret(
        wrappedBytes: ByteArray?,
        ivBytes: ByteArray?,
        onPersistNewWrapped: (WrappedKeystoreSecret) -> Unit,
        alias: String = DEFAULT_DEVICE_SECRET_ALIAS_V3,
        isDeviceSecure: Boolean = true
    ): ByteArray {
        val hasExisting = wrappedBytes != null && ivBytes != null && wrappedBytes.isNotEmpty() && ivBytes.isNotEmpty()
        if (!isDeviceSecure) {
            if (hasExisting) {
                throw VaultKeyLostException("Device lock screen was removed, permanently invalidating the hardware vault key.")
            } else {
                throw DeviceLockScreenNotSetException()
            }
        }

        if (hasExisting) {
            return try {
                val key = getSecretKey(alias)
                val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, ivBytes!!))
                cipher.doFinal(wrappedBytes!!)
            } catch (e: UserNotAuthenticatedException) {
                throw DeviceCredentialRequiredException(cause = e)
            } catch (e: KeyPermanentlyInvalidatedException) {
                throw VaultKeyLostException("Device hardware key invalidated", e)
            } catch (e: UnrecoverableKeyException) {
                throw VaultKeyLostException("Device hardware key unrecoverable", e)
            } catch (e: Exception) {
                throw VaultKeyLostException("Failed to unwrap hardware device secret", e)
            }
        }

        getOrCreateDeviceSecretKey(alias)
        val secret = ByteArray(DEVICE_SECRET_BYTES)
        java.security.SecureRandom().nextBytes(secret)
        return try {
            val wrapped = wrapDeviceSecretWithAlias(secret, alias)
            onPersistNewWrapped(wrapped)
            secret.clone()
        } finally {
            Arrays.fill(secret, 0.toByte())
        }
    }

    /**
     * Wraps an existing device secret under a credential-bound hardware key (used when migrating legacy aliases).
     */
    fun wrapDeviceSecretWithAlias(
        secret: ByteArray,
        alias: String = DEFAULT_DEVICE_SECRET_ALIAS_V3
    ): WrappedKeystoreSecret {
        getOrCreateDeviceSecretKey(alias)
        return try {
            val key = getSecretKey(alias)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            WrappedKeystoreSecret(
                iv = cipher.iv,
                ciphertext = cipher.doFinal(secret)
            )
        } catch (e: UserNotAuthenticatedException) {
            throw DeviceCredentialRequiredException(cause = e)
        } catch (e: KeyPermanentlyInvalidatedException) {
            throw VaultKeyLostException("Device hardware key invalidated", e)
        } catch (e: UnrecoverableKeyException) {
            throw VaultKeyLostException("Device hardware key unrecoverable", e)
        }
    }

    /**
     * Wraps the HKDF-derived AttemptLimiter HMAC key with an unlocked-device hardware key so
     * passive LockScreen lockout checks can verify limiter.state without credential prompts.
     */
    fun wrapLimiterHmacKey(
        derivedHmacKey: ByteArray,
        alias: String = DEFAULT_LIMITER_WRAP_ALIAS
    ): WrappedKeystoreSecret {
        if (!keyStore.containsAlias(alias)) {
            generateKeyInternal(alias, isStrongBox = false, authMode = KeyAuthMode.UNLOCKED_DEVICE_ONLY)
        }
        val key = getSecretKey(alias)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        return WrappedKeystoreSecret(
            iv = cipher.iv,
            ciphertext = cipher.doFinal(derivedHmacKey)
        )
    }

    /**
     * Unwraps the HKDF-derived AttemptLimiter HMAC key from Keystore storage.
     */
    fun unwrapLimiterHmacKey(
        wrappedBytes: ByteArray,
        ivBytes: ByteArray,
        alias: String = DEFAULT_LIMITER_WRAP_ALIAS
    ): ByteArray? {
        return try {
            if (!keyStore.containsAlias(alias)) return null
            val key = getSecretKey(alias)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, ivBytes))
            cipher.doFinal(wrappedBytes)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Deletes the biometric key entry from the Keystore.
     */
    fun deleteKey(alias: String = DEFAULT_BIOMETRIC_KEY_ALIAS) {
        if (keyStore.containsAlias(alias)) {
            keyStore.deleteEntry(alias)
        }
    }

    fun hasKey(alias: String = DEFAULT_BIOMETRIC_KEY_ALIAS): Boolean {
        return keyStore.containsAlias(alias)
    }
}
