package com.obscura.gallery.data.db

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.SecureRandom

/**
 * Instrumented verification for real SQLCipher encrypted database behavior per Agent Brief §5 (P1-5).
 */
@RunWith(AndroidJUnit4::class)
class CatalogSqlCipherInstrumentedTest {

    @Test
    fun catalogDbIsEncryptedAtRestAndRejectsWrongPassphrase() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val sandboxDir = File(context.cacheDir, "sqlcipher_test_${System.nanoTime()}").apply { mkdirs() }
        val dbDir = File(sandboxDir, "db")
        val snapDir = File(sandboxDir, "snapshots")

        val correctKey = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val wrongKey = ByteArray(32).also { SecureRandom().nextBytes(it) }

        try {
            val recovery = CatalogRecoveryManager(dbDir = dbDir, snapshotsDir = snapDir)
            val res1 = recovery.openOrRecover(correctKey)
            assertTrue("Expected encrypted catalog creation success", res1 is CatalogRecoveryManager.OpenResult.Success)

            val db = (res1 as CatalogRecoveryManager.OpenResult.Success).database
            db.insertMedia(
                MediaRecord(
                    id = "m1",
                    blobId = "b1",
                    type = "IMAGE",
                    mime = "image/jpeg",
                    width = 1920,
                    height = 1080,
                    durationMs = 0L,
                    takenAt = 1000L,
                    addedAt = 1000L,
                    sizeBytes = 4096L
                )
            )
            val fakeJpegHeader = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)
            db.insertThumbnail(ThumbnailRecord("m1", fakeJpegHeader, "image/jpeg"))
            db.close()

            // Verify raw catalog.db file has NO SQLite plaintext header and NO cleartext JPEG magic bytes
            val rawBytes = File(dbDir, CatalogRecoveryManager.CATALOG_DB_NAME).readBytes()
            val headerStr = String(rawBytes.copyOfRange(0, minOf(16, rawBytes.size)), Charsets.US_ASCII)
            assertFalse("SQLCipher DB must not have unencrypted SQLite header", headerStr.startsWith("SQLite format 3"))
            assertFalse("Encrypted DB must not expose plaintext media metadata", String(rawBytes, Charsets.ISO_8859_1).contains("image/jpeg"))

            // Reopen with wrong key must fail integrity / open
            val resWrong = recovery.openOrRecover(wrongKey)
            assertTrue("Wrong key must trigger RecoveryRequired", resWrong is CatalogRecoveryManager.OpenResult.RecoveryRequired)

            // Reopen with right key must read active media and thumbnail cleanly
            val res2 = recovery.openOrRecover(correctKey)
            assertTrue("Right key must open catalog cleanly", res2 is CatalogRecoveryManager.OpenResult.Success)
            val reopened = (res2 as CatalogRecoveryManager.OpenResult.Success).database
            val loaded = reopened.getActiveMedia()
            assertEquals(1, loaded.size)
            assertEquals("m1", loaded[0].id)
            assertArrayEquals(fakeJpegHeader, reopened.getThumbnail("m1")?.thumbnailBytes)
            reopened.close()
        } finally {
            sandboxDir.deleteRecursively()
        }
    }
}
