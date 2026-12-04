package com.obscura.gallery.util

import android.graphics.Bitmap

/**
 * Computes offline, privacy-preserving visual & technical search tags (aspect, resolution tier,
 * duration tier, dominant brightness/color tone) without network calls or ML models.
 */
object MediaTagExtractor {

    fun extractOfflineTags(
        bitmap: Bitmap?,
        width: Int,
        height: Int,
        isVideo: Boolean,
        durationMs: Long
    ): List<String> {
        val tags = linkedSetOf<String>()
        tags.addAll(extractDimensionAndDurationTags(width, height, isVideo, durationMs))

        if (bitmap != null && bitmap.width > 0 && bitmap.height > 0) {
            val cols = minOf(8, bitmap.width)
            val rows = minOf(8, bitmap.height)
            val pixels = IntArray(cols * rows)
            var idx = 0
            for (r in 0 until rows) {
                val y = ((r + 0.5f) / rows * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
                for (c in 0 until cols) {
                    val x = ((c + 0.5f) / cols * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
                    pixels[idx++] = bitmap.getPixel(x, y)
                }
            }
            tags.addAll(extractColorToneTagsFromRgb(pixels))
        }
        return tags.toList()
    }

    fun extractDimensionAndDurationTags(
        width: Int,
        height: Int,
        isVideo: Boolean,
        durationMs: Long
    ): List<String> {
        val tags = mutableListOf<String>()
        if (width > 0 && height > 0) {
            when {
                height > width -> tags += "portrait"
                width > height -> tags += "landscape"
                else -> tags += "square"
            }
            val longEdge = maxOf(width, height)
            if (longEdge >= 3840) tags += "4k"
            else if (longEdge >= 1280) tags += "hd"
        }
        if (isVideo && durationMs > 0L) {
            when {
                durationMs < 15_000L -> tags += "short clip"
                durationMs >= 60_000L -> tags += "long video"
            }
        }
        return tags
    }

    fun extractColorToneTagsFromRgb(argbPixels: IntArray): List<String> {
        if (argbPixels.isEmpty()) return emptyList()
        var lumaSum = 0.0
        var blueCount = 0
        var greenCount = 0
        var warmCount = 0

        for (px in argbPixels) {
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            val luma = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
            lumaSum += luma
            if (b > r + 24 && b > g + 12) blueCount++
            else if (g > r + 18 && g > b + 18) greenCount++
            else if (r > b + 30 && r >= g + 10) warmCount++
        }

        val count = argbPixels.size.toDouble()
        val avgLuma = lumaSum / count
        val tags = mutableListOf<String>()
        if (avgLuma < 0.25) tags += "night"
        else if (avgLuma > 0.78) tags += "bright"

        val domThreshold = argbPixels.size * 0.35
        if (blueCount >= domThreshold) tags += "blue"
        if (greenCount >= domThreshold) tags += "green"
        if (warmCount >= domThreshold) tags += "warm"
        return tags
    }
}
