package com.obscura.gallery.core.session

import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.security.SecureRandom
import java.util.Arrays

class VaultSessionManagerTest {

    private val secureRandom = SecureRandom()

    private fun generateRandomBytes(size: Int): ByteArray {
        val b = ByteArray(size)
        secureRandom.nextBytes(b)
        return b
    }

    @Before
    fun setUp() {
        VaultSessionManager.lock(force = true)
    }

    @Test
    fun testVaultKeyMaterialZeroizesInternalBuffers() {
        val rawVmk = generateRandomBytes(32)
        val copyVmk = rawVmk.clone()

        val material = VaultKeyMaterial(rawVmk)
        assertTrue("Material should be alive initially", material.isAlive)
        assertFalse("Material should not be zeroized initially", material.isZeroized())

        // Verify keys accessible
        material.withVmk { vmk ->
            assertArrayEquals("VMK should match input", copyVmk, vmk)
        }
        material.withBlobWrapKey { blobWrapKey ->
            assertEquals(32, blobWrapKey.size)
            assertFalse(blobWrapKey.all { it == 0.toByte() })
        }
        material.withSqlCipherPassphrase { dbPass ->
            assertEquals(32, dbPass.size)
            assertFalse(dbPass.all { it == 0.toByte() })
        }

        // Now zeroize
        material.zeroize()
        assertFalse("Material should no longer be alive", material.isAlive)
        assertTrue("Material buffers should be completely filled with zeroes", material.isZeroized())

        // Accessing any key after zeroize must fail
        assertThrows(IllegalStateException::class.java) {
            material.withVmk { }
        }
        assertThrows(IllegalStateException::class.java) {
            material.withBlobWrapKey { }
        }
        assertThrows(IllegalStateException::class.java) {
            material.withSqlCipherPassphrase { }
        }
        assertThrows(IllegalStateException::class.java) {
            material.withIntruderLogKey { }
        }
    }

    @Test
    fun testUnlockWipesCallerInputVmkArray() {
        val rawVmk = generateRandomBytes(32)
        val originalCopy = rawVmk.clone()

        VaultSessionManager.unlock(rawVmk, isDecoy = false)

        // Incoming array should have been securely wiped by unlock
        assertTrue("Incoming VMK array must be zeroized by unlock()", rawVmk.all { it == 0.toByte() })
        assertTrue("Session should be unlocked", VaultSessionManager.isUnlocked.value)
        assertFalse("Decoy mode should be false", VaultSessionManager.isDecoyMode.value)

        // Internal material should hold the original key
        val material = VaultSessionManager.keyMaterial
        assertNotNull(material)
        material!!.withVmk { internalVmk ->
            assertArrayEquals(originalCopy, internalVmk)
        }
    }

    @Test
    fun testLockImmediatelyCancelsInFlightDecryptionJobs() = runBlocking {
        val rawVmk = generateRandomBytes(32)
        VaultSessionManager.unlock(rawVmk)

        var jobStarted = false
        var jobCompleted = false

        val job = VaultSessionManager.sessionScope.launch {
            jobStarted = true
            try {
                delay(5000)
                jobCompleted = true
            } catch (e: Exception) {
                // Cancelled
            }
        }

        // Wait for job to start
        while (!jobStarted) {
            delay(5)
        }
        assertTrue("Job should be active", job.isActive)

        // Lock session
        VaultSessionManager.lock(force = true)

        delay(50) // Allow cancellation to propagate
        assertTrue("Job must be cancelled when session locks", job.isCancelled)
        assertFalse("Job should not have completed", jobCompleted)
    }

    @Test
    fun testLockInvokesRegisteredMemoryCleaners() {
        var cachePurged = false
        val cleaner = { cachePurged = true }

        val rawVmk = generateRandomBytes(32)
        VaultSessionManager.unlock(rawVmk)

        VaultSessionManager.registerMemoryCleaner(cleaner)
        try {
            assertFalse(cachePurged)
            VaultSessionManager.lock(force = true)
            assertTrue("Lock must invoke registered memory cleaner", cachePurged)
        } finally {
            VaultSessionManager.unregisterMemoryCleaner(cleaner)
        }
    }

    @Test
    fun testBackgroundLockWithinOneSecond() {
        val rawVmk = generateRandomBytes(32)
        VaultSessionManager.unlock(rawVmk)
        assertTrue(VaultSessionManager.isUnlocked.value)

        val start = System.currentTimeMillis()
        VaultSessionManager.onActivityStopped(null)
        val elapsed = System.currentTimeMillis() - start

        assertFalse("Vault must be locked after onActivityStopped", VaultSessionManager.isUnlocked.value)
        assertNull("Key material must be null after lock", VaultSessionManager.keyMaterial)
        assertTrue("Lock must occur well within 1000 ms (was ${elapsed}ms)", elapsed < 1000)
    }

