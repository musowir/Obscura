package com.obscura.gallery.core.crypto

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.Arrays
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Tamper-resistant failed attempt limiter conforming to Agent Brief §5 (P1-3).
 *
 * Enforces escalating lock-out delays (30s, 5m, 1h) protected by an HMAC signature.
 * Relies on a monotonic time clock so changing system wall-clock time cannot bypass delays.
 * Emits UnlockFailed(count) events for the Phase 4 break-in detection subscription.
 */
class AttemptLimiter(
    private val stateFile: File,
    hmacKey: ByteArray,
    private val timeProvider: TimeProvider = SystemTimeProvider,
    private val allowLegacyV1FallbackKey: ByteArray? = null
) {
    private var activeHmacKey: ByteArray = hmacKey.clone()
    private var legacyFallbackKey: ByteArray? = allowLegacyV1FallbackKey?.clone()

    interface TimeProvider {
        /** Monotonic elapsed time in milliseconds (e.g. SystemClock.elapsedRealtime). */
        fun elapsedRealtimeMs(): Long
        /** Wall-clock time in milliseconds (e.g. System.currentTimeMillis). */
        fun currentTimeMillis(): Long
    }

    object SystemTimeProvider : TimeProvider {
        override fun elapsedRealtimeMs(): Long {
            return try {
                android.os.SystemClock.elapsedRealtime()
            } catch (_: Throwable) {
                System.nanoTime() / 1_000_000L
            }
        }

        override fun currentTimeMillis(): Long {
            return System.currentTimeMillis()
        }
    }

    sealed class UnlockEvent {
        data class UnlockFailed(val count: Int, val delaySecondsRemaining: Long) : UnlockEvent()
        object UnlockSucceeded : UnlockEvent()
        object VaultWiped : UnlockEvent()
    }

    data class LimiterState(
        val failedCount: Int,
        val lockoutUntilMonotonicMs: Long,
        val lockoutUntilWallClockMs: Long
    )

    private val _events = MutableSharedFlow<UnlockEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<UnlockEvent> = _events.asSharedFlow()

    // Wipe-after-N-failures is OFF by default per Agent Brief §5 (P1-3)
    var wipeAfterNEnabled: Boolean = false
    var wipeThresholdAttempts: Int = 10

    companion object {
        private const val HMAC_ALGORITHM = "HmacSHA256"
        private const val LEGACY_STATE_VERSION = 1
        private const val STATE_VERSION = 2
        const val LIMITER_HKDF_INFO = "obscura:limiter:v1"
        const val MAX_LOCKOUT_SECONDS = 3600L

        /**
         * Derives the 256-bit device-bound HMAC key from the Keystore-protected device secret
         * via HKDF-SHA256 with domain label `obscura:limiter:v1` (A3).
         */
        @JvmStatic
        fun deriveDeviceBoundHmacKey(deviceSecret: ByteArray): ByteArray {
            require(deviceSecret.isNotEmpty()) { "Device secret must not be empty" }
            return Hkdf.extractAndExpand(
                salt = null,
                ikm = deviceSecret,
                info = LIMITER_HKDF_INFO.toByteArray(Charsets.UTF_8),
                length = 32
            )
        }

        /**
         * Returns the legacy v1 key solely for one-time migration of pre-A3 active lockouts.
         */
        @JvmStatic
        fun legacyPreMigrationKey(): ByteArray = ByteArray(32) { (it * 7 + 13).toByte() }

        /**
         * Returns escalating lockout delay in seconds based on consecutive failed attempts.
         */
        fun calculateDelaySeconds(failedCount: Int): Long {
            return when {
                failedCount < 5 -> 0L
                failedCount == 5 -> 30L       // 30 seconds
                failedCount == 6 -> 60L       // 1 minute
                failedCount == 7 -> 300L      // 5 minutes
                failedCount == 8 -> 900L      // 15 minutes
                failedCount == 9 -> 1800L     // 30 minutes
                else -> MAX_LOCKOUT_SECONDS   // 1 hour
            }
        }
    }

    @Synchronized
    fun getRemainingLockoutSeconds(): Long {
        val state = loadState()
        if (state.failedCount < 5) return 0L

        val nowMonotonic = timeProvider.elapsedRealtimeMs()
        val nowWallClock = timeProvider.currentTimeMillis()

        val remainingMonotonicMs = maxOf(0L, state.lockoutUntilMonotonicMs - nowMonotonic)
        val remainingWallClockMs = maxOf(0L, state.lockoutUntilWallClockMs - nowWallClock)

        // The effective remaining delay is the maximum of monotonic and wall-clock checks,
        // preventing bypass whether by resetting device clock or rebooting with altered time.
        val effectiveMs = maxOf(remainingMonotonicMs, remainingWallClockMs)
        return (effectiveMs + 999L) / 1000L
    }

    @Synchronized
    fun isLockedOut(): Boolean {
        return getRemainingLockoutSeconds() > 0L
    }

    @Synchronized
    fun recordFailedAttempt(): Long {
        val currentState = loadState()
        val newCount = currentState.failedCount + 1
        val delaySec = calculateDelaySeconds(newCount)
        val delayMs = delaySec * 1000L

        val nowMonotonic = timeProvider.elapsedRealtimeMs()
        val nowWallClock = timeProvider.currentTimeMillis()

        val newState = LimiterState(
            failedCount = newCount,
            lockoutUntilMonotonicMs = nowMonotonic + delayMs,
            lockoutUntilWallClockMs = nowWallClock + delayMs
        )
        saveState(newState)

        _events.tryEmit(UnlockEvent.UnlockFailed(newCount, delaySec))

        if (wipeAfterNEnabled && newCount >= wipeThresholdAttempts) {
            _events.tryEmit(UnlockEvent.VaultWiped)
        }

        return delaySec
    }

    @Synchronized
    fun recordSuccessfulUnlock() {
        val resetState = LimiterState(
            failedCount = 0,
            lockoutUntilMonotonicMs = 0L,
            lockoutUntilWallClockMs = 0L
        )
        saveState(resetState)
        _events.tryEmit(UnlockEvent.UnlockSucceeded)
    }

    @Synchronized
    fun getFailedAttemptCount(): Int {
        return loadState().failedCount
    }

    /**
     * Migrates any persisted limiter state to a device-bound HKDF HMAC key without resetting
     * active lockouts or failure counts, then purges legacy migration fallback capability.
     */
    @Synchronized
    fun migrateToDeviceBoundKey(newDeviceBoundHmacKey: ByteArray, legacyKey: ByteArray? = null) {
        require(newDeviceBoundHmacKey.size == 32) { "Limiter HMAC key must be 32 bytes" }
        val existingState = if (stateFile.exists()) {
            val bytes = stateFile.readBytes()
            parseAndVerify(bytes, newDeviceBoundHmacKey, expectedVersion = STATE_VERSION)
                ?: parseAndVerify(bytes, activeHmacKey, expectedVersion = STATE_VERSION)
                ?: parseAndVerify(bytes, activeHmacKey, expectedVersion = LEGACY_STATE_VERSION)
                ?: legacyKey?.let { parseAndVerify(bytes, it, expectedVersion = LEGACY_STATE_VERSION) }
                ?: maxLockoutState()
        } else {
            LimiterState(0, 0L, 0L)
        }

        Arrays.fill(activeHmacKey, 0.toByte())
        activeHmacKey = newDeviceBoundHmacKey.clone()
        legacyFallbackKey?.let { Arrays.fill(it, 0.toByte()) }
        legacyFallbackKey = null

        if (stateFile.exists()) {
            saveState(existingState)
        }
    }

    private fun maxLockoutState(): LimiterState {
        val maxDelayMs = MAX_LOCKOUT_SECONDS * 1000L
        return LimiterState(
            failedCount = 10,
            lockoutUntilMonotonicMs = timeProvider.elapsedRealtimeMs() + maxDelayMs,
            lockoutUntilWallClockMs = timeProvider.currentTimeMillis() + maxDelayMs
        )
    }

    private fun loadState(): LimiterState {
        if (!stateFile.exists()) {
            return LimiterState(0, 0L, 0L)
        }

        return try {
            val bytes = stateFile.readBytes()
            parseAndVerify(bytes, activeHmacKey, expectedVersion = STATE_VERSION)
                ?: legacyFallbackKey?.let { parseAndVerify(bytes, it, expectedVersion = LEGACY_STATE_VERSION) }
                ?: maxLockoutState()
        } catch (_: Exception) {
            maxLockoutState()
        }
    }

    private fun parseAndVerify(
        bytes: ByteArray,
        verificationKey: ByteArray,
        expectedVersion: Int
    ): LimiterState? {
        return try {
            val byteIn = ByteArrayInputStream(bytes)
            val dataIn = DataInputStream(byteIn)

            val version = dataIn.readInt()
            if (version != expectedVersion) return null

            val count = dataIn.readInt()
            val monotonicMs = dataIn.readLong()
            val wallClockMs = dataIn.readLong()
            val sigLen = dataIn.readInt()
            if (sigLen <= 0 || sigLen > 64) return null
            val signature = ByteArray(sigLen)
            dataIn.readFully(signature)
            if (byteIn.available() != 0) return null

            val expectedSig = computeHmacWithKey(verificationKey, count, monotonicMs, wallClockMs)
            if (!constantTimeEquals(expectedSig, signature)) {
                return null
            }

            LimiterState(count, monotonicMs, wallClockMs)
        } catch (_: Exception) {
            null
        }
    }

    private fun saveState(state: LimiterState) {
        val byteOut = ByteArrayOutputStream()
        val dataOut = DataOutputStream(byteOut)

        dataOut.writeInt(STATE_VERSION)
        dataOut.writeInt(state.failedCount)
        dataOut.writeLong(state.lockoutUntilMonotonicMs)
        dataOut.writeLong(state.lockoutUntilWallClockMs)

        val signature = computeHmac(state.failedCount, state.lockoutUntilMonotonicMs, state.lockoutUntilWallClockMs)
        dataOut.writeInt(signature.size)
        dataOut.write(signature)
        dataOut.flush()

        val tempFile = File(stateFile.parentFile, "${stateFile.name}.tmp")
        tempFile.writeBytes(byteOut.toByteArray())
        if (!tempFile.renameTo(stateFile)) {
            tempFile.copyTo(stateFile, overwrite = true)
            tempFile.delete()
        }
    }

    private fun computeHmac(count: Int, monotonicMs: Long, wallClockMs: Long): ByteArray {
        return computeHmacWithKey(activeHmacKey, count, monotonicMs, wallClockMs)
    }

    private fun computeHmacWithKey(
        key: ByteArray,
        count: Int,
        monotonicMs: Long,
        wallClockMs: Long
    ): ByteArray {
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(SecretKeySpec(key, HMAC_ALGORITHM))

        val buffer = ByteBuffer.allocate(4 + 8 + 8)
        buffer.putInt(count)
        buffer.putLong(monotonicMs)
        buffer.putLong(wallClockMs)

        return mac.doFinal(buffer.array())
    }

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].toInt() xor b[i].toInt())
        }
        return diff == 0
    }
}
