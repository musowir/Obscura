package com.obscura.gallery.ui.screens.editor

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageEditEngineTest {

    @Test
    fun normalizeRotation_wrapsNegativesAndMultiplesCorrectly() {
        assertEquals(0, ImageEditEngine.normalizeRotation(0))
        assertEquals(270, ImageEditEngine.normalizeRotation(-90))
        assertEquals(90, ImageEditEngine.normalizeRotation(450))
        assertEquals(0, ImageEditEngine.normalizeRotation(360))
    }

    @Test
    fun computeOrientedDimensions_swapsWidthHeightAt90And270() {
        assertEquals(1920 to 1080, ImageEditEngine.computeOrientedDimensions(1920, 1080, 0))
        assertEquals(1080 to 1920, ImageEditEngine.computeOrientedDimensions(1920, 1080, 90))
        assertEquals(1920 to 1080, ImageEditEngine.computeOrientedDimensions(1920, 1080, 180))
        assertEquals(1080 to 1920, ImageEditEngine.computeOrientedDimensions(1920, 1080, 270))
    }

    @Test
    fun computeCropPixelRect_clampsBoundsAndEnforcesMinimumSpan() {
        val full = ImageEditEngine.computeCropPixelRect(1000, 800, NormalizedRect(0f, 0f, 1f, 1f))
        assertArrayEquals(intArrayOf(0, 0, 1000, 800), full)

        val quarter = ImageEditEngine.computeCropPixelRect(1000, 800, NormalizedRect(0.25f, 0.25f, 0.75f, 0.75f))
        assertArrayEquals(intArrayOf(250, 200, 500, 400), quarter)

        val outOfRange = ImageEditEngine.computeCropPixelRect(100, 100, NormalizedRect(-0.2f, 0.99f, 1.5f, 1.2f))
        assertTrue(outOfRange[0] >= 0 && outOfRange[1] >= 0)
        assertTrue(outOfRange[0] + outOfRange[2] <= 100)
        assertTrue(outOfRange[1] + outOfRange[3] <= 100)
        assertTrue(outOfRange[2] >= 1 && outOfRange[3] >= 1)
    }

    @Test
    fun snapToAspect_producesAccuratePhysicalRatio() {
        val squareOnWide = NormalizedRect().snapToAspect(1f, imageWidth = 2000, imageHeight = 1000)
        val physW = squareOnWide.width * 2000f
        val physH = squareOnWide.height * 1000f
        assertEquals(1f, physW / physH, 0.02f)

        val sixteenNineOnPortrait = NormalizedRect().snapToAspect(16f / 9f, imageWidth = 900, imageHeight = 1600)
        val pW = sixteenNineOnPortrait.width * 900f
        val pH = sixteenNineOnPortrait.height * 1600f
        assertEquals(16f / 9f, pW / pH, 0.03f)
    }

    @Test
    fun computeAdjustmentColorMatrix_identityAtDefaultParameters() {
        val identity = ImageEditEngine.computeAdjustmentColorMatrix(brightness = 0f, contrast = 1f, saturation = 1f)
        val expected = floatArrayOf(
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
        assertArrayEquals(expected, identity, 0.0001f)
    }

    @Test
    fun editState_tracksHasChangesAccurately() {
        val pristine = ImageEditState()
        assertFalse(pristine.hasChanges)

        assertTrue(pristine.copy(rotationDegrees = 90).hasChanges)
        assertTrue(pristine.copy(flipHorizontal = true).hasChanges)
        assertTrue(pristine.copy(brightness = 0.1f).hasChanges)
        assertTrue(pristine.copy(contrast = 1.2f).hasChanges)
        assertTrue(pristine.copy(saturation = 0.5f).hasChanges)
        assertTrue(pristine.copy(cropRect = NormalizedRect(0.1f, 0.1f, 0.9f, 0.9f)).hasChanges)
        assertTrue(pristine.copy(redactStrokes = listOf(RedactStroke(listOf(0.5f to 0.5f)))).hasChanges)
    }
}
