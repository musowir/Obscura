package com.obscura.gallery.ui.designsystem

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring

/**
 * Obscura Design Tokens - Motion Specifications
 *
 * Restrained and purposeful. The aperture unlock is the single signature motion (<500ms).
 * All animations respect system reduced-motion settings.
 */
object ObscuraMotion {
    const val DurationShort = 150
    const val DurationMedium = 300
    const val DurationAperture = 450 // Strictly under 500ms

    val StandardEasing: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val DecelerateEasing: Easing = CubicBezierEasing(0f, 0f, 0.2f, 1f)
    val AccelerateEasing: Easing = CubicBezierEasing(0.4f, 0f, 1f, 1f)

    // Spring physics for aperture blade actuation
    val ApertureSpring = spring<Float>(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessMediumLow
    )

    val MicroPressSpring = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessHigh
    )
}
