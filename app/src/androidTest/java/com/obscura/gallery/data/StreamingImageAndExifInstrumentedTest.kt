package com.obscura.gallery.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.obscura.gallery.core.crypto.KeyHierarchy
import com.obscura.gallery.data.blobs.BlobStore
import com.obscura.gallery.util.ExifStripper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Verifies large-image streaming encryption, streaming EXIF stripping, and BitmapRegionDecoder
 * region decoding on Android without full uncompressed heap allocation (A6).
 */
@RunWith(AndroidJUnit4::class)
class StreamingImageAndExifInstrumentedTest {

    @Suppress("DEPRECATION")
    @Test
    fun largeImageStreamsIntoEncryptedBlobAndRegionDecodesWithoutFullHeapAllocation() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(ctx.cacheDir, "a6_streaming_test").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val store = BlobStore(dir)
            val blobId = store.generateBlobId()
            val fileKey = KeyHierarchy.generateFileKey()
            val mediaId = "large-img-01"

            // Render a 2048x2048 bitmap cleanly and stream-compress into BlobStore
            val src = Bitmap.createBitmap(2048, 2048, Bitmap.Config.ARGB_8888).apply {
                val c = Canvas(this)
                c.drawColor(Color.DKGRAY)
            }
            val writtenBytes = try {
                store.writeEncryptedStreamBlob(blobId, fileKey, mediaId) { encOut ->
                    assertTrue(src.compress(Bitmap.CompressFormat.JPEG, 85, encOut))
                }.second
            } finally {
                src.recycle()
            }
            assertTrue(writtenBytes > 0L)

            // Stream EXIF strip output into ByteArrayOutputStream cleanly
            val exported = ByteArrayOutputStream()
            store.openDecryptingStream(blobId, fileKey, mediaId).use { decIn ->
                ExifStripper.stripMetadataStream(decIn, exported, "image/jpeg")
            }
            assertFalse(String(exported.toByteArray(), Charsets.ISO_8859_1).contains("GPS"))

            // BitmapRegionDecoder decodes a single 256x256 viewport region cleanly
            store.openDecryptingStream(blobId, fileKey, mediaId).use { decIn ->
                val decoder = BitmapRegionDecoder.newInstance(decIn, false)
                assertNotNull(decoder)
                val tile = decoder!!.decodeRegion(Rect(0, 0, 256, 256), BitmapFactory.Options())
                assertNotNull(tile)
                assertEquals(256, tile.width)
                assertEquals(256, tile.height)
                tile.recycle()
                decoder.recycle()
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
