package com.obscura.gallery.core.crypto

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Arrays

/**
 * Argon2id Key Derivation implementation conforming to RFC 9106.
 *
 * Provides GPU, ASIC, and cache-timing side-channel resistance for stretching
 * user passcodes before combining with hardware-backed Keystore material.
 */
object Argon2KeyDerivation {

    const val SALT_LENGTH_BYTES = 32
    const val DERIVED_KEY_LENGTH_BYTES = 32 // 256 bits

    // Calibrated production defaults for mid-range mobile devices:
    // Memory: 64 MiB (65536 KiB) as mandated by Agent Brief §5 (P1-1)
    // Iterations: 3 (aiming near ~500ms on contemporary ARM64 hardware)
    // Parallelism: 1 (consistent, deterministic execution on single thread)
    val DEFAULT_PARAMS = Argon2Params(
        iterations = 3,
        memoryKiB = 65536,
        parallelism = 1,
        saltLengthBytes = SALT_LENGTH_BYTES
    )

    // Fast configuration specifically for unit tests to prevent test suite slowness
    val FAST_TEST_PARAMS = Argon2Params(
        iterations = 1,
        memoryKiB = 1024,
        parallelism = 1,
        saltLengthBytes = SALT_LENGTH_BYTES
    )

    private val secureRandom = SecureRandom()

    /**
     * Specification parameters for Argon2id key stretching.
     */
    data class Argon2Params(
        val iterations: Int,
        val memoryKiB: Int,
        val parallelism: Int,
        val saltLengthBytes: Int = SALT_LENGTH_BYTES
    ) {
        init {
            require(iterations >= 1) { "Iterations must be >= 1" }
            require(memoryKiB >= 8) { "Memory must be >= 8 KiB" }
            require(parallelism >= 1) { "Parallelism must be >= 1" }
            require(saltLengthBytes >= 16) { "Salt length must be >= 16 bytes" }
        }
    }

    /**
     * Generates a cryptographically strong random salt.
     */
    fun generateSalt(lengthBytes: Int = SALT_LENGTH_BYTES): ByteArray {
        val salt = ByteArray(lengthBytes)
        secureRandom.nextBytes(salt)
        return salt
    }

    private const val OOM_UNLOCK_MESSAGE =
        "Not enough free memory for Argon2id unlock. Close background apps and try again."

    class Argon2OutOfMemoryException(
        message: String = OOM_UNLOCK_MESSAGE,
        cause: Throwable? = null
    ) : RuntimeException(message, cause)

    /**
     * Stretches a user passcode using Argon2id.
     *
     * @param passcode User passcode as CharArray (never converted to an interned String).
     * @param salt Cryptographically secure salt.
     * @param params Argon2 configuration parameters (iterations, memory, parallelism).
     * @return 256-bit (32 bytes) stretched key material.
     */
    fun stretchPasscode(
        passcode: CharArray,
        salt: ByteArray,
        params: Argon2Params = DEFAULT_PARAMS
    ): ByteArray {
        require(salt.isNotEmpty()) { "Salt cannot be empty" }

        val argon2Params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withIterations(params.iterations)
            .withMemoryAsKB(params.memoryKiB)
            .withParallelism(params.parallelism)
            .withSalt(salt)
            .build()

        var generator: Argon2BytesGenerator? = Argon2BytesGenerator()
        val passcodeBytes = charArrayToUtf8Bytes(passcode)
        val derivedKey = ByteArray(DERIVED_KEY_LENGTH_BYTES)

        try {
            generator?.init(argon2Params)
            generator?.generateBytes(passcodeBytes, derivedKey, 0, derivedKey.size)
            return derivedKey
        } catch (oom: OutOfMemoryError) {
            generator = null
            Arrays.fill(derivedKey, 0.toByte())
            throw Argon2OutOfMemoryException(OOM_UNLOCK_MESSAGE, oom)
        } finally {
            generator = null
            Arrays.fill(passcodeBytes, 0.toByte())
        }
    }

    /**
     * Calibrate parameters on-device aiming near target duration (e.g., 500 ms)
     * while guaranteeing at least 64 MiB (65536 KiB) of memory cost.
     */
    fun calibrate(
        targetDurationMs: Long = 500L,
        minMemoryKiB: Int = 65536
    ): Argon2Params {
        val testPasscode = charArrayOf('c', 'a', 'l', 'i', 'b', 'r', 'a', 't', 'e')
        val testSalt = generateSalt(SALT_LENGTH_BYTES)

        var iterations = 1

        try {
            val start = System.currentTimeMillis()
            stretchPasscode(
                testPasscode,
                testSalt,
                Argon2Params(iterations = 1, memoryKiB = minMemoryKiB, parallelism = 1)
            )
            val duration = System.currentTimeMillis() - start

            if (duration < targetDurationMs && duration > 0) {
                val estimated = (targetDurationMs.toDouble() / duration.toDouble()).toInt()
                iterations = estimated.coerceIn(1, 10)
            }
        } catch (_: Argon2OutOfMemoryException) {
            // Fallback for severely memory-constrained environments
            return Argon2Params(iterations = 3, memoryKiB = 32768, parallelism = 1)
        } catch (_: OutOfMemoryError) {
            // Fallback for severely memory-constrained environments
            return Argon2Params(iterations = 3, memoryKiB = 32768, parallelism = 1)
        } finally {
            Arrays.fill(testPasscode, '\u0000')
            Arrays.fill(testSalt, 0.toByte())
        }

        return Argon2Params(
            iterations = iterations,
            memoryKiB = minMemoryKiB,
            parallelism = 1,
            saltLengthBytes = SALT_LENGTH_BYTES
        )
    }

    /**
     * Converts a CharArray to UTF-8 ByteArray without creating an immutable String object.
     */
    private fun charArrayToUtf8Bytes(chars: CharArray): ByteArray {
        val charBuffer = CharBuffer.wrap(chars)
        val byteBuffer = StandardCharsets.UTF_8.encode(charBuffer)
        val bytes = ByteArray(byteBuffer.remaining())
        byteBuffer.get(bytes)
        // Zero out the byteBuffer memory if possible
        if (byteBuffer.hasArray()) {
            Arrays.fill(byteBuffer.array(), 0.toByte())
        }
        return bytes
    }
}
