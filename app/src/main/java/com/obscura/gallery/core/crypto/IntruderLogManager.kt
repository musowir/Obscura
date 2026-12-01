package com.obscura.gallery.core.crypto

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Arrays
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographically sealed break-in / intruder detection logger per Agent Brief §2 & §9 (Phase 4).
 *
 * Security model:
 * - An RSA-2048 public/private keypair is generated when the primary vault initializes.
 * - The private key is encrypted under the Primary VMK's domain-separated `intruderLogKey`.
 * - While the vault is LOCKED, failed unlock events (optional silent front-camera selfie + timestamp)
 *   are encrypted with an ephemeral AES-256-GCM key wrapped by the RSA public key.
 * - Neither an attacker with a copied data directory nor a decoy session can decrypt intruder photos;
 *   only an unlocked Primary Vault session holding `intruderLogKey` can open them.
 */
object IntruderLogManager {

    private const val RSA_TRANSFORMATION = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding"
    private const val AES_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val GCM_IV_BYTES = 12
    private const val KEY_BYTES = 32
    private const val MAGIC = 0x4F42494C // "OBIL"

    private const val PUB_FILE = "seal.pub"
    private const val PRIV_ENC_FILE = "seal.priv.enc"

    private val secureRandom = SecureRandom()

    data class IntruderEvent(
        val id: String,
        val timestamp: Long,
        val attemptCount: Int,
        val photoBytes: ByteArray?
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false
            other as IntruderEvent
            if (id != other.id) return false
            if (timestamp != other.timestamp) return false
            if (attemptCount != other.attemptCount) return false
            if (photoBytes != null) {
                if (other.photoBytes == null) return false
                if (!photoBytes.contentEquals(other.photoBytes)) return false
            } else if (other.photoBytes != null) return false
            return true
        }