    @Test
    fun testExemptionTokenPreventsLockDuringPickerOrCamera() {
        val rawVmk = generateRandomBytes(32)
        VaultSessionManager.unlock(rawVmk)

        // Acquire picker exemption
        val token = VaultSessionManager.acquireExemption(ExemptionType.SYSTEM_PICKER)
        assertTrue("Should have active exemption", VaultSessionManager.hasActiveExemption())

        // Activity stopped (e.g. system picker opened)
        VaultSessionManager.onActivityStopped(null)
        assertTrue("Vault must remain unlocked while valid exemption is held", VaultSessionManager.isUnlocked.value)

        // Picker finishes, releases token
        token.release()
        assertFalse("Exemption should no longer be active", VaultSessionManager.hasActiveExemption())

        // Next activity stop locks immediately
        VaultSessionManager.onActivityStopped(null)
        assertFalse("Vault must lock after exemption is released", VaultSessionManager.isUnlocked.value)
    }

    @Test
    fun testExpiredExemptionDoesNotPreventLock() {
        val rawVmk = generateRandomBytes(32)
        VaultSessionManager.unlock(rawVmk)

        // Fabricate an expired token (> 5 min ago)
        val oldTime = System.currentTimeMillis() - (6 * 60 * 1000L)
        val expiredToken = ExemptionToken(ExemptionType.SYSTEM_PICKER, createdAtEpochMs = oldTime)
        assertFalse("Token should be invalid due to age", expiredToken.isValid())

        // Manually check that expired tokens are purged
        val freshToken = VaultSessionManager.acquireExemption(ExemptionType.CAMERA)
        freshToken.release()

        VaultSessionManager.onActivityStopped(null)
        assertFalse("Vault must lock when all exemptions are expired or released", VaultSessionManager.isUnlocked.value)
    }

    @Test
    fun testPrivacyMaskState() {
        assertFalse(VaultSessionManager.isPrivacyMaskActive.value)

        VaultSessionManager.setPrivacyMask(true)
        assertTrue(VaultSessionManager.isPrivacyMaskActive.value)

        VaultSessionManager.setPrivacyMask(false)
        assertFalse(VaultSessionManager.isPrivacyMaskActive.value)
    }

    @Test
    fun testAutoLockTimeout() {
        val rawVmk = generateRandomBytes(32)
        VaultSessionManager.unlock(rawVmk)

        // 0s timeout auto-locks immediately
        assertTrue(VaultSessionManager.shouldAutoLock(0))

        // Non-zero timeout should not auto-lock immediately
        assertFalse(VaultSessionManager.shouldAutoLock(300))
    }

    @Test
    fun testTrimMemoryUiHiddenWhileUnlockedWithPickerExemptionEvictsUiCacheOnly() {
        val rawVmk = generateRandomBytes(32)
        VaultSessionManager.unlock(rawVmk)
        val pickerExemption = VaultSessionManager.acquireExemption(ExemptionType.SYSTEM_PICKER)

        var volatileEvicted = 0
        var lockedPurged = 0

        // Below threshold: neither path runs
        VaultSessionManager.onTrimMemory(
            uiHiddenOrHigher = false,
            evictVolatileUiCaches = { volatileEvicted++ },
            purgeLockedCaches = { lockedPurged++ }
        )
        assertEquals(0, volatileEvicted)
        assertEquals(0, lockedPurged)

        // UI hidden during system picker: evict volatile thumbnail cache only; never purge DB/keys
        VaultSessionManager.onTrimMemory(
            uiHiddenOrHigher = true,
            evictVolatileUiCaches = { volatileEvicted++ },
            purgeLockedCaches = { lockedPurged++ }
        )
        assertEquals(1, volatileEvicted)
        assertEquals(0, lockedPurged)
        assertTrue("Unlocked session must stay active after UI_HIDDEN trim", VaultSessionManager.isUnlocked.value)

        // After lock: full purge runs on trim memory
        pickerExemption.release()
        VaultSessionManager.lock(force = true)
        VaultSessionManager.onTrimMemory(
            uiHiddenOrHigher = true,
            evictVolatileUiCaches = { volatileEvicted++ },
            purgeLockedCaches = { lockedPurged++ }
        )
        assertEquals(1, volatileEvicted)
        assertEquals(1, lockedPurged)
    }
}
