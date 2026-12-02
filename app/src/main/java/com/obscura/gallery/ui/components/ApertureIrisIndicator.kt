package com.obscura.gallery.ui.components

import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.obscura.gallery.ui.designsystem.ObscuraMotion
import kotlin.math.cos
import kotlin.math.sin

/**
 * Signature Aperture Iris ring that rotates and tightens blades as digits are entered,
 * per Agent Brief §6.2 (The Aperture & Darkroom Concept), skipping animation when reduced motion is enabled.
 */
@Composable
fun ApertureIrisIndicator(
    digitsCount: Int,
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

    val progress = (digitsCount / 6f).coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = if (reducedMotion) snap() else ObscuraMotion.ApertureSpring,
        label = "apertureIris"
    )

    val strokeColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.outlineVariant

    Box(
        modifier = modifier
            .size(130.dp)
            .clip(CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(120.dp)) {
            val center = Offset(size.width / 2, size.height / 2)
            val outerRadius = size.width / 2 - 4.dp.toPx()
            val innerRingR = outerRadius - 8.dp.toPx()
            val pupilRadius = (innerRingR * 0.55f) * (1f - animatedProgress * 0.65f)

            drawCircle(
                color = trackColor,
                radius = outerRadius,
                style = Stroke(width = 1.5.dp.toPx())
            )

            val numTicks = 24
            for (i in 0 until numTicks) {
                val angleRad = Math.toRadians((i * (360f / numTicks)).toDouble())
                val isMajor = (i % 4 == 0)
                val tickLen = if (isMajor) 6.dp.toPx() else 3.dp.toPx()
                val x1 = center.x + outerRadius * cos(angleRad).toFloat()
                val y1 = center.y + outerRadius * sin(angleRad).toFloat()
                val x2 = center.x + (outerRadius - tickLen) * cos(angleRad).toFloat()
                val y2 = center.y + (outerRadius - tickLen) * sin(angleRad).toFloat()
                drawLine(
                    color = if (isMajor) strokeColor else trackColor,
                    start = Offset(x1, y1),
                    end = Offset(x2, y2),
                    strokeWidth = if (isMajor) 1.5.dp.toPx() else 1.dp.toPx()
                )
            }

            val bladeCount = 9
            val rotationOffset = animatedProgress * 0.45f
            for (i in 0 until bladeCount) {
                val angleRad = (i * (2 * Math.PI / bladeCount)) + rotationOffset
                val rx = center.x + innerRingR * cos(angleRad).toFloat()
                val ry = center.y + innerRingR * sin(angleRad).toFloat()

                val tangentAngleRad = angleRad + 1.35
                val tx = center.x + pupilRadius * cos(tangentAngleRad).toFloat()
                val ty = center.y + pupilRadius * sin(tangentAngleRad).toFloat()

                drawLine(
                    color = strokeColor,
                    start = Offset(rx, ry),
                    end = Offset(tx, ty),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            drawCircle(
                color = strokeColor,
                radius = pupilRadius,
                style = Stroke(width = 1.5.dp.toPx())
            )
        }
    }
}
