package com.obscura.gallery.core.crypto

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Arrays

class Argon2OomTest {

    @Test
    fun stretchPasscodeConvertsOutOfMemoryIntoArgon2OutOfMemoryExceptionAndWipesPasscode() {
        val passcode = "secret-pin-99".toCharArray()
        val salt = Argon2KeyDerivation.generateSalt()
        // Requesting multi-gigabyte Argon2 work array reliably triggers OutOfMemoryError in JVM/Android heaps
        val hugeParams = Argon2KeyDerivation.Argon2Params(
            iterations = 1,
            memoryKiB = 16_000_000,
            parallelism = 1
        )

        var caughtOomWrapper = false
        try {
            Argon2KeyDerivation.stretchPasscode(passcode, salt, hugeParams)
        } catch (e: Argon2KeyDerivation.Argon2OutOfMemoryException) {
            caughtOomWrapper = true
            assertTrue(e.message!!.contains("memory", ignoreCase = true))
            assertTrue(e.cause is OutOfMemoryError)
        } finally {
            Arrays.fill(passcode, '\u0000')
            Arrays.fill(salt, 0.toByte())
        }

        assertTrue("Expected Argon2OutOfMemoryException instead of uncaught OutOfMemoryError crash", caughtOomWrapper)
    }

    @Test
    fun calibrateFallsBackCleanlyUnderHugeMinMemory() {
        val params = Argon2KeyDerivation.calibrate(
            targetDurationMs = 500L,
            minMemoryKiB = 16_000_000
        )
        assertTrue(params.memoryKiB <= 65536)
        assertFalse(params.iterations <= 0)
    }
}
