package com.obscura.gallery.crypto

import java.security.NoSuchAlgorithmException
import java.security.SecureRandom
import java.security.spec.InvalidKeySpecException
import java.security.spec.KeySpec
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Key Derivation Engine implementing PBKDF2-HMAC-SHA256 with cryptographically
 * secure salt generation and high iteration resistance against GPU/ASIC brute force.
 */
object KeyDerivation {

    private const val ALGORITHM = "PBKDF2WithHmacSHA256"
    const val DEFAULT_ITERATIONS = 120_000
    const val KEY_LENGTH_BITS = 256
    const val SALT_LENGTH_BYTES = 32

    private val secureRandom = SecureRandom()

    /**
     * Generates a 32-byte (256-bit) cryptographically strong random salt.
     */
    fun generateSalt(): ByteArray {
        val salt = ByteArray(SALT_LENGTH_BYTES)
        secureRandom.nextBytes(salt)
        return salt
    }

    /**
     * Derives a 256-bit SecretKey from a password and salt.
     */
    fun deriveKey(
        password: CharArray,
        salt: ByteArray,
        iterations: Int = DEFAULT_ITERATIONS
    ): SecretKey {
        return try {
            val keySpec: KeySpec = PBEKeySpec(password, salt, iterations, KEY_LENGTH_BITS)
            val factory = SecretKeyFactory.getInstance(ALGORITHM)
            val derivedBytes = factory.generateSecret(keySpec).encoded
            SecretKeySpec(derivedBytes, "AES")
        } catch (e: Exception) {
            throw SecurityException("Failed to derive cryptographic key: ${e.message}", e)
        }
    }

    /**
     * Computes a constant-time verification hash for validating vault unlock
     * without compromising the master key.
     */
    fun computeVerificationHash(masterKey: SecretKey, salt: ByteArray): ByteArray {
        val mac = javax.crypto.Mac.getInstance("HmacSHA256")
        mac.init(masterKey)
        return mac.doFinal(salt)
    }

    /**
     * Compares two byte arrays in constant time to prevent timing side-channel attacks.
     */
    fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var result = 0
        for (i in a.indices) {
            result = result or (a[i].toInt() xor b[i].toInt())
        }
        return result == 0
    }
}
