package com.obscura.gallery.core.crypto

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.util.Arrays

/**
 * Handles one-time Recovery Key encrypted vault backups and restores per Agent Brief §2 & §9 (Phase 4).
 *
 * Security properties:
 * - A fresh 256-bit (32-byte) recovery key is generated via SecureRandom for each backup.
 * - The key is returned ONCE to the caller for user display and NEVER persisted to disk.
 * - All vault state (VMK, blobs, catalog backup) is packed into a single stream encrypted
 *   with Tink StreamingContainerV2 (AES-256-GCM segmented AEAD) bound to the recovery key + 16-byte salt.
 */
object VaultBackupManager {

    private const val BACKUP_MAGIC = 0x4F425342 // "OBSB"
    private const val BACKUP_VERSION = 1
    private const val SALT_SIZE = 16
    private const val RECOVERY_KEY_BYTES = 32
    private const val BACKUP_MEDIA_ID = "obscura-recovery-backup-v1"
    private const val HKDF_INFO_BACKUP = "obscura:backup-key:v1"
    private const val MAX_ARCHIVE_ENTRIES = 100_000
    private const val MAX_ENTRY_PAYLOAD_BYTES = 512L * 1024 * 1024 // 512 MiB cap per entry

    private const val ENTRY_VMK = "__vmk__"
    private const val ENTRY_CATALOG_JSON = "__catalog_json__"
    private const val ENTRY_CATALOG_ENC = "__catalog_enc__"
    private const val ENTRY_ALBUMS_ENC = "__albums_enc__"
    private const val ENTRY_BLOB_PREFIX = "blob/"
    private const val ENTRY_DB_PREFIX = "db/"

    private val secureRandom = SecureRandom()

    /**
     * Generates a fresh 256-bit recovery key and formats it into 16 hyphenated 4-hex-char groups
     * (64 hex characters total) for transcription by the user.
     */
    fun generateRecoveryKeyDisplay(): String {
        val raw = ByteArray(RECOVERY_KEY_BYTES)
        secureRandom.nextBytes(raw)
        try {
            val hex = raw.joinToString("") { "%02X".format(it) }
            return hex.chunked(4).joinToString("-")
        } finally {
            Arrays.fill(raw, 0.toByte())
        }
    }

    data class RecoveryKeyVerificationChallenge(
        val firstIndex: Int,
        val secondIndex: Int
    ) {
        fun firstLabel(): String = "Block ${firstIndex + 1}"
        fun secondLabel(): String = "Block ${secondIndex + 1}"
    }

    /**
     * Builds a deterministic partial-key re-entry challenge (first and last 4-char blocks)
     * so the user must prove they saved the key offline before leaving or exporting (A4).
     */
    fun createVerificationChallenge(): RecoveryKeyVerificationChallenge {
        return RecoveryKeyVerificationChallenge(firstIndex = 0, secondIndex = 15)
    }

    fun verifyChallengeResponses(
        formattedKey: String,
        firstResponse: String,
        secondResponse: String,
        challenge: RecoveryKeyVerificationChallenge = createVerificationChallenge()
    ): Boolean {
        val groups = formattedKey.trim().split("-")
        if (groups.size != 16) return false
        if (challenge.firstIndex !in groups.indices || challenge.secondIndex !in groups.indices) return false
        val expectedFirst = groups[challenge.firstIndex].uppercase()
        val expectedSecond = groups[challenge.secondIndex].uppercase()
        val normFirst = firstResponse.replace("-", "").replace(" ", "").trim().uppercase()
        val normSecond = secondResponse.replace("-", "").replace(" ", "").trim().uppercase()
        return expectedFirst == normFirst && expectedSecond == normSecond
    }

