package com.obscura.gallery.core.crypto

import java.io.ByteArrayOutputStream
import java.util.Arrays
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographically sound implementation of HKDF (RFC 5869) using HMAC-SHA256.
 *
 * Provides extract-and-expand key derivation with domain separation labels,
 * zeroizing intermediate key buffers to prevent plaintext key exposure in memory.
 */
object Hkdf {

    private const val HMAC_ALGORITHM = "HmacSHA256"
    private const val HASH_LEN = 32 // SHA-256 digest size in bytes

    /**
     * HKDF-Extract: Extracts a pseudorandom key (PRK) from Input Keying Material (IKM).
     *
     * @param salt Optional salt value (a non-secret random value). If null or empty, a string
     *             of HASH_LEN zeros is used per RFC 5869 Section 2.2.
     * @param ikm Input Keying Material.
     * @return Pseudorandom key (32 bytes).
     */
    fun extract(salt: ByteArray?, ikm: ByteArray): ByteArray {
        val effectiveSalt = if (salt == null || salt.isEmpty()) {
            ByteArray(HASH_LEN)
        } else {
            salt
        }

        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(SecretKeySpec(effectiveSalt, HMAC_ALGORITHM))
        return mac.doFinal(ikm)
    }

    /**
     * HKDF-Expand: Expands a pseudorandom key (PRK) to the desired output keying material length.
     *
     * @param prk A pseudorandom key of at least HASH_LEN bytes (usually from HKDF-Extract).
     * @param info Optional context and application specific information (can be zero-length).
     * @param length The desired length of the output keying material in bytes (<= 255 * HASH_LEN).
     * @return Output keying material of the requested length.
     */
    fun expand(prk: ByteArray, info: ByteArray, length: Int): ByteArray {
        require(length > 0) { "Output key length must be positive: $length" }
        val maxLen = 255 * HASH_LEN
        require(length <= maxLen) { "Output key length too large: $length (max $maxLen)" }

        val n = (length + HASH_LEN - 1) / HASH_LEN
        val okm = ByteArray(length)
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(SecretKeySpec(prk, HMAC_ALGORITHM))

        var t = ByteArray(0)
        var bytesWritten = 0

        for (i in 1..n) {
            mac.reset()
            if (t.isNotEmpty()) {
                mac.update(t)
            }
            if (info.isNotEmpty()) {
                mac.update(info)
            }
            mac.update(i.toByte())

            val stepResult = mac.doFinal()
            val toCopy = minOf(HASH_LEN, length - bytesWritten)
            System.arraycopy(stepResult, 0, okm, bytesWritten, toCopy)
            bytesWritten += toCopy

            // Securely wipe previous step buffer
            if (t.isNotEmpty()) {
                Arrays.fill(t, 0.toByte())
            }
            t = stepResult
        }

        if (t.isNotEmpty()) {
            Arrays.fill(t, 0.toByte())
        }

        return okm
    }

    /**
     * Convenience method executing HKDF-Extract and HKDF-Expand in sequence.
     * Intermediate PRK is wiped before returning.
     */
    fun extractAndExpand(
        salt: ByteArray?,
        ikm: ByteArray,
        info: ByteArray,
        length: Int
    ): ByteArray {
        val prk = extract(salt, ikm)
        return try {
            expand(prk, info, length)
        } finally {
            Arrays.fill(prk, 0.toByte())
        }
    }
}
