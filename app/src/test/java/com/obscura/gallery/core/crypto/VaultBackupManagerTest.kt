package com.obscura.gallery.core.crypto

import com.obscura.gallery.data.blobs.BlobStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.GeneralSecurityException

class VaultBackupManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val fastParams = Argon2KeyDerivation.Argon2Params(
        iterations = 1,
        memoryKiB = 1024,
        parallelism = 1
    )

    @Test
    fun encryptedBackupRoundTripPreservesVmkBlobsAndCatalog() {
        val sourceRoot = tempFolder.newFolder("source_vaults")
        val manager = VaultContainerManager(sourceRoot)
        val origPin = "849201".toCharArray()
        val decoyPin = "102948".toCharArray()
        manager.initializeVaults(origPin, decoyPin, params = fastParams)

        val unlock = manager.unlock(origPin) as VaultContainerManager.UnlockResult.Success
        val vmk = unlock.vmk.clone()
        val primaryDir = manager.getVaultDir(isPrimary = true)

        val mediaId = "media-test-001"
        val blobId = "aabbccddeeff00112233445566778899"
        val subkeys = KeyHierarchy.deriveSubkeys(vmk)
        val fileKey = KeyHierarchy.deriveFileKey(subkeys.blobWrapKey, mediaId)
        val plainMedia = "OBSCURA_SECRET_MEDIA_BYTES_123456".toByteArray()

        val blobStore = BlobStore(File(primaryDir, VaultContainerManager.BLOBS_DIR_NAME))
        blobStore.writeBlob(blobId, ByteArrayInputStream(plainMedia), fileKey, mediaId)
        File(primaryDir, "catalog.json").writeText("""[{"id":"$mediaId","blobFileName":"$blobId"}]""")

        val recoveryKey = VaultBackupManager.generateRecoveryKeyDisplay()
        val backupOut = ByteArrayOutputStream()
        val archivedCount = VaultBackupManager.exportEncryptedBackup(primaryDir, vmk, recoveryKey, backupOut)
        assertEquals(1, archivedCount)

        val backupBytes = backupOut.toByteArray()
        val backupText = String(backupBytes, Charsets.ISO_8859_1)
        assertFalse("Backup must not expose catalog JSON in plaintext", backupText.contains(mediaId))
        assertFalse("Backup must not expose media bytes in plaintext", backupText.contains("OBSCURA_SECRET_MEDIA_BYTES"))

        // Restore into clean target vault directory with a brand-new passcode
        val restoreRoot = tempFolder.newFolder("restored_vaults")
        val restoredManager = VaultContainerManager(restoreRoot)
        val restoredPrimaryDir = restoredManager.getVaultDir(isPrimary = true)
        val newPin = "739150".toCharArray()

        val restoredVmk = VaultBackupManager.restoreEncryptedBackup(
            backupIn = ByteArrayInputStream(backupBytes),
            recoveryKeyFormatted = recoveryKey,
            targetVaultDir = restoredPrimaryDir,
            newPasscode = newPin
        )

        assertArrayEquals(vmk, restoredVmk)
        assertTrue(File(restoredPrimaryDir, "catalog.json").readText().contains(mediaId))

        // Unlock restored vault using new passcode and decrypt blob
        val reUnlock = restoredManager.unlock(newPin) as VaultContainerManager.UnlockResult.Success
        val reSubkeys = KeyHierarchy.deriveSubkeys(reUnlock.vmk)
        val reFileKey = KeyHierarchy.deriveFileKey(reSubkeys.blobWrapKey, mediaId)
        val restoredStore = BlobStore(File(restoredPrimaryDir, VaultContainerManager.BLOBS_DIR_NAME))
        val decrypted = restoredStore.openDecryptingStream(blobId, reFileKey, mediaId).readBytes()
        assertArrayEquals(plainMedia, decrypted.copyOfRange(0, plainMedia.size))
    }

    @Test
    fun wrongRecoveryKeyFailsAuthentication() {
        val sourceDir = tempFolder.newFolder("src")
        File(sourceDir, VaultContainerManager.BLOBS_DIR_NAME).mkdirs()
        val vmk = ByteArray(32) { it.toByte() }
        val key1 = VaultBackupManager.generateRecoveryKeyDisplay()
        val key2 = VaultBackupManager.generateRecoveryKeyDisplay()

        val out = ByteArrayOutputStream()
        VaultBackupManager.exportEncryptedBackup(sourceDir, vmk, key1, out)

        val targetDir = tempFolder.newFolder("dst")
        var caught: Throwable? = null
        try {
            VaultBackupManager.restoreEncryptedBackup(
                backupIn = ByteArrayInputStream(out.toByteArray()),
                recoveryKeyFormatted = key2,
                targetVaultDir = targetDir,
                newPasscode = "192837".toCharArray()
            )
        } catch (t: Throwable) {
            caught = t
        }
        assertTrue(
            "Expected GeneralSecurityException or IOException wrapping AEADBadTagException, got $caught",
            caught is GeneralSecurityException || caught?.cause is GeneralSecurityException
        )
    }
}
