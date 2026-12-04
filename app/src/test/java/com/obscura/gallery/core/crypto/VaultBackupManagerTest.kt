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
        val fileKey = KeyHierarchy.generateFileKey()
        val wrappedKey = KeyHierarchy.wrapFileKey(subkeys.blobWrapKey, fileKey, mediaId)
        val plainMedia = "OBSCURA_SECRET_MEDIA_BYTES_123456".toByteArray()

        val blobStore = BlobStore(File(primaryDir, VaultContainerManager.BLOBS_DIR_NAME))
        blobStore.writeBlob(blobId, ByteArrayInputStream(plainMedia), fileKey, mediaId)
        File(primaryDir, "catalog.json").writeText("""[{"id":"$mediaId","blobFileName":"$blobId"}]""")
        val dbFile = File(File(primaryDir, VaultContainerManager.DB_DIR_NAME), "catalog.db")
        dbFile.parentFile?.mkdirs()
        dbFile.writeBytes("SIMULATED_SQLCIPHER_BYTES".toByteArray())

        val recoveryKey = VaultBackupManager.generateRecoveryKeyDisplay()
        val backupOut = ByteArrayOutputStream()
        val archivedCount = VaultBackupManager.exportEncryptedBackup(primaryDir, vmk, recoveryKey, backupOut)
        assertEquals(1, archivedCount)

        val backupBytes = backupOut.toByteArray()
        assertFalse(
            "Backup file must not carry plaintext OBSB fingerprint magic at offset 0",
            backupBytes.copyOfRange(0, 4).contentEquals("OBSB".toByteArray())
        )
        val backupText = String(backupBytes, Charsets.ISO_8859_1)
        assertFalse("Backup must not expose catalog JSON in plaintext", backupText.contains(mediaId))
        assertFalse("Backup must not expose media bytes in plaintext", backupText.contains("OBSCURA_SECRET_MEDIA_BYTES"))

        // Restore into clean target vault directory with a brand-new passcode and device secret
        val restoreRoot = tempFolder.newFolder("restored_vaults")
        val restoredManager = VaultContainerManager(restoreRoot)
        val restoredPrimaryDir = restoredManager.getVaultDir(isPrimary = true)
        val newPin = "739150".toCharArray()
        val restoredDeviceSecret = ByteArray(32) { (it + 7).toByte() }

        val restoredVmk = VaultBackupManager.restoreEncryptedBackup(
            backupIn = ByteArrayInputStream(backupBytes),
            recoveryKeyFormatted = recoveryKey,
            targetVaultDir = restoredPrimaryDir,
            newPasscode = newPin,
            keystoreSecret = restoredDeviceSecret,
            params = fastParams
        )

        assertArrayEquals(vmk, restoredVmk)
        assertTrue(File(restoredPrimaryDir, "catalog.json").readText().contains(mediaId))
        assertTrue(File(File(restoredPrimaryDir, VaultContainerManager.DB_DIR_NAME), "catalog.db").exists())

        // Unlock restored vault using new passcode + device secret and unwrap per-file key
        val reUnlock = restoredManager.unlock(newPin, keystoreSecret = restoredDeviceSecret) as VaultContainerManager.UnlockResult.Success
        val reSubkeys = KeyHierarchy.deriveSubkeys(reUnlock.vmk)
        val reFileKey = KeyHierarchy.unwrapFileKey(reSubkeys.blobWrapKey, wrappedKey, mediaId)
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

    @Test
    fun encryptedBackupRoundTripPreservesEncryptedSnapshotsAlbumsFavoritesAndTags() {
        val sourceRoot = tempFolder.newFolder("src_full")
        val manager = VaultContainerManager(sourceRoot)
        val pin = "492817".toCharArray()
        manager.initializeVaults(pin, "839201".toCharArray(), params = fastParams)
        val unlock = manager.unlock(pin) as VaultContainerManager.UnlockResult.Success
        val vmk = unlock.vmk.clone()
        val primaryDir = manager.getVaultDir(isPrimary = true)
        val subkeys = KeyHierarchy.deriveSubkeys(vmk)

        val catalogPayload = """
            [{"id":"m-full-1","blobFileName":"deadbeef01","dateAdded":1700000000000,"originalDate":1700000000000,"width":1920,"height":1080,"sizeBytes":512,"mimeType":"image/jpeg","isFavorite":true,"albumId":"album-trips","notes":"Passport scan","tags":["travel","docs"]}]
        """.trimIndent()

        val albumsPayload = """
            [{"id":"album-trips","name":"Trips","isSystem":false,"itemCount":1}]
        """.trimIndent()

        File(primaryDir, "catalog.enc").outputStream().use { raw ->
            StreamingContainerV2.createEncryptingStream(raw, subkeys.sqlCipherPassphrase, "obscura:catalog-snapshot:v2").use {
                it.write(catalogPayload.toByteArray(Charsets.UTF_8))
            }
        }
        File(primaryDir, "albums.enc").outputStream().use { raw ->
            StreamingContainerV2.createEncryptingStream(raw, subkeys.sqlCipherPassphrase, "obscura:albums-snapshot:v2").use {
                it.write(albumsPayload.toByteArray(Charsets.UTF_8))
            }
        }

        val recoveryKey = VaultBackupManager.generateRecoveryKeyDisplay()
        val archiveOut = ByteArrayOutputStream()
        VaultBackupManager.exportEncryptedBackup(primaryDir, vmk, recoveryKey, archiveOut)

        val restoreRoot = tempFolder.newFolder("dst_full")
        val restoredManager = VaultContainerManager(restoreRoot)
        val restoredDir = restoredManager.getVaultDir(isPrimary = true)
        VaultBackupManager.restoreEncryptedBackup(
            backupIn = ByteArrayInputStream(archiveOut.toByteArray()),
            recoveryKeyFormatted = recoveryKey,
            targetVaultDir = restoredDir,
            newPasscode = "615243".toCharArray(),
            params = fastParams
        )

        val restoredCatalog = File(restoredDir, "catalog.enc").inputStream().use { raw ->
            StreamingContainerV2.createDecryptingStream(raw, subkeys.sqlCipherPassphrase, "obscura:catalog-snapshot:v2")
                .bufferedReader(Charsets.UTF_8)
                .readText()
        }
        val restoredAlbums = File(restoredDir, "albums.enc").inputStream().use { raw ->
            StreamingContainerV2.createDecryptingStream(raw, subkeys.sqlCipherPassphrase, "obscura:albums-snapshot:v2")
                .bufferedReader(Charsets.UTF_8)
                .readText()
        }

        assertTrue(restoredCatalog.contains("Passport scan"))
        assertTrue(restoredCatalog.contains("\"isFavorite\":true"))
        assertTrue(restoredCatalog.contains("album-trips"))
        assertTrue(restoredAlbums.contains("Trips"))
    }
}
