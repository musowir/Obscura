package com.obscura.gallery.ui.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.window.SecureFlagPolicy
import com.obscura.gallery.util.ScreenSecurityHelper
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockScreenSecurityTest {

    @Test
    fun secureSecretBufferStoresComparesAndZeroizesCleanly() {
        val buf1 = SecureSecretBuffer(32)
        val buf2 = SecureSecretBuffer(32)
        buf1.setFromChars("pass-9876".toCharArray())
        buf2.setFromChars("pass-9876".toCharArray())

        assertEquals(9, buf1.length)
        assertTrue(buf1.contentEquals(buf2))
        assertArrayEquals("pass-9876".toCharArray(), buf1.extractCharsIfHelper())

        buf1.clear()
        assertEquals(0, buf1.length)
        assertFalse(buf1.contentEquals(buf2))
        assertArrayEquals(CharArray(0), buf1.copyToCharArray())
    }

    private fun SecureSecretBuffer.extractCharsIfHelper(): CharArray = copyToCharArray()

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun dialogAndSheetPropertiesEnforceSecureOnPolicy() {
        assertEquals(SecureFlagPolicy.SecureOn, ScreenSecurityHelper.secureDialogProperties.securePolicy)
        assertEquals(SecureFlagPolicy.SecureOn, ScreenSecurityHelper.secureModalSheetProperties.securePolicy)
    }
}
