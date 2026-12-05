package com.obscura.gallery.core.crypto

import com.obscura.gallery.core.keystore.KeystoreManager
import com.obscura.gallery.core.session.VaultSessionManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class VaultContainerManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var manager: VaultContainerManager
    private val fastParams = Argon2KeyDerivation.Argon2Params(iterations = 1, memoryKiB = 64, parallelism = 1)
    private val deviceSecret = ByteArray(32) { (it + 1).toByte() }

    @Before
    fun setup() {
        manager = VaultContainerManager(tempFolder.newFolder("vaults"))
        VaultSessionManager.lock(force = true)
    }

    @After
    fun teardown() {
        VaultSessionManager.lock(force = true)
    }

    @Test
    fun testDecoyConfigurationRemovalAndVaultSwitchingIsolation() {
        val primaryPin = "749261".toCharArray()
        val initialDecoyPlaceholder = "placeholder-secret-32".toCharArray()
        manager.initializeVaults(primaryPin, initialDecoyPlaceholder, deviceSecret, fastParams)

        val primaryUnlock = manager.unlock(primaryPin, deviceSecret) as VaultContainerManager.UnlockResult.Success
        assertTrue(primaryUnlock.isPrimary)
        assertEquals(VaultContainerManager.VAULT_PRIMARY_DIR, primaryUnlock.vaultDirName)
        assertFalse(manager.isUserDecoyConfigured(primaryUnlock.vmk))

        // Session unlocks primary without decoy mode
        VaultSessionManager.unlock(primaryUnlock.vmk.copyOf(), isDecoy = !primaryUnlock.isPrimary)
        assertFalse(VaultSessionManager.isDecoyMode.value)

        // Setting a user decoy marks encrypted meta flag and opens vault_1 with distinct VMK
        val userDecoyPin = "938172".toCharArray()
        manager.configureDecoyPasscode(
            newDecoyPasscode = userDecoyPin,
            keystoreSecret = deviceSecret,
            params = fastParams,
            primaryVmk = primaryUnlock.vmk
        )
        assertTrue(manager.isUserDecoyConfigured(primaryUnlock.vmk))

        // Plausible deniability: meta files remain identical in name and byte size across vault_0 and vault_1
        val vaultsRoot = File(tempFolder.root, "vaults")
        val meta0 = File(File(vaultsRoot, VaultContainerManager.VAULT_PRIMARY_DIR), VaultContainerManager.VAULT_META_FILE_NAME)
        val meta1 = File(File(vaultsRoot, VaultContainerManager.VAULT_DECOY_DIR), VaultContainerManager.VAULT_META_FILE_NAME)
        assertEquals(meta0.length(), meta1.length())

        // Switch to decoy session -> opens vault_1 strictly
        val decoyUnlock = manager.unlock(userDecoyPin, deviceSecret) as VaultContainerManager.UnlockResult.Success
        assertFalse(decoyUnlock.isPrimary)
        assertEquals(VaultContainerManager.VAULT_DECOY_DIR, decoyUnlock.vaultDirName)
        assertFalse(primaryUnlock.vmk.contentEquals(decoyUnlock.vmk))
        assertNotEquals(primaryUnlock.vaultDirName, decoyUnlock.vaultDirName)

        VaultSessionManager.unlock(decoyUnlock.vmk.copyOf(), isDecoy = true)
        assertTrue(VaultSessionManager.isDecoyMode.value)

        // Switching back to primary opens vault_0 strictly
        val rePrimary = manager.unlock(primaryPin, deviceSecret) as VaultContainerManager.UnlockResult.Success
        assertTrue(rePrimary.isPrimary)
        assertEquals(VaultContainerManager.VAULT_PRIMARY_DIR, rePrimary.vaultDirName)
        VaultSessionManager.unlock(rePrimary.vmk.copyOf(), isDecoy = false)
        assertFalse(VaultSessionManager.isDecoyMode.value)

        // Removing decoy revokes old decoy PIN and clears primary decoy-configured marker
        manager.removeDecoyPasscode(rePrimary.vmk, deviceSecret, fastParams)
        assertFalse(manager.isUserDecoyConfigured(rePrimary.vmk))

        val postRemovalDecoyAttempt = manager.unlock(userDecoyPin, deviceSecret)
        assertTrue(postRemovalDecoyAttempt is VaultContainerManager.UnlockResult.Failure)

        // Primary still unlocks cleanly
        val postRemovalPrimary = manager.unlock(primaryPin, deviceSecret)
        assertTrue(postRemovalPrimary is VaultContainerManager.UnlockResult.Success && postRemovalPrimary.isPrimary)
    }

    @Test
    fun testVaultIdentityMismatchPreventsCrossVaultBiometricAcceptance() {
        val keystoreManager = KeystoreManager()
        val idBytes = VaultContainerManager.VAULT_PRIMARY_DIR.toByteArray(Charsets.UTF_8)
        val validPayload = ByteArray(33 + idBytes.size).apply {
            this[32] = 0x01
            System.arraycopy(idBytes, 0, this, 33, idBytes.size)
        }
        assertTrue(keystoreManager.isValidPrimaryBiometricPayload(validPayload, VaultContainerManager.VAULT_PRIMARY_DIR))
        assertFalse(keystoreManager.isValidPrimaryBiometricPayload(validPayload, VaultContainerManager.VAULT_DECOY_DIR))
    }
}
