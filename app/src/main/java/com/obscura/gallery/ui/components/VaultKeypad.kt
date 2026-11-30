package com.obscura.gallery.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obscura.gallery.ui.theme.CyberEmerald
import com.obscura.gallery.ui.theme.SpecularBorderBrush
import com.obscura.gallery.ui.theme.SurfaceContainer
import com.obscura.gallery.ui.theme.SurfaceContainerHigh
import com.obscura.gallery.ui.theme.SurfaceContainerLowest
import com.obscura.gallery.ui.theme.ThermalCrimson
import com.obscura.gallery.ui.theme.TitaniumMuted
import com.obscura.gallery.ui.theme.TitaniumWhite
import com.obscura.gallery.ui.theme.rememberObscuraHaptics
import kotlin.math.roundToInt

/**
 * Tactile Vault Keypad
 * Features:
 * - Scramble mode (randomizes digit layout to defeat smudge analysis)
 * - Mechanical press physics (scale down + haptic micro-tick)
 * - Continuous squircle keycaps with specular top rim
 * - Animated PIN dot indicators with spring overshoot and error shake
 */
@Composable
fun VaultKeypad(
    pinLength: Int = 6,
    enteredPinLength: Int,
    isError: Boolean = false,
    onDigitPress: (Char) -> Unit,
    onBackspace: () -> Unit,
    onBiometricPress: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val haptics = rememberObscuraHaptics()
    var isScrambled by remember { mutableStateOf(false) }
    var digits by remember { mutableStateOf(('0'..'9').toList()) }

    fun toggleScramble() {
        haptics.onDialTick()
        isScrambled = !isScrambled
        digits = if (isScrambled) ('0'..'9').shuffled() else ('0'..'9').toList()
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // PIN Status Indicator (Dot Matrix)
        PinDotMatrix(
            totalDots = pinLength,
            filledDots = enteredPinLength,
            isError = isError
        )

        Spacer(modifier = Modifier.height(28.dp))

        // Keypad Header: Scramble Toggle Bar
        Row(
            modifier = Modifier.fillMaxWidth(0.85f),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { toggleScramble() }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Shuffle,
                    contentDescription = "Scramble Keypad",
                    tint = if (isScrambled) CyberEmerald else TitaniumMuted,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(
                    text = if (isScrambled) "SCRAMBLED" else "SCRAMBLE",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isScrambled) CyberEmerald else TitaniumMuted
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // 3x4 Keypad Matrix
        val keyMatrix = listOf(
            listOf(digits[1], digits[2], digits[3]),
            listOf(digits[4], digits[5], digits[6]),
            listOf(digits[7], digits[8], digits[9])
        )

        keyMatrix.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(0.88f),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                row.forEach { digit ->
                    KeycapButton(
                        label = digit.toString(),
                        onClick = {
                            haptics.onKeypadPress()
                            onDigitPress(digit)
                        }
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
        }

        // Bottom Row: Biometric / Custom, Digit 0, Backspace
        Row(
            modifier = Modifier.fillMaxWidth(0.88f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left Action (Biometric or Empty)
            if (onBiometricPress != null) {
                IconKeycapButton(
                    icon = Icons.Default.Fingerprint,
                    contentDescription = "Biometric Unlock",
                    onClick = {
                        haptics.onKeypadPress()
                        onBiometricPress()
                    }
                )
            } else {
                Spacer(modifier = Modifier.size(72.dp))
            }

            // Digit 0
            KeycapButton(
                label = digits[0].toString(),
                onClick = {
                    haptics.onKeypadPress()
                    onDigitPress(digits[0])
                }
            )

            // Right Action: Backspace
            IconKeycapButton(
                icon = Icons.AutoMirrored.Filled.Backspace,
                contentDescription = "Delete digit",
                onClick = {
                    haptics.onKeypadPress()
                    onBackspace()
                }
            )
        }
    }
}

@Composable
private fun KeycapButton(
    label: String,
    onClick: () -> Unit
) {
    var isPressed by remember { mutableStateOf(false) }

    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.93f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessHigh
        ),
        label = "KeycapScale"
    )

    Box(
        modifier = Modifier
            .size(72.dp)
            .scale(scale)
            .clip(RoundedCornerShape(18.dp))
            .background(if (isPressed) SurfaceContainerHigh else SurfaceContainerLowest)
            .border(
                width = 1.dp,
                brush = SpecularBorderBrush,
                shape = RoundedCornerShape(18.dp)
            )
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        isPressed = true
                        tryAwaitRelease()
                        isPressed = false
                        onClick()
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold),
            color = TitaniumWhite
        )
    }
}

@Composable
private fun IconKeycapButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    var isPressed by remember { mutableStateOf(false) }

    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.93f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessHigh
        ),
        label = "IconKeycapScale"
    )

    Box(
        modifier = Modifier
            .size(72.dp)
            .scale(scale)
            .clip(RoundedCornerShape(18.dp))
            .background(if (isPressed) SurfaceContainerHigh else SurfaceContainerLowest)
            .border(
                width = 1.dp,
                brush = SpecularBorderBrush,
                shape = RoundedCornerShape(18.dp)
            )
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        isPressed = true
                        tryAwaitRelease()
                        isPressed = false
                        onClick()
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = TitaniumWhite,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun PinDotMatrix(
    totalDots: Int,
    filledDots: Int,
    isError: Boolean
) {
    val shakeOffset = remember { Animatable(0f) }

    LaunchedEffect(isError) {
        if (isError) {
            // Rapid harmonic horizontal shake on auth error
            for (i in 0..3) {
                shakeOffset.animateTo(20f, tween(30, easing = FastOutSlowInEasing))
                shakeOffset.animateTo(-20f, tween(30, easing = FastOutSlowInEasing))
            }
            shakeOffset.animateTo(0f, tween(40))
        }
    }

    Row(
        modifier = Modifier
            .offset { IntOffset(shakeOffset.value.roundToInt(), 0) }
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until totalDots) {
            val isFilled = i < filledDots
            val dotScale by animateFloatAsState(
                targetValue = if (isFilled) 1.15f else 1.0f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMedium),
                label = "DotScale_$i"
            )

            Box(
                modifier = Modifier
                    .size(14.dp)
                    .scale(dotScale)
                    .clip(CircleShape)
                    .background(
                        when {
                            isError -> ThermalCrimson
                            isFilled -> CyberEmerald
                            else -> Color.Transparent
                        }
                    )
                    .border(
                        width = 1.5.dp,
                        color = when {
                            isError -> ThermalCrimson
                            isFilled -> CyberEmerald
                            else -> TitaniumMuted.copy(alpha = 0.4f)
                        },
                        shape = CircleShape
                    )
            )
        }
    }
}
