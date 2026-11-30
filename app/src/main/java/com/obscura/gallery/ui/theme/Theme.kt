package com.obscura.gallery.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val ObscuraDarkColorScheme = darkColorScheme(
    primary = PearlBlue,
    onPrimary = MidnightCanvas,
    primaryContainer = PearlBlueDark,
    onPrimaryContainer = PearlBlueLight,
    secondary = PearlWhite,
    onSecondary = MidnightCanvas,
    secondaryContainer = MidnightCardElevated,
    onSecondaryContainer = PearlWhite,
    tertiary = FavoriteGold,
    onTertiary = MidnightCanvas,
    background = MidnightCanvas,
    onBackground = PearlWhite,
    surface = MidnightSurface,
    onSurface = PearlWhite,
    surfaceVariant = MidnightCard,
    onSurfaceVariant = SlateMuted,
    surfaceContainerLowest = MidnightCanvas,
    surfaceContainerLow = MidnightSurface,
    surfaceContainer = MidnightCard,
    surfaceContainerHigh = MidnightCardElevated,
    surfaceContainerHighest = MidnightGlass,
    outline = HairlineBorder,
    outlineVariant = HairlineActive,
    error = DangerCoral,
    onError = MidnightCanvas
)

@Composable
fun ObscuraTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ObscuraDarkColorScheme,
        typography = ObscuraTypography,
        shapes = ObscuraShapes,
        content = content
    )
}
