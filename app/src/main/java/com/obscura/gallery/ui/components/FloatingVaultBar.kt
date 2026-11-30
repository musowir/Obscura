package com.obscura.gallery.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.obscura.gallery.ui.theme.SpecularBorderBrush
import com.obscura.gallery.ui.theme.SurfaceContainerHighest
import com.obscura.gallery.ui.theme.ThermalCrimson
import com.obscura.gallery.ui.theme.TitaniumWhite
import com.obscura.gallery.ui.theme.rememberObscuraHaptics

/**
 * Floating Vault Toolbar
 * Features:
 * - Frosted glass / Obsidian polymer capsule
 * - Docked 16dp above navigation bar safe drawing insets
 * - Directional specular top highlight rim
 * - High-speed thumb-zone action nodes with individual haptic actuation
 */
@Composable
fun FloatingVaultBar(
    onExportDecrypt: () -> Unit,
    onMigrateVault: () -> Unit,
    onSteganography: () -> Unit,
    onInspectExif: () -> Unit,
    onShredItem: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .height(60.dp)
                .clip(RoundedCornerShape(30.dp))
                .background(SurfaceContainerHighest.copy(alpha = 0.85f))
                .border(
                    width = 1.dp,
                    brush = SpecularBorderBrush,
                    shape = RoundedCornerShape(30.dp)
                )
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            VaultBarActionNode(
                icon = Icons.Default.LockOpen,
                contentDescription = "Decrypt & Export",
                tint = TitaniumWhite,
                onClick = onExportDecrypt
            )

            VaultBarActionNode(
                icon = Icons.AutoMirrored.Filled.DriveFileMove,
                contentDescription = "Move to Alternate Vault",
                tint = TitaniumWhite,
                onClick = onMigrateVault
            )

            VaultBarActionNode(
                icon = Icons.Default.VisibilityOff,
                contentDescription = "Steganography Conceal",
                tint = TitaniumWhite,
                onClick = onSteganography
            )

            VaultBarActionNode(
                icon = Icons.Default.Info,
                contentDescription = "Inspect EXIF & Cryptography",
                tint = TitaniumWhite,
                onClick = onInspectExif
            )

            VaultBarActionNode(
                icon = Icons.Default.DeleteForever,
                contentDescription = "Cryptographic Zero-Shred",
                tint = ThermalCrimson,
                onClick = onShredItem
            )
        }
    }
}

@Composable
private fun VaultBarActionNode(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit
) {
    val haptics = rememberObscuraHaptics()
    var isPressed by remember { mutableStateOf(false) }

    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.88f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessHigh
        ),
        label = "BarNodeScale"
    )

    Box(
        modifier = Modifier
            .size(44.dp)
            .scale(scale)
            .clip(RoundedCornerShape(12.dp))
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        isPressed = true
                        tryAwaitRelease()
                        isPressed = false
                        haptics.onKeypadPress()
                        onClick()
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
    }
}
