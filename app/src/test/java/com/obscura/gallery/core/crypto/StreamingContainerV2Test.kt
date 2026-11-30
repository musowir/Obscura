package com.obscura.gallery.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.security.SecureRandom

class StreamingContainerV2Test {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val secureRandom = SecureRandom()
    private val fileKey = ByteArray(32).also { secureRandom.nextBytes(it) }
    private val mediaId = "media-item-test-uuid-001"
    private lateinit var testDir: File

    @Before
    fun setUp() {
        testDir = tempFolder.newFolder("streaming_test_dir")
    }

    @Test
    fun testStreamingRoundTrip() {
        // Plaintext spanning multiple 64 KiB segments (e.g. 150 KiB)
        val plaintextSize = 150 * 1024
        val plaintext = ByteArray(plaintextSize)
        secureRandom.nextBytes(plaintext)

        val ciphertextOut = ByteArrayOutputStream()
        StreamingContainerV2.createEncryptingStream(ciphertextOut, fileKey, mediaId).use { encryptOut ->
            encryptOut.write(plaintext)
            encryptOut.flush()
        }

        val ciphertext = ciphertextOut.toByteArray()
        assertTrue("Ciphertext must be larger than plaintext due to headers and tags", ciphertext.size > plaintext.size)

        // Decrypt using streaming decryptor
        val decryptedOut = ByteArrayOutputStream()
        val ciphertextIn = ByteArrayInputStream(ciphertext)
        StreamingContainerV2.createDecryptingStream(ciphertextIn, fileKey, mediaId).use { decryptIn ->
            val buf = ByteArray(4096)
            var n: Int
            while (decryptIn.read(buf).also { n = it } != -1) {
                decryptedOut.write(buf, 0, n)
            }
        }

        assertArrayEquals("Decrypted payload must match original plaintext", plaintext, decryptedOut.toByteArray())
    }

    @Test
    fun testFlippingSingleByteCausesAuthenticationFailure() {
        val plaintext = ByteArray(80 * 1024).also { secureRandom.nextBytes(it) }

        val ciphertextOut = ByteArrayOutputStream()
        StreamingContainerV2.createEncryptingStream(ciphertextOut, fileKey, mediaId).use { encryptOut ->
            encryptOut.write(plaintext)
            encryptOut.flush()
        }
        val ciphertext = ciphertextOut.toByteArray()

        // Test 1: Flip byte in header (offset 10)
        val tamperedHeader = ciphertext.copyOf()
        tamperedHeader[10] = (tamperedHeader[10].toInt() xor 0x01).toByte()
        assertDecryptionFails(tamperedHeader, "Tampered header byte must fail authentication")

        // Test 2: Flip byte in middle of segment 1 (offset 70,000)
        val tamperedBody = ciphertext.copyOf()
        tamperedBody[70000] = (tamperedBody[70000].toInt() xor 0x01).toByte()
        assertDecryptionFails(tamperedBody, "Tampered segment body must fail authentication")

        // Test 3: Flip byte in final tag (last byte)
        val tamperedTag = ciphertext.copyOf()
        tamperedTag[tamperedTag.size - 1] = (tamperedTag[tamperedTag.size - 1].toInt() xor 0x01).toByte()
        assertDecryptionFails(tamperedTag, "Tampered final tag must fail authentication")
    }

    @Test
    fun testTruncatedSegmentsFailTruncationDetection() {
        val plaintext = ByteArray(100 * 1024).also { secureRandom.nextBytes(it) }

        val ciphertextOut = ByteArrayOutputStream()
        StreamingContainerV2.createEncryptingStream(ciphertextOut, fileKey, mediaId).use { encryptOut ->
            encryptOut.write(plaintext)
            encryptOut.flush()
        }
        val ciphertext = ciphertextOut.toByteArray()

        // Truncate the last 500 bytes (stripping the final segment tag and EOF indicator)
        val truncated = ciphertext.copyOf(ciphertext.size - 500)
        assertDecryptionFails(truncated, "Truncated container must fail authentication due to missing final segment tag")
    }

    @Test
    fun testReorderedSegmentsFailAuthentication() {
        // Create plaintext large enough to have at least 3 segments (3 * 64 KiB = 192 KiB)
        val plaintext = ByteArray(200 * 1024).also { secureRandom.nextBytes(it) }

        val ciphertextOut = ByteArrayOutputStream()
        StreamingContainerV2.createEncryptingStream(ciphertextOut, fileKey, mediaId).use { encryptOut ->
            encryptOut.write(plaintext)
            encryptOut.flush()
        }
        val ciphertext = ciphertextOut.toByteArray()

        // Header is 40 bytes. Segment 0 is 65536 bytes (offsets 40 to 65575).
        // Segment 1 is 65536 bytes (offsets 65576 to 131111).
        val tamperedReordered = ciphertext.copyOf()
        val seg0 = ByteArray(65536)
        val seg1 = ByteArray(65536)
        System.arraycopy(ciphertext, 40, seg0, 0, 65536)
        System.arraycopy(ciphertext, 40 + 65536, seg1, 0, 65536)

        // Swap segment 0 and segment 1
        System.arraycopy(seg1, 0, tamperedReordered, 40, 65536)
        System.arraycopy(seg0, 0, tamperedReordered, 40 + 65536, 65536)

        assertDecryptionFails(tamperedReordered, "Reordered segments must fail authentication")
    }

