package com.obscura.gallery.crypto

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * High-performance, zero-knowledge cryptographic engine implementing
 * Authenticated Encryption with Associated Data (AEAD) via AES-256-GCM.
 *
 * Implements Envelope Encryption:
 * - Each photo payload is encrypted with a unique, random Data Encryption Key (DEK).
 * - Each DEK is wrapped using the Master Key Encryption Key (KEK) derived from user password.
 * - Authenticated with 128-bit authentication tag to prevent any bit-flipping / ciphertext tampering.
 */
object CryptoEngine {

    const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    const val GCM_TAG_LENGTH_BITS = 128
    const val GCM_IV_LENGTH_BYTES = 12 // 96-bit IV recommended by NIST SP 800-38D
    const val KEY_SIZE_BITS = 256

    private val secureRandom = SecureRandom()

    /**
     * Generates a unique 256-bit random Data Encryption Key (DEK).
     */
    fun generateDataKey(): SecretKey {
        val keyGen = KeyGenerator.getInstance("AES")
        keyGen.init(KEY_SIZE_BITS, secureRandom)
        return keyGen.generateKey()
    }

    /**
     * Generates a unique 96-bit (12-byte) initialization vector / nonce.
     */
    fun generateNonce(): ByteArray {
        val nonce = ByteArray(GCM_IV_LENGTH_BYTES)
        secureRandom.nextBytes(nonce)
        return nonce
    }

    /**
     * Encrypts plaintext data using AES-256-GCM.
     * The resulting ciphertext includes the 128-bit authentication tag appended automatically by GCM.
     */
    fun encrypt(
        plaintext: ByteArray,
        key: SecretKey,
        iv: ByteArray,
        associatedData: ByteArray? = null
    ): ByteArray {
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
        cipher.init(Cipher.ENCRYPT_MODE, key, spec)

        if (associatedData != null) {
            cipher.updateAAD(associatedData)
        }

        return cipher.doFinal(plaintext)
    }

    /**
     * Decrypts ciphertext using AES-256-GCM and verifies the 128-bit authentication tag.
     * Throws AEADBadTagException if the ciphertext or associated data has been tampered with.
     */
    fun decrypt(
        ciphertext: ByteArray,
        key: SecretKey,
        iv: ByteArray,
        associatedData: ByteArray? = null
    ): ByteArray {
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
        cipher.init(Cipher.DECRYPT_MODE, key, spec)

        if (associatedData != null) {
            cipher.updateAAD(associatedData)
        }

        return cipher.doFinal(ciphertext)
    }

    /**
     * Wraps (encrypts) a Data Encryption Key using the Master Key (KEK).
     */
    fun wrapKey(dek: SecretKey, kek: SecretKey, iv: ByteArray): ByteArray {
        return encrypt(dek.encoded, kek, iv, "DEK_WRAP_V1".toByteArray(Charsets.UTF_8))
    }

    /**
     * Unwraps (decrypts) a Data Encryption Key using the Master Key (KEK).
     */
    fun unwrapKey(wrappedDek: ByteArray, kek: SecretKey, iv: ByteArray): SecretKey {
        val rawKeyBytes = decrypt(wrappedDek, kek, iv, "DEK_WRAP_V1".toByteArray(Charsets.UTF_8))
        return try {
            SecretKeySpec(rawKeyBytes, "AES")
        } finally {
            SecureMemory.wipe(rawKeyBytes)
        }
    }
}
