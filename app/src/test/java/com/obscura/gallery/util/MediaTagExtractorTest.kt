package com.obscura.gallery.util

import org.junit.Assert.assertTrue
import org.junit.Test

class MediaTagExtractorTest {

    @Test
    fun extractsDimensionDurationAndDominantToneTags() {
        val dimTags = MediaTagExtractor.extractDimensionAndDurationTags(
            width = 2160,
            height = 3840,
            isVideo = true,
            durationMs = 8_500L
        )
        assertTrue(dimTags.contains("portrait"))
        assertTrue(dimTags.contains("4k"))
        assertTrue(dimTags.contains("short clip"))

        val darkBluePixels = IntArray(64) { 0xFF0A1638.toInt() }
        val toneTags = MediaTagExtractor.extractColorToneTagsFromRgb(darkBluePixels)
        assertTrue(toneTags.contains("night"))
        assertTrue(toneTags.contains("blue"))

        val warmBrightPixels = IntArray(64) { 0xFFFFD888.toInt() }
        val brightWarmTags = MediaTagExtractor.extractColorToneTagsFromRgb(warmBrightPixels)
        assertTrue(brightWarmTags.contains("bright"))
        assertTrue(brightWarmTags.contains("warm"))
    }
}
