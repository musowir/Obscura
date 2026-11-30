package com.obscura.gallery.core.crypto

import com.google.crypto.tink.subtle.AesGcmHkdfStreaming
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.FileChannel
import java.nio.channels.SeekableByteChannel
import java.nio.file.StandardOpenOption

/**
 * Streaming container format v2 implementing authenticated segmented encryption
 * per Agent Brief §5 (P1-4) and docs/FORMAT_V2.md.
 *
 * Utilizes Tink's AesGcmHkdfStreaming to provide:
 * 1. Constant O(1) memory bound (<64 MB heap regardless of file size, e.g. 4 GB+ video).
 * 2. Random access seeking via SeekableByteChannel for instant video scrubbing.
 * 3. Per-segment AES-256-GCM authentication tags with truncation and reordering detection.
 * 4. Cryptographic binding to the file's mediaId via Associated Authenticated Data (AAD).
 * 5. Coarse bucket padding to obscure exact file sizes.
 * 6. High-entropy payload with zero known magic bytes or file extensions.
 */
object StreamingContainerV2 {

    const val SEGMENT_SIZE_BYTES = 65536 // 64 KiB
    const val KEY_SIZE_BYTES = 32        // 256 bits
    private const val HKDF_HASH = "HmacSHA256"

    /**
     * Initializes the underlying Tink streaming AEAD engine for a given per-file key.
     */
    fun createStreamingAead(fileKey: ByteArray): AesGcmHkdfStreaming {
        require(fileKey.size == KEY_SIZE_BYTES) { "File key must be 32 bytes (256-bit)" }
        return AesGcmHkdfStreaming(
            fileKey,
            HKDF_HASH,
            KEY_SIZE_BYTES,
            SEGMENT_SIZE_BYTES,
            0 // Header offset
        )
    }

    /**
     * Wraps an OutputStream with authenticated, segmented AES-256-GCM streaming encryption.
     * All written bytes are automatically segmented and encrypted with constant memory.
     */
    fun createEncryptingStream(
        destination: OutputStream,
        fileKey: ByteArray,
        mediaId: String
    ): OutputStream {
        val streamingAead = createStreamingAead(fileKey)
        val aad = mediaId.toByteArray(Charsets.UTF_8)
        return streamingAead.newEncryptingStream(destination, aad)
    }

    /**
     * Wraps an InputStream with authenticated, segmented AES-256-GCM streaming decryption.
     * Throws an IOException / GeneralSecurityException if any segment or the final flag is tampered with.
     */
    fun createDecryptingStream(
        source: InputStream,
        fileKey: ByteArray,
        mediaId: String
    ): InputStream {
        val streamingAead = createStreamingAead(fileKey)
        val aad = mediaId.toByteArray(Charsets.UTF_8)
        return streamingAead.newDecryptingStream(source, aad)
    }

    /**
     * Creates a SeekableByteChannel for random-access decryption.
     * Seeking to any position in a multi-gigabyte video decrypts ONLY the required 64 KiB segment.
     */
    fun createSeekableDecryptingChannel(
        ciphertextChannel: SeekableByteChannel,
        fileKey: ByteArray,
        mediaId: String
    ): SeekableByteChannel {
        val streamingAead = createStreamingAead(fileKey)
        val aad = mediaId.toByteArray(Charsets.UTF_8)
        return streamingAead.newSeekableDecryptingChannel(ciphertextChannel, aad)
    }

    /**
     * Encrypts a source file to a destination file using streaming buffers and constant memory.
     * Optionally pads the plaintext stream to a coarse bucket size (e.g. 64 KiB) to obscure exact sizes.
     */
    fun encryptFile(
        sourceFile: File,
        destinationFile: File,
        fileKey: ByteArray,
        mediaId: String,
        bucketPaddingBytes: Int = SEGMENT_SIZE_BYTES
    ) {
        val tempFile = File(destinationFile.parentFile, "${destinationFile.name}.tmp")

        FileInputStream(sourceFile).use { inStream ->
            FileOutputStream(tempFile).use { rawOut ->
                createEncryptingStream(rawOut, fileKey, mediaId).use { encryptingOut ->
                    val buffer = ByteArray(32768) // 32 KB chunk
                    var bytesRead: Int
                    var totalRead = 0L

                    while (inStream.read(buffer).also { bytesRead = it } != -1) {
                        encryptingOut.write(buffer, 0, bytesRead)
                        totalRead += bytesRead
                    }

                    // Pad to coarse bucket boundary if requested
                    if (bucketPaddingBytes > 0) {
                        val remainder = (totalRead % bucketPaddingBytes).toInt()
                        if (remainder > 0) {
                            val padSize = bucketPaddingBytes - remainder
                            val padBuffer = ByteArray(padSize) // zero-padded tail
                            encryptingOut.write(padBuffer)
                        }
                    }

                    encryptingOut.flush()
                }
            }
        }

        if (!tempFile.renameTo(destinationFile)) {
            tempFile.copyTo(destinationFile, overwrite = true)
            tempFile.delete()
        }
    }

    /**
     * Decrypts an encrypted container file to a destination file using streaming buffers.
     */
    fun decryptFile(
        sourceFile: File,
        destinationFile: File,
        fileKey: ByteArray,
        mediaId: String
    ) {
        val tempFile = File(destinationFile.parentFile, "${destinationFile.name}.tmp")

        FileInputStream(sourceFile).use { rawIn ->
            createDecryptingStream(rawIn, fileKey, mediaId).use { decryptingIn ->
                FileOutputStream(tempFile).use { rawOut ->
                    val buffer = ByteArray(32768)
                    var bytesRead: Int
                    while (decryptingIn.read(buffer).also { bytesRead = it } != -1) {
                        rawOut.write(buffer, 0, bytesRead)
                    }
                    rawOut.flush()
                }
            }
        }

        if (!tempFile.renameTo(destinationFile)) {
            tempFile.copyTo(destinationFile, overwrite = true)
            tempFile.delete()
        }
    }
}
