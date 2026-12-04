package com.obscura.gallery.util

import com.obscura.gallery.core.crypto.VaultBackupManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCodeGeneratorTest {

    @Test
    fun recoveryKeyProducesValidVersion5QrMatrix() {
        val key = VaultBackupManager.generateRecoveryKeyDisplay()
        val matrix = QrCodeGenerator.encodeMatrix(key)

        assertEquals(37, matrix.size)
        assertTrue(matrix.all { it.size == 37 })

        // Verify top-left finder outer border (0..6, 0..6) and 3x3 center (2..4, 2..4)
        for (i in 0..6) {
            assertTrue(matrix[0][i])
            assertTrue(matrix[6][i])
            assertTrue(matrix[i][0])
            assertTrue(matrix[i][6])
        }
        assertFalse(matrix[1][1])
        assertTrue(matrix[3][3])

        // Fixed dark module at (4*5 + 9 = 29, 8)
        assertTrue(matrix[29][8])

        // Alignment pattern at (30, 30) center is dark and ring (28..32) outer border is dark
        assertTrue(matrix[30][30])
        assertFalse(matrix[29][30])
        assertTrue(matrix[28][28])
        assertTrue(matrix[32][32])
    }
}
