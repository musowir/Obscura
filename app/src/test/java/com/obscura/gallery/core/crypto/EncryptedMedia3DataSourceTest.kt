package com.obscura.gallery.core.crypto

import androidx.media3.common.C
import com.obscura.gallery.data.blobs.BlobStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class EncryptedMedia3DataSourceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun seekableReadMatchesExactDecryptedByteRanges() {
        val blobDir = tempFolder.newFolder("blobs")
        val store = BlobStore(blobDir)
        val fileKey = KeyHierarchy.generateFileKey()
        val mediaId = "media3-video-test"
        val blobId = "00112233445566778899aabbccddeeff"
        val rawPayload = ByteArray(150_000) { ((it * 31) xor (it ushr 3)).toByte() }

        val blobFile: File = store.writeBlob(blobId, ByteArrayInputStream(rawPayload), fileKey, mediaId)
        val baseSource = EncryptedMediaDataSource(
            blobFile = blobFile,
            fileKey = fileKey,
            mediaId = mediaId,
            exactSizeBytes = rawPayload.size.toLong()
        )
        val media3Source = EncryptedMedia3DataSource(baseSource)

        try {
            val offset = 70_000L
            val length = 12_345L
            val openedBytes = media3Source.openRange(offset, length)
            assertEquals(length, openedBytes)

            val readBack = ByteArray(length.toInt())
            var total = 0
            while (total < readBack.size) {
                val n = media3Source.read(readBack, total, minOf(2048, readBack.size - total))
                if (n == C.RESULT_END_OF_INPUT) break
                total += n
            }
            assertEquals(length.toInt(), total)
            assertEquals(C.RESULT_END_OF_INPUT, media3Source.read(ByteArray(16), 0, 16))
            assertArrayEquals(rawPayload.copyOfRange(offset.toInt(), (offset + length).toInt()), readBack)
        } finally {
            media3Source.close()
            baseSource.close()
        }
    }
}