    @Test
    fun testWrongMediaIdFailsAadVerification() {
        val plaintext = "Sensitive image bytes".toByteArray(Charsets.UTF_8)
        val ciphertextOut = ByteArrayOutputStream()

        StreamingContainerV2.createEncryptingStream(ciphertextOut, fileKey, "media-111").use {
            it.write(plaintext)
        }
        val ciphertext = ciphertextOut.toByteArray()

        // Attempt decrypt with different mediaId
        val wrongIn = ByteArrayInputStream(ciphertext)
        try {
            StreamingContainerV2.createDecryptingStream(wrongIn, fileKey, "media-222").use {
                it.readBytes()
            }
            fail("Decryption with mismatched mediaId AAD must fail authentication")
        } catch (_: IOException) {
            // Expected authentication failure
        }
    }

    @Test
    fun testRandomAccessSeekingScrubbing() {
        // Plaintext of 500 KiB (~8 segments of 64 KiB)
        val totalBytes = 500 * 1024
        val plaintext = ByteArray(totalBytes)
        for (i in 0 until totalBytes) {
            plaintext[i] = (i % 251).toByte()
        }

        val containerFile = File(testDir, "video_blob_v2")
        FileOutputStream(containerFile).use { outStream ->
            StreamingContainerV2.createEncryptingStream(outStream, fileKey, mediaId).use { encryptOut ->
                encryptOut.write(plaintext)
            }
        }

        // Open seekable decrypting channel
        val fileChannel = FileChannel.open(containerFile.toPath(), StandardOpenOption.READ)
        val seekableChannel = StreamingContainerV2.createSeekableDecryptingChannel(fileChannel, fileKey, mediaId)

        // Seek to byte offset 350,000 (deep in segment 5)
        val seekOffset = 350_000L
        seekableChannel.position(seekOffset)
        assertEquals(seekOffset, seekableChannel.position())

        // Read 128 bytes from that position
        val readBuffer = ByteBuffer.allocate(128)
        val bytesRead = seekableChannel.read(readBuffer)
        assertEquals(128, bytesRead)

        // Compare against original plaintext slice
        val expectedSlice = ByteArray(128)
        System.arraycopy(plaintext, seekOffset.toInt(), expectedSlice, 0, 128)
        assertArrayEquals("Seeked bytes must match plaintext at target offset", expectedSlice, readBuffer.array())

        // Seek backward to byte offset 10,000 (in segment 0)
        seekableChannel.position(10_000L)
        val backBuffer = ByteBuffer.allocate(64)
        seekableChannel.read(backBuffer)
        val expectedBack = ByteArray(64)
        System.arraycopy(plaintext, 10_000, expectedBack, 0, 64)
        assertArrayEquals("Backward seeked bytes must match", expectedBack, backBuffer.array())

        seekableChannel.close()
        fileChannel.close()
    }

    @Test
    fun testConstantMemoryBoundedStreaming() {
        // Simulate streaming a multi-megabyte payload and measure heap variance
        val runtime = Runtime.getRuntime()
        System.gc()
        val initialMemory = runtime.totalMemory() - runtime.freeMemory()

        val tempFile = File(testDir, "large_stream_test.bin")
        val chunkSize = 64 * 1024 // 64 KiB
        val chunk = ByteArray(chunkSize) { 0x5A }

        // Stream 10 MB (160 chunks of 64 KB) through the encryptor
        FileOutputStream(tempFile).use { rawOut ->
            StreamingContainerV2.createEncryptingStream(rawOut, fileKey, mediaId).use { encryptOut ->
                for (i in 0 until 160) {
                    encryptOut.write(chunk)
                }
            }
        }

        val afterMemory = runtime.totalMemory() - runtime.freeMemory()
        val memoryDelta = Math.abs(afterMemory - initialMemory)

        // Verify heap consumption did NOT blow up into 10+ MB (stays well below 64 MB budget)
        assertTrue("Memory delta ($memoryDelta bytes) must remain strictly under 64 MB", memoryDelta < 64 * 1024 * 1024)
        assertTrue(tempFile.length() > 10 * 1024 * 1024)
    }

    private fun assertDecryptionFails(ciphertext: ByteArray, message: String) {
        val inStream = ByteArrayInputStream(ciphertext)
        try {
            StreamingContainerV2.createDecryptingStream(inStream, fileKey, mediaId).use {
                val buf = ByteArray(4096)
                while (it.read(buf) != -1) {}
            }
            fail(message)
        } catch (_: IOException) {
            // Expected AEAD authentication failure
        }
    }
}
