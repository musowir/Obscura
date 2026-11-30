package com.obscura.gallery.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Calm 2026 Midnight Pearl & Arctic Slate Palette
val MidnightCanvas = Color(0xFF090B0E)
val MidnightSurface = Color(0xFF10131A)
val MidnightCard = Color(0xFF171B24)
val MidnightCardElevated = Color(0xFF202532)
val MidnightGlass = Color(0xE61A1F2C)

// Accents (Calm, trustworthy, premium, zero-neon)
val PearlBlue = Color(0xFF60A5FA)
val PearlBlueLight = Color(0xFF93C5FD)
val PearlBlueDark = Color(0xFF1E3A8A)

val PearlWhite = Color(0xFFF8FAFC)
val SlateMuted = Color(0xFF94A3B8)
val SlateDark = Color(0xFF64748B)

val DangerCoral = Color(0xFFF87171)
val FavoriteGold = Color(0xFFFBBF24)

// Hairline Borders
val HairlineBorder = Color(0x1FFFFFFF)
val HairlineActive = Color(0x6660A5FA)
val SpecularBrush = Brush.verticalGradient(
    listOf(Color(0x24FFFFFF), Color(0x05FFFFFF))
)

// Mappings for calm aesthetic compatibility
val CanvasBlack = MidnightCanvas
val ObsidianBase = MidnightSurface
val CyberEmerald = PearlBlue
val PhosphorAmber = FavoriteGold
val ThermalCrimson = DangerCoral
val TitaniumSmoke = PearlWhite
val TitaniumMuted = SlateMuted
val TitaniumGhost = SlateDark
val BorderSubsurface = HairlineBorder
val BorderActive = HairlineActive
val BorderDanger = DangerCoral
val SurfaceContainerLowest = MidnightCanvas
val SurfaceContainerLow = MidnightSurface
val SurfaceContainer = MidnightCard
val SurfaceContainerHigh = MidnightCardElevated
val SurfaceContainerHighest = MidnightGlass
val SpecularBorderBrush = SpecularBrush
val TitaniumWhite = PearlWhite

data class ObscuraPalette(
    val canvas: Color = MidnightCanvas,
    val surface: Color = MidnightSurface,
    val card: Color = MidnightCard,
    val cardElevated: Color = MidnightCardElevated,
    val primary: Color = PearlBlue,
    val textPrimary: Color = PearlWhite,
    val textSecondary: Color = SlateMuted,
    val danger: Color = DangerCoral,
    val border: Color = HairlineBorder
)

val LocalObscuraPalette = staticCompositionLocalOf { ObscuraPalette() }
