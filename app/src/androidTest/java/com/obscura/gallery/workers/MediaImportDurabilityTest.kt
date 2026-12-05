package com.obscura.gallery.workers

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.obscura.gallery.core.crypto.Argon2KeyDerivation
import com.obscura.gallery.core.crypto.KeyHierarchy
import com.obscura.gallery.core.crypto.VaultContainerManager
import com.obscura.gallery.core.session.VaultKeyMaterial
import com.obscura.gallery.data.blobs.BlobStore
import com.obscura.gallery.data.db.CatalogRecoveryManager
import com.obscura.gallery.data.db.MediaRecord
import com.obscura.gallery.data.db.ThumbnailRecord
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Verifies import durability invariants across 500-item batches interrupted mid-run (A5):
 * - Every committed catalog row has a readable encrypted blob.
 * - Every on-disk blob matches a committed catalog row (orphan scan == 0).
 * - Leftover staging `.tmp` files from interrupted writes are cleanly swept.
 * - Interrupted progress count formats `"N of M imported, reselect the remaining"`.
 */
@RunWith(AndroidJUnit4::class)
class MediaImportDurabilityTest {

    @Test
    fun interrupted500ItemImportLeavesZeroOrphanBlobsAndZeroHalfWrittenRows() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(ctx.cacheDir, "a5_import_durability_test").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val fastParams = Argon2KeyDerivation.Argon2Params(iterations = 1, memoryKiB = 1024, parallelism = 1)
            val manager = VaultContainerManager(File(root, "vaults"))
            val pin = "482910".toCharArray()
            manager.initializeVaults(pin, "918273".toCharArray(), params = fastParams)
            val unlock = manager.unlock(pin) as VaultContainerManager.UnlockResult.Success
            val vmk = unlock.vmk.clone()
            val primaryDir = manager.getVaultDir(isPrimary = true)
            val material = VaultKeyMaterial(vmk.clone())
            val passphrase = material.withSqlCipherPassphrase { it.clone() }
            val subkeys = KeyHierarchy.deriveSubkeys(vmk)

            val blobStore = BlobStore(File(primaryDir, VaultContainerManager.BLOBS_DIR_NAME))
            val recovery = CatalogRecoveryManager(
                dbDir = File(primaryDir, VaultContainerManager.DB_DIR_NAME),
                snapshotsDir = File(primaryDir, "snapshots")
            )
            val db = (recovery.openOrRecover(passphrase) as CatalogRecoveryManager.OpenResult.Success).database
            try {
                val totalPlanned = 500
                val killAt = 237
                for (i in 0 until killAt) {
                    val mediaId = "m-$i"
                    val blobId = blobStore.generateBlobId()
                    val fileKey = KeyHierarchy.generateFileKey()
                    val wrapped = KeyHierarchy.wrapFileKey(subkeys.blobWrapKey, fileKey, mediaId).toByteArray()
                    val content = "MEDIA_PAYLOAD_$i".toByteArray()
                    blobStore.writeBlob(blobId, ByteArrayInputStream(content), fileKey, mediaId)

                    db.insertMediaTransaction {
                        db.insertMedia(
                            MediaRecord(
                                id = mediaId,
                                blobId = blobId,
                                type = "IMAGE",
                                mime = "image/jpeg",
                                width = 640,
                                height = 480,
                                durationMs = 0L,
                                takenAt = 1_700_000_000_000L + i,
                                addedAt = 1_700_000_000_000L + i,
                                sizeBytes = content.size.toLong(),
                                wrappedFileKey = wrapped
                            )
                        )
                        db.insertThumbnail(ThumbnailRecord(mediaId, "THUMB_$i".toByteArray(), "image/jpeg"))
                    }
                }

                // Simulate mid-write temp file left over when process was killed on item #238
                val staleTmp = File(blobStore.resolveBlobFile("deadbeef000011112222333344445555").parentFile!!.apply { mkdirs() }, ".partial.tmp")
                staleTmp.writeBytes(byteArrayOf(1, 2, 3))

                // Simulate interrupted rollback when DB write fails after blob write
                val failedBlobId = blobStore.generateBlobId()
                val failedKey = KeyHierarchy.generateFileKey()
                blobStore.writeBlob(failedBlobId, ByteArrayInputStream("HALF_WRITTEN".toByteArray()), failedKey, "m-fail")
                // Rollback removes blob on catalog transaction failure
                blobStore.cryptoErase(failedBlobId, failedKey)

                // On next startup/unlock, sweep staging temps and scan orphans
                val swept = blobStore.sweepStaleTempFiles()
                assertEquals(1, swept)

                val active = db.getActiveMedia()
                assertEquals(killAt, active.size)
                val catalogBlobIds = active.map { it.blobId }.toSet()
                val report = blobStore.scanOrphans(catalogBlobIds)
                assertTrue("Expected zero orphaned blobs", report.orphanedFiles.isEmpty())
                assertTrue("Expected zero missing blobs", report.missingFromDisk.isEmpty())

                for (rec in active) {
                    val fileKey = KeyHierarchy.unwrapFileKey(
                        subkeys.blobWrapKey,
                        KeyHierarchy.WrappedFileKey.fromByteArray(rec.wrappedFileKey!!),
                        rec.id
                    )
                    val plain = blobStore.openDecryptingStream(rec.blobId, fileKey, rec.id).use { it.readBytes() }
                    val expected = "MEDIA_PAYLOAD_${rec.id.removePrefix("m-")}".toByteArray()
                    assertArrayEquals(expected, plain.copyOfRange(0, rec.sizeBytes.toInt()))
                }

                val notice = ImportProgressStateCodec.formatInterruptedMessage(killAt, totalPlanned)
                assertEquals("237 of 500 imported, reselect the remaining", notice)
            } finally {
                db.close()
                material.zeroize()
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
