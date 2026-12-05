package com.obscura.gallery.core.crypto

import com.obscura.gallery.util.SilentIntruderCapture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class AttemptLimiterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var stateFile: File
    private val hmacKey = ByteArray(32).also { SecureRandom().nextBytes(it) }

    class FakeTimeProvider : AttemptLimiter.TimeProvider {
        var monotonicMs: Long = 100_000L
        var wallClockMs: Long = 1_700_000_000_000L

        override fun elapsedRealtimeMs(): Long = monotonicMs
        override fun currentTimeMillis(): Long = wallClockMs

        fun advanceSeconds(seconds: Long) {
            monotonicMs += seconds * 1000L
            wallClockMs += seconds * 1000L
        }
    }

    private lateinit var fakeTime: FakeTimeProvider
    private lateinit var limiter: AttemptLimiter

    @Before
    fun setUp() {
        stateFile = File(tempFolder.newFolder(), "attempt_limiter.state")
        fakeTime = FakeTimeProvider()
        limiter = AttemptLimiter(stateFile, hmacKey, fakeTime)
    }

    @Test
    fun testInitialStateHasZeroDelay() {
        assertEquals(0, limiter.getFailedAttemptCount())
        assertEquals(0L, limiter.getRemainingLockoutSeconds())
        assertFalse(limiter.isLockedOut())
    }

    @Test
    fun testEscalatingDelaysEnforced() {
        // Attempts 1-4: no delay
        for (i in 1..4) {
            val delay = limiter.recordFailedAttempt()
            assertEquals("Attempts 1 to 4 must not impose delay", 0L, delay)
            assertFalse(limiter.isLockedOut())
        }

        // Attempt 5: 30s delay
        val delay5 = limiter.recordFailedAttempt()
        assertEquals(30L, delay5)
        assertTrue(limiter.isLockedOut())
        assertEquals(30L, limiter.getRemainingLockoutSeconds())

        // Advance time by 20s -> 10s remaining
        fakeTime.advanceSeconds(20)
        assertTrue(limiter.isLockedOut())
        assertEquals(10L, limiter.getRemainingLockoutSeconds())

        // Advance another 10s -> expired
        fakeTime.advanceSeconds(10)
        assertFalse(limiter.isLockedOut())
        assertEquals(0L, limiter.getRemainingLockoutSeconds())

        // Attempt 6: 60s delay
        val delay6 = limiter.recordFailedAttempt()
        assertEquals(60L, delay6)
        assertTrue(limiter.isLockedOut())

        // Attempt 7: 300s (5 min)
        fakeTime.advanceSeconds(60)
        val delay7 = limiter.recordFailedAttempt()
        assertEquals(300L, delay7)

        // Attempt 10: 3600s (1 hr)
        limiter.recordFailedAttempt() // 8 (900s)
        limiter.recordFailedAttempt() // 9 (1800s)
        val delay10 = limiter.recordFailedAttempt() // 10 (3600s)
        assertEquals(3600L, delay10)
    }

    @Test
    fun testWallClockTamperingCannotBypassMonotonicDelay() {
        // Trigger 30s lockout
        for (i in 1..5) limiter.recordFailedAttempt()
        assertTrue(limiter.isLockedOut())
        assertEquals(30L, limiter.getRemainingLockoutSeconds())

        // Attacker sets device wall-clock forward by 10 days
        fakeTime.wallClockMs += 10L * 24 * 3600 * 1000L
        // Monotonic clock has NOT advanced!
        assertTrue("Monotonic time must preserve lockout even if wall-clock moves forward", limiter.isLockedOut())
        assertEquals(30L, limiter.getRemainingLockoutSeconds())

        // Attacker sets device wall-clock backward by 10 days
        fakeTime.wallClockMs -= 20L * 24 * 3600 * 1000L
        assertTrue("Monotonic time must preserve lockout if wall-clock moves backward", limiter.isLockedOut())
    }

    @Test
    fun testDelaysSurviveProcessDeath() {
        for (i in 1..5) limiter.recordFailedAttempt()
        assertEquals(30L, limiter.getRemainingLockoutSeconds())

        // Simulate app kill & restart: create a new AttemptLimiter instance
        val reloadedLimiter = AttemptLimiter(stateFile, hmacKey, fakeTime)
        assertEquals(5, reloadedLimiter.getFailedAttemptCount())
        assertTrue("Lockout must survive process restart", reloadedLimiter.isLockedOut())
        assertEquals(30L, reloadedLimiter.getRemainingLockoutSeconds())

        // Advance time
        fakeTime.advanceSeconds(30)
        assertFalse(reloadedLimiter.isLockedOut())
    }

    @Test
    fun testHmacTamperingFailsClosed() {
        for (i in 1..5) limiter.recordFailedAttempt()

        // Attacker modifies the persisted state file
        val bytes = stateFile.readBytes()
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 0xFF).toByte()
        stateFile.writeBytes(bytes)

        // Reload limiter with tampered state
        val tamperedLimiter = AttemptLimiter(stateFile, hmacKey, fakeTime)
        // Tampered file should fail closed into maximum lockout, not reset
        assertTrue("Tampered state file must fail closed", tamperedLimiter.isLockedOut())
        assertEquals(10, tamperedLimiter.getFailedAttemptCount())
        assertEquals(AttemptLimiter.MAX_LOCKOUT_SECONDS, tamperedLimiter.getRemainingLockoutSeconds())
    }

    @Test
    fun testSuccessfulUnlockResetsCounter() {
        for (i in 1..5) limiter.recordFailedAttempt()
        assertTrue(limiter.isLockedOut())

        fakeTime.advanceSeconds(30)
        limiter.recordSuccessfulUnlock()

        assertEquals(0, limiter.getFailedAttemptCount())
        assertEquals(0L, limiter.getRemainingLockoutSeconds())
        assertFalse(limiter.isLockedOut())
    }

    @Test
    fun testBreakInCaptureThresholdGateAcrossFailedAttempts() {
        val threshold = 3

        assertFalse(SilentIntruderCapture.shouldCapture(isEnabled = false, failedCount = 5, threshold = threshold))
        assertFalse(SilentIntruderCapture.shouldCapture(isEnabled = true, failedCount = 3, threshold = 0))

        limiter.recordFailedAttempt()
        assertFalse(
            SilentIntruderCapture.shouldCapture(
                isEnabled = true,
                failedCount = limiter.getFailedAttemptCount(),
                threshold = threshold
            )
        )

        limiter.recordFailedAttempt()
        assertFalse(
            SilentIntruderCapture.shouldCapture(
                isEnabled = true,
                failedCount = limiter.getFailedAttemptCount(),
                threshold = threshold
            )
        )

        limiter.recordFailedAttempt()
        assertTrue(
            SilentIntruderCapture.shouldCapture(
                isEnabled = true,
                failedCount = limiter.getFailedAttemptCount(),
                threshold = threshold
            )
        )

        limiter.recordSuccessfulUnlock()
        assertFalse(
            SilentIntruderCapture.shouldCapture(
                isEnabled = true,
                failedCount = limiter.getFailedAttemptCount(),
                threshold = threshold
            )
        )
    }

    @Test
    fun testHkdfLimiterKeyDerivationAndLegacyMigrationPreservesActiveLockout() {
        val deviceSecretA = ByteArray(32) { (it + 11).toByte() }
        val deviceSecretB = ByteArray(32) { (it + 22).toByte() }
        val derivedA = AttemptLimiter.deriveDeviceBoundHmacKey(deviceSecretA)
        val derivedB = AttemptLimiter.deriveDeviceBoundHmacKey(deviceSecretB)

        val expectedA = Hkdf.extractAndExpand(
            salt = null,
            ikm = deviceSecretA,
            info = "obscura:limiter:v1".toByteArray(Charsets.UTF_8),
            length = 32
        )
        assertTrue(expectedA.contentEquals(derivedA))
        assertFalse(derivedA.contentEquals(derivedB))

        // Write a pre-A3 v1 state file representing 7 failed attempts (300s lockout)
        val legacyKey = AttemptLimiter.legacyPreMigrationKey()
        val count = 7
        val monotonicUntil = fakeTime.monotonicMs + 300_000L
        val wallUntil = fakeTime.wallClockMs + 300_000L
        val mac = Mac.getInstance("HmacSHA256").apply {
            init(SecretKeySpec(legacyKey, "HmacSHA256"))
        }
        val payload = ByteBuffer.allocate(20).putInt(count).putLong(monotonicUntil).putLong(wallUntil).array()
        val sig = mac.doFinal(payload)
        val bos = ByteArrayOutputStream()
        DataOutputStream(bos).use { dos ->
            dos.writeInt(1) // LEGACY_STATE_VERSION
            dos.writeInt(count)
            dos.writeLong(monotonicUntil)
            dos.writeLong(wallUntil)
            dos.writeInt(sig.size)
            dos.write(sig)
        }
        stateFile.writeBytes(bos.toByteArray())

        // Migrate onto HKDF key without resetting active lockout
        val migratingLimiter = AttemptLimiter(
            stateFile = stateFile,
            hmacKey = derivedA,
            timeProvider = fakeTime,
            allowLegacyV1FallbackKey = legacyKey
        )
        migratingLimiter.migrateToDeviceBoundKey(derivedA, legacyKey)

        val postMigration = AttemptLimiter(stateFile, derivedA, fakeTime)
        assertEquals(7, postMigration.getFailedAttemptCount())
        assertEquals(300L, postMigration.getRemainingLockoutSeconds())
        assertTrue(postMigration.isLockedOut())

        // Editing state file (e.g. forging count = 0 with legacy key or flipping bytes) fails into MAX lockout
        val edited = stateFile.readBytes()
        edited[7] = 0 // attempt resetting failed count bytes
        stateFile.writeBytes(edited)
        val postEdit = AttemptLimiter(stateFile, derivedA, fakeTime)
        assertEquals(10, postEdit.getFailedAttemptCount())
        assertEquals(AttemptLimiter.MAX_LOCKOUT_SECONDS, postEdit.getRemainingLockoutSeconds())
    }
}
