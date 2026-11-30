package com.obscura.gallery.core.crypto

import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Representation of a single independent key slot in the LUKS-style vault header.
 *
 * Each slot can unwrap the single Vault Master Key (VMK). Changing a passcode
 * only rewrites its specific slot without requiring re-encryption of stored media.
 */
data class KeySlot(
    val slotId: Int,
    val state: Int,
    val slotType: Int,
    val salt: ByteArray,
    val argon2Params: Argon2KeyDerivation.Argon2Params,
    val iv: ByteArray,
    val wrappedVmk: ByteArray
) {
    companion object {
        const val STATE_EMPTY = 0
        const val STATE_ACTIVE = 1
        const val STATE_DISABLED = 2

        const val TYPE_PASSCODE_KEYSTORE = 1
        const val TYPE_RECOVERY_KEY = 2

        const val GCM_TAG_LENGTH_BITS = 128
        const val IV_LENGTH_BYTES = 12
        const val VMK_LENGTH_BYTES = 32

        private const val CIPHER_AES_GCM = "AES/GCM/NoPadding"
        private const val HKDF_INFO_SLOT_WRAP = "obscura:slot-wrap-key:v2"

        private val secureRandom = SecureRandom()

        /**
         * Creates an active KeySlot by wrapping the given VMK with stretched passcode
         * and optional hardware Keystore secret.
         */
        fun createSlot(
            slotId: Int,
            slotType: Int,
            vmk: ByteArray,
            passcode: CharArray,
            keystoreSecret: ByteArray? = null,
            params: Argon2KeyDerivation.Argon2Params = Argon2KeyDerivation.DEFAULT_PARAMS
        ): KeySlot {
            require(vmk.size == VMK_LENGTH_BYTES) { "VMK must be 32 bytes (256-bit)" }

            val salt = Argon2KeyDerivation.generateSalt(params.saltLengthBytes)
            val iv = ByteArray(IV_LENGTH_BYTES)
            secureRandom.nextBytes(iv)

            val slotWrappingKey = deriveSlotWrappingKey(passcode, salt, params, keystoreSecret)
            val aad = computeAad(slotId, slotType)

            try {
                val cipher = Cipher.getInstance(CIPHER_AES_GCM)
                val keySpec = SecretKeySpec(slotWrappingKey, "AES")
                val gcmSpec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
                cipher.init(Cipher.ENCRYPT_MODE, keySpec, gcmSpec)
                cipher.updateAAD(aad)

                val wrappedVmk = cipher.doFinal(vmk)

                return KeySlot(
                    slotId = slotId,
                    state = STATE_ACTIVE,
                    slotType = slotType,
                    salt = salt,
                    argon2Params = params,
                    iv = iv,
                    wrappedVmk = wrappedVmk
                )
            } finally {
                Arrays.fill(slotWrappingKey, 0.toByte())
            }
        }

        /**
         * Derives the Slot Wrapping Key (SWK) using Argon2id and HKDF.
         */
        private fun deriveSlotWrappingKey(
            passcode: CharArray,
            salt: ByteArray,
            params: Argon2KeyDerivation.Argon2Params,
            keystoreSecret: ByteArray?
        ): ByteArray {
            val stretchedPasscode = Argon2KeyDerivation.stretchPasscode(passcode, salt, params)
            try {
                val ikm = if (keystoreSecret != null && keystoreSecret.isNotEmpty()) {
                    val combined = ByteArray(stretchedPasscode.size + keystoreSecret.size)
                    System.arraycopy(stretchedPasscode, 0, combined, 0, stretchedPasscode.size)
                    System.arraycopy(keystoreSecret, 0, combined, stretchedPasscode.size, keystoreSecret.size)
                    combined
                } else {
                    stretchedPasscode.copyOf()
                }

                try {
                    return Hkdf.extractAndExpand(
                        salt = salt,
                        ikm = ikm,
                        info = HKDF_INFO_SLOT_WRAP.toByteArray(Charsets.UTF_8),
                        length = 32
                    )
                } finally {
                    Arrays.fill(ikm, 0.toByte())
                }
            } finally {
                Arrays.fill(stretchedPasscode, 0.toByte())
            }
        }

        /**
         * Cryptographically binds the slot index and slot type as Associated Authenticated Data (AAD).
         */
        private fun computeAad(slotId: Int, slotType: Int): ByteArray {
            val buffer = ByteBuffer.allocate(8)
            buffer.putInt(slotId)
            buffer.putInt(slotType)
            return buffer.array()
        }
    }

    /**
     * Unwraps the Vault Master Key (VMK) from this slot.
     *
     * @throws javax.crypto.AEADBadTagException if authentication fails (wrong passcode/keystore).
     */
    fun unwrapVmk(
        passcode: CharArray,
        keystoreSecret: ByteArray? = null
    ): ByteArray {
        check(state == STATE_ACTIVE) { "Slot $slotId is not active (state=$state)" }

        val slotWrappingKey = deriveSlotWrappingKey(passcode, salt, argon2Params, keystoreSecret)
        val aad = computeAad(slotId, slotType)

        try {
            val cipher = Cipher.getInstance(CIPHER_AES_GCM)
            val keySpec = SecretKeySpec(slotWrappingKey, "AES")
            val gcmSpec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
            cipher.init(Cipher.DECRYPT_MODE, keySpec, gcmSpec)
            cipher.updateAAD(aad)

            return cipher.doFinal(wrappedVmk)
        } finally {
            Arrays.fill(slotWrappingKey, 0.toByte())
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as KeySlot
        if (slotId != other.slotId) return false
        if (state != other.state) return false
        if (slotType != other.slotType) return false
        if (!salt.contentEquals(other.salt)) return false
        if (argon2Params != other.argon2Params) return false
        if (!iv.contentEquals(other.iv)) return false
        return wrappedVmk.contentEquals(other.wrappedVmk)
    }

    override fun hashCode(): Int {
        var result = slotId
        result = 31 * result + state
        result = 31 * result + slotType
        result = 31 * result + salt.contentHashCode()
        result = 31 * result + argon2Params.hashCode()
        result = 31 * result + iv.contentHashCode()
        result = 31 * result + wrappedVmk.contentHashCode()
        return result
    }
}
