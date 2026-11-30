package com.obscura.gallery.core.crypto

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Arrays
import javax.crypto.AEADBadTagException

/**
 * Manages physical vault containers on disk, ensuring strict decoupling and plausible
 * deniability per Agent Brief §5 (P1-1).
 *
 * Both the Primary vault and Decoy vault are created unconditionally at initial setup.
 * On disk, directory structures and header files are identical; neither on-disk artifact
 * contains any metadata, flags, or string references designating it as "decoy" or "primary".
 */
class VaultContainerManager(private val baseVaultsDir: File) {

    companion object {
        const val VAULT_PRIMARY_DIR = "vault_0"
        const val VAULT_DECOY_DIR = "vault_1"
        const val HEADER_FILE_NAME = "header.bin"
        const val BLOBS_DIR_NAME = "blobs"
        const val DB_DIR_NAME = "db"
    }

    sealed class UnlockResult {
        data class Success(
            val vaultDirName: String,
            val isPrimary: Boolean,
            val slotId: Int,
            val vmk: ByteArray
        ) : UnlockResult() {
            override fun equals(other: Any?): Boolean {
                if (this === other) return true
                if (javaClass != other?.javaClass) return false
                other as Success
                if (vaultDirName != other.vaultDirName) return false
                if (isPrimary != other.isPrimary) return false
                if (slotId != other.slotId) return false
                return vmk.contentEquals(other.vmk)
            }

            override fun hashCode(): Int {
                var result = vaultDirName.hashCode()
                result = 31 * result + isPrimary.hashCode()
                result = 31 * result + slotId
                result = 31 * result + vmk.contentHashCode()
                return result
            }
        }

        data class Failure(val reason: String) : UnlockResult()
    }

    /**
     * Initializes both primary and decoy vaults at initial setup.
     * Both containers are created simultaneously with independent VMKs and salts.
     */
    fun initializeVaults(
        primaryPasscode: CharArray,
        decoyPasscode: CharArray,
        keystoreSecret: ByteArray? = null,
        params: Argon2KeyDerivation.Argon2Params = Argon2KeyDerivation.DEFAULT_PARAMS
    ) {
        val primaryDir = File(baseVaultsDir, VAULT_PRIMARY_DIR)
        val decoyDir = File(baseVaultsDir, VAULT_DECOY_DIR)

        primaryDir.mkdirs()
        File(primaryDir, BLOBS_DIR_NAME).mkdirs()
        File(primaryDir, DB_DIR_NAME).mkdirs()

        decoyDir.mkdirs()
        File(decoyDir, BLOBS_DIR_NAME).mkdirs()
        File(decoyDir, DB_DIR_NAME).mkdirs()

        // Generate Primary Vault
        val (primaryHeader, primaryVmk) = VaultKeyHeader.createNewVault(
            passcode = primaryPasscode,
            keystoreSecret = keystoreSecret,
            params = params
        )
        try {
            writeHeader(primaryDir, primaryHeader)
        } finally {
            Arrays.fill(primaryVmk, 0.toByte())
        }

        // Generate Decoy Vault (completely independent VMK and salt)
        val (decoyHeader, decoyVmk) = VaultKeyHeader.createNewVault(
            passcode = decoyPasscode,
            keystoreSecret = keystoreSecret,
            params = params
        )
        try {
            writeHeader(decoyDir, decoyHeader)
        } finally {
            Arrays.fill(decoyVmk, 0.toByte())
        }
    }

    /**
     * Attempts to unlock either the primary or decoy vault using the supplied credentials.
     * Evaluates active slots without disclosing whether an attempt is hitting the primary or decoy.
     */
    fun unlock(
        passcode: CharArray,
        keystoreSecret: ByteArray? = null
    ): UnlockResult {
        val primaryDir = File(baseVaultsDir, VAULT_PRIMARY_DIR)
        val decoyDir = File(baseVaultsDir, VAULT_DECOY_DIR)

        // Attempt Primary Vault first
        if (primaryDir.exists()) {
            val primaryHeader = readHeader(primaryDir)
            if (primaryHeader != null) {
                try {
                    val (slotId, vmk) = primaryHeader.unwrapAny(passcode, keystoreSecret)
                    return UnlockResult.Success(
                        vaultDirName = VAULT_PRIMARY_DIR,
                        isPrimary = true,
                        slotId = slotId,
                        vmk = vmk
                    )
                } catch (_: AEADBadTagException) {
                    // Passcode did not match primary vault
                }
            }
        }

        // Attempt Decoy Vault
        if (decoyDir.exists()) {
            val decoyHeader = readHeader(decoyDir)
            if (decoyHeader != null) {
                try {
                    val (slotId, vmk) = decoyHeader.unwrapAny(passcode, keystoreSecret)
                    return UnlockResult.Success(
                        vaultDirName = VAULT_DECOY_DIR,
                        isPrimary = false,
                        slotId = slotId,
                        vmk = vmk
                    )
                } catch (_: AEADBadTagException) {
                    // Passcode did not match decoy vault
                }
            }
        }

        return UnlockResult.Failure("Invalid credentials")
    }

    fun readHeader(vaultDir: File): VaultKeyHeader? {
        val headerFile = File(vaultDir, HEADER_FILE_NAME)
        if (!headerFile.exists()) return null
        val bytes = headerFile.readBytes()
        return VaultKeyHeader.deserialize(bytes)
    }

    fun writeHeader(vaultDir: File, header: VaultKeyHeader) {
        val headerFile = File(vaultDir, HEADER_FILE_NAME)
        val tempFile = File(vaultDir, "$HEADER_FILE_NAME.tmp")
        val bytes = VaultKeyHeader.serialize(header)

        FileOutputStream(tempFile).use { it.write(bytes) }
        if (!tempFile.renameTo(headerFile)) {
            // Atomic rename fallback
            tempFile.copyTo(headerFile, overwrite = true)
            tempFile.delete()
        }
    }

    fun isInitialized(): Boolean {
        val primaryHeader = File(File(baseVaultsDir, VAULT_PRIMARY_DIR), HEADER_FILE_NAME)
        val decoyHeader = File(File(baseVaultsDir, VAULT_DECOY_DIR), HEADER_FILE_NAME)
        return primaryHeader.exists() && decoyHeader.exists()
    }
}
