package com.obscura.gallery.util

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.io.SequenceInputStream
import java.util.zip.CRC32

/**
 * Strips EXIF, XMP, GPS, IPTC, and text metadata chunks from JPEG and PNG images
 * before user-initiated export in O(1) streaming RAM per Workstream A (A6).
 */
object ExifStripper {

    private const val STREAM_BUFFER_SIZE = 32768

    /**
     * Convenience wrapper for small in-memory payloads/tests. Production export paths
     * should stream directly via [stripMetadataStream] to avoid full-image RAM allocations.
     */
    fun stripMetadata(bytes: ByteArray, mimeType: String = ""): ByteArray {
        if (bytes.size < 8) return bytes
        val out = ByteArrayOutputStream(bytes.size)
        stripMetadataStream(ByteArrayInputStream(bytes), out, mimeType)
        return out.toByteArray()
    }

    /**
     * Streams image bytes from [input] to [output], removing JPEG/PNG metadata segments
     * cleanly using bounded O(1) buffers instead of loading the entire image into memory.
     */
    fun stripMetadataStream(input: InputStream, output: OutputStream, mimeType: String = "") {
        val header = ByteArray(8)
        val headerLen = readAtMost(input, header)
        if (headerLen <= 0) return

        val replay = SequenceInputStream(ByteArrayInputStream(header, 0, headerLen), input)
        when {
            headerLen >= 2 && isJpegHeader(header) -> stripJpegStream(replay, output)
            headerLen >= 8 && isPngHeader(header) -> stripPngStream(replay, output)
            mimeType.equals("image/jpeg", ignoreCase = true) || mimeType.equals("image/jpg", ignoreCase = true) -> {
                if (headerLen >= 2 && isJpegHeader(header)) stripJpegStream(replay, output) else copyStream(replay, output)
            }
            else -> copyStream(replay, output)
        }
    }

    private fun isJpegHeader(bytes: ByteArray): Boolean {
        return (bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xFF) == 0xD8
    }

    private fun isPngHeader(bytes: ByteArray): Boolean {
        return (bytes[0].toInt() and 0xFF) == 0x89 &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte() &&
            bytes[4] == 0x0D.toByte() &&
            bytes[5] == 0x0A.toByte() &&
            bytes[6] == 0x1A.toByte() &&
            bytes[7] == 0x0A.toByte()
    }

    private fun stripJpegStream(input: InputStream, out: OutputStream) {
        val soi = ByteArray(2)
        if (readAtMost(input, soi) < 2) {
            out.write(soi)
            return
        }
        out.write(soi)

        val buf = ByteArray(STREAM_BUFFER_SIZE)
        while (true) {
            val b = input.read()
            if (b == -1) break
            if (b != 0xFF) {
                out.write(b)
                copyStream(input, out, buf)
                break
            }

            var marker = input.read()
            while (marker == 0xFF) {
                marker = input.read()
            }
            if (marker == -1) break

            if (marker == 0x00 || marker == 0xD8 || (marker in 0xD0..0xD7)) {
                out.write(0xFF)
                out.write(marker)
                continue
            }

            if (marker == 0xD9) {
                out.write(0xFF)
                out.write(0xD9)
                break
            }

            if (marker == 0xDA) {
                out.write(0xFF)
                out.write(0xDA)
                copyStream(input, out, buf)
                break
            }

            val lenHi = input.read()
            val lenLo = input.read()
            if (lenHi == -1 || lenLo == -1) break
            val segmentLength = (lenHi shl 8) or lenLo
            if (segmentLength < 2) {
                out.write(0xFF)
                out.write(marker)
                out.write(lenHi)
                out.write(lenLo)
                copyStream(input, out, buf)
                break
            }

            val payloadLen = segmentLength - 2
            val shouldStrip = marker == 0xE1 || marker == 0xEC || marker == 0xED || marker == 0xFE
            if (shouldStrip) {
                if (!skipExact(input, payloadLen.toLong(), buf)) break
            } else {
                out.write(0xFF)
                out.write(marker)
                out.write(lenHi)
                out.write(lenLo)
                if (!copyExact(input, out, payloadLen.toLong(), buf)) break
            }
        }
    }

    private fun stripPngStream(input: InputStream, out: OutputStream) {
        val sig = ByteArray(8)
        if (readAtMost(input, sig) < 8) {
            out.write(sig)
            return
        }
        out.write(sig)

        val dataIn = DataInputStream(input)
        val dataOut = DataOutputStream(out)
        val metadataChunks = setOf("eXIf", "tEXt", "zTXt", "iTXt", "tIME")
        val buf = ByteArray(STREAM_BUFFER_SIZE)

        try {
            while (true) {
                val length: Int = try {
                    dataIn.readInt()
                } catch (_: EOFException) {
                    break
                }
                if (length < 0 || length > 64 * 1024 * 1024) break

                val typeBytes = ByteArray(4)
                dataIn.readFully(typeBytes)
                val chunkType = String(typeBytes, Charsets.US_ASCII)

                if (chunkType in metadataChunks) {
                    if (!skipExact(dataIn, length.toLong() + 4L, buf)) break
                } else {
                    dataOut.writeInt(length)
                    dataOut.write(typeBytes)
                    val crc = CRC32().apply { update(typeBytes) }
                    var remaining = length.toLong()
                    while (remaining > 0L) {
                        val toRead = minOf(remaining, buf.size.toLong()).toInt()
                        dataIn.readFully(buf, 0, toRead)
                        dataOut.write(buf, 0, toRead)
                        crc.update(buf, 0, toRead)
                        remaining -= toRead
                    }
                    val storedCrc = dataIn.readInt()
                    val calcCrc = crc.value.toInt()
                    dataOut.writeInt(if (storedCrc == calcCrc) storedCrc else calcCrc)
                }

                if (chunkType == "IEND") break
            }
        } catch (_: EOFException) {
            // Cleanly finished stream
        }
    }

    private fun readAtMost(input: InputStream, dest: ByteArray): Int {
        var total = 0
        while (total < dest.size) {
            val n = input.read(dest, total, dest.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun copyStream(input: InputStream, output: OutputStream, buf: ByteArray = ByteArray(STREAM_BUFFER_SIZE)) {
        var n: Int
        while (input.read(buf).also { n = it } != -1) {
            output.write(buf, 0, n)
        }
    }

    private fun copyExact(input: InputStream, output: OutputStream, count: Long, buf: ByteArray): Boolean {
        var remaining = count
        while (remaining > 0L) {
            val toRead = minOf(remaining, buf.size.toLong()).toInt()
            val n = input.read(buf, 0, toRead)
            if (n <= 0) return false
            output.write(buf, 0, n)
            remaining -= n
        }
        return true
    }

    private fun skipExact(input: InputStream, count: Long, buf: ByteArray): Boolean {
        var remaining = count
        while (remaining > 0L) {
            val toRead = minOf(remaining, buf.size.toLong()).toInt()
            val n = input.read(buf, 0, toRead)
            if (n <= 0) return false
            remaining -= n
        }
        return true
    }
}
