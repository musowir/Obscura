package com.obscura.gallery.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.SecureRandom

class IntruderLogManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun lockedSealingAndPrimaryKeyDecryptionRoundTrip() {
        val sealDir = tempFolder.newFolder("seal")
        val eventsDir = tempFolder.newFolder("events")

        val primaryVmk = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val decoyVmk = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val primaryLogKey = KeyHierarchy.deriveSubkeys(primaryVmk).intruderLogKey
        val decoyLogKey = KeyHierarchy.deriveSubkeys(decoyVmk).intruderLogKey

        IntruderLogManager.ensureSealingKeys(sealDir, primaryLogKey)

        // Capture intruder event while locked (only sealDir public key used)
        val fakeSelfie = "JPEG_SELFIE_SECRET_PIXELS_XYZ".toByteArray()
        val written = IntruderLogManager.sealIntruderEvent(
            sealDir = sealDir,
            eventsDir = eventsDir,
            attemptCount = 4,
            photoBytes = fakeSelfie,
            timestamp = 1764500000000L
        )
        assertNotNull(written)

        // Ensure no plaintext photo appears on disk
        val diskBytes = written!!.readBytes()
        assertFalse(String(diskBytes, Charsets.ISO_8859_1).contains("JPEG_SELFIE_SECRET"))

        // Primary session decrypts all intruder events
        val primaryEvents = IntruderLogManager.loadIntruderEvents(sealDir, eventsDir, primaryLogKey)
        assertEquals(1, primaryEvents.size)
        assertEquals(4, primaryEvents[0].attemptCount)
        assertEquals(1764500000000L, primaryEvents[0].timestamp)
        assertArrayEquals(fakeSelfie, primaryEvents[0].photoBytes)

        // Decoy session key cannot unwrap private sealing key or decrypt events
        val decoyAttempt = try {
            IntruderLogManager.loadIntruderEvents(sealDir, eventsDir, decoyLogKey)
        } catch (_: Exception) {
            emptyList()
        }
        assertTrue(decoyAttempt.isEmpty())
    }
}
