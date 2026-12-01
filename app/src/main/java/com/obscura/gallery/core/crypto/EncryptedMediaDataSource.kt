package com.obscura.gallery.core.crypto

import android.media.MediaDataSource
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.SeekableByteChannel
import java.nio.file.StandardOpenOption
import java.util.Arrays

/**
 * Random-access [MediaDataSource] backed by Tink [StreamingContainerV2] SeekableByteChannel.
 *
 * Streams and decrypts ONLY the requested 64 KiB video segments directly in memory on demand,
 * supporting scrubbing without ever writing plaintext video bytes to disk or temp cache.
 */
class EncryptedMediaDataSource(
    blobFile: File,
    fileKey: ByteArray,
    mediaId: String,
    private val exactSizeBytes: Long
) : MediaDataSource() {

    private val localKey = fileKey.clone()
    private val rawChannel: FileChannel = FileChannel.open(blobFile.toPath(), StandardOpenOption.READ)
    private val decryptingChannel: SeekableByteChannel =
        StreamingContainerV2.createSeekableDecryptingChannel(rawChannel, localKey, mediaId)

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position < 0 || size == 0) return 0
        if (exactSizeBytes > 0L && position >= exactSizeBytes) return -1

        val cappedSize = if (exactSizeBytes > 0L) {
            minOf(size.toLong(), exactSizeBytes - position).toInt()
        } else {
            size
        }
        if (cappedSize <= 0) return -1

        decryptingChannel.position(position)
        val byteBuffer = ByteBuffer.wrap(buffer, offset, cappedSize)
        var totalRead = 0
        while (totalRead < cappedSize) {
            val read = decryptingChannel.read(byteBuffer)
            if (read == -1) {
                return if (totalRead == 0) -1 else totalRead
            }
            if (read == 0) break
            totalRead += read
        }
        return totalRead
    }

    override fun getSize(): Long {
        return exactSizeBytes
    }

    @Synchronized
    override fun close() {
        try {
            decryptingChannel.close()
        } catch (_: Exception) {}
        try {
            rawChannel.close()
        } catch (_: Exception) {}
        Arrays.fill(localKey, 0.toByte())
    }
}
