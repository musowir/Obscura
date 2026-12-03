package com.obscura.gallery.core.keystore

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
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
        const val GCM_TAG_LENGTH_BITS = 128
        const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val DEVICE_SECRET_BYTES = 32
        private const val BIOMETRIC_ROLE_PRIMARY: Byte = 0x01
    }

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
        message: String = "The vault hardware biometric key has been permanently invalidated. " +
                "This occurs when device lock screen credentials are removed or modified.",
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
                val key = generateKeyInternal(alias, isStrongBox = true, requireUserAuth = true)
                return inspectKey(alias, key)
            } catch (e: Exception) {
                // StrongBoxUnavailableException or ProviderException fallback
            }
        }

        // Fallback to standard TEE
        val key = generateKeyInternal(alias, isStrongBox = false, requireUserAuth = true)
        return inspectKey(alias, key)
    }

    /**
     * Retrieves or generates a non-biometric hardware Keystore AES-256-GCM key bound to unlocked
     * device state for protecting the persistent device secret used in passcode key slots (S-01).
     */
    fun getOrCreateDeviceSecretKey(alias: String = DEFAULT_DEVICE_SECRET_ALIAS): KeyMetadata {
        if (keyStore.containsAlias(alias)) {
            val key = getSecretKey(alias)
            return inspectKey(alias, key)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val key = generateKeyInternal(alias, isStrongBox = true, requireUserAuth = false)
                return inspectKey(alias, key)
            } catch (_: Exception) {
                // Fallback to standard TEE
            }
        }

        val key = generateKeyInternal(alias, isStrongBox = false, requireUserAuth = false)
        return inspectKey(alias, key)
    }

    private fun generateKeyInternal(
        alias: String,
        isStrongBox: Boolean,
        requireUserAuth: Boolean = true
    ): SecretKey {
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, keyStoreProvider)
        val specBuilder = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(requireUserAuth)

        if (requireUserAuth) {
            // Per-use authentication (timeout 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // Note: DEVICE_CREDENTIAL cannot be combined with CryptoObject for cipher operations
                // on many Android devices without throwing InvalidAlgorithmParameterException,
                // so we enforce strong biometrics here and use the app-level passcode as fallback factor.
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
     * inside Keystore-protected AES-GCM ciphertext so biometric unlock can never mis-open decoy.
     */
    fun wrapPrimaryBiometricSecret(
        authenticatedCipher: Cipher,
        primaryVmk: ByteArray
    ): WrappedKeystoreSecret {
        require(primaryVmk.size == 32) { "VMK must be 32 bytes" }
        val payload = ByteArray(33)
        System.arraycopy(primaryVmk, 0, payload, 0, 32)
        payload[32] = BIOMETRIC_ROLE_PRIMARY
        return try {
            wrapSecret(authenticatedCipher, payload)
        } finally {
            Arrays.fill(payload, 0.toByte())
        }
    }

    /**
     * Unwraps and verifies the primary-vault role tag from biometric ciphertext.
     */
    fun unwrapPrimaryBiometricSecret(
        authenticatedCipher: Cipher,
        ciphertext: ByteArray
    ): ByteArray {
        val payload = unwrapSecret(authenticatedCipher, ciphertext)
        return try {
            if (!isValidPrimaryBiometricPayload(payload)) {
                throw SecurityException("Biometric payload role mismatch or invalid VMK length")
            }
            payload.copyOfRange(0, 32)
        } finally {
            Arrays.fill(payload, 0.toByte())
        }
    }

    internal fun isValidPrimaryBiometricPayload(payload: ByteArray): Boolean {
        return payload.size == 33 && payload[32] == BIOMETRIC_ROLE_PRIMARY
    }

    /**
     * Retrieves or provisions a hardware-wrapped 256-bit device secret so passcode slots
     * remain bound to this device's Keystore (S-01).
     */
    fun unwrapOrCreateDeviceSecret(
        wrappedBytes: ByteArray?,
        ivBytes: ByteArray?,
        onPersistNewWrapped: (WrappedKeystoreSecret) -> Unit,
        alias: String = DEFAULT_DEVICE_SECRET_ALIAS
    ): ByteArray {
        if (wrappedBytes != null && ivBytes != null && wrappedBytes.isNotEmpty() && ivBytes.isNotEmpty()) {
            return try {
                val key = getSecretKey(alias)
                val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, ivBytes))
                cipher.doFinal(wrappedBytes)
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
            val key = getSecretKey(alias)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val wrapped = WrappedKeystoreSecret(
                iv = cipher.iv,
                ciphertext = cipher.doFinal(secret)
            )
            onPersistNewWrapped(wrapped)
            secret.clone()
        } finally {
            Arrays.fill(secret, 0.toByte())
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
