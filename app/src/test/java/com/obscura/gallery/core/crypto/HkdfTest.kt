package com.obscura.gallery.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Arrays

class HkdfTest {

    // RFC 5869 Test Case 1 (SHA-256)
    // IKM  = 0x0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b (22 octets)
    // salt = 0x000102030405060708090a0b0c (13 octets)
    // info = 0xf0f1f2f3f4f5f6f7f8f9 (10 octets)
    // L    = 42
    @Test
    fun testRfc5869TestCase1() {
        val ikm = hexStringToByteArray("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b")
        val salt = hexStringToByteArray("000102030405060708090a0b0c")
        val info = hexStringToByteArray("f0f1f2f3f4f5f6f7f8f9")
        val expectedPrk = hexStringToByteArray("077709362c2e32df0ddc3f0dc47bba6390b6c73bb50f9c3122ec844ad7c2b3e5")
        val expectedOkm = hexStringToByteArray(
            "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"
        )

        val prk = Hkdf.extract(salt, ikm)
        assertArrayEquals("PRK mismatch", expectedPrk, prk)

        val okm = Hkdf.expand(prk, info, 42)
        assertArrayEquals("OKM mismatch", expectedOkm, okm)

        val combinedOkm = Hkdf.extractAndExpand(salt, ikm, info, 42)
        assertArrayEquals("Combined OKM mismatch", expectedOkm, combinedOkm)
    }

    // RFC 5869 Test Case 3: Zero-length salt and zero-length info
    @Test
    fun testRfc5869TestCase3ZeroSaltAndInfo() {
        val ikm = hexStringToByteArray("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b")
        val salt = ByteArray(0)
        val info = ByteArray(0)
        val expectedPrk = hexStringToByteArray("19ef24a32c717b167f33a91d6f648bdf96596776afdb6377ac434c1c293ccb04")
        val expectedOkm = hexStringToByteArray(
            "8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d9d201395faa4b61a96c8"
        )

        val prk = Hkdf.extract(salt, ikm)
        assertArrayEquals("PRK mismatch", expectedPrk, prk)

        val okm = Hkdf.expand(prk, info, 42)
        assertArrayEquals("OKM mismatch", expectedOkm, okm)
    }

    @Test
    fun testDomainSeparationProducesDistinctKeys() {
        val master = ByteArray(32) { 0x42.toByte() }
        val derived = KeyHierarchy.deriveSubkeys(master)

        assertFalse(
            "Blob wrap key must differ from SQLCipher passphrase",
            derived.blobWrapKey.contentEquals(derived.sqlCipherPassphrase)
        )
        assertFalse(
            "Blob wrap key must differ from intruder log key",
            derived.blobWrapKey.contentEquals(derived.intruderLogKey)
        )
        assertFalse(
            "SQLCipher passphrase must differ from intruder log key",
            derived.sqlCipherPassphrase.contentEquals(derived.intruderLogKey)
        )
        assertEquals(32, derived.blobWrapKey.size)
        assertEquals(32, derived.sqlCipherPassphrase.size)
        assertEquals(32, derived.intruderLogKey.size)

        derived.zeroize()
        assertTrue("Blob wrap key should be zeroized", derived.blobWrapKey.all { it == 0.toByte() })
        assertTrue("SQLCipher passphrase should be zeroized", derived.sqlCipherPassphrase.all { it == 0.toByte() })
        assertTrue("Intruder log key should be zeroized", derived.intruderLogKey.all { it == 0.toByte() })
    }

    private fun hexStringToByteArray(s: String): ByteArray {
        val len = s.length
        val data = ByteArray(len / 2)
        var i = 0
        while (i < len) {
            data[i / 2] = ((Character.digit(s[i], 16) shl 4) + Character.digit(s[i + 1], 16)).toByte()
            i += 2
        }
        return data
    }
}
