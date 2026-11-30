package com.obscura.gallery

import com.obscura.gallery.crypto.CryptoEngine
import com.obscura.gallery.crypto.KeyDerivation
import com.obscura.gallery.crypto.VaultContainerFormat
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import javax.crypto.AEADBadTagException

class CryptoEngineTest {

    @Test
    fun testKeyDerivationAndConstantTimeComparison() {
        val password = "StrongSecretPassword2026!".toCharArray()
        val salt = KeyDerivation.generateSalt()
        assertEquals(32, salt.size)

        // Deriving key with 1000 iterations for fast unit test
        val key1 = KeyDerivation.deriveKey(password, salt, 1000)
        val key2 = KeyDerivation.deriveKey(password, salt, 1000)

        assertArrayEquals(key1.encoded, key2.encoded)

        val wrongPassword = "WrongPassword".toCharArray()
        val keyWrong = KeyDerivation.deriveKey(wrongPassword, salt, 1000)
        assertFalse(key1.encoded.contentEquals(keyWrong.encoded))

        val hash1 = KeyDerivation.computeVerificationHash(key1, salt)
        val hash2 = KeyDerivation.computeVerificationHash(key2, salt)
        assertTrue(KeyDerivation.constantTimeEquals(hash1, hash2))
    }

    @Test
    fun testAesGcmEncryptionDecryptionRoundtrip() {
        val key = CryptoEngine.generateDataKey()
        val iv = CryptoEngine.generateNonce()
        val plaintext = "Super secret image bytes payload".toByteArray(Charsets.UTF_8)
        val aad = "AUTHENTICATED_ASSOCIATED_DATA".toByteArray(Charsets.UTF_8)

        val ciphertext = CryptoEngine.encrypt(plaintext, key, iv, aad)
        // Ciphertext must be larger due to 128-bit (16-byte) GCM tag
        assertEquals(plaintext.size + 16, ciphertext.size)

        val decrypted = CryptoEngine.decrypt(ciphertext, key, iv, aad)
        assertArrayEquals(plaintext, decrypted)
    }

    @Test
    fun testTamperResistanceWithAead() {
        val key = CryptoEngine.generateDataKey()
        val iv = CryptoEngine.generateNonce()
        val plaintext = "Secret payload".toByteArray(Charsets.UTF_8)

        val ciphertext = CryptoEngine.encrypt(plaintext, key, iv)
        
        // Tamper with one byte in the ciphertext
        val tampered = ciphertext.clone()
        tampered[0] = (tampered[0].toInt() xor 0xFF).toByte()

        try {
            CryptoEngine.decrypt(tampered, key, iv)
            fail("Decryption should have thrown AEADBadTagException due to tampered ciphertext!")
        } catch (e: Exception) {
            // Expected
            assertTrue(e is AEADBadTagException || e.cause is AEADBadTagException)
        }
    }

    @Test
    fun testEnvelopeKeyWrapping() {
        val masterKey = CryptoEngine.generateDataKey()
        val dek = CryptoEngine.generateDataKey()
        val iv = CryptoEngine.generateNonce()

        val wrapped = CryptoEngine.wrapKey(dek, masterKey, iv)
        val unwrapped = CryptoEngine.unwrapKey(wrapped, masterKey, iv)

        assertArrayEquals(dek.encoded, unwrapped.encoded)
    }

    @Test
    fun testVaultContainerBlobLifecycle() {
        val masterKey = CryptoEngine.generateDataKey()
        val dummyThumb = byteArrayOf(0x01, 0x02, 0x03, 0x04)
        val dummyMeta = """{"title":"Private Document","width":1920,"height":1080}"""
        val dummyImage = ByteArray(1024) { (it % 256).toByte() }

        val blob = VaultContainerFormat.buildEncryptedBlob(
            masterKey = masterKey,
            thumbnailBytes = dummyThumb,
            metadataJson = dummyMeta,
            fullImageBytes = dummyImage
        )

        assertTrue(blob.size > dummyImage.size)

        val opened = VaultContainerFormat.openEncryptedBlob(masterKey, blob)
        assertArrayEquals(dummyThumb, opened.thumbnailBytes)
        assertEquals(dummyMeta, opened.metadataJson)
        assertArrayEquals(dummyImage, opened.fullImageBytes)
    }
}
