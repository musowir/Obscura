package com.obscura.gallery.core.crypto

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.SecureRandom
import java.util.Arrays
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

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
        const val HEADER_BACKUP_FILE_NAME = "header.bak"
        const val BLOBS_DIR_NAME = "blobs"
        const val DB_DIR_NAME = "db"
        const val VAULT_META_FILE_NAME = "meta.enc"
        private const val META_FLAG_CONFIGURED: Byte = 0x01
        private const val META_FLAG_UNCONFIGURED: Byte = 0x00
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
            writeSealedMeta(primaryDir, primaryVmk, configured = false)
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
            writeSealedMeta(decoyDir, decoyVmk, configured = false)
        } finally {
            Arrays.fill(decoyVmk, 0.toByte())
        }
    }

    /**
     * Attempts to unlock either the primary or decoy vault using the supplied credentials.
     * Always evaluates both vaults regardless of which matches first (constant-cost S-05)
     * so unlock latency does not reveal whether primary, decoy, or invalid credentials were used.
     */
    fun unlock(
        passcode: CharArray,
        keystoreSecret: ByteArray? = null,
        jitterMaxMs: Int = 0
    ): UnlockResult {
        val primaryDir = File(baseVaultsDir, VAULT_PRIMARY_DIR)
        val decoyDir = File(baseVaultsDir, VAULT_DECOY_DIR)

        var primaryMatch: UnlockResult.Success? = null
        var decoyMatch: UnlockResult.Success? = null

        val primaryHeader = if (primaryDir.exists()) readHeader(primaryDir) else null
        if (primaryHeader != null) {
            try {
                val (slotId, vmk) = primaryHeader.unwrapAny(passcode, keystoreSecret)
                primaryMatch = UnlockResult.Success(
                    vaultDirName = VAULT_PRIMARY_DIR,
                    isPrimary = true,
                    slotId = slotId,
                    vmk = vmk
                )
            } catch (_: AEADBadTagException) {
                // Passcode did not match primary vault
            }
        }

        val decoyHeader = if (decoyDir.exists()) readHeader(decoyDir) else null
        if (decoyHeader != null) {
            try {
                val (slotId, vmk) = decoyHeader.unwrapAny(passcode, keystoreSecret)
                decoyMatch = UnlockResult.Success(
                    vaultDirName = VAULT_DECOY_DIR,
                    isPrimary = false,
                    slotId = slotId,
                    vmk = vmk
                )
            } catch (_: AEADBadTagException) {
                // Passcode did not match decoy vault
            }
        }

        if (jitterMaxMs > 0) {
            try {
                val delayMs = java.security.SecureRandom().nextInt(jitterMaxMs + 1).toLong()
                if (delayMs > 0L) Thread.sleep(delayMs)
            } catch (_: InterruptedException) {}
        }

        return when {
            primaryMatch != null -> {
                if (decoyMatch != null) {
                    Arrays.fill(decoyMatch.vmk, 0.toByte())
                }
                primaryMatch
            }
            decoyMatch != null -> decoyMatch
            else -> UnlockResult.Failure("Invalid credentials")
        }
    }

    fun readHeader(vaultDir: File): VaultKeyHeader? {
        val headerFile = File(vaultDir, HEADER_FILE_NAME)
        val backupFile = File(vaultDir, HEADER_BACKUP_FILE_NAME)

        if (headerFile.exists()) {
            try {
                return VaultKeyHeader.deserialize(headerFile.readBytes())
            } catch (_: Exception) {
                // Fall back to verified backup copy below
            }
        }

        if (backupFile.exists()) {
            try {
                val bytes = backupFile.readBytes()
                val header = VaultKeyHeader.deserialize(bytes)
                // Repair damaged primary header silently from verified backup
                try {
                    writeAtomicVerifiedFile(headerFile, bytes)
                } catch (_: Exception) {}
                return header
            } catch (_: Exception) {}
        }

        return null
    }

    fun writeHeader(vaultDir: File, header: VaultKeyHeader) {
        vaultDir.mkdirs()
        val headerFile = File(vaultDir, HEADER_FILE_NAME)
        val backupFile = File(vaultDir, HEADER_BACKUP_FILE_NAME)
        val bytes = VaultKeyHeader.serialize(header)

        // Verify serialization integrity before replacing primary or backup files
        val verified = VaultKeyHeader.deserialize(bytes)
        require(verified.slots.size == header.slots.size) { "Header serialization verification mismatch" }

        writeAtomicVerifiedFile(headerFile, bytes)
        writeAtomicVerifiedFile(backupFile, bytes)
    }

    private fun writeAtomicVerifiedFile(targetFile: File, bytes: ByteArray) {
        val parent = targetFile.parentFile ?: throw IllegalStateException("Missing parent directory")
        val tempFile = File(parent, ".${targetFile.name}.tmp")
        FileOutputStream(tempFile).use { fos ->
            fos.write(bytes)
            fos.flush()
            try {
                fos.fd.sync()
            } catch (_: Exception) {}
        }
        if (!tempFile.renameTo(targetFile)) {
            FileOutputStream(targetFile).use { fos ->
                fos.write(bytes)
                fos.flush()
                try {
                    fos.fd.sync()
                } catch (_: Exception) {}
            }
            tempFile.delete()
        }
    }

    fun isInitialized(): Boolean {
        val primaryDir = File(baseVaultsDir, VAULT_PRIMARY_DIR)
        val decoyDir = File(baseVaultsDir, VAULT_DECOY_DIR)
        val hasPrimary = File(primaryDir, HEADER_FILE_NAME).exists() || File(primaryDir, HEADER_BACKUP_FILE_NAME).exists()
        val hasDecoy = File(decoyDir, HEADER_FILE_NAME).exists() || File(decoyDir, HEADER_BACKUP_FILE_NAME).exists()
        return hasPrimary && hasDecoy
    }

    fun getVaultDir(isPrimary: Boolean): File {
        val dir = File(baseVaultsDir, if (isPrimary) VAULT_PRIMARY_DIR else VAULT_DECOY_DIR)
        dir.mkdirs()
        File(dir, BLOBS_DIR_NAME).mkdirs()
        File(dir, DB_DIR_NAME).mkdirs()
        return dir
    }

    /**
     * Changes the passcode on slot 0 of the specified vault after verifying [oldPasscode].
     * Re-wraps only the slot header; encrypted blobs and database remain untouched.
     */
    fun changePasscode(
        isPrimary: Boolean,
        oldPasscode: CharArray,
        newPasscode: CharArray,
        keystoreSecret: ByteArray? = null,
        params: Argon2KeyDerivation.Argon2Params = Argon2KeyDerivation.DEFAULT_PARAMS
    ): Boolean {
        val dir = getVaultDir(isPrimary)
        val header = readHeader(dir) ?: return false
        return try {
            val updated = header.changeSlotPasscode(
                slotId = 0,
                oldPasscode = oldPasscode,
                newPasscode = newPasscode,
                keystoreSecret = keystoreSecret,
                newParams = params
            )
            writeHeader(dir, updated)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Re-wraps slot 0 of the specified vault using the already-unlocked [vmk],
     * e.g., when setting or resetting the decoy passcode from Settings while in primary session.
     */
    fun resetPasscodeWithVmk(
        isPrimary: Boolean,
        vmk: ByteArray,
        newPasscode: CharArray,
        keystoreSecret: ByteArray? = null,
        params: Argon2KeyDerivation.Argon2Params = Argon2KeyDerivation.DEFAULT_PARAMS
    ): Boolean {
        val dir = getVaultDir(isPrimary)
        val existing = readHeader(dir)
        val newSlot0 = KeySlot.createSlot(
            slotId = 0,
            slotType = KeySlot.TYPE_PASSCODE_KEYSTORE,
            vmk = vmk,
            passcode = newPasscode,
            keystoreSecret = keystoreSecret,
            params = params
        )
        val updated = if (existing != null) {
            val otherSlots = existing.slots.filter { it.slotId != 0 }
            existing.copy(slots = listOf(newSlot0) + otherSlots)
        } else {
            VaultKeyHeader(
                version = VaultKeyHeader.CURRENT_VERSION,
                createdAtTimestamp = System.currentTimeMillis(),
                slots = listOf(newSlot0)
            )
        }
        writeHeader(dir, updated)
        return true
    }

    /**
     * Resets the decoy container's passcode using a known/freshly generated decoy VMK.
     * Note: If decoy vault already has data, preserving its VMK requires unlocking decoy first;
     * when re-keying decoy from primary Settings, this re-initializes the decoy slot if empty or
     * re-wraps if old decoy passcode is supplied.
     */
    fun configureDecoyPasscode(
        newDecoyPasscode: CharArray,
        oldDecoyPasscode: CharArray? = null,
        keystoreSecret: ByteArray? = null,
        params: Argon2KeyDerivation.Argon2Params = Argon2KeyDerivation.DEFAULT_PARAMS,
        primaryVmk: ByteArray? = null
    ) {
        val decoyDir = getVaultDir(isPrimary = false)
        val existingHeader = readHeader(decoyDir)
        var rekeyed = false
        if (existingHeader != null && oldDecoyPasscode != null) {
            if (changePasscode(false, oldDecoyPasscode, newDecoyPasscode, keystoreSecret, params)) {
                rekeyed = true
            }
        }
        if (!rekeyed) {
            // Create fresh decoy header (or replace unreachable decoy container)
            val (newHeader, newVmk) = VaultKeyHeader.createNewVault(
                passcode = newDecoyPasscode,
                keystoreSecret = keystoreSecret,
                params = params
            )
            try {
                writeHeader(decoyDir, newHeader)
                writeSealedMeta(decoyDir, newVmk, configured = false)
            } finally {
                Arrays.fill(newVmk, 0.toByte())
            }
        }
        if (primaryVmk != null) {
            writeDecoyConfiguredFlag(primaryVmk, configured = true)
        }
    }

    /**
     * Replaces any user-configured decoy slot with a fresh unguessable random passcode
     * while preserving identical on-disk directory layout, and clears the primary-sealed decoy flag (A2 / D2).
     */
    fun removeDecoyPasscode(
        primaryVmk: ByteArray,
        keystoreSecret: ByteArray? = null,
        params: Argon2KeyDerivation.Argon2Params = Argon2KeyDerivation.DEFAULT_PARAMS
    ) {
        val decoyDir = getVaultDir(isPrimary = false)
        val randomBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val placeholderPasscode = randomBytes.joinToString("") { "%02x".format(it) }.toCharArray()
        try {
            val (newHeader, newVmk) = VaultKeyHeader.createNewVault(
                passcode = placeholderPasscode,
                keystoreSecret = keystoreSecret,
                params = params
            )
            try {
                writeHeader(decoyDir, newHeader)
                writeSealedMeta(decoyDir, newVmk, configured = false)
            } finally {
                Arrays.fill(newVmk, 0.toByte())
            }
            writeDecoyConfiguredFlag(primaryVmk, configured = false)
        } finally {
            Arrays.fill(placeholderPasscode, '\u0000')
            Arrays.fill(randomBytes, 0.toByte())
        }
    }

    fun writeDecoyConfiguredFlag(primaryVmk: ByteArray, configured: Boolean) {
        val primaryDir = getVaultDir(isPrimary = true)
        writeSealedMeta(primaryDir, primaryVmk, configured)
    }

    fun isUserDecoyConfigured(primaryVmk: ByteArray): Boolean {
        val primaryDir = File(baseVaultsDir, VAULT_PRIMARY_DIR)
        val metaFile = File(primaryDir, VAULT_META_FILE_NAME)
        if (!metaFile.exists()) return false
        return try {
            val bytes = metaFile.readBytes()
            if (bytes.size < 12 + 16 + 16) return false
            val iv = bytes.copyOfRange(0, 12)
            val ct = bytes.copyOfRange(12, bytes.size)
            val key = deriveMetaKey(primaryVmk)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            val plain = cipher.doFinal(ct)
            try {
                plain.isNotEmpty() && plain[0] == META_FLAG_CONFIGURED
            } finally {
                Arrays.fill(plain, 0.toByte())
                Arrays.fill(key, 0.toByte())
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun writeSealedMeta(vaultDir: File, vmk: ByteArray, configured: Boolean) {
        vaultDir.mkdirs()
        val key = deriveMetaKey(vmk)
        val plain = ByteArray(16).also {
            SecureRandom().nextBytes(it)
            it[0] = if (configured) META_FLAG_CONFIGURED else META_FLAG_UNCONFIGURED
        }
        try {
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            val ct = cipher.doFinal(plain)
            val out = ByteArray(iv.size + ct.size)
            System.arraycopy(iv, 0, out, 0, iv.size)
            System.arraycopy(ct, 0, out, iv.size, ct.size)
            writeAtomicVerifiedFile(File(vaultDir, VAULT_META_FILE_NAME), out)
        } finally {
            Arrays.fill(plain, 0.toByte())
            Arrays.fill(key, 0.toByte())
        }
    }

    private fun deriveMetaKey(vmk: ByteArray): ByteArray {
        return Hkdf.extractAndExpand(
            salt = "obscura-vault-meta-v1".toByteArray(Charsets.UTF_8),
            ikm = vmk,
            info = "meta".toByteArray(Charsets.UTF_8),
            length = 32
        )
    }
}
