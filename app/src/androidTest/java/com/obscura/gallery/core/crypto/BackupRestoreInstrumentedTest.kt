package com.obscura.gallery.core.crypto

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.obscura.gallery.core.session.VaultKeyMaterial
import com.obscura.gallery.data.blobs.BlobStore
import com.obscura.gallery.data.db.AlbumRecord
import com.obscura.gallery.data.db.CatalogRecoveryManager
import com.obscura.gallery.data.db.MediaRecord
import com.obscura.gallery.data.db.ThumbnailRecord
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * End-to-end SQLCipher + BlobStore + VaultBackupManager clean-install restore test (A4).
 */
@RunWith(AndroidJUnit4::class)
class BackupRestoreInstrumentedTest {

    @Test
    fun backup200MixedItemsWipeAndRestoreLosslesslyIncludingSqlCipherCatalogThumbnailsAndAlbums() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val workRoot = File(ctx.cacheDir, "a4_e2e_backup_test").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val fastParams = Argon2KeyDerivation.Argon2Params(iterations = 1, memoryKiB = 1024, parallelism = 1)
            val srcVaults = File(workRoot, "src_vaults")
            val srcManager = VaultContainerManager(srcVaults)
            val origPin = "739182".toCharArray()
            srcManager.initializeVaults(origPin, "192837".toCharArray(), params = fastParams)
            val unlock = srcManager.unlock(origPin) as VaultContainerManager.UnlockResult.Success
            val vmk = unlock.vmk.clone()
            val primaryDir = srcManager.getVaultDir(isPrimary = true)

            val material = VaultKeyMaterial(vmk.clone())
            val passphrase = material.withSqlCipherPassphrase { it.clone() }
            val subkeys = KeyHierarchy.deriveSubkeys(vmk)
            val blobStore = BlobStore(File(primaryDir, VaultContainerManager.BLOBS_DIR_NAME))
            val recovery = CatalogRecoveryManager(
                dbDir = File(primaryDir, VaultContainerManager.DB_DIR_NAME),
                snapshotsDir = File(primaryDir, "snapshots")
            )
            val openRes = recovery.openOrRecover(passphrase) as CatalogRecoveryManager.OpenResult.Success
            val db = openRes.database

            db.insertAlbum(AlbumRecord(id = "alb-trips", name = "Trips", createdAt = 1000L, coverMediaId = "id-0"))
            db.insertAlbum(AlbumRecord(id = "alb-docs", name = "Documents", createdAt = 2000L, coverMediaId = "id-1"))

            val expectedPayloads = mutableMapOf<String, ByteArray>()
            val expectedThumbs = mutableMapOf<String, ByteArray>()
            for (i in 0 until 200) {
                val id = "id-$i"
                val blobId = "blob_%04d".format(i)
                val isVideo = (i % 5 == 0)
                val fileKey = KeyHierarchy.generateFileKey()
                val wrapped = KeyHierarchy.wrapFileKey(subkeys.blobWrapKey, fileKey, id).toByteArray()
                val content = "ITEM_${i}_${if (isVideo) "MP4_STREAM" else "JPEG_DATA"}".toByteArray()
                val thumb = "THUMB_WEBP_$i".toByteArray()
                expectedPayloads[id] = content
                expectedThumbs[id] = thumb

                blobStore.writeBlob(blobId, ByteArrayInputStream(content), fileKey, id)
                db.insertMedia(
                    MediaRecord(
                        id = id,
                        blobId = blobId,
                        type = if (isVideo) "VIDEO" else "IMAGE",
                        mime = if (isVideo) "video/mp4" else "image/jpeg",
                        width = 1920,
                        height = 1080,
                        durationMs = if (isVideo) 12_000L else 0L,
                        takenAt = 1_700_000_000_000L + i,
                        addedAt = 1_700_000_000_000L + i,
                        sizeBytes = content.size.toLong(),
                        isFavorite = (i % 4 == 0),
                        deletedAt = if (i % 20 == 0) 1_700_000_500_000L else null,
                        tags = "tagA,tag_$i",
                        notes = "Note for item $i",
                        wrappedFileKey = wrapped
                    )
                )
                db.insertThumbnail(ThumbnailRecord(mediaId = id, thumbnailBytes = thumb, format = "image/webp"))
                db.addMediaToAlbum(if (i % 2 == 0) "alb-trips" else "alb-docs", id)
            }
            db.checkpointWal()
            db.close()

            val recoveryKey = VaultBackupManager.generateRecoveryKeyDisplay()
            val backupFile = File(workRoot, "vault_backup.obs")
            FileOutputStream(backupFile).use { fos ->
                val count = VaultBackupManager.exportEncryptedBackup(primaryDir, vmk, recoveryKey, fos)
                assertEquals(200, count)
            }

            // Simulate complete app-data wipe before clean install restore
            assertTrue(srcVaults.deleteRecursively())

            val cleanVaults = File(workRoot, "clean_vaults")
            val cleanManager = VaultContainerManager(cleanVaults)
            val cleanPrimary = cleanManager.getVaultDir(isPrimary = true)
            val restoredVmk = FileInputStream(backupFile).use { fis ->
                VaultBackupManager.restoreEncryptedBackup(
                    backupIn = fis,
                    recoveryKeyFormatted = recoveryKey,
                    targetVaultDir = cleanPrimary,
                    newPasscode = "648291".toCharArray(),
                    params = fastParams
                )
            }
            assertArrayEquals(vmk, restoredVmk)

            val restoredMaterial = VaultKeyMaterial(restoredVmk.clone())
            val restoredPassphrase = restoredMaterial.withSqlCipherPassphrase { it.clone() }
            val restoredRecovery = CatalogRecoveryManager(
                dbDir = File(cleanPrimary, VaultContainerManager.DB_DIR_NAME),
                snapshotsDir = File(cleanPrimary, "snapshots")
            )
            val reopened = (restoredRecovery.openOrRecover(restoredPassphrase) as CatalogRecoveryManager.OpenResult.Success).database
            try {
                val active = reopened.getActiveMedia()
                val trashed = reopened.getRecentlyDeletedMedia()
                assertEquals(200, active.size + trashed.size)
                assertEquals(10, trashed.size)

                val albums = reopened.getAlbums()
                assertEquals(2, albums.size)
                val albumMap = reopened.getMediaAlbumMap()
                assertEquals(200, albumMap.size)

                val restoredSubkeys = KeyHierarchy.deriveSubkeys(restoredVmk)
                val restoredStore = BlobStore(File(cleanPrimary, VaultContainerManager.BLOBS_DIR_NAME))
                for (rec in active + trashed) {
                    val thumbRec = reopened.getThumbnail(rec.id)
                    assertNotNull("Thumbnail missing after restore for ${rec.id}", thumbRec)
                    assertArrayEquals(expectedThumbs[rec.id], thumbRec!!.thumbnailBytes)

                    val wrappedKey = KeyHierarchy.WrappedFileKey.fromByteArray(rec.wrappedFileKey!!)
                    val fileKey = KeyHierarchy.unwrapFileKey(restoredSubkeys.blobWrapKey, wrappedKey, rec.id)
                    val expected = expectedPayloads[rec.id]!!
                    val blobPlain = restoredStore.openDecryptingStream(rec.blobId, fileKey, rec.id).use { it.readBytes() }
                    assertArrayEquals(expected, blobPlain.copyOfRange(0, rec.sizeBytes.toInt()))
                }
            } finally {
                reopened.close()
                material.zeroize()
                restoredMaterial.zeroize()
            }
        } finally {
            workRoot.deleteRecursively()
        }
    }
}
