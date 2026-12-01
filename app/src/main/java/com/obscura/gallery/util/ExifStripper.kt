package com.obscura.gallery.util

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32

/**
 * Strips EXIF, XMP, GPS, IPTC, and text metadata chunks from JPEG and PNG images
 * before user-initiated export, per Agent Brief §2 ("Export strips EXIF by default").
 */
object ExifStripper {

    /**
     * Strips metadata segments from raw image bytes depending on format signature.
     * For unrecognized formats, returns the original bytes untouched.
     */
    fun stripMetadata(bytes: ByteArray, mimeType: String = ""): ByteArray {
        if (bytes.size < 8) return bytes

        return when {
            isJpeg(bytes) || mimeType.equals("image/jpeg", ignoreCase = true) || mimeType.equals("image/jpg", ignoreCase = true) -> {
                if (isJpeg(bytes)) stripJpegSegments(bytes) else bytes
            }
            isPng(bytes) || mimeType.equals("image/png", ignoreCase = true) -> {
                if (isPng(bytes)) stripPngChunks(bytes) else bytes
            }
            else -> bytes
        }
    }

    private fun isJpeg(bytes: ByteArray): Boolean {
        return bytes.size >= 2 && (bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xFF) == 0xD8
    }

    private fun isPng(bytes: ByteArray): Boolean {
        return bytes.size >= 8 &&
            (bytes[0].toInt() and 0xFF) == 0x89 &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte() &&
            bytes[4] == 0x0D.toByte() &&
            bytes[5] == 0x0A.toByte() &&
            bytes[6] == 0x1A.toByte() &&
            bytes[7] == 0x0A.toByte()
    }

    /**
     * Losslessly removes APP1 (0xE1: EXIF/XMP), APP13 (0xED: IPTC/Photoshop),
     * APP12 (0xEC: Ducky), and COM (0xFE: Comments) segments from JPEG bytes.
     */
    private fun stripJpegSegments(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(bytes.size)
        out.write(0xFF)
        out.write(0xD8) // SOI

        var pos = 2
        while (pos < bytes.size) {
            // Find next 0xFF marker prefix
            if ((bytes[pos].toInt() and 0xFF) != 0xFF) {
                // Unexpected byte outside marker; write rest verbatim and stop parsing
                out.write(bytes, pos, bytes.size - pos)
                break
            }

            // Skip fill 0xFF bytes
            while (pos < bytes.size && (bytes[pos].toInt() and 0xFF) == 0xFF) {
                pos++
            }
            if (pos >= bytes.size) break

            val marker = bytes[pos].toInt() and 0xFF
            pos++

            // Markers without length payload
            if (marker == 0x00 || marker == 0xD8 || (marker in 0xD0..0xD7)) {
                out.write(0xFF)
                out.write(marker)
                continue
            }

            // EOI
            if (marker == 0xD9) {
                out.write(0xFF)
                out.write(0xD9)
                break
            }

            // SOS (Start of Scan): compressed entropy stream follows until EOI
            if (marker == 0xDA) {
                out.write(0xFF)
                out.write(0xDA)
                out.write(bytes, pos, bytes.size - pos)
                break
            }

            if (pos + 2 > bytes.size) break
            val segmentLength = ((bytes[pos].toInt() and 0xFF) shl 8) or (bytes[pos + 1].toInt() and 0xFF)
            if (segmentLength < 2 || pos + segmentLength > bytes.size) {
                out.write(0xFF)
                out.write(marker)
                out.write(bytes, pos, bytes.size - pos)
                break
            }

            // Strip APP1 (EXIF/XMP), APP2/EXIF-extensions? Keep ICC profile if APP2, strip APP1/APP12/APP13/COM
            val shouldStrip = marker == 0xE1 || marker == 0xEC || marker == 0xED || marker == 0xFE
            if (!shouldStrip) {
                out.write(0xFF)
                out.write(marker)
                out.write(bytes, pos, segmentLength)
            }
            pos += segmentLength
        }

        return out.toByteArray()
    }

    /**
     * Losslessly removes ancillary PNG metadata chunks (eXIf, tEXt, zTXt, iTXt, tIME)
     * while preserving critical image chunks (IHDR, PLTE, IDAT, IEND, tRNS, gAMA, etc.).
     */
    private fun stripPngChunks(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(bytes.size)
        // Write 8-byte PNG signature
        out.write(bytes, 0, 8)

        val dataIn = DataInputStream(ByteArrayInputStream(bytes, 8, bytes.size - 8))
        val dataOut = DataOutputStream(out)
        val metadataChunks = setOf("eXIf", "tEXt", "zTXt", "iTXt", "tIME")

        try {
            while (dataIn.available() >= 12) {
                val length = dataIn.readInt()
                if (length < 0 || length > bytes.size) break
                val typeBytes = ByteArray(4)
                dataIn.readFully(typeBytes)
                val chunkType = String(typeBytes, Charsets.US_ASCII)
                val chunkData = ByteArray(length)
                dataIn.readFully(chunkData)
                val crc = dataIn.readInt()

                if (chunkType !in metadataChunks) {
                    dataOut.writeInt(length)
                    dataOut.write(typeBytes)
                    dataOut.write(chunkData)
                    // Preserve verified CRC
                    val crcCheck = CRC32().apply {
                        update(typeBytes)
                        update(chunkData)
                    }.value.toInt()
                    dataOut.writeInt(if (crc == crcCheck) crc else crcCheck)
                }

                if (chunkType == "IEND") break
            }
        } catch (_: Exception) {
            return bytes
        }

        dataOut.flush()
        return out.toByteArray()
    }
}
