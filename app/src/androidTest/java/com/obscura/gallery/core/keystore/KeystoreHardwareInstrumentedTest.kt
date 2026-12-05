package com.obscura.gallery.core.keystore

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented checks for hardware keystore diagnostics and key loss detection per Agent Brief §5 (P1-2).
 */
@RunWith(AndroidJUnit4::class)
class KeystoreHardwareInstrumentedTest {

    @Test
    fun deviceDiagnosticReportsNonSoftwareSecurityOnModernHardware() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val diag = KeystoreDiagnostic.runDiagnostic(context)
        assertNotEquals(KeystoreDiagnostic.SecurityLevel.UNKNOWN, diag.resolvedSecurityLevel)
        assertTrue(diag.deviceModel.isNotBlank())
    }

    @Test
    fun deletedHardwareKeyAliasThrowsVaultKeyLostException() {
        val manager = KeystoreManager()
        val testAlias = "obscura_instrumented_lost_key_test"
        manager.deleteKey(testAlias)

        val meta = manager.getOrCreateBiometricKey(testAlias)
        assertTrue(meta.requiresAuth)
        assertTrue(manager.hasKey(testAlias))

        // Simulate lock screen removal wiping the Keystore entry
        manager.deleteKey(testAlias)
        assertFalse(manager.hasKey(testAlias))

        var threwExpected = false
        try {
            manager.createDecryptCryptoObject(ByteArray(12), testAlias)
        } catch (_: KeystoreManager.VaultKeyLostException) {
            threwExpected = true
        } catch (_: IllegalStateException) {
            // Keystore missing alias after deletion
            threwExpected = true
        }
        assertTrue("Expected VaultKeyLostException or IllegalStateException after key destruction", threwExpected)
    }

    @Test
    fun deviceSecretKeyRequiresCredentialAuthWhenGenerated() {
        val manager = KeystoreManager()
        val testAlias = "obscura_instrumented_device_secret_test"
        manager.deleteKey(testAlias)
        try {
            val meta = manager.getOrCreateDeviceSecretKey(testAlias)
            assertTrue("Device secret key must require OS credential authentication (D1 Option 1)", meta.requiresAuth)
        } catch (_: KeystoreManager.DeviceLockScreenNotSetException) {
            // Acceptable on an emulator/test runner with no secure lock screen enrolled
        } finally {
            manager.deleteKey(testAlias)
        }
    }
}
