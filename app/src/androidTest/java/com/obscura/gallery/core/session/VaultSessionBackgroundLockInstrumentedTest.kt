package com.obscura.gallery.core.session

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.security.SecureRandom

/**
 * Instrumented check verifying background lock clears keys within <1 second while honoring exemptions.
 */
@RunWith(AndroidJUnit4::class)
class VaultSessionBackgroundLockInstrumentedTest {

    @Test
    fun backgroundStopZeroizesKeyMaterialImmediatelyUnlessExempted() {
        val rawVmk = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val material = VaultKeyMaterial(rawVmk)

        VaultSessionManager.unlock(material, isDecoy = false)
        assertTrue(VaultSessionManager.isUnlocked.value)
        assertNotNull(VaultSessionManager.keyMaterial)

        // Exemption prevents lock while external picker / document UI is active
        val exemption = VaultSessionManager.acquireExemption(ExemptionType.SYSTEM_PICKER)
        VaultSessionManager.onActivityStopped(null)
        assertTrue("Active exemption must preserve session", VaultSessionManager.isUnlocked.value)

        // Release exemption and background again -> must lock and wipe immediately (<1s)
        exemption.release()
        val startMs = System.currentTimeMillis()
        VaultSessionManager.onActivityStopped(null)
        val elapsedMs = System.currentTimeMillis() - startMs

        assertFalse("Vault must lock immediately on background stop", VaultSessionManager.isUnlocked.value)
        assertNull("Key material reference must be cleared", VaultSessionManager.keyMaterial)
        assertTrue("All internal VMK/subkey buffers must be zeroized", material.isZeroized())
        assertTrue("Lock and zeroization took ${elapsedMs}ms (>1000ms limit)", elapsedMs < 1000L)
    }
}
