package com.obscura.gallery.core.crypto

import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Key hierarchy and domain-separated key derivation conforming to Agent Brief §5 (P1-1).
 *
 * Implements HKDF derivation from the Vault Master Key (VMK) into specialized subkeys:
 * 1. Blob key wrapping key (wraps per-file keys)
 * 2. SQLCipher database passphrase
 * 3. Intruder-log authentication key
 *
 * Also provides per-file random key generation and envelope wrapping bound to the file's mediaId.
 */
object KeyHierarchy {

    const val INFO_BLOB_KEY_WRAP = "obscura:blob-key-wrap:v2"
    const val INFO_SQLCIPHER_PASSPHRASE = "obscura:sqlcipher-passphrase:v2"
    const val INFO_INTRUDER_LOG = "obscura:intruder-log:v2"

    const val KEY_SIZE_BYTES = 32 // 256 bits
    const val IV_SIZE_BYTES = 12
    const val GCM_TAG_SIZE_BITS = 128

    private const val CIPHER_AES_GCM = "AES/GCM/NoPadding"
    private val secureRandom = SecureRandom()

    /**
     * Bundle of specialized subkeys derived from the single Vault Master Key.
     */
    class DerivedSubkeys(
        val blobWrapKey: ByteArray,
        val sqlCipherPassphrase: ByteArray,
        val intruderLogKey: ByteArray
    ) {
        fun zeroize() {
            Arrays.fill(blobWrapKey, 0.toByte())
            Arrays.fill(sqlCipherPassphrase, 0.toByte())
            Arrays.fill(intruderLogKey, 0.toByte())
        }
    }

    /**
     * Envelope-wrapped per-file key.
     */
    data class WrappedFileKey(
        val iv: ByteArray,
        val ciphertext: ByteArray
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false
            other as WrappedFileKey
            if (!iv.contentEquals(other.iv)) return false
            return ciphertext.contentEquals(other.ciphertext)
        }

        override fun hashCode(): Int {
            var result = iv.contentHashCode()
            result = 31 * result + ciphertext.contentHashCode()
            return result
        }

        fun toByteArray(): ByteArray {
            val buffer = ByteBuffer.allocate(4 + iv.size + 4 + ciphertext.size)
            buffer.putInt(iv.size)
            buffer.put(iv)
            buffer.putInt(ciphertext.size)
            buffer.put(ciphertext)
            return buffer.array()
        }

        companion object {
            fun fromByteArray(bytes: ByteArray): WrappedFileKey {
                val buffer = ByteBuffer.wrap(bytes)
                val ivLen = buffer.int
                val iv = ByteArray(ivLen)
                buffer.get(iv)
                val cipherLen = buffer.int
                val ciphertext = ByteArray(cipherLen)
                buffer.get(ciphertext)
                return WrappedFileKey(iv, ciphertext)
            }
        }
    }

    /**
     * Derives all domain-separated subkeys from the VMK using HKDF-Expand.
     */
    fun deriveSubkeys(vmk: ByteArray): DerivedSubkeys {
        require(vmk.size == KEY_SIZE_BYTES) { "VMK must be 32 bytes" }

        // Use a fixed salt for master subkey expansion
        val prk = Hkdf.extract(salt = null, ikm = vmk)

        try {
            val blobWrapKey = Hkdf.expand(
                prk = prk,
                info = INFO_BLOB_KEY_WRAP.toByteArray(Charsets.UTF_8),
                length = KEY_SIZE_BYTES
            )
            val sqlCipherPassphrase = Hkdf.expand(
                prk = prk,
                info = INFO_SQLCIPHER_PASSPHRASE.toByteArray(Charsets.UTF_8),
                length = KEY_SIZE_BYTES
            )
            val intruderLogKey = Hkdf.expand(
                prk = prk,
                info = INFO_INTRUDER_LOG.toByteArray(Charsets.UTF_8),
                length = KEY_SIZE_BYTES
            )

            return DerivedSubkeys(
                blobWrapKey = blobWrapKey,
                sqlCipherPassphrase = sqlCipherPassphrase,
                intruderLogKey = intruderLogKey
            )
        } finally {
            Arrays.fill(prk, 0.toByte())
        }
    }

    /**
     * Derives a deterministic per-file 256-bit AES key bound to mediaId using HKDF-Expand.
     * Guaranteed persistent and constant per mediaId for a given VMK / blobWrapKey.
     */
    fun deriveFileKey(blobWrapKey: ByteArray, mediaId: String): ByteArray {
        require(blobWrapKey.size == KEY_SIZE_BYTES) { "Blob wrap key must be 32 bytes" }
        val prk = Hkdf.extract(salt = null, ikm = blobWrapKey)
        try {
            val info = ("obscura:file-key:v2:" + mediaId).toByteArray(Charsets.UTF_8)
            return Hkdf.expand(prk, info, KEY_SIZE_BYTES)
        } finally {
            Arrays.fill(prk, 0.toByte())
        }
    }

    /**
     * Generates a fresh random 256-bit per-file key.
     */
    fun generateFileKey(): ByteArray {
        val key = ByteArray(KEY_SIZE_BYTES)
        secureRandom.nextBytes(key)
        return key
    }

    /**
     * Wraps a per-file key using the blob wrapping key and AES-256-GCM.
     * Binds the file's mediaId as AAD to prevent cross-file substitution attacks.
     */
    fun wrapFileKey(
        blobWrapKey: ByteArray,
        fileKey: ByteArray,
        mediaId: String
    ): WrappedFileKey {
        require(blobWrapKey.size == KEY_SIZE_BYTES) { "Blob wrap key must be 32 bytes" }
        require(fileKey.size == KEY_SIZE_BYTES) { "File key must be 32 bytes" }

        val iv = ByteArray(IV_SIZE_BYTES)
        secureRandom.nextBytes(iv)

        val cipher = Cipher.getInstance(CIPHER_AES_GCM)
        val keySpec = SecretKeySpec(blobWrapKey, "AES")
        val gcmSpec = GCMParameterSpec(GCM_TAG_SIZE_BITS, iv)
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, gcmSpec)
        cipher.updateAAD(mediaId.toByteArray(Charsets.UTF_8))

        val ciphertext = cipher.doFinal(fileKey)
        return WrappedFileKey(iv = iv, ciphertext = ciphertext)
    }

    /**
     * Unwraps a per-file key using the blob wrapping key and AES-256-GCM.
     * Verifies the file's mediaId AAD to detect tampering or substitution.
     *
     * @throws javax.crypto.AEADBadTagException if authentication fails.
     */
    fun unwrapFileKey(
        blobWrapKey: ByteArray,
        wrappedKey: WrappedFileKey,
        mediaId: String
    ): ByteArray {
        require(blobWrapKey.size == KEY_SIZE_BYTES) { "Blob wrap key must be 32 bytes" }

        val cipher = Cipher.getInstance(CIPHER_AES_GCM)
        val keySpec = SecretKeySpec(blobWrapKey, "AES")
        val gcmSpec = GCMParameterSpec(GCM_TAG_SIZE_BITS, wrappedKey.iv)
        cipher.init(Cipher.DECRYPT_MODE, keySpec, gcmSpec)
        cipher.updateAAD(mediaId.toByteArray(Charsets.UTF_8))

        return cipher.doFinal(wrappedKey.ciphertext)
    }
}
