package com.obscura.gallery.core.crypto

import com.obscura.gallery.data.model.EncryptedMedia
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class DuplicateDetectorTest {

    @Test
    fun groupsExactContentDuplicatesAndIgnoresSameSizeDifferentBytes() {
        val bytesA = "IDENTICAL_SECRET_PAYLOAD_123456".toByteArray()
        val bytesB = "DIFFERENT_SECRET_PAYLOAD_654321".toByteArray()
        val uniqueBytes = "UNIQUE_LONGER_PAYLOAD_0000".toByteArray()

        val media1 = EncryptedMedia(
            id = "m1",
            blobFileName = "b1",
            dateAdded = 100L,
            originalDate = 100L,
            width = 100,
            height = 100,
            sizeBytes = bytesA.size.toLong(),
            mimeType = "image/jpeg"
        )
        val media2 = EncryptedMedia(
            id = "m2",
            blobFileName = "b2",
            dateAdded = 200L,
            originalDate = 200L,
            width = 100,
            height = 100,
            sizeBytes = bytesA.size.toLong(),
            mimeType = "image/jpeg"
        )
        val mediaSameLenDiffBytes = EncryptedMedia(
            id = "m3",
            blobFileName = "b3",
            dateAdded = 150L,
            originalDate = 150L,
            width = 100,
            height = 100,
            sizeBytes = bytesB.size.toLong(),
            mimeType = "image/jpeg"
        )
        val mediaUniqueLen = EncryptedMedia(
            id = "m4",
            blobFileName = "b4",
            dateAdded = 300L,
            originalDate = 300L,
            width = 100,
            height = 100,
            sizeBytes = uniqueBytes.size.toLong(),
            mimeType = "image/jpeg"
        )

        val payloads = mapOf(
            "m1" to bytesA,
            "m2" to bytesA,
            "m3" to bytesB,
            "m4" to uniqueBytes
        )

        val groups = DuplicateDetector.findDuplicates(
            listOf(media2, mediaSameLenDiffBytes, media1, mediaUniqueLen)
        ) { item ->
            payloads[item.id]?.let { ByteArrayInputStream(it) }
        }

        assertEquals(1, groups.size)
        val group = groups.first()
        assertEquals(listOf("m1", "m2"), group.items.map { it.id })
        assertEquals(bytesA.size.toLong(), group.reclaimableBytes)
        assertTrue(group.contentHashHex.length == 64)
    }
}
