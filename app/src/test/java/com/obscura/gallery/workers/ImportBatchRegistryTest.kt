package com.obscura.gallery.workers

import com.obscura.gallery.data.model.EncryptedMedia
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ImportBatchRegistryTest {

    @After
    fun tearDown() {
        ImportBatchRegistry.clearAll()
    }

    @Test
    fun enqueueTakeAndOutcomeLifecycleCleansState() {
        val batchId = ImportBatchRegistry.enqueue(emptyList(), EncryptedMedia.DEFAULT_ALBUM_ID)
        assertNotNull(ImportBatchRegistry.peekBatch(batchId))

        val taken = ImportBatchRegistry.takeBatch(batchId)
        assertNotNull(taken)
        assertEquals(EncryptedMedia.DEFAULT_ALBUM_ID, taken?.albumId)
        assertNull(ImportBatchRegistry.takeBatch(batchId))

        ImportBatchRegistry.recordOutcome(
            batchId,
            ImportBatchRegistry.BatchOutcome(
                importedCount = 4,
                errorCount = 1,
                firstError = "Stream read error",
                importedUris = emptyList()
            )
        )
        val outcome = ImportBatchRegistry.takeOutcome(batchId)
        assertNotNull(outcome)
        assertEquals(4, outcome?.importedCount)
        assertEquals(1, outcome?.errorCount)
        assertEquals("Stream read error", outcome?.firstError)
        assertNull(ImportBatchRegistry.takeOutcome(batchId))
    }

    @Test
    fun progressCodecFormatsAndDecodesInterruptedBatchWithoutPersistingUris() {
        val encoded = ImportProgressStateCodec.encode("batch-500", 142, 500)
        val decoded = ImportProgressStateCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals("batch-500", decoded!!.first)
        assertEquals(142, decoded.second)
        assertEquals(500, decoded.third)

        val msg = ImportProgressStateCodec.formatInterruptedMessage(decoded.second, decoded.third)
        assertEquals("142 of 500 imported, reselect the remaining", msg)
        assertNull(ImportProgressStateCodec.decode("corrupt"))
    }
}
