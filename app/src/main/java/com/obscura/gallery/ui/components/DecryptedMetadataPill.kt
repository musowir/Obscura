package com.obscura.gallery.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.obscura.gallery.ui.theme.CyberEmerald
import com.obscura.gallery.ui.theme.PhosphorAmber
import com.obscura.gallery.ui.theme.SpecularBorderBrush
import com.obscura.gallery.ui.theme.SurfaceContainerLowest
import com.obscura.gallery.ui.theme.ThermalCrimson
import com.obscura.gallery.ui.theme.TitaniumWhite

enum class SecurityState {
    VERIFIED_ENCRYPTED,
    RAM_DECRYPTED,
    TAMPER_ALERT
}

/**
 * Decrypted Metadata Pill
 * Features:
 * - Real-time breathing LED indicator
 * - Strict tabular Monospace font
 * - Specular frosted obsidian glass border
 */
@Composable
fun DecryptedMetadataPill(
    statusText: String = "RAM-DECRYPTED • ZERO-LEAK • AES-GCM",
    state: SecurityState = SecurityState.VERIFIED_ENCRYPTED,
    modifier: Modifier = Modifier
) {
    val stateColor = when (state) {
        SecurityState.VERIFIED_ENCRYPTED -> CyberEmerald
        SecurityState.RAM_DECRYPTED -> PhosphorAmber
        SecurityState.TAMPER_ALERT -> ThermalCrimson
    }

    val infiniteTransition = rememberInfiniteTransition(label = "LedBreathing")
    val ledScale by infiniteTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "LedScale"
    )

    val ledAlpha by infiniteTransition.animateFloat(
        initialValue = 0.5f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "LedAlpha"
    )

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(SurfaceContainerLowest.copy(alpha = 0.88f))
            .border(
                width = 1.dp,
                brush = SpecularBorderBrush,
                shape = RoundedCornerShape(20.dp)
            )
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        // Breathing Cryptographic LED
        Box(
            modifier = Modifier
                .size(7.dp)
                .scale(ledScale)
                .clip(CircleShape)
                .background(stateColor.copy(alpha = ledAlpha))
        )

        Spacer(modifier = Modifier.width(9.dp))

        // Monospace Security Readout
        Text(
            text = statusText,
            style = MaterialTheme.typography.labelSmall,
            color = TitaniumWhite
        )
    }
}
