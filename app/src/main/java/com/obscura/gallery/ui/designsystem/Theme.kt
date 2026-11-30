package com.obscura.gallery.ui.designsystem

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

enum class ThemeMode {
    LIGHT,
    DARK,
    TRUE_DARK
}

private val ObscuraDarkColorScheme = darkColorScheme(
    primary = TealDarkPrimary,
    onPrimary = TealDarkOnPrimary,
    primaryContainer = TealDarkPrimaryContainer,
    onPrimaryContainer = TealDarkOnPrimaryContainer,
    secondary = TealDarkSecondary,
    onSecondary = TealDarkOnSecondary,
    secondaryContainer = TealDarkSecondaryContainer,
    onSecondaryContainer = TealDarkOnSecondaryContainer,
    background = TealDarkBackground,
    onBackground = TealDarkOnBackground,
    surface = TealDarkSurface,
    onSurface = TealDarkOnSurface,
    surfaceVariant = TealDarkSurfaceVariant,
    onSurfaceVariant = TealDarkOnSurfaceVariant,
    outline = TealDarkOutline,
    outlineVariant = TealDarkOutlineVariant,
    error = FunctionalDestructiveDark,
    onError = FunctionalOnDestructiveDark
)

private val ObscuraTrueDarkColorScheme = darkColorScheme(
    primary = TealDarkPrimary,
    onPrimary = TealDarkOnPrimary,
    primaryContainer = TealDarkPrimaryContainer,
    onPrimaryContainer = TealDarkOnPrimaryContainer,
    secondary = TealDarkSecondary,
    onSecondary = TealDarkOnSecondary,
    secondaryContainer = TealDarkSecondaryContainer,
    onSecondaryContainer = TealDarkOnSecondaryContainer,
    background = TrueDarkBackground,
    onBackground = TealDarkOnBackground,
    surface = TrueDarkSurface,
    onSurface = TealDarkOnSurface,
    surfaceVariant = TrueDarkSurfaceContainer,
    onSurfaceVariant = TealDarkOnSurfaceVariant,
    surfaceContainerLowest = TrueDarkSurfaceContainerLowest,
    surfaceContainerLow = TrueDarkSurfaceContainerLow,
    surfaceContainer = TrueDarkSurfaceContainer,
    surfaceContainerHigh = TrueDarkSurfaceContainerHigh,
    surfaceContainerHighest = TrueDarkSurfaceContainerHighest,
    outline = TealDarkOutline,
    outlineVariant = TealDarkOutlineVariant,
    error = FunctionalDestructiveDark,
    onError = FunctionalOnDestructiveDark
)

private val ObscuraLightColorScheme = lightColorScheme(
    primary = TealLightPrimary,
    onPrimary = TealLightOnPrimary,
    primaryContainer = TealLightPrimaryContainer,
    onPrimaryContainer = TealLightOnPrimaryContainer,
    secondary = TealLightSecondary,
    onSecondary = TealLightOnSecondary,
    secondaryContainer = TealLightSecondaryContainer,
    onSecondaryContainer = TealLightOnSecondaryContainer,
    background = TealLightBackground,
    onBackground = TealLightOnBackground,
    surface = TealLightSurface,
    onSurface = TealLightOnSurface,
    surfaceVariant = TealLightSurfaceVariant,
    onSurfaceVariant = TealLightOnSurfaceVariant,
    outline = TealLightOutline,
    outlineVariant = TealLightOutlineVariant,
    error = FunctionalDestructiveLight,
    onError = FunctionalOnDestructiveLight
)

@Composable
fun ObscuraTheme(
    themeMode: ThemeMode = if (isSystemInDarkTheme()) ThemeMode.TRUE_DARK else ThemeMode.LIGHT,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme: ColorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            when (themeMode) {
                ThemeMode.LIGHT -> dynamicLightColorScheme(context)
                ThemeMode.DARK -> dynamicDarkColorScheme(context)
                ThemeMode.TRUE_DARK -> dynamicDarkColorScheme(context).copy(
                    background = TrueDarkBackground,
                    surface = TrueDarkSurface,
                    surfaceContainerLowest = TrueDarkSurfaceContainerLowest,
                    surfaceContainerLow = TrueDarkSurfaceContainerLow,
                    surfaceContainer = TrueDarkSurfaceContainer,
                    surfaceContainerHigh = TrueDarkSurfaceContainerHigh,
                    surfaceContainerHighest = TrueDarkSurfaceContainerHighest
                )
            }
        }
        themeMode == ThemeMode.TRUE_DARK -> ObscuraTrueDarkColorScheme
        themeMode == ThemeMode.DARK -> ObscuraDarkColorScheme
        else -> ObscuraLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = ObscuraTypography,
        shapes = ObscuraShapes,
        content = content
    )
}
