package com.obscura.gallery.ui.components

import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.obscura.gallery.ui.designsystem.ObscuraMotion
import kotlin.math.cos
import kotlin.math.sin

enum class ApertureState {
    IDLE,
    ERROR,
    UNLOCKING
}

/**
 * Signature 9-blade Aperture Iris ring that rotates and closes as digits are entered,
 * flashes on failed attempts, and opens wide with a luminous bloom on unlock.
 */
@Composable
fun ApertureIrisIndicator(
    digitsCount: Int,
    state: ApertureState = ApertureState.IDLE,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        try {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        } catch (_: Exception) {
            false
        }
    }

    val digitProgress = (digitsCount / 6f).coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = digitProgress,
        animationSpec = if (reducedMotion) snap() else ObscuraMotion.ApertureSpring,
        label = "apertureIris"
    )

    val unlockBloom by animateFloatAsState(
        targetValue = if (state == ApertureState.UNLOCKING) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "unlockBloom"
    )

    val scalePulse by animateFloatAsState(
        targetValue = when (state) {
            ApertureState.UNLOCKING -> 1.16f
            ApertureState.ERROR -> 0.94f
            ApertureState.IDLE -> 1f
        },
        animationSpec = if (reducedMotion) snap() else spring(
            dampingRatio = 0.62f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "irisScale"
    )

    val strokeColor by animateColorAsState(
        targetValue = when (state) {
            ApertureState.ERROR -> MaterialTheme.colorScheme.error
            ApertureState.UNLOCKING -> MaterialTheme.colorScheme.primary
            ApertureState.IDLE -> MaterialTheme.colorScheme.primary
        },
        animationSpec = if (reducedMotion) snap() else tween(180),
        label = "irisStrokeColor"
    )
    val trackColor = MaterialTheme.colorScheme.outlineVariant

    Box(
        modifier = modifier
            .size(136.dp)
            .clip(CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(124.dp)) {
            val center = Offset(size.width / 2, size.height / 2)
            val baseOuter = (size.width / 2 - 6.dp.toPx()) * scalePulse
            val outerRadius = baseOuter.coerceAtMost(size.width / 2 - 2.dp.toPx())
            val innerRingR = outerRadius - 9.dp.toPx()

            // Closed during entry, then blades retract wide open during UNLOCKING bloom
            val closedPupil = (innerRingR * 0.56f) * (1f - animatedProgress * 0.68f)
            val openPupil = innerRingR * 0.92f
            val pupilRadius = closedPupil + (openPupil - closedPupil) * unlockBloom

            if (unlockBloom > 0.01f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            strokeColor.copy(alpha = 0.42f * unlockBloom),
                            strokeColor.copy(alpha = 0.14f * unlockBloom),
                            Color.Transparent
                        ),
                        center = center,
                        radius = outerRadius
                    ),
                    radius = outerRadius,
                    center = center
                )
            }

            drawCircle(
                color = if (state == ApertureState.ERROR) strokeColor.copy(alpha = 0.6f) else trackColor,
                radius = outerRadius,
                style = Stroke(width = 1.5.dp.toPx())
            )

            val numTicks = 24
            val dialSpinRad = animatedProgress * 0.35f + unlockBloom * 0.85f
            for (i in 0 until numTicks) {
                val angleRad = Math.toRadians((i * (360f / numTicks)).toDouble()) + dialSpinRad
                val isMajor = (i % 4 == 0)
                val tickLen = if (isMajor) 6.dp.toPx() else 3.dp.toPx()
                val x1 = center.x + outerRadius * cos(angleRad).toFloat()
                val y1 = center.y + outerRadius * sin(angleRad).toFloat()
                val x2 = center.x + (outerRadius - tickLen) * cos(angleRad).toFloat()
                val y2 = center.y + (outerRadius - tickLen) * sin(angleRad).toFloat()
                drawLine(
                    color = if (isMajor || unlockBloom > 0.2f) strokeColor else trackColor,
                    start = Offset(x1, y1),
                    end = Offset(x2, y2),
                    strokeWidth = if (isMajor) 1.5.dp.toPx() else 1.dp.toPx()
                )
            }

            val bladeCount = 9
            val rotationOffset = animatedProgress * 0.48f - unlockBloom * 1.15f
            val bladeAlpha = (1f - unlockBloom * 0.35f).coerceIn(0.45f, 1f)
            for (i in 0 until bladeCount) {
                val angleRad = (i * (2 * Math.PI / bladeCount)) + rotationOffset
                val rx = center.x + innerRingR * cos(angleRad).toFloat()
                val ry = center.y + innerRingR * sin(angleRad).toFloat()

                val tangentAngleRad = angleRad + 1.35 * (1f - unlockBloom * 0.55f)
                val tx = center.x + pupilRadius * cos(tangentAngleRad).toFloat()
                val ty = center.y + pupilRadius * sin(tangentAngleRad).toFloat()

                drawLine(
                    color = strokeColor.copy(alpha = bladeAlpha),
                    start = Offset(rx, ry),
                    end = Offset(tx, ty),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            drawCircle(
                color = strokeColor,
                radius = pupilRadius,
                style = Stroke(width = (1.5f + unlockBloom).dp.toPx())
            )
        }
    }
}