    /**
     * Parses a user-entered formatted recovery key (ignoring hyphens/spaces/case) back to 32 raw bytes.
     */
    fun parseRecoveryKey(formatted: String): ByteArray {
        val cleaned = formatted.replace("-", "").replace(" ", "").trim()
        require(cleaned.length == 64 && cleaned.all { it.isDigit() || it in 'A'..'F' || it in 'a'..'f' }) {
            "Recovery key must be 64 hexadecimal characters"
        }
        val out = ByteArray(RECOVERY_KEY_BYTES)
        for (i in 0 until RECOVERY_KEY_BYTES) {
            out[i] = cleaned.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }

    /**
     * Exports the active vault's VMK, blobs directory, and catalog.json into [destinationOut]
     * encrypted under a freshly derived key from [recoveryKeyFormatted].
     *
     * Returns the number of encrypted blobs archived.
     */
    fun exportEncryptedBackup(
        vaultDir: File,
        vmk: ByteArray,
        recoveryKeyFormatted: String,
        destinationOut: OutputStream
    ): Int {
        require(vmk.size == 32) { "VMK must be 32 bytes" }
        val recoveryBytes = parseRecoveryKey(recoveryKeyFormatted)
        val salt = ByteArray(SALT_SIZE).also { secureRandom.nextBytes(it) }
        val streamKey = deriveBackupStreamKey(recoveryBytes, salt)
        var blobCount = 0

        try {
            // Outer prefix is strictly random 16-byte salt (no plaintext "OBSB" fingerprint).
            destinationOut.write(salt)
            destinationOut.flush()

            val encOut = StreamingContainerV2.createEncryptingStream(destinationOut, streamKey, BACKUP_MEDIA_ID)
            val archiveOut = DataOutputStream(encOut)
            archiveOut.writeInt(BACKUP_MAGIC)
            archiveOut.writeInt(BACKUP_VERSION)

            // 1. Write VMK entry
            writeArchiveEntry(archiveOut, ENTRY_VMK, vmk.size.toLong()) { out ->
                out.write(vmk)
            }

            // 2. Write encrypted catalog/albums snapshots (or legacy catalog.json if present)
            listOf(
                "catalog.enc" to ENTRY_CATALOG_ENC,
                "albums.enc" to ENTRY_ALBUMS_ENC,
                "catalog.json" to ENTRY_CATALOG_JSON
            ).forEach { (fileName, entryKey) ->
                val f = File(vaultDir, fileName)
                if (f.exists() && f.isFile) {
                    writeArchiveEntry(archiveOut, entryKey, f.length()) { out ->
                        FileInputStream(f).use { it.copyTo(out) }
                    }
                }
            }

            // 3. Write encrypted SQLCipher catalog DB files (contains thumbnails, albums, wrapped keys)
            val dbRoot = File(vaultDir, VaultContainerManager.DB_DIR_NAME)
            if (dbRoot.exists()) {
                dbRoot.listFiles()
                    ?.filter { it.isFile && !it.name.endsWith(".tmp") && !it.name.endsWith("-shm") }
                    ?.forEach { dbFile ->
                        writeArchiveEntry(archiveOut, "$ENTRY_DB_PREFIX${dbFile.name}", dbFile.length()) { out ->
                            FileInputStream(dbFile).use { it.copyTo(out) }
                        }
                    }
            }

            // 4. Write all sharded blobs under blobs/
            val blobsRoot = File(vaultDir, VaultContainerManager.BLOBS_DIR_NAME)
            if (blobsRoot.exists()) {
                val blobFiles = blobsRoot.walkTopDown()
                    .filter { it.isFile && !it.name.endsWith(".tmp") }
                    .toList()

                for (blob in blobFiles) {
                    val relPath = blobsRoot.toPath().relativize(blob.toPath()).toString().replace("\\", "/")
                    writeArchiveEntry(archiveOut, "$ENTRY_BLOB_PREFIX$relPath", blob.length()) { out ->
                        FileInputStream(blob).use { it.copyTo(out) }
                    }
                    blobCount++
                }
            }

            // End sentinel
            archiveOut.writeInt(-1)
            archiveOut.flush()
            encOut.flush()
            encOut.close()
        } finally {
            Arrays.fill(recoveryBytes, 0.toByte())
            Arrays.fill(streamKey, 0.toByte())
        }

        return blobCount
    }

    /**
     * Restores an encrypted backup stream into [targetVaultDir] using [recoveryKeyFormatted],
     * wrapping the restored VMK into a fresh slot header protected by [newPasscode].
     *
     * Returns the restored VMK bytes (caller must wipe or hand directly to VaultSessionManager).
     */
    fun restoreEncryptedBackup(
        backupIn: InputStream,
        recoveryKeyFormatted: String,
        targetVaultDir: File,
        newPasscode: CharArray,
        keystoreSecret: ByteArray? = null,
        params: Argon2KeyDerivation.Argon2Params = Argon2KeyDerivation.DEFAULT_PARAMS
    ): ByteArray {
        val recoveryBytes = parseRecoveryKey(recoveryKeyFormatted)
        val rawDataIn = DataInputStream(backupIn)

        val salt = ByteArray(SALT_SIZE)
        rawDataIn.readFully(salt)

        val streamKey = deriveBackupStreamKey(recoveryBytes, salt)
        var restoredVmk: ByteArray? = null

        try {
            targetVaultDir.mkdirs()
            val blobsRoot = File(targetVaultDir, VaultContainerManager.BLOBS_DIR_NAME).apply { mkdirs() }
            val dbRoot = File(targetVaultDir, VaultContainerManager.DB_DIR_NAME).apply { mkdirs() }

            val decIn = StreamingContainerV2.createDecryptingStream(backupIn, streamKey, BACKUP_MEDIA_ID)
            val archiveIn = DataInputStream(decIn)

            val magic = archiveIn.readInt()
            require(magic == BACKUP_MAGIC) { "Invalid Obscura backup file format" }

            val version = archiveIn.readInt()
            require(version == BACKUP_VERSION) { "Unsupported backup version: $version" }

            val buffer = ByteArray(32768)
            var entryCount = 0
            while (true) {
                val nameLen = archiveIn.readInt()
                if (nameLen == -1) break
                entryCount++
                require(entryCount <= MAX_ARCHIVE_ENTRIES) { "Backup archive entry count exceeds safety limit" }
                require(nameLen in 1..4096) { "Corrupt archive entry name length: $nameLen" }

                val nameBytes = ByteArray(nameLen)
                archiveIn.readFully(nameBytes)
                val entryName = String(nameBytes, Charsets.UTF_8)
                val payloadLen = archiveIn.readLong()
                require(payloadLen in 0L..MAX_ENTRY_PAYLOAD_BYTES) { "Invalid payload length for $entryName: $payloadLen" }

                when {
                    entryName == ENTRY_VMK -> {
                        require(payloadLen == 32L) { "Invalid VMK size in backup" }
                        val vmk = ByteArray(32)
                        archiveIn.readFully(vmk)
                        restoredVmk = vmk
                    }
                    entryName == ENTRY_CATALOG_JSON -> {
                        val catalogFile = File(targetVaultDir, "catalog.json")
                        FileOutputStream(catalogFile).use { out ->
                            copyExactBytes(archiveIn, out, payloadLen, buffer)
                        }
                    }
                    entryName == ENTRY_CATALOG_ENC -> {
                        val catalogEnc = File(targetVaultDir, "catalog.enc")
                        FileOutputStream(catalogEnc).use { out ->
                            copyExactBytes(archiveIn, out, payloadLen, buffer)
                        }
                    }
                    entryName == ENTRY_ALBUMS_ENC -> {
                        val albumsEnc = File(targetVaultDir, "albums.enc")
                        FileOutputStream(albumsEnc).use { out ->
                            copyExactBytes(archiveIn, out, payloadLen, buffer)
                        }
                    }
                    entryName.startsWith(ENTRY_DB_PREFIX) -> {
                        val rel = entryName.removePrefix(ENTRY_DB_PREFIX)
                        require(!rel.contains("..") && !rel.contains("/")) { "Invalid db path in backup" }
                        if (rel.endsWith("-shm")) {
                            var rem = payloadLen
                            while (rem > 0) {
                                val toRead = minOf(rem, buffer.size.toLong()).toInt()
                                archiveIn.readFully(buffer, 0, toRead)
                                rem -= toRead
                            }
                        } else {
                            val destDb = File(dbRoot, rel)
                            FileOutputStream(destDb).use { out ->
                                copyExactBytes(archiveIn, out, payloadLen, buffer)
                            }
                        }
                    }
                    entryName.startsWith(ENTRY_BLOB_PREFIX) -> {
                        val rel = entryName.removePrefix(ENTRY_BLOB_PREFIX)
                        require(!rel.contains("..")) { "Invalid blob path in backup" }
                        val destBlob = File(blobsRoot, rel)
                        destBlob.parentFile?.mkdirs()
                        FileOutputStream(destBlob).use { out ->
                            copyExactBytes(archiveIn, out, payloadLen, buffer)
                        }
                    }
                    else -> {
                        // Skip unknown entry cleanly
                        var rem = payloadLen
                        while (rem > 0) {
                            val toRead = minOf(rem, buffer.size.toLong()).toInt()
                            archiveIn.readFully(buffer, 0, toRead)
                            rem -= toRead
                        }
                    }
                }
            }

            val vmk = restoredVmk ?: throw IllegalStateException("Backup archive missing master key")
            val slot0 = KeySlot.createSlot(
                slotId = 0,
                slotType = KeySlot.TYPE_PASSCODE_KEYSTORE,
                vmk = vmk,
                passcode = newPasscode,
                keystoreSecret = keystoreSecret,
                params = params
            )
            val header = VaultKeyHeader(
                version = VaultKeyHeader.CURRENT_VERSION,
                createdAtTimestamp = System.currentTimeMillis(),
                slots = listOf(slot0)
            )
            VaultContainerManager(targetVaultDir.parentFile ?: targetVaultDir).writeHeader(targetVaultDir, header)

            return vmk
        } finally {
            Arrays.fill(recoveryBytes, 0.toByte())
            Arrays.fill(streamKey, 0.toByte())
        }
    }

    private fun deriveBackupStreamKey(recoveryKeyBytes: ByteArray, salt: ByteArray): ByteArray {
        return Hkdf.extractAndExpand(
            salt = salt,
            ikm = recoveryKeyBytes,
            info = HKDF_INFO_BACKUP.toByteArray(Charsets.UTF_8),
            length = 32
        )
    }

    private inline fun writeArchiveEntry(
        out: DataOutputStream,
        name: String,
        length: Long,
        writePayload: (OutputStream) -> Unit
    ) {
        val nameBytes = name.toByteArray(Charsets.UTF_8)
        out.writeInt(nameBytes.size)
        out.write(nameBytes)
        out.writeLong(length)
        writePayload(out)
    }

    private fun copyExactBytes(
        input: DataInputStream,
        out: OutputStream,
        length: Long,
        buffer: ByteArray
    ) {
        var remaining = length
        while (remaining > 0L) {
            val chunk = minOf(remaining, buffer.size.toLong()).toInt()
            input.readFully(buffer, 0, chunk)
            out.write(buffer, 0, chunk)
            remaining -= chunk
        }
    }
}