        override fun hashCode(): Int {
            var result = id.hashCode()
            result = 31 * result + timestamp.hashCode()
            result = 31 * result + attemptCount
            result = 31 * result + (photoBytes?.contentHashCode() ?: 0)
            return result
        }
    }

    /**
     * Generates and stores the hybrid RSA sealing keypair if not already present.
     * The private key is encrypted at rest using the Primary VMK's [intruderLogKey].
     */
    fun ensureSealingKeys(
        sealDir: File,
        intruderLogKey: ByteArray
    ) {
        require(intruderLogKey.size == KEY_BYTES) { "intruderLogKey must be 32 bytes" }
        sealDir.mkdirs()
        val pubFile = File(sealDir, PUB_FILE)
        val privFile = File(sealDir, PRIV_ENC_FILE)
        if (pubFile.exists() && privFile.exists()) return

        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048, secureRandom)
        val pair = kpg.generateKeyPair()

        val pubBytes = pair.public.encoded
        val privBytes = pair.private.encoded

        try {
            val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
            val cipher = Cipher.getInstance(AES_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(intruderLogKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            val encryptedPriv = cipher.doFinal(privBytes)

            val out = ByteArrayOutputStream()
            val dataOut = DataOutputStream(out)
            dataOut.writeInt(MAGIC)
            dataOut.writeInt(iv.size)
            dataOut.write(iv)
            dataOut.writeInt(encryptedPriv.size)
            dataOut.write(encryptedPriv)
            dataOut.flush()

            privFile.writeBytes(out.toByteArray())
            pubFile.writeBytes(pubBytes)
        } finally {
            Arrays.fill(privBytes, 0.toByte())
        }
    }

    /**
     * Seals a break-in attempt while the vault is LOCKED using only the public sealing key.
     * Never writes plaintext photos or timestamps in clear to disk.
     */
    fun sealIntruderEvent(
        sealDir: File,
        eventsDir: File,
        attemptCount: Int,
        photoBytes: ByteArray?,
        timestamp: Long = System.currentTimeMillis()
    ): File? {
        val pubFile = File(sealDir, PUB_FILE)
        if (!pubFile.exists()) return null

        val pubKeySpec = X509EncodedKeySpec(pubFile.readBytes())
        val publicKey: PublicKey = KeyFactory.getInstance("RSA").generatePublic(pubKeySpec)

        val ephemeralKey = ByteArray(KEY_BYTES).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }

        val plainOut = ByteArrayOutputStream()
        val plainData = DataOutputStream(plainOut)
        plainData.writeLong(timestamp)
        plainData.writeInt(attemptCount)
        if (photoBytes != null && photoBytes.isNotEmpty()) {
            plainData.writeInt(photoBytes.size)
            plainData.write(photoBytes)
        } else {
            plainData.writeInt(0)
        }
        plainData.flush()
        val plaintext = plainOut.toByteArray()

        try {
            // 1. Encrypt event payload with ephemeral AES-256-GCM key
            val aesCipher = Cipher.getInstance(AES_TRANSFORMATION)
            aesCipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(ephemeralKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            val ciphertext = aesCipher.doFinal(plaintext)

            // 2. Wrap ephemeral AES key with RSA-OAEP public key
            val rsaCipher = Cipher.getInstance(RSA_TRANSFORMATION)
            rsaCipher.init(Cipher.ENCRYPT_MODE, publicKey)
            val wrappedKey = rsaCipher.doFinal(ephemeralKey)

            eventsDir.mkdirs()
            val eventFile = File(eventsDir, "${timestamp}_${UUID.randomUUID()}.bin")
            val tempFile = File(eventsDir, "${eventFile.name}.tmp")

            val fileOut = ByteArrayOutputStream()
            val dOut = DataOutputStream(fileOut)
            dOut.writeInt(MAGIC)
            dOut.writeInt(wrappedKey.size)
            dOut.write(wrappedKey)
            dOut.writeInt(iv.size)
            dOut.write(iv)
            dOut.writeInt(ciphertext.size)
            dOut.write(ciphertext)
            dOut.flush()

            tempFile.writeBytes(fileOut.toByteArray())
            if (!tempFile.renameTo(eventFile)) {
                tempFile.copyTo(eventFile, overwrite = true)
                tempFile.delete()
            }
            return eventFile
        } finally {
            Arrays.fill(ephemeralKey, 0.toByte())
            Arrays.fill(plaintext, 0.toByte())
        }
    }

    /**
     * Decrypts all sealed intruder events inside the unlocked Primary Vault session.
     */
    fun loadIntruderEvents(
        sealDir: File,
        eventsDir: File,
        intruderLogKey: ByteArray
    ): List<IntruderEvent> {
        val privFile = File(sealDir, PRIV_ENC_FILE)
        if (!privFile.exists() || !eventsDir.exists()) return emptyList()

        val privateKey = loadPrivateKey(privFile, intruderLogKey) ?: return emptyList()

        val files = eventsDir.listFiles { f -> f.isFile && f.name.endsWith(".bin") }
            ?.sortedByDescending { it.name }
            ?: return emptyList()

        val results = mutableListOf<IntruderEvent>()
        for (file in files) {
            try {
                val event = decryptEventFile(file, privateKey)
                if (event != null) {
                    results.add(event)
                }
            } catch (_: Exception) {
                // Skip tampered or invalid entries rather than crashing UI
            }
        }
        return results
    }

    fun deleteEvent(eventsDir: File, eventId: String) {
        File(eventsDir, eventId).delete()
    }

    fun clearAllEvents(eventsDir: File) {
        eventsDir.listFiles()?.forEach { it.delete() }
    }

    private fun loadPrivateKey(privFile: File, intruderLogKey: ByteArray): PrivateKey? {
        val raw = privFile.readBytes()
        val dataIn = DataInputStream(ByteArrayInputStream(raw))
        val magic = dataIn.readInt()
        if (magic != MAGIC) return null

        val ivLen = dataIn.readInt()
        val iv = ByteArray(ivLen)
        dataIn.readFully(iv)

        val encLen = dataIn.readInt()
        val encPriv = ByteArray(encLen)
        dataIn.readFully(encPriv)

        val aesCipher = Cipher.getInstance(AES_TRANSFORMATION)
        aesCipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(intruderLogKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        val privBytes = aesCipher.doFinal(encPriv)
        try {
            return KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(privBytes))
        } finally {
            Arrays.fill(privBytes, 0.toByte())
        }
    }

    private fun decryptEventFile(file: File, privateKey: PrivateKey): IntruderEvent? {
        val dataIn = DataInputStream(ByteArrayInputStream(file.readBytes()))
        val magic = dataIn.readInt()
        if (magic != MAGIC) return null

        val wrappedLen = dataIn.readInt()
        val wrappedKey = ByteArray(wrappedLen)
        dataIn.readFully(wrappedKey)

        val ivLen = dataIn.readInt()
        val iv = ByteArray(ivLen)
        dataIn.readFully(iv)

        val cipherLen = dataIn.readInt()
        val ciphertext = ByteArray(cipherLen)
        dataIn.readFully(ciphertext)

        val rsaCipher = Cipher.getInstance(RSA_TRANSFORMATION)
        rsaCipher.init(Cipher.DECRYPT_MODE, privateKey)
        val ephemeralKey = rsaCipher.doFinal(wrappedKey)

        try {
            val aesCipher = Cipher.getInstance(AES_TRANSFORMATION)
            aesCipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(ephemeralKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            val plaintext = aesCipher.doFinal(ciphertext)

            val pIn = DataInputStream(ByteArrayInputStream(plaintext))
            val timestamp = pIn.readLong()
            val attemptCount = pIn.readInt()
            val photoLen = pIn.readInt()
            val photoBytes = if (photoLen > 0) {
                ByteArray(photoLen).also { pIn.readFully(it) }
            } else {
                null
            }
            Arrays.fill(plaintext, 0.toByte())

            return IntruderEvent(
                id = file.name,
                timestamp = timestamp,
                attemptCount = attemptCount,
                photoBytes = photoBytes
            )
        } finally {
            Arrays.fill(ephemeralKey, 0.toByte())
        }
    }
}
