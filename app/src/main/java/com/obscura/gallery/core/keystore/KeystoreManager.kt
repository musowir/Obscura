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
        const val GCM_TAG_LENGTH_BITS = 128
        const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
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
                val key = generateKeyInternal(alias, isStrongBox = true)
                return inspectKey(alias, key)
            } catch (e: Exception) {
                // StrongBoxUnavailableException or ProviderException fallback
            }
        }

        // Fallback to standard TEE
        val key = generateKeyInternal(alias, isStrongBox = false)
        return inspectKey(alias, key)
    }

    private fun generateKeyInternal(alias: String, isStrongBox: Boolean): SecretKey {
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, keyStoreProvider)
        val specBuilder = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)

        // Per-use authentication (timeout 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // API 30+: setUserAuthenticationParameters(0, AUTH_BIOMETRIC_STRONG)
            // Note: DEVICE_CREDENTIAL cannot be combined with CryptoObject for cipher operations
            // on many Android devices without throwing InvalidAlgorithmParameterException,
            // so we enforce strong biometrics here and use the app-level passcode as fallback factor.
            specBuilder.setUserAuthenticationParameters(
                0,
                KeyProperties.AUTH_BIOMETRIC_STRONG
            )
        } else {
            // Below API 30: -1 enforces per-use authentication requiring a CryptoObject
            @Suppress("DEPRECATION")
            specBuilder.setUserAuthenticationValidityDurationSeconds(-1)
        }

        // Must be unlocked
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            specBuilder.setUnlockedDeviceRequired(true)
        }

        // Invalidate key if new biometric enrollment is added
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            specBuilder.setInvalidatedByBiometricEnrollment(true)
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
