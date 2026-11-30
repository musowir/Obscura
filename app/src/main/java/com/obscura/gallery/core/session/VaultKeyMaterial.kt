package com.obscura.gallery.core.session

import com.obscura.gallery.core.crypto.KeyHierarchy
import java.util.Arrays

/**
 * Manages raw in-memory cryptographic key material for an active vault session.
 *
 * Holds raw byte buffers under direct control so that upon lock, the actual memory
 * buffers are zeroized in place using [Arrays.fill]. Never relies on [javax.crypto.SecretKey.getEncoded],
 * which creates detached copies leaving the underlying buffer intact in memory.
 */
class VaultKeyMaterial(
    rawVmk: ByteArray
) {
    init {
        require(rawVmk.size == 32) { "Vault Master Key (VMK) must be exactly 32 bytes (256 bits)" }
    }

    // Direct, controlled internal buffers
    private val vmkBuffer: ByteArray = rawVmk.clone()
    val subkeys: KeyHierarchy.DerivedSubkeys = KeyHierarchy.deriveSubkeys(vmkBuffer)

    @Volatile
    private var isDestroyed: Boolean = false

    val isAlive: Boolean
        get() = !isDestroyed

    /**
     * Executes an operation with the raw VMK buffer.
     * Throws [IllegalStateException] if the session has been locked and zeroized.
     */
    fun <T> withVmk(block: (ByteArray) -> T): T {
        check(!isDestroyed) { "Vault key material has been zeroized" }
        return block(vmkBuffer)
    }

    /**
     * Executes an operation with the derived blob key wrapping key.
     */
    fun <T> withBlobWrapKey(block: (ByteArray) -> T): T {
        check(!isDestroyed) { "Vault key material has been zeroized" }
        return block(subkeys.blobWrapKey)
    }

    /**
     * Executes an operation with the derived SQLCipher database passphrase.
     */
    fun <T> withSqlCipherPassphrase(block: (ByteArray) -> T): T {
        check(!isDestroyed) { "Vault key material has been zeroized" }
        return block(subkeys.sqlCipherPassphrase)
    }

    /**
     * Executes an operation with the derived intruder log key.
     */
    fun <T> withIntruderLogKey(block: (ByteArray) -> T): T {
        check(!isDestroyed) { "Vault key material has been zeroized" }
        return block(subkeys.intruderLogKey)
    }

    /**
     * Wipes all internal key buffers with zeroes and permanently invalidates this instance.
     */
    fun zeroize() {
        if (isDestroyed) return
        isDestroyed = true
        Arrays.fill(vmkBuffer, 0.toByte())
        subkeys.zeroize()
    }

    /**
     * Verification probe for tests and audits: returns true only if all internal byte buffers
     * have been filled with zero bytes and marked destroyed.
     */
    fun isZeroized(): Boolean {
        if (!isDestroyed) return false
        for (b in vmkBuffer) {
            if (b != 0.toByte()) return false
        }
        for (b in subkeys.blobWrapKey) {
            if (b != 0.toByte()) return false
        }
        for (b in subkeys.sqlCipherPassphrase) {
            if (b != 0.toByte()) return false
        }
        for (b in subkeys.intruderLogKey) {
            if (b != 0.toByte()) return false
        }
        return true
    }
}
