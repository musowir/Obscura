package com.obscura.gallery.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obscura.gallery.ui.theme.BorderActive
import com.obscura.gallery.ui.theme.BorderSubsurface
import com.obscura.gallery.ui.theme.CyberEmerald
import com.obscura.gallery.ui.theme.SurfaceContainerHigh
import com.obscura.gallery.ui.theme.SurfaceContainerLow
import com.obscura.gallery.ui.theme.ThermalCrimson
import com.obscura.gallery.ui.theme.TitaniumMuted
import com.obscura.gallery.ui.theme.TitaniumSmoke

/**
 * Mechanical keypad component with tactile press states and PIN indicators.
 */
@Composable
fun PinDots(
    pinLength: Int,
    maxDigits: Int = 6,
    hasError: Boolean = false,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until maxDigits) {
            val isFilled = i < pinLength
            val dotColor by animateColorAsState(
                targetValue = when {
                    hasError -> ThermalCrimson
                    isFilled -> CyberEmerald
                    else -> SurfaceContainerHigh
                },
                label = "dotColor"
            )
            val dotSize by animateDpAsState(
                targetValue = if (isFilled) 14.dp else 10.dp,
                animationSpec = spring(),
                label = "dotSize"
            )

            Box(
                modifier = Modifier
                    .size(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(dotSize)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
        }
    }
}

@Composable
fun Keypad(
    onDigitPress: (Char) -> Unit,
    onBackspace: () -> Unit,
    onBiometricClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val keys = listOf(
        listOf('1', '2', '3'),
        listOf('4', '5', '6'),
        listOf('7', '8', '9'),
        listOf('B', '0', '<')
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        for (row in keys) {
            Row(
                modifier = Modifier.fillMaxWidth(0.85f),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (key in row) {
                    when (key) {
                        'B' -> {
                            if (onBiometricClick != null) {
                                KeypadButton(
                                    label = "BIO",
                                    isSpecial = true,
                                    onClick = onBiometricClick
                                )
                            } else {
                                Spacer(modifier = Modifier.size(72.dp))
                            }
                        }
                        '<' -> {
                            KeypadButton(
                                label = "DEL",
                                isSpecial = true,
                                onClick = onBackspace
                            )
                        }
                        else -> {
                            KeypadButton(
                                label = key.toString(),
                                onClick = { onDigitPress(key) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeypadButton(
    label: String,
    isSpecial: Boolean = false,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val bgColor by animateColorAsState(
        targetValue = when {
            isPressed -> if (isSpecial) SurfaceContainerHigh else CyberEmerald.copy(alpha = 0.2f)
            isSpecial -> Color.Transparent
            else -> SurfaceContainerLow
        },
        label = "keyBg"
    )

    val borderColor by animateColorAsState(
        targetValue = if (isPressed) BorderActive else BorderSubsurface,
        label = "keyBorder"
    )

    Surface(
        modifier = Modifier
            .size(72.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        shape = RoundedCornerShape(22.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Box(
            modifier = Modifier.size(72.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontSize = if (isSpecial) 13.sp else 24.sp,
                fontFamily = if (isSpecial) FontFamily.Monospace else FontFamily.SansSerif,
                fontWeight = if (isSpecial) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isSpecial) TitaniumMuted else TitaniumSmoke,
                letterSpacing = if (isSpecial) 1.sp else 0.sp
            )
        }
    }
}
