package com.obscura.gallery.core.upgrade

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LegacyInstallDetectorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var filesDir: File
    private lateinit var noBackupDir: File
    private val memoryPrefs = mutableSetOf<String>()

    @Before
    fun setUp() {
        filesDir = tempFolder.newFolder("files")
        noBackupDir = tempFolder.newFolder("no_backup")
        memoryPrefs.clear()
    }

    @Test
    fun testFreshInstallReportsNoLegacyV1() {
        assertFalse(
            LegacyInstallDetector.isLegacyV1Detected(
                filesDir = filesDir,
                noBackupDir = noBackupDir,
                prefsContains = { memoryPrefs.contains(it) }
            )
        )
    }

    @Test
    fun testLegacyCatalogFileTriggersDetection() {
        val vaultDir = File(filesDir, "vault").apply { mkdirs() }
        File(vaultDir, "catalog.enc").writeText("legacy encrypted content")

        assertTrue(
            "Presence of catalog.enc must trigger v1 detection",
            LegacyInstallDetector.isLegacyV1Detected(
                filesDir = filesDir,
                noBackupDir = noBackupDir,
                prefsContains = { memoryPrefs.contains(it) }
            )
        )
    }

    @Test
    fun testLegacyPreferencesTriggerDetection() {
        memoryPrefs.add("vault_salt")
        memoryPrefs.add("verification_hash")

        assertTrue(
            "Presence of legacy auth prefs must trigger v1 detection",
            LegacyInstallDetector.isLegacyV1Detected(
                filesDir = filesDir,
                noBackupDir = noBackupDir,
                prefsContains = { memoryPrefs.contains(it) }
            )
        )
    }

    @Test
    fun testEraseLegacyDataClearsFilesAndPrefs() {
        val vaultDir = File(filesDir, "vault").apply { mkdirs() }
        val catalog = File(vaultDir, "catalog.enc").apply { writeText("dummy") }
        memoryPrefs.add("vault_salt")
        memoryPrefs.add("verification_hash")

        assertTrue(catalog.exists())
        assertTrue(
            LegacyInstallDetector.isLegacyV1Detected(
                filesDir = filesDir,
                noBackupDir = noBackupDir,
                prefsContains = { memoryPrefs.contains(it) }
            )
        )

        val erased = LegacyInstallDetector.eraseLegacyV1Data(
            filesDir = filesDir,
            clearPrefs = {
                memoryPrefs.remove("vault_salt")
                memoryPrefs.remove("verification_hash")
            }
        )
        assertTrue(erased)

        assertFalse("vault directory must be deleted", vaultDir.exists())
        assertFalse("legacy salt pref must be removed", memoryPrefs.contains("vault_salt"))
        assertFalse("legacy hash pref must be removed", memoryPrefs.contains("verification_hash"))
        assertFalse(
            "Legacy v1 should no longer be detected after erase",
            LegacyInstallDetector.isLegacyV1Detected(
                filesDir = filesDir,
                noBackupDir = noBackupDir,
                prefsContains = { memoryPrefs.contains(it) }
            )
        )
    }

    @Test
    fun testV2VaultHeaderPreventsFalsePositive() {
        File(noBackupDir, "vault_v2.header").writeText("v2 header")

        // Even if some lingering pref key existed:
        memoryPrefs.add("vault_salt")

        assertFalse(
            "V2 header existence must prevent v1 false positive",
            LegacyInstallDetector.isLegacyV1Detected(
                filesDir = filesDir,
                noBackupDir = noBackupDir,
                prefsContains = { memoryPrefs.contains(it) }
            )
        )
    }
}
