package com.obscura.gallery.ui.designsystem

import androidx.compose.ui.graphics.Color

/**
 * Obscura Design Tokens - Color
 *
 * Grounded in the Camera Obscura metaphor: darkroom interior, aperture light.
 * Fallback seed is oxidized teal (#5B7F7A). Dynamic color is on by default on Android 12+.
 * True-dark theme uses a pure #000000 base for OLED efficiency.
 */

// Oxidized Teal Seed (#5B7F7A) Palette - Dark Theme
val TealDarkPrimary = Color(0xFFA3D3CD)
val TealDarkOnPrimary = Color(0xFF003733)
val TealDarkPrimaryContainer = Color(0xFF1E4E4A)
val TealDarkOnPrimaryContainer = Color(0xFFBEEFE9)

val TealDarkSecondary = Color(0xFFB1CCC7)
val TealDarkOnSecondary = Color(0xFF1C3531)
val TealDarkSecondaryContainer = Color(0xFF324B47)
val TealDarkOnSecondaryContainer = Color(0xFFCCE8E3)

val TealDarkBackground = Color(0xFF191C1B)
val TealDarkOnBackground = Color(0xFFE0E3E1)
val TealDarkSurface = Color(0xFF191C1B)
val TealDarkOnSurface = Color(0xFFE0E3E1)
val TealDarkSurfaceVariant = Color(0xFF3F4947)
val TealDarkOnSurfaceVariant = Color(0xFFBFC9C6)
val TealDarkOutline = Color(0xFF899390)
val TealDarkOutlineVariant = Color(0xFF3F4947)

// True-Dark (Pure Black #000000 OLED) Variations
val TrueDarkBackground = Color(0xFF000000)
val TrueDarkSurface = Color(0xFF000000)
val TrueDarkSurfaceContainerLowest = Color(0xFF000000)
val TrueDarkSurfaceContainerLow = Color(0xFF0D0F0E)
val TrueDarkSurfaceContainer = Color(0xFF141716)
val TrueDarkSurfaceContainerHigh = Color(0xFF1C1F1E)
val TrueDarkSurfaceContainerHighest = Color(0xFF242827)

// Oxidized Teal Seed (#5B7F7A) Palette - Light Theme
val TealLightPrimary = Color(0xFF3B6B66)
val TealLightOnPrimary = Color(0xFFFFFFFF)
val TealLightPrimaryContainer = Color(0xFFBEEFE9)
val TealLightOnPrimaryContainer = Color(0xFF00201D)

val TealLightSecondary = Color(0xFF4A635F)
val TealLightOnSecondary = Color(0xFFFFFFFF)
val TealLightSecondaryContainer = Color(0xFFCCE8E3)
val TealLightOnSecondaryContainer = Color(0xFF05201C)

val TealLightBackground = Color(0xFFFAFDFB)
val TealLightOnBackground = Color(0xFF191C1B)
val TealLightSurface = Color(0xFFFAFDFB)
val TealLightOnSurface = Color(0xFF191C1B)
val TealLightSurfaceVariant = Color(0xFFDAE5E2)
val TealLightOnSurfaceVariant = Color(0xFF3F4947)
val TealLightOutline = Color(0xFF6F7977)
val TealLightOutlineVariant = Color(0xFFBFC9C6)

// Functional Semantic Accents (Strictly Restrained)
val FunctionalDestructiveLight = Color(0xFFBA1A1A)
val FunctionalOnDestructiveLight = Color(0xFFFFFFFF)
val FunctionalDestructiveDark = Color(0xFFFFB4AB)
val FunctionalOnDestructiveDark = Color(0xFF690005)

val FunctionalFavoriteLight = Color(0xFF7E5700)
val FunctionalFavoriteDark = Color(0xFFFFDF99)
val FunctionalOnFavorite = Color(0xFF261900)
