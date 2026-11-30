package com.obscura.gallery.data.blobs

import com.obscura.gallery.core.crypto.StreamingContainerV2
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.SecureRandom

class BlobStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var blobsDir: File
    private lateinit var blobStore: BlobStore
    private val secureRandom = SecureRandom()

    @Before
    fun setUp() {
        blobsDir = tempFolder.newFolder("blobs_root")
        blobStore = BlobStore(blobsDir)
    }

    @Test
    fun testAtomicWriteAndRead() {
        val blobId = blobStore.generateBlobId()
        val fileKey = ByteArray(32).also { secureRandom.nextBytes(it) }
        val mediaId = "media-photo-001"
        val payload = "Important photographic raw pixels".toByteArray(Charsets.UTF_8)

        val writtenFile = blobStore.writeBlob(
            blobId = blobId,
            sourceStream = ByteArrayInputStream(payload),
            fileKey = fileKey,
            mediaId = mediaId
        )

        // 1. Verify sharding (parent dir is 2-char hex shard)
        val shardDir = writtenFile.parentFile!!
        assertEquals(blobId.substring(0, 2).lowercase(), shardDir.name)

        // 2. Verify no file extension
        assertFalse("Blob file must not have any file extension", writtenFile.name.contains("."))
        assertTrue("Blob file must exist", writtenFile.exists())

        // 3. Read back via decrypting stream
        val outStream = ByteArrayOutputStream()
        blobStore.openDecryptingStream(blobId, fileKey, mediaId).use { inStream ->
            val buf = ByteArray(1024)
            var n: Int
            while (inStream.read(buf).also { n = it } != -1) {
                outStream.write(buf, 0, n)
            }
        }

        // Note: Payload was padded to coarse 64 KiB bucket boundary
        val decryptedBytes = outStream.toByteArray()
        assertTrue(decryptedBytes.size >= payload.size)
        val decryptedSlice = decryptedBytes.copyOfRange(0, payload.size)
        assertArrayEquals("Decrypted payload slice must match original", payload, decryptedSlice)
    }

    @Test
    fun testInterruptedWriteLeavesNoPartialBlob() {
        val blobId = blobStore.generateBlobId()
        val fileKey = ByteArray(32).also { secureRandom.nextBytes(it) }
        val mediaId = "media-photo-interrupted"

        // Faulty stream that throws an IOException after writing 100 bytes
        val failingStream = object : InputStream() {
            var count = 0
            override fun read(): Int {
                if (count++ >= 100) throw IOException("Simulated process death / disk full")
                return 42
            }
        }

        try {
            blobStore.writeBlob(blobId, failingStream, fileKey, mediaId)
            fail("Expected simulated write failure")
        } catch (_: IOException) {
            // Expected
        }

        // Verify no blob file exists on disk
        val blobFile = blobStore.resolveBlobFile(blobId)
        assertFalse("No partial blob file must exist after failed write", blobFile.exists())

        // Verify no temp file remains in the shard directory
        val shardDir = blobFile.parentFile!!
        if (shardDir.exists()) {
            val tmpFiles = shardDir.listFiles { _, name -> name.endsWith(".tmp") } ?: emptyArray()
            assertTrue("Temporary files must be cleaned up on failure", tmpFiles.isEmpty())
        }
    }

    @Test
    fun testOrphanScannerDetectsOrphansWithoutAutoDeleting() {
        val fileKey = ByteArray(32).also { secureRandom.nextBytes(it) }

        // Create 2 valid blobs
        val blob1 = blobStore.generateBlobId()
        val blob2 = blobStore.generateBlobId()
        blobStore.writeBlob(blob1, ByteArrayInputStream(ByteArray(50)), fileKey, "m1")
        blobStore.writeBlob(blob2, ByteArrayInputStream(ByteArray(50)), fileKey, "m2")

        // Create 1 uncataloged orphan file on disk
        val orphanBlobId = blobStore.generateBlobId()
        val orphanFile = blobStore.resolveBlobFile(orphanBlobId)
        orphanFile.parentFile!!.mkdirs()
        orphanFile.writeBytes(byteArrayOf(1, 2, 3, 4))

        // Catalog has blob1, blob2, and a missing blob3
        val catalogIds = setOf(blob1, blob2, "missing-blob-id-333")

        val report = blobStore.scanOrphans(catalogIds)

        // Verify detection
        assertEquals(1, report.orphanedFiles.size)
        assertEquals(orphanBlobId, report.orphanedFiles[0].name)
        assertEquals(listOf("missing-blob-id-333"), report.missingFromDisk)

        // CRITICAL: Verify orphan file was NOT automatically deleted!
        assertTrue("Orphan scanner must never auto-delete files without explicit user action", orphanFile.exists())
    }

    @Test
    fun testCryptoEraseDestroysKeyRecordAndRemovesFile() {
        val blobId = blobStore.generateBlobId()
        val fileKey = ByteArray(32).also { secureRandom.nextBytes(it) }
        val mediaId = "media-sensitive-001"
        val payload = "Top secret photo bytes".toByteArray(Charsets.UTF_8)

        val blobFile = blobStore.writeBlob(
            blobId = blobId,
            sourceStream = ByteArrayInputStream(payload),
            fileKey = fileKey,
            mediaId = mediaId
        )

        // Make an adversary copy of the raw ciphertext to simulate flash undelete
        val adversaryCiphertextCopy = blobFile.readBytes()

        // Execute Crypto-Erase
        blobStore.cryptoErase(blobId, inMemoryKey = fileKey)

        // 1. Verify physical file is gone
        assertFalse("Blob file must be deleted", blobFile.exists())

        // 2. Verify in-memory key was zeroized
        assertTrue("In-memory key must be zeroized", fileKey.all { it == 0.toByte() })

        // 3. Verify adversary cannot decrypt raw ciphertext even if recovered from flash NAND
        val restoredAdversaryFile = File(tempFolder.newFolder(), "flash_recovered.bin")
        restoredAdversaryFile.writeBytes(adversaryCiphertextCopy)

        try {
            // Attempt decryption with wiped zero key
            StreamingContainerV2.decryptFile(
                sourceFile = restoredAdversaryFile,
                destinationFile = File(tempFolder.newFolder(), "out.bin"),
                fileKey = fileKey, // all zeros
                mediaId = mediaId
            )
            fail("Adversary must not be able to decrypt with zeroized/destroyed key")
        } catch (_: Exception) {
            // Expected cryptographic failure
        }
    }
}
