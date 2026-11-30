package com.obscura.gallery.crypto

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import javax.crypto.SecretKey

/**
 * Encrypted container format for Obscura vault items.
 *
 * Stored on disk as high-entropy binary blobs without file extensions or standard media headers.
 * All image headers, EXIF data, and previews are encrypted inside the payload.
 */
object VaultContainerFormat {

    private val MAGIC_BYTES = byteArrayOf(0x4F.toByte(), 0x42.toByte(), 0x53.toByte(), 0x43.toByte()) // "OBSC"
    private const val CONTAINER_VERSION: Byte = 0x01

    data class PackedPayload(
        val thumbnailBytes: ByteArray,
        val metadataJson: String,
        val fullImageBytes: ByteArray
    )

    data class ContainerFile(
        val fileIv: ByteArray,
        val wrappedDek: ByteArray,
        val encryptedPayload: ByteArray
    )

    /**
     * Serializes thumbnail, metadata, and full image into a single contiguous byte stream
     * ready for AEAD encryption.
     */
    fun packPayload(thumbnail: ByteArray, metadataJson: String, fullImage: ByteArray): ByteArray {
        val metaBytes = metadataJson.toByteArray(Charsets.UTF_8)
        val baos = ByteArrayOutputStream(thumbnail.size + metaBytes.size + fullImage.size + 16)
        val dos = DataOutputStream(baos)

        dos.writeInt(thumbnail.size)
        dos.write(thumbnail)

        dos.writeInt(metaBytes.size)
        dos.write(metaBytes)

        dos.writeInt(fullImage.size)
        dos.write(fullImage)

        dos.flush()
        return baos.toByteArray()
    }

    /**
     * Deserializes a decrypted byte stream back into thumbnail, metadata, and full image.
     */
    fun unpackPayload(payloadBytes: ByteArray): PackedPayload {
        val bais = ByteArrayInputStream(payloadBytes)
        val dis = DataInputStream(bais)

        val thumbLen = dis.readInt()
        val thumbBytes = ByteArray(thumbLen)
        dis.readFully(thumbBytes)

        val metaLen = dis.readInt()
        val metaBytes = ByteArray(metaLen)
        dis.readFully(metaBytes)
        val metadataJson = String(metaBytes, Charsets.UTF_8)

        val imageLen = dis.readInt()
        val imageBytes = ByteArray(imageLen)
        dis.readFully(imageBytes)

        return PackedPayload(
            thumbnailBytes = thumbBytes,
            metadataJson = metadataJson,
            fullImageBytes = imageBytes
        )
    }

    /**
     * Serializes the entire encrypted container into a disk-ready binary blob.
     */
    fun writeContainerToBlob(container: ContainerFile): ByteArray {
        val baos = ByteArrayOutputStream()
        val dos = DataOutputStream(baos)

        dos.write(MAGIC_BYTES)
        dos.writeByte(CONTAINER_VERSION.toInt())

        // File IV (12 bytes)
        dos.writeByte(container.fileIv.size)
        dos.write(container.fileIv)

        // Wrapped DEK
        dos.writeShort(container.wrappedDek.size)
        dos.write(container.wrappedDek)

        // Encrypted Payload
        dos.writeInt(container.encryptedPayload.size)
        dos.write(container.encryptedPayload)

        dos.flush()
        return baos.toByteArray()
    }

    /**
     * Reads and parses an encrypted binary blob from disk.
     */
    fun readContainerFromBlob(blobBytes: ByteArray): ContainerFile {
        val bais = ByteArrayInputStream(blobBytes)
        val dis = DataInputStream(bais)

        val magic = ByteArray(4)
        dis.readFully(magic)
        if (!magic.contentEquals(MAGIC_BYTES)) {
            throw IllegalArgumentException("Invalid or corrupted Obscura vault container header.")
        }

        val version = dis.readByte()
        if (version != CONTAINER_VERSION) {
            throw IllegalArgumentException("Unsupported vault container version: $version")
        }

        val ivLen = dis.readByte().toInt() and 0xFF
        val iv = ByteArray(ivLen)
        dis.readFully(iv)

        val wrappedDekLen = dis.readShort().toInt() and 0xFFFF
        val wrappedDek = ByteArray(wrappedDekLen)
        dis.readFully(wrappedDek)

        val payloadLen = dis.readInt()
        val encryptedPayload = ByteArray(payloadLen)
        dis.readFully(encryptedPayload)

        return ContainerFile(
            fileIv = iv,
            wrappedDek = wrappedDek,
            encryptedPayload = encryptedPayload
        )
    }

    /**
     * Encrypts and builds a complete container blob from raw components using the Master Key.
     */
    fun buildEncryptedBlob(
        masterKey: SecretKey,
        thumbnailBytes: ByteArray,
        metadataJson: String,
        fullImageBytes: ByteArray
    ): ByteArray {
        // 1. Generate unique DEK and file IV
        val dek = CryptoEngine.generateDataKey()
        val fileIv = CryptoEngine.generateNonce()
        val dekIv = CryptoEngine.generateNonce()

        // 2. Pack and encrypt payload
        val plaintextPayload = packPayload(thumbnailBytes, metadataJson, fullImageBytes)
        val encryptedPayload = CryptoEngine.encrypt(plaintextPayload, dek, fileIv)
        SecureMemory.wipe(plaintextPayload)

        // 3. Wrap DEK with Master Key
        val wrappedDekPayload = ByteArray(dekIv.size + CryptoEngine.wrapKey(dek, masterKey, dekIv).size)
        val wrappedBytes = CryptoEngine.wrapKey(dek, masterKey, dekIv)
        val dekBuffer = ByteBuffer.wrap(wrappedDekPayload)
        dekBuffer.put(dekIv)
        dekBuffer.put(wrappedBytes)

        val container = ContainerFile(
            fileIv = fileIv,
            wrappedDek = wrappedDekPayload,
            encryptedPayload = encryptedPayload
        )

        return writeContainerToBlob(container)
    }

    /**
     * Decrypts a container blob and returns the unpacked thumbnail, metadata, and full image.
     */
    fun openEncryptedBlob(masterKey: SecretKey, blobBytes: ByteArray): PackedPayload {
        val container = readContainerFromBlob(blobBytes)

        // Extract dekIv and wrapped DEK
        val dekIv = ByteArray(CryptoEngine.GCM_IV_LENGTH_BYTES)
        System.arraycopy(container.wrappedDek, 0, dekIv, 0, dekIv.size)
        val wrappedDekOnly = ByteArray(container.wrappedDek.size - dekIv.size)
        System.arraycopy(container.wrappedDek, dekIv.size, wrappedDekOnly, 0, wrappedDekOnly.size)

        // Unwrap DEK
        val dek = CryptoEngine.unwrapKey(wrappedDekOnly, masterKey, dekIv)

        // Decrypt payload
        val decryptedPayload = CryptoEngine.decrypt(container.encryptedPayload, dek, container.fileIv)
        return try {
            unpackPayload(decryptedPayload)
        } finally {
            SecureMemory.wipe(decryptedPayload)
        }
    }
}
