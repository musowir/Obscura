package com.obscura.gallery.ui.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * Obscura Design Tokens - Shape Language
 *
 * Derived from the mechanical camera aperture:
 * - Small radii (4dp - 8dp) for photo thumbnails and grid tiles to maximize image surface.
 * - Medium radii (12dp - 16dp) for cards, dialogs, and controls.
 * - Large radii (24dp - 28dp) for modal bottom sheets and floating toolbars.
 */

val PhotoTileShape = RoundedCornerShape(6.dp)
val AlbumTileShape = RoundedCornerShape(12.dp)
val ControlShape = RoundedCornerShape(12.dp)
val ModalSheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
val FloatingToolbarShape = RoundedCornerShape(24.dp)
val AppMarkSquircle = RoundedCornerShape(22.dp)

val ObscuraShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)
