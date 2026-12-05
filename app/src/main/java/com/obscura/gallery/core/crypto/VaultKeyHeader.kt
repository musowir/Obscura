package com.obscura.gallery.core.crypto

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.util.Arrays
import javax.crypto.AEADBadTagException

/**
 * LUKS-style master key header for Obscura vault containers.
 *
 * Houses versioned key slots that independently wrap the 256-bit Vault Master Key (VMK).
 * Notice: This structure contains NO fields or flags that distinguish a primary vault
 * from a decoy vault. Both vaults share byte-for-byte identical layout and metadata format.
 */
data class VaultKeyHeader(
    val version: Int = CURRENT_VERSION,
    val createdAtTimestamp: Long = System.currentTimeMillis(),
    val slots: List<KeySlot>
) {
    companion object {
        const val MAGIC = 0x4F42534B // ASCII "OBSK"
        const val CURRENT_VERSION = 2
        const val MAX_SLOTS = 8
        const val MAX_HEADER_BYTES = 1024 * 1024 // 1 MiB cap for untrusted header reads
        const val MAX_SALT_BYTES = 1024
        const val MAX_IV_BYTES = 64
        const val MAX_WRAPPED_VMK_BYTES = 1024
        const val MAX_ARGON2_ITERATIONS = 1_000_000
        const val MAX_ARGON2_MEMORY_KIB = 16_777_216
        const val MAX_ARGON2_PARALLELISM = 64

        /**
         * Serializes the header into a binary representation for disk persistence.
         */
        fun serialize(header: VaultKeyHeader): ByteArray {
            val byteOut = ByteArrayOutputStream()
            val dataOut = DataOutputStream(byteOut)

            dataOut.writeInt(MAGIC)
            dataOut.writeInt(header.version)
            dataOut.writeLong(header.createdAtTimestamp)
            dataOut.writeInt(header.slots.size)

            for (slot in header.slots) {
                dataOut.writeInt(slot.slotId)
                dataOut.writeInt(slot.state)
                dataOut.writeInt(slot.slotType)

                dataOut.writeInt(slot.salt.size)
                dataOut.write(slot.salt)

                dataOut.writeInt(slot.argon2Params.iterations)
                dataOut.writeInt(slot.argon2Params.memoryKiB)
                dataOut.writeInt(slot.argon2Params.parallelism)

                dataOut.writeInt(slot.iv.size)
                dataOut.write(slot.iv)

                dataOut.writeInt(slot.wrappedVmk.size)
                dataOut.write(slot.wrappedVmk)
            }

            dataOut.flush()
            return byteOut.toByteArray()
        }

        /**
         * Deserializes a binary payload into a VaultKeyHeader.
         *
         * @throws IllegalArgumentException if the magic or version is invalid.
         */
        fun deserialize(bytes: ByteArray): VaultKeyHeader {
            require(bytes.size <= MAX_HEADER_BYTES) { "Vault header too large: ${bytes.size}" }
            val byteIn = ByteArrayInputStream(bytes)
            val dataIn = DataInputStream(byteIn)

            val magic = dataIn.readInt()
            require(magic == MAGIC) { "Invalid vault header magic: 0x${magic.toString(16)}" }

            val version = dataIn.readInt()
            require(version == CURRENT_VERSION) { "Unsupported vault header version: $version" }

            val createdAt = dataIn.readLong()
            val slotCount = dataIn.readInt()
            require(slotCount in 0..MAX_SLOTS) { "Invalid slot count: $slotCount" }

            val slotList = ArrayList<KeySlot>(slotCount)
            for (i in 0 until slotCount) {
                val slotId = dataIn.readInt()
                val state = dataIn.readInt()
                val slotType = dataIn.readInt()

                val saltLen = dataIn.readInt()
                require(saltLen in 16..MAX_SALT_BYTES) { "Invalid salt length: $saltLen" }
                val salt = ByteArray(saltLen)
                dataIn.readFully(salt)

                val iterations = dataIn.readInt()
                val memoryKiB = dataIn.readInt()
                val parallelism = dataIn.readInt()
                require(iterations in 1..MAX_ARGON2_ITERATIONS) { "Invalid Argon2 iterations: $iterations" }
                require(memoryKiB in 8..MAX_ARGON2_MEMORY_KIB) { "Invalid Argon2 memory: $memoryKiB" }
                require(parallelism in 1..MAX_ARGON2_PARALLELISM) { "Invalid Argon2 parallelism: $parallelism" }
                val params = Argon2KeyDerivation.Argon2Params(
                    iterations = iterations,
                    memoryKiB = memoryKiB,
                    parallelism = parallelism,
                    saltLengthBytes = saltLen
                )

                val ivLen = dataIn.readInt()
                require(ivLen in 1..MAX_IV_BYTES) { "Invalid IV length: $ivLen" }
                val iv = ByteArray(ivLen)
                dataIn.readFully(iv)

                val wrappedVmkLen = dataIn.readInt()
                require(wrappedVmkLen in 1..MAX_WRAPPED_VMK_BYTES) { "Invalid wrapped VMK length: $wrappedVmkLen" }
                val wrappedVmk = ByteArray(wrappedVmkLen)
                dataIn.readFully(wrappedVmk)

                slotList.add(
                    KeySlot(
                        slotId = slotId,
                        state = state,
                        slotType = slotType,
                        salt = salt,
                        argon2Params = params,
                        iv = iv,
                        wrappedVmk = wrappedVmk
                    )
                )
            }

            return VaultKeyHeader(
                version = version,
                createdAtTimestamp = createdAt,
                slots = slotList
            )
        }

        /**
         * Initializes a new VaultKeyHeader with a freshly generated random VMK and an active primary slot.
         *
         * @return Pair of the new VaultKeyHeader and the raw 32-byte VMK.
         */
        fun createNewVault(
            passcode: CharArray,
            keystoreSecret: ByteArray? = null,
            params: Argon2KeyDerivation.Argon2Params = Argon2KeyDerivation.DEFAULT_PARAMS
        ): Pair<VaultKeyHeader, ByteArray> {
            val vmk = ByteArray(KeySlot.VMK_LENGTH_BYTES)
            java.security.SecureRandom().nextBytes(vmk)

            val slot0 = KeySlot.createSlot(
                slotId = 0,
                slotType = KeySlot.TYPE_PASSCODE_KEYSTORE,
                vmk = vmk,
                passcode = passcode,
                keystoreSecret = keystoreSecret,
                params = params
            )

            val header = VaultKeyHeader(
                version = CURRENT_VERSION,
                createdAtTimestamp = System.currentTimeMillis(),
                slots = listOf(slot0)
            )

            return Pair(header, vmk)
        }
    }

    /**
     * Attempts to unwrap the VMK by testing all active slots against the provided passcode.
     *
     * @return Pair of unwrapped slot ID and the 32-byte VMK.
     * @throws AEADBadTagException if all active slots fail authentication.
     */
    fun unwrapAny(
        passcode: CharArray,
        keystoreSecret: ByteArray? = null
    ): Pair<Int, ByteArray> {
        var lastException: Exception? = null

        for (slot in slots) {
            if (slot.state == KeySlot.STATE_ACTIVE) {
                try {
                    val vmk = slot.unwrapVmk(passcode, keystoreSecret)
                    return Pair(slot.slotId, vmk)
                } catch (e: Exception) {
                    lastException = e
                }
            }
        }

        throw lastException ?: AEADBadTagException("No active key slot accepted the passcode")
    }

    /**
     * Changes the passcode for a specific slot by unwrapping the VMK with the old credentials
     * and re-wrapping it with the new passcode. The underlying VMK remains unchanged!
     */
    fun changeSlotPasscode(
        slotId: Int,
        oldPasscode: CharArray,
        newPasscode: CharArray,
        keystoreSecret: ByteArray? = null,
        newParams: Argon2KeyDerivation.Argon2Params = Argon2KeyDerivation.DEFAULT_PARAMS
    ): VaultKeyHeader {
        val targetSlot = slots.find { it.slotId == slotId && it.state == KeySlot.STATE_ACTIVE }
            ?: throw IllegalArgumentException("Active slot $slotId not found")

        val vmk = targetSlot.unwrapVmk(oldPasscode, keystoreSecret)
        try {
            val newSlot = KeySlot.createSlot(
                slotId = slotId,
                slotType = targetSlot.slotType,
                vmk = vmk,
                passcode = newPasscode,
                keystoreSecret = keystoreSecret,
                params = newParams
            )

            val updatedSlots = slots.map { if (it.slotId == slotId) newSlot else it }
            return copy(slots = updatedSlots)
        } finally {
            Arrays.fill(vmk, 0.toByte())
        }
    }

    /**
     * Adds an additional slot (e.g. recovery key or secondary auth factor) wrapping the same VMK.
     */
    fun addSlot(
        slotId: Int,
        slotType: Int,
        vmk: ByteArray,
        passcodeOrKey: CharArray,
        keystoreSecret: ByteArray? = null,
        params: Argon2KeyDerivation.Argon2Params = Argon2KeyDerivation.DEFAULT_PARAMS
    ): VaultKeyHeader {
        require(slots.none { it.slotId == slotId }) { "Slot $slotId already exists" }
        require(slots.size < MAX_SLOTS) { "Max slot limit ($MAX_SLOTS) reached" }

        val newSlot = KeySlot.createSlot(
            slotId = slotId,
            slotType = slotType,
            vmk = vmk,
            passcode = passcodeOrKey,
            keystoreSecret = keystoreSecret,
            params = params
        )

        return copy(slots = slots + newSlot)
    }
}
