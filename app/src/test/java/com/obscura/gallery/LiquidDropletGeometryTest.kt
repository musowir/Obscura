package com.obscura.gallery

import com.obscura.gallery.ui.components.computeLiquidDropletBounds
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidDropletGeometryTest {

    @Test
    fun computeLiquidDropletBounds_handlesZeroWidthAndNaNSafely() {
        val zero = computeLiquidDropletBounds(0f, 0f, 0.25f, 4)
        assertTrue(zero.first.isFinite() && zero.second.isFinite())
        assertTrue(zero.second > zero.first)

        val nan = computeLiquidDropletBounds(1000f, Float.NaN, Float.POSITIVE_INFINITY, 4)
        assertTrue(nan.first.isFinite() && nan.second.isFinite())
        assertTrue(nan.first >= 0f && nan.second <= 1000f && nan.second > nan.first)
    }

    @Test
    fun computeLiquidDropletBounds_handlesSpringOvershootWithoutInvertedRange() {
        // Test spring overshoot near left and right edges (including startFrac > 0.9f)
        val scenarios = listOf(
            -0.2f to 0.2f,
            0.92f to 1.15f,
            0.75f to 1.0f,
            0.0f to 0.25f,
            0.5f to 0.3f
        )
        for ((start, end) in scenarios) {
            val (left, right) = computeLiquidDropletBounds(960f, start, end, 4)
            assertTrue("left=$left must be >= 0", left >= 0f)
            assertTrue("right=$right must be <= 960", right <= 960f)
            assertTrue("right=$right must exceed left=$left", right > left)
        }
    }
}
