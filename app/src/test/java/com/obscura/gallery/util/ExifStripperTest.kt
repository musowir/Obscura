package com.obscura.gallery.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.CRC32

class ExifStripperTest {

    @Test
    fun jpegStripsExifApp1AndCommentsPreservingScanData() {
        val baos = ByteArrayOutputStream()
        // SOI
        baos.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        // APP1 EXIF marker (GPS secret tag)
        val exifPayload = "Exif\u0000\u0000GPS_LAT_37.7749_LON_122.4194".toByteArray()
        val app1Len = exifPayload.size + 2
        baos.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (app1Len shr 8).toByte(), (app1Len and 0xFF).toByte()))
        baos.write(exifPayload)

        // COM comment marker
        val commentPayload = "PrivateDeviceSerial123".toByteArray()
        val comLen = commentPayload.size + 2
        baos.write(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), (comLen shr 8).toByte(), (comLen and 0xFF).toByte()))
        baos.write(commentPayload)

        // SOF0 dummy frame marker (preserved)
        val sofPayload = byteArrayOf(8, 0, 10, 0, 10, 3)
        val sofLen = sofPayload.size + 2
        baos.write(byteArrayOf(0xFF.toByte(), 0xC0.toByte(), (sofLen shr 8).toByte(), (sofLen and 0xFF).toByte()))
        baos.write(sofPayload)

        // SOS + image entropy + EOI
        val scanData = byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x04, 0x11, 0x22, 0xAA.toByte(), 0xBB.toByte(), 0xFF.toByte(), 0xD9.toByte())
        baos.write(scanData)

        val stripped = ExifStripper.stripMetadata(baos.toByteArray(), "image/jpeg")
        val asString = String(stripped, Charsets.ISO_8859_1)

        assertFalse("GPS EXIF payload must be stripped", asString.contains("GPS_LAT_37.7749"))
        assertFalse("Comment payload must be stripped", asString.contains("PrivateDeviceSerial123"))
        assertTrue("SOI preserved", stripped[0] == 0xFF.toByte() && stripped[1] == 0xD8.toByte())
        assertTrue("EOI preserved", stripped[stripped.size - 2] == 0xFF.toByte() && stripped[stripped.size - 1] == 0xD9.toByte())
    }

    @Test
    fun pngStripsTextAndExifChunksPreservingCriticalChunks() {
        val baos = ByteArrayOutputStream()
        val dataOut = DataOutputStream(baos)
        // PNG magic
        dataOut.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))

        writePngChunk(dataOut, "IHDR", ByteArray(13) { 1 })
        writePngChunk(dataOut, "eXIf", "SecretCameraLocation".toByteArray())
        writePngChunk(dataOut, "tEXt", "Author\u0000SecretName".toByteArray())
        writePngChunk(dataOut, "IDAT", byteArrayOf(10, 20, 30, 40))
        writePngChunk(dataOut, "IEND", ByteArray(0))
        dataOut.flush()

        val stripped = ExifStripper.stripMetadata(baos.toByteArray(), "image/png")
        val textRepr = String(stripped, Charsets.ISO_8859_1)

        assertFalse("eXIf chunk must be stripped", textRepr.contains("SecretCameraLocation"))
        assertFalse("tEXt chunk must be stripped", textRepr.contains("SecretName"))
        assertTrue("IHDR preserved", textRepr.contains("IHDR"))
        assertTrue("IDAT preserved", textRepr.contains("IDAT"))
        assertTrue("IEND preserved", textRepr.contains("IEND"))
    }

    private fun writePngChunk(out: DataOutputStream, type: String, data: ByteArray) {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        out.writeInt(data.size)
        out.write(typeBytes)
        out.write(data)
        val crc = CRC32().apply {
            update(typeBytes)
            update(data)
        }.value.toInt()
        out.writeInt(crc)
    }

    @Test
    fun streamStrippingMatchesBytesWithoutFullBufferRetention() {
        val baos = ByteArrayOutputStream()
        baos.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        val exifPayload = "Exif\u0000\u0000MODEL_SECRET_XYZ".toByteArray()
        val app1Len = exifPayload.size + 2
        baos.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (app1Len shr 8).toByte(), (app1Len and 0xFF).toByte()))
        baos.write(exifPayload)
        val scanData = byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x04, 0x55, 0x66, 0xFF.toByte(), 0xD9.toByte())
        baos.write(scanData)

        val streamOut = ByteArrayOutputStream()
        ExifStripper.stripMetadataStream(ByteArrayInputStream(baos.toByteArray()), streamOut, "image/jpeg")
        val streamed = streamOut.toByteArray()
        assertFalse(String(streamed, Charsets.ISO_8859_1).contains("MODEL_SECRET_XYZ"))
        assertTrue(streamed.copyOfRange(2, streamed.size).contentEquals(scanData))
    }
}
