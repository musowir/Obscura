package com.obscura.gallery.crypto

import java.util.Arrays

/**
 * Provides memory hygiene routines to sanitize sensitive keys,
 * passwords, and decrypted byte buffers in RAM.
 */
object SecureMemory {

    /**
     * Overwrites the provided byte array with zeros to prevent memory scraping.
     */
    fun wipe(bytes: ByteArray?) {
        if (bytes != null) {
            Arrays.fill(bytes, 0.toByte())
        }
    }

    /**
     * Overwrites the provided char array with zeros.
     */
    fun wipe(chars: CharArray?) {
        if (chars != null) {
            Arrays.fill(chars, '\u0000')
        }
    }

    /**
     * Executes a block of code with sensitive data and ensures that the
     * byte array is immediately wiped upon block completion or exception.
     */
    inline fun <R> withWiped(bytes: ByteArray, block: (ByteArray) -> R): R {
        return try {
            block(bytes)
        } finally {
            wipe(bytes)
        }
    }
}
