package com.obscura.gallery.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.AEADBadTagException

class KeySlotHierarchyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val fastParams = Argon2KeyDerivation.FAST_TEST_PARAMS
    private val secureRandom = SecureRandom()

    private lateinit var testBaseDir: File

    @Before
    fun setUp() {
        testBaseDir = tempFolder.newFolder("vault_test_root")
    }

    @Test
    fun testWrapAndUnwrapRoundTrip() {
        val passcode = "CorrectPass123!".toCharArray()
        val keystoreSecret = ByteArray(32).also { secureRandom.nextBytes(it) }

        val (header, originalVmk) = VaultKeyHeader.createNewVault(
            passcode = passcode,
            keystoreSecret = keystoreSecret,
            params = fastParams
        )

        val (slotId, unwrappedVmk) = header.unwrapAny(passcode, keystoreSecret)
        assertEquals(0, slotId)
        assertArrayEquals("Unwrapped VMK must match original VMK", originalVmk, unwrappedVmk)
    }

    @Test
    fun testWrongPasscodeFailsWithBadTag() {
        val passcode = "InitialPasscode123".toCharArray()
        val wrongPasscode = "IncorrectPasscode999".toCharArray()

        val (header, _) = VaultKeyHeader.createNewVault(
            passcode = passcode,
            keystoreSecret = null,
            params = fastParams
        )

        try {
            header.unwrapAny(wrongPasscode, null)
            fail("Unwrapping with a wrong passcode must throw AEADBadTagException")
        } catch (_: AEADBadTagException) {
            // Expected
        }
    }

    @Test
    fun testWrongKeystoreSecretFailsWithBadTag() {
        val passcode = "DualFactorPass#1".toCharArray()
        val correctKeystoreSecret = ByteArray(32).also { secureRandom.nextBytes(it) }
        val wrongKeystoreSecret = ByteArray(32).also { secureRandom.nextBytes(it) }

        val (header, _) = VaultKeyHeader.createNewVault(
            passcode = passcode,
            keystoreSecret = correctKeystoreSecret,
            params = fastParams
        )

        try {
            header.unwrapAny(passcode, wrongKeystoreSecret)
            fail("Unwrapping with wrong keystore secret must throw AEADBadTagException")
        } catch (_: AEADBadTagException) {
            // Expected
        }
    }

    @Test
    fun testSingleBitTamperCausesAuthenticationFailure() {
        val passcode = "TamperCheck77".toCharArray()
        val (header, _) = VaultKeyHeader.createNewVault(
            passcode = passcode,
            keystoreSecret = null,
            params = fastParams
        )

        val slot = header.slots[0]

        // 1. Tamper single bit in salt
        val tamperedSalt = slot.salt.copyOf()
        tamperedSalt[0] = (tamperedSalt[0].toInt() xor 0x01).toByte()
        val slotTamperedSalt = slot.copy(salt = tamperedSalt)
        try {
            slotTamperedSalt.unwrapVmk(passcode, null)
            fail("Tampered salt must fail authentication")
        } catch (_: AEADBadTagException) {}

        // 2. Tamper single bit in IV
        val tamperedIv = slot.iv.copyOf()
        tamperedIv[0] = (tamperedIv[0].toInt() xor 0x01).toByte()
        val slotTamperedIv = slot.copy(iv = tamperedIv)
        try {
            slotTamperedIv.unwrapVmk(passcode, null)
            fail("Tampered IV must fail authentication")
        } catch (_: AEADBadTagException) {}

        // 3. Tamper single bit in wrapped VMK ciphertext
        val tamperedCipher = slot.wrappedVmk.copyOf()
        tamperedCipher[tamperedCipher.size - 1] = (tamperedCipher[tamperedCipher.size - 1].toInt() xor 0x01).toByte()
        val slotTamperedCipher = slot.copy(wrappedVmk = tamperedCipher)
        try {
            slotTamperedCipher.unwrapVmk(passcode, null)
            fail("Tampered ciphertext must fail authentication")
        } catch (_: AEADBadTagException) {}
    }

    @Test
    fun testChangePasscodeRewrapsOnlySlotMediaUntouched() {
        val oldPasscode = "OldPasscode#44".toCharArray()
        val newPasscode = "NewPasscode#99".toCharArray()

        val (header, originalVmk) = VaultKeyHeader.createNewVault(
            passcode = oldPasscode,
            keystoreSecret = null,
            params = fastParams
        )

        // 1. Establish original derived keys and wrap a per-file key
        val originalSubkeys = KeyHierarchy.deriveSubkeys(originalVmk)
        val fileKey = KeyHierarchy.generateFileKey()
        val mediaId = "media-photo-001"
        val wrappedFileKey = KeyHierarchy.wrapFileKey(originalSubkeys.blobWrapKey, fileKey, mediaId)

        // 2. Change passcode for slot 0
        val updatedHeader = header.changeSlotPasscode(
            slotId = 0,
            oldPasscode = oldPasscode,
            newPasscode = newPasscode,
            keystoreSecret = null,
            newParams = fastParams
        )

        // 3. Verify old passcode no longer works
        try {
            updatedHeader.unwrapAny(oldPasscode, null)
            fail("Old passcode must fail after passcode change")
        } catch (_: AEADBadTagException) {}

        // 4. Verify new passcode unwraps the exact same VMK
        val (_, unwrappedVmkAfterChange) = updatedHeader.unwrapAny(newPasscode, null)
        assertArrayEquals("VMK must remain unchanged after slot re-wrap", originalVmk, unwrappedVmkAfterChange)

        // 5. Verify derived subkeys and per-file decryptability are untouched
        val newSubkeys = KeyHierarchy.deriveSubkeys(unwrappedVmkAfterChange)
        assertArrayEquals("Blob wrap key must be identical", originalSubkeys.blobWrapKey, newSubkeys.blobWrapKey)
        assertArrayEquals("SQLCipher passphrase must be identical", originalSubkeys.sqlCipherPassphrase, newSubkeys.sqlCipherPassphrase)

        val unwrappedFileKey = KeyHierarchy.unwrapFileKey(newSubkeys.blobWrapKey, wrappedFileKey, mediaId)
        assertArrayEquals("File key must remain decryptable without re-encrypting media", fileKey, unwrappedFileKey)
    }

    @Test
    fun testAddSlotUnwrapsSameVmk() {
        val primaryPasscode = "PrimaryPasscode11".toCharArray()
        val recoveryPasscode = "RecoveryPasscode88".toCharArray()

        val (header, originalVmk) = VaultKeyHeader.createNewVault(
            passcode = primaryPasscode,
            keystoreSecret = null,
            params = fastParams
        )

        val headerWithRecovery = header.addSlot(
            slotId = 1,
            slotType = KeySlot.TYPE_RECOVERY_KEY,
            vmk = originalVmk,
            passcodeOrKey = recoveryPasscode,
            keystoreSecret = null,
            params = fastParams
        )

        assertEquals(2, headerWithRecovery.slots.size)

        // Test slot 0 unwrap
        val (slot0, vmk0) = headerWithRecovery.unwrapAny(primaryPasscode, null)
        assertEquals(0, slot0)
        assertArrayEquals(originalVmk, vmk0)

        // Test slot 1 unwrap
        val (slot1, vmk1) = headerWithRecovery.unwrapAny(recoveryPasscode, null)
        assertEquals(1, slot1)
        assertArrayEquals(originalVmk, vmk1)
    }

    @Test
    fun testDecoyAndPrimaryCannotUnlockEachOther() {
        val manager = VaultContainerManager(testBaseDir)
        val primaryPasscode = "PrimaryVaultPass#1".toCharArray()
        val decoyPasscode = "DecoyVaultPass#2".toCharArray()

        manager.initializeVaults(
            primaryPasscode = primaryPasscode,
            decoyPasscode = decoyPasscode,
            keystoreSecret = null,
            params = fastParams
        )

        assertTrue("Manager should report initialized", manager.isInitialized())

        // Unlock with primary passcode
        val primaryUnlock = manager.unlock(primaryPasscode, null)
        assertTrue("Unlock with primary passcode should succeed", primaryUnlock is VaultContainerManager.UnlockResult.Success)
        val primarySuccess = primaryUnlock as VaultContainerManager.UnlockResult.Success
        assertTrue("Primary unlock should flag isPrimary=true", primarySuccess.isPrimary)
        assertEquals(VaultContainerManager.VAULT_PRIMARY_DIR, primarySuccess.vaultDirName)

        // Unlock with decoy passcode
        val decoyUnlock = manager.unlock(decoyPasscode, null)
        assertTrue("Unlock with decoy passcode should succeed", decoyUnlock is VaultContainerManager.UnlockResult.Success)
        val decoySuccess = decoyUnlock as VaultContainerManager.UnlockResult.Success
        assertFalse("Decoy unlock should flag isPrimary=false", decoySuccess.isPrimary)
        assertEquals(VaultContainerManager.VAULT_DECOY_DIR, decoySuccess.vaultDirName)

        // Confirm VMKs are completely distinct random keys
        assertFalse("Primary and Decoy VMKs must be completely independent", primarySuccess.vmk.contentEquals(decoySuccess.vmk))

        // Confirm wrong passcode fails completely
        val wrongUnlock = manager.unlock("TotallyWrongPasscode#99".toCharArray(), null)
        assertTrue("Wrong passcode should fail", wrongUnlock is VaultContainerManager.UnlockResult.Failure)
    }

    @Test
    fun testOnDiskHeaderContainsNoDecoyField() {
        val manager = VaultContainerManager(testBaseDir)
        val primaryPasscode = "PrimaryPassSecret".toCharArray()
        val decoyPasscode = "DecoyPassSecret".toCharArray()

        manager.initializeVaults(
            primaryPasscode = primaryPasscode,
            decoyPasscode = decoyPasscode,
            keystoreSecret = null,
            params = fastParams
        )

        val primaryHeaderFile = File(File(testBaseDir, VaultContainerManager.VAULT_PRIMARY_DIR), VaultContainerManager.HEADER_FILE_NAME)
        val decoyHeaderFile = File(File(testBaseDir, VaultContainerManager.VAULT_DECOY_DIR), VaultContainerManager.HEADER_FILE_NAME)

        assertTrue(primaryHeaderFile.exists())
        assertTrue(decoyHeaderFile.exists())

        val primaryBytes = primaryHeaderFile.readBytes()
        val decoyBytes = decoyHeaderFile.readBytes()

        // Verify headers are valid VaultKeyHeader
        val parsedPrimary = VaultKeyHeader.deserialize(primaryBytes)
        val parsedDecoy = VaultKeyHeader.deserialize(decoyBytes)

        assertNotNull(parsedPrimary)
        assertNotNull(parsedDecoy)
        assertEquals(VaultKeyHeader.CURRENT_VERSION, parsedPrimary.version)
        assertEquals(VaultKeyHeader.CURRENT_VERSION, parsedDecoy.version)

        // Verify that the strings "decoy" or "primary" NEVER appear in the raw binary bytes of either file!
        val primaryRawText = String(primaryBytes, StandardCharsets.ISO_8859_1).lowercase()
        val decoyRawText = String(decoyBytes, StandardCharsets.ISO_8859_1).lowercase()

        assertFalse("On-disk header must never contain the word 'decoy'", primaryRawText.contains("decoy"))
        assertFalse("On-disk header must never contain the word 'decoy'", decoyRawText.contains("decoy"))
        assertFalse("On-disk header must never contain the word 'primary'", primaryRawText.contains("primary"))
        assertFalse("On-disk header must never contain the word 'primary'", decoyRawText.contains("primary"))
    }

    @Test
    fun testPerFileKeyEnvelopeEncryption() {
        val blobWrapKey = ByteArray(32).also { secureRandom.nextBytes(it) }
        val fileKey = KeyHierarchy.generateFileKey()
        val mediaId = "media-item-uuid-789"

        val wrapped = KeyHierarchy.wrapFileKey(blobWrapKey, fileKey, mediaId)
        val unwrapped = KeyHierarchy.unwrapFileKey(blobWrapKey, wrapped, mediaId)

        assertArrayEquals("Unwrapped file key must match original", fileKey, unwrapped)

        // Test serialization of wrapped key
        val serialized = wrapped.toByteArray()
        val deserialized = KeyHierarchy.WrappedFileKey.fromByteArray(serialized)
        assertEquals(wrapped, deserialized)

        // Substitution attack test: attempting to unwrap using another file's mediaId must fail
        val attackerMediaId = "media-item-uuid-substitution-attack"
        try {
            KeyHierarchy.unwrapFileKey(blobWrapKey, wrapped, attackerMediaId)
            fail("Unwrapping with a mismatched mediaId AAD must throw AEADBadTagException")
        } catch (_: AEADBadTagException) {
            // Expected
        }
    }

    @Test
    fun testCopiedHeaderCannotOpenWithoutOriginatingDeviceSecret() {
        val manager = VaultContainerManager(testBaseDir)
        val deviceSecretA = ByteArray(32) { (it + 1).toByte() }
        val deviceSecretB = ByteArray(32) { (it + 99).toByte() }
        val pin = "739104".toCharArray()
        val decoyPin = "849261".toCharArray()

        manager.initializeVaults(
            primaryPasscode = pin,
            decoyPasscode = decoyPin,
            keystoreSecret = deviceSecretA,
            params = fastParams
        )

        val valid = manager.unlock(pin, keystoreSecret = deviceSecretA)
        assertTrue("Unlock with originating device secret should succeed", valid is VaultContainerManager.UnlockResult.Success)

        val withoutSecret = manager.unlock(pin, keystoreSecret = null)
        assertTrue("Header must reject correct PIN without device secret", withoutSecret is VaultContainerManager.UnlockResult.Failure)

        val wrongDevice = manager.unlock(pin, keystoreSecret = deviceSecretB)
        assertTrue("Header must reject correct PIN on another device", wrongDevice is VaultContainerManager.UnlockResult.Failure)
    }

    @Test
    fun testCorruptHeaderRecoversFromVerifiedBackupCopy() {
        val manager = VaultContainerManager(testBaseDir)
        val deviceSecret = ByteArray(32) { (it * 3).toByte() }
        val pin = "739104".toCharArray()
        val decoyPin = "849261".toCharArray()

        manager.initializeVaults(
            primaryPasscode = pin,
            decoyPasscode = decoyPin,
            keystoreSecret = deviceSecret,
            params = fastParams
        )

        val primaryDir = manager.getVaultDir(isPrimary = true)
        val headerFile = File(primaryDir, VaultContainerManager.HEADER_FILE_NAME)
        val backupFile = File(primaryDir, VaultContainerManager.HEADER_BACKUP_FILE_NAME)
        assertTrue("Verified header.bak must exist after writeHeader", backupFile.exists())

        // Simulate crash/truncation corrupting primary header.bin
        headerFile.writeBytes(byteArrayOf(0x00, 0x01, 0x02))

        val recovered = manager.unlock(pin, keystoreSecret = deviceSecret)
        assertTrue("Corrupt header.bin must recover automatically from header.bak", recovered is VaultContainerManager.UnlockResult.Success)
        val repairedHeader = manager.readHeader(primaryDir)
        assertNotNull("Primary header.bin must be repaired after fallback recovery", repairedHeader)
    }
}
