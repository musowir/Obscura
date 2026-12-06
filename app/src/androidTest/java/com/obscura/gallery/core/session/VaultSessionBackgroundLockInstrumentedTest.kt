package com.obscura.gallery.core.session

import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.obscura.gallery.ObscuraApp
import com.obscura.gallery.core.crypto.Argon2KeyDerivation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom

/**
 * Instrumented check verifying background lock clears keys within <1 second while honoring exemptions,
 * and UI-hidden trim memory during an active system picker does not close catalogDb.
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

    @Test
    fun trimMemoryUiHiddenDuringSystemPickerKeepsCatalogOpenForImport() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ObscuraApp
        val fastParams = Argon2KeyDerivation.Argon2Params(iterations = 1, memoryKiB = 1024, parallelism = 1)
        val vmk = ByteArray(32).also { SecureRandom().nextBytes(it) }
        app.containerManager.let { cm ->
            if (!cm.isInitialized()) {
                cm.initializeVaults("482910".toCharArray(), "918273".toCharArray(), params = fastParams)
            }
        }
        VaultSessionManager.unlock(vmk, isDecoy = false)
        app.repository.loadCatalog(isDecoy = false)

        val exemption = VaultSessionManager.acquireExemption(ExemptionType.SYSTEM_PICKER)
        try {
            // Simulate Android dispatching TRIM_MEMORY_UI_HIDDEN when the document picker opens
            app.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
            assertTrue("Session must stay unlocked", VaultSessionManager.isUnlocked.value)

            val sampleJpeg = ByteArrayOutputStream().apply {
                val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
                bmp.compress(Bitmap.CompressFormat.JPEG, 90, this)
                bmp.recycle()
            }.toByteArray()

            val beforeCount = app.repository.mediaList.value.size
            val imported = app.repository.importImage(ByteArrayInputStream(sampleJpeg), "image/jpeg")
            assertNotNull("Import must persist into catalogDb after UI_HIDDEN trim", imported)
            assertEquals(beforeCount + 1, app.repository.mediaList.value.size)
            imported?.let { app.repository.permanentlyDeleteMedia(it) }
        } finally {
            exemption.release()
            VaultSessionManager.lock(force = true)
        }
    }
}
