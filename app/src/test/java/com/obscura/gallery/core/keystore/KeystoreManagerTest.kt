package com.obscura.gallery.core.keystore

import android.security.keystore.KeyPermanentlyInvalidatedException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.security.UnrecoverableKeyException

class KeystoreManagerTest {

    @Test
    fun testVaultKeyLostExceptionEncapsulation() {
        val originalEx = KeyPermanentlyInvalidatedException("Hardware key invalidated by OS")
        val keyLost = KeystoreManager.VaultKeyLostException(cause = originalEx)

        assertNotNull(keyLost.cause)
        assertTrue(keyLost.cause is KeyPermanentlyInvalidatedException)
        assertTrue(keyLost.message!!.contains("permanently invalidated"))
    }

    @Test
    fun testUnrecoverableKeyExceptionMapping() {
        val unrecoverable = UnrecoverableKeyException("Key not found or deleted")
        val keyLost = KeystoreManager.VaultKeyLostException(
            message = "Hardware key is unrecoverable (lock screen was likely modified)",
            cause = unrecoverable
        )

        assertNotNull(keyLost.cause)
        assertTrue(keyLost.cause is UnrecoverableKeyException)
        assertTrue(keyLost.message!!.contains("unrecoverable"))
    }

    @Test
    fun testWrappedKeystoreSecretDataClass() {
        val iv = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12)
        val ciphertext = byteArrayOf(42, 43, 44, 45, 46)

        val secret1 = KeystoreManager.WrappedKeystoreSecret(iv, ciphertext)
        val secret2 = KeystoreManager.WrappedKeystoreSecret(iv.copyOf(), ciphertext.copyOf())

        assertEquals(secret1, secret2)
        assertEquals(secret1.hashCode(), secret2.hashCode())
        assertArrayEquals(iv, secret1.iv)
        assertArrayEquals(ciphertext, secret1.ciphertext)
    }

    @Test
    fun testDiagnosticResultToMarkdown() {
        val result = KeystoreDiagnostic.DiagnosticResult(
            deviceModel = "vivo I2217 (iQOO Neo 9 Pro)",
            androidVersion = 34,
            hasStrongBoxFeature = false,
            strongBoxProbeSuccess = false,
            resolvedSecurityLevel = KeystoreDiagnostic.SecurityLevel.TRUSTED_ENVIRONMENT,
            biometricStatus = "BIOMETRIC_SUCCESS",
            biometricStrongEnrolled = true,
            details = "Fallback AES-256 key generated in Trusted Execution Environment (TEE)."
        )

        val markdown = result.toMarkdown()
        assertTrue(markdown.contains("iQOO Neo 9 Pro"))
        assertTrue(markdown.contains("TRUSTED_ENVIRONMENT"))
        assertTrue(markdown.contains("BIOMETRIC_SUCCESS"))
        assertTrue(markdown.contains("Fallback AES-256 key generated in Trusted Execution Environment"))
    }

    @Test
    fun testPrimaryBiometricPayloadRoleVerification() {
        val manager = KeystoreManager()
        val idBytes = KeystoreManager.DEFAULT_PRIMARY_VAULT_IDENTITY.toByteArray(Charsets.UTF_8)
        val validPayload = ByteArray(33 + idBytes.size).apply {
            this[32] = 0x01
            System.arraycopy(idBytes, 0, this, 33, idBytes.size)
        }
        val wrongVaultIdBytes = "vault_1".toByteArray(Charsets.UTF_8)
        val wrongVaultPayload = ByteArray(33 + wrongVaultIdBytes.size).apply {
            this[32] = 0x01
            System.arraycopy(wrongVaultIdBytes, 0, this, 33, wrongVaultIdBytes.size)
        }
        val legacyUnbound = ByteArray(33).apply { this[32] = 0x01 }
        val tamperedRole = validPayload.copyOf().apply {
            this[32] = 0x02
        }

        assertTrue(manager.isValidPrimaryBiometricPayload(validPayload, KeystoreManager.DEFAULT_PRIMARY_VAULT_IDENTITY))
        assertFalse(manager.isValidPrimaryBiometricPayload(wrongVaultPayload, KeystoreManager.DEFAULT_PRIMARY_VAULT_IDENTITY))
        assertFalse(manager.isValidPrimaryBiometricPayload(legacyUnbound, KeystoreManager.DEFAULT_PRIMARY_VAULT_IDENTITY))
        assertFalse(manager.isValidPrimaryBiometricPayload(tamperedRole, KeystoreManager.DEFAULT_PRIMARY_VAULT_IDENTITY))
    }

    @Test
    fun testDeviceSecretAuthPolicyBindsCredentialWithoutBiometricEnrollmentInvalidation() {
        val api34 = KeystoreManager.deviceSecretAuthPolicy(34)
        assertTrue(api34.requireUserAuth)
        assertEquals(KeystoreManager.DEVICE_SECRET_AUTH_WINDOW_SECONDS, api34.timeoutSeconds)
        assertTrue(api34.allowDeviceCredential)
        assertTrue(api34.allowBiometricStrong)
        assertFalse(api34.invalidateOnBiometricEnrollment)

        val api29 = KeystoreManager.deviceSecretAuthPolicy(29)
        assertTrue(api29.requireUserAuth)
        assertEquals(KeystoreManager.DEVICE_SECRET_AUTH_WINDOW_SECONDS, api29.timeoutSeconds)
        assertTrue(api29.allowDeviceCredential)
        assertFalse(api29.allowBiometricStrong)
        assertFalse(api29.invalidateOnBiometricEnrollment)
    }

    @Test
    fun testUnsecureLockScreenRejectedOnSetupAndExistingVault() {
        val manager = KeystoreManager()
        try {
            manager.unwrapOrCreateDeviceSecret(
                wrappedBytes = null,
                ivBytes = null,
                onPersistNewWrapped = {},
                isDeviceSecure = false
            )
            fail("Expected DeviceLockScreenNotSetException during fresh setup without lock screen")
        } catch (_: KeystoreManager.DeviceLockScreenNotSetException) {
            // Expected
        }

        try {
            manager.unwrapOrCreateDeviceSecret(
                wrappedBytes = byteArrayOf(1, 2, 3),
                ivBytes = byteArrayOf(4, 5, 6),
                onPersistNewWrapped = {},
                isDeviceSecure = false
            )
            fail("Expected VaultKeyLostException when lock screen removed for existing vault")
        } catch (_: KeystoreManager.VaultKeyLostException) {
            // Expected
        }
    }
}
