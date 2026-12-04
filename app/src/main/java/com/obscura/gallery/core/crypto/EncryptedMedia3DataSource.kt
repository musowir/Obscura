package com.obscura.gallery.core.crypto

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import java.io.IOException

/**
 * Media3 [androidx.media3.datasource.DataSource] adapter backed by [EncryptedMediaDataSource],
 * enabling ExoPlayer hardware-accelerated seekable playback directly over Tink StreamingContainerV2
 * without temporary plaintext files or network access.
 */
@OptIn(UnstableApi::class)
class EncryptedMedia3DataSource(
    private val mediaDataSource: EncryptedMediaDataSource
) : BaseDataSource(/* isNetwork = */ false) {

    private var uri: Uri? = null
    private var readPosition: Long = 0L
    private var bytesRemaining: Long = 0L
    private var opened: Boolean = false

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        val remaining = openRange(dataSpec.position, dataSpec.length)
        transferStarted(dataSpec)
        return remaining
    }

    @Throws(IOException::class)
    internal fun openRange(position: Long, length: Long): Long {
        val totalSize = mediaDataSource.size
        if (totalSize < 0L) {
            throw IOException("Unknown encrypted media size")
        }
        readPosition = position.coerceAtLeast(0L)
        if (readPosition > totalSize) {
            throw IOException("Requested offset $readPosition exceeds size $totalSize")
        }

        val available = totalSize - readPosition
        bytesRemaining = if (length != C.LENGTH_UNSET.toLong()) {
            minOf(length, available)
        } else {
            available
        }

        opened = true
        return bytesRemaining
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT

        val toRead = minOf(length.toLong(), bytesRemaining).toInt()
        val readCount = mediaDataSource.readAt(readPosition, buffer, offset, toRead)
        if (readCount <= 0) {
            return C.RESULT_END_OF_INPUT
        }

        readPosition += readCount
        bytesRemaining -= readCount
        bytesTransferred(readCount)
        return readCount
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }
}
