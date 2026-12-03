package com.obscura.gallery.ui.components

import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.obscura.gallery.util.LauncherAliasManager
import kotlin.math.cos
import kotlin.math.sin

enum class ApertureState {
    IDLE,
    ERROR,
    UNLOCKING
}

/**
 * Minimalist darkroom vault emblem featuring a progress orbital ring,
 * breathing inner halo, and a fluid ripple + checkmark unlock sequence.
 */
@Composable
fun ApertureIrisIndicator(
    digitsCount: Int,
    state: ApertureState = ApertureState.IDLE,
    aliasOption: LauncherAliasManager.AliasOption = LauncherAliasManager.AliasOption.DEFAULT,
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
        animationSpec = if (reducedMotion) snap() else spring(
            dampingRatio = 0.72f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "vaultEntryProgress"
    )

    val unlockProgress by animateFloatAsState(
        targetValue = if (state == ApertureState.UNLOCKING) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "vaultUnlockProgress"
    )

    val scalePulse by animateFloatAsState(
        targetValue = when (state) {
            ApertureState.UNLOCKING -> 1.12f
            ApertureState.ERROR -> 0.93f
            ApertureState.IDLE -> 1f
        },
        animationSpec = if (reducedMotion) snap() else spring(
            dampingRatio = 0.62f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "vaultEmblemScale"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "vaultBreath")
    val idleBreath by infiniteTransition.animateFloat(
        initialValue = 0.2f,
        targetValue = 0.55f,
        animationSpec = infiniteRepeatable(
            animation = tween(2400, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "idleGlow"
    )

    val accentColor by animateColorAsState(
        targetValue = when (state) {
            ApertureState.ERROR -> MaterialTheme.colorScheme.error
            ApertureState.UNLOCKING -> MaterialTheme.colorScheme.primary
            ApertureState.IDLE -> MaterialTheme.colorScheme.primary
        },
        animationSpec = if (reducedMotion) snap() else tween(180),
        label = "vaultEmblemColor"
    )
    val trackColor = MaterialTheme.colorScheme.outlineVariant

    Box(
        modifier = modifier.size(144.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(136.dp)) {
            val minDim = size.minDimension
            if (minDim <= 8f) return@Canvas
            val safeProgress = animatedProgress.coerceIn(0f, 1f)
            val safeUnlock = unlockProgress.coerceIn(0f, 1f)
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = (minDim / 2f).coerceAtLeast(2f)
            val ringRadius = (maxR - 14.dp.toPx()).coerceAtLeast(4f) * scalePulse.coerceIn(0.8f, 1.15f)

            // Ambient radial darkroom halo
            val glowAlpha = if (state == ApertureState.UNLOCKING) {
                (0.45f * (1f - safeUnlock * 0.35f)).coerceIn(0f, 1f)
            } else {
                (0.10f + idleBreath * 0.12f + safeProgress * 0.14f).coerceIn(0f, 1f)
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = glowAlpha),
                        accentColor.copy(alpha = (glowAlpha * 0.35f).coerceIn(0f, 1f)),
                        Color.Transparent
                    ),
                    center = center,
                    radius = maxR
                ),
                radius = maxR,
                center = center
            )

            // Expanding sonar ripple rings during unlock
            if (safeUnlock > 0.01f) {
                val r1 = (ringRadius + (maxR - ringRadius + 16.dp.toPx()) * safeUnlock).coerceAtLeast(1f)
                val a1 = ((1f - safeUnlock) * 0.7f).coerceIn(0f, 1f)
                drawCircle(
                    color = accentColor.copy(alpha = a1),
                    radius = r1,
                    center = center,
                    style = Stroke(width = 2.5.dp.toPx())
                )
                if (safeUnlock > 0.25f) {
                    val delayed = ((safeUnlock - 0.25f) / 0.75f).coerceIn(0f, 1f)
                    val r2 = (ringRadius * 0.75f + (maxR - ringRadius * 0.5f) * delayed).coerceAtLeast(1f)
                    drawCircle(
                        color = accentColor.copy(alpha = ((1f - delayed) * 0.45f).coerceIn(0f, 1f)),
                        radius = r2,
                        center = center,
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }
            }

            // Clean outer orbital track ring (no clock ticks)
            drawCircle(
                color = trackColor.copy(alpha = 0.42f),
                radius = ringRadius,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )

            // Smooth swept progress arc tightening around orb
            val sweepDeg = if (state == ApertureState.UNLOCKING) 360f else (360f * safeProgress)
            if (sweepDeg > 1f) {
                drawArc(
                    color = accentColor,
                    startAngle = -90f,
                    sweepAngle = sweepDeg,
                    useCenter = false,
                    topLeft = Offset(center.x - ringRadius, center.y - ringRadius),
                    size = Size(ringRadius * 2f, ringRadius * 2f),
                    style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // Center glyph (vault orb by default, disguised sliders/folder emblem when launcher alias is disguised)
            if (safeUnlock < 0.4f) {
                val glyphOpacity = (1f - safeUnlock / 0.4f).coerceIn(0f, 1f)
                when (aliasOption) {
                    LauncherAliasManager.AliasOption.UTILITY -> {
                        // Neutral System Tools 3-slider emblem matching ic_launcher_utility
                        val halfTrack = ringRadius * 0.42f
                        val barYs = floatArrayOf(
                            center.y - ringRadius * 0.24f,
                            center.y,
                            center.y + ringRadius * 0.24f
                        )
                        val knobFracs = floatArrayOf(
                            -0.25f + safeProgress * 0.50f,
                            0.35f - safeProgress * 0.55f,
                            -0.40f + safeProgress * 0.60f
                        )
                        for (row in 0 until 3) {
                            val y = barYs[row]
                            drawLine(
                                color = trackColor.copy(alpha = (0.75f * glyphOpacity).coerceIn(0f, 1f)),
                                start = Offset(center.x - halfTrack, y),
                                end = Offset(center.x + halfTrack, y),
                                strokeWidth = 2.6.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                            val knobX = center.x + halfTrack * knobFracs[row]
                            drawCircle(
                                color = accentColor.copy(alpha = glyphOpacity),
                                radius = 4.2.dp.toPx(),
                                center = Offset(knobX, y)
                            )
                        }
                    }
                    LauncherAliasManager.AliasOption.STORAGE -> {
                        // Neutral Local Cache folder emblem matching ic_launcher_storage
                        val fw = ringRadius * 0.78f * (1f + safeProgress * 0.06f)
                        val fh = ringRadius * 0.58f * (1f + safeProgress * 0.06f)
                        val left = center.x - fw / 2f
                        val right = center.x + fw / 2f
                        val top = center.y - fh / 2f
                        val bottom = center.y + fh / 2f
                        val tabH = fh * 0.22f
                        val folderBack = Path().apply {
                            moveTo(left, top)
                            lineTo(left + fw * 0.38f, top)
                            lineTo(left + fw * 0.50f, top + tabH)
                            lineTo(right, top + tabH)
                            lineTo(right, bottom)
                            lineTo(left, bottom)
                            close()
                        }
                        drawPath(
                            path = folderBack,
                            color = accentColor.copy(alpha = (0.32f * glyphOpacity).coerceIn(0f, 1f))
                        )
                        drawPath(
                            path = folderBack,
                            color = accentColor.copy(alpha = glyphOpacity),
                            style = Stroke(
                                width = 2.2.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                        drawLine(
                            color = accentColor.copy(alpha = (0.85f * glyphOpacity).coerceIn(0f, 1f)),
                            start = Offset(left + fw * 0.16f, top + fh * 0.48f),
                            end = Offset(right - fw * 0.16f, top + fh * 0.48f),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                    LauncherAliasManager.AliasOption.DEFAULT -> {
                        val innerOrbR = (ringRadius * (0.62f - safeProgress * 0.14f)).coerceAtLeast(2f)
                        drawCircle(
                            color = accentColor.copy(alpha = ((0.28f + safeProgress * 0.4f) * glyphOpacity).coerceIn(0f, 1f)),
                            radius = innerOrbR,
                            center = center,
                            style = Stroke(width = 1.25.dp.toPx())
                        )

                        val nodeCount = 6
                        val spinOffset = safeProgress * Math.PI * 0.65
                        for (i in 0 until nodeCount) {
                            val active = i < digitsCount
                            val angle = -Math.PI / 2 + i * (2.0 * Math.PI / nodeCount) + spinOffset
                            val nx = center.x + innerOrbR * cos(angle).toFloat()
                            val ny = center.y + innerOrbR * sin(angle).toFloat()
                            drawCircle(
                                color = if (active) accentColor.copy(alpha = glyphOpacity) else trackColor.copy(alpha = (0.55f * glyphOpacity).coerceIn(0f, 1f)),
                                radius = if (active) 3.8.dp.toPx() else 2.2.dp.toPx(),
                                center = Offset(nx, ny)
                            )
                        }

                        val coreR = ((6.dp.toPx() + safeProgress * 3.dp.toPx()) * glyphOpacity).coerceAtLeast(0.5f)
                        drawCircle(
                            color = accentColor.copy(alpha = ((0.7f + safeProgress * 0.3f) * glyphOpacity).coerceIn(0f, 1f)),
                            radius = coreR,
                            center = center
                        )
                    }
                }
            }

            // Crisp progressive animated checkmark inside ring upon UNLOCKING
            if (safeUnlock > 0.15f) {
                val checkT = ((safeUnlock - 0.15f) / 0.7f).coerceIn(0f, 1f)
                val pStart = Offset(center.x - ringRadius * 0.30f, center.y + ringRadius * 0.03f)
                val pMid = Offset(center.x - ringRadius * 0.07f, center.y + ringRadius * 0.25f)
                val pEnd = Offset(center.x + ringRadius * 0.34f, center.y - ringRadius * 0.22f)

                val checkPath = Path().apply {
                    moveTo(pStart.x, pStart.y)
                    if (checkT <= 0.45f) {
                        val seg = checkT / 0.45f
                        lineTo(
                            pStart.x + (pMid.x - pStart.x) * seg,
                            pStart.y + (pMid.y - pStart.y) * seg
                        )
                    } else {
                        lineTo(pMid.x, pMid.y)
                        val seg = ((checkT - 0.45f) / 0.55f).coerceIn(0f, 1f)
                        lineTo(
                            pMid.x + (pEnd.x - pMid.x) * seg,
                            pMid.y + (pEnd.y - pMid.y) * seg
                        )
                    }
                }
                drawPath(
                    path = checkPath,
                    color = accentColor,
                    style = Stroke(
                        width = 3.5.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }
        }
    }
}

/**
 * Compact orbital aperture spinner used for inline import and decryption feedback (Sprint D).
 */
@Composable
fun ApertureSpinner(
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 18.dp,
    tint: Color = MaterialTheme.colorScheme.primary
) {
    val transition = rememberInfiniteTransition(label = "apertureSpinner")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = LinearEasing)
        ),
        label = "apertureSpinnerAngle"
    )
    Canvas(modifier = modifier.size(size)) {
        val strokeW = 2.dp.toPx()
        val r = (this.size.minDimension / 2f - strokeW).coerceAtLeast(2f)
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        drawCircle(
            color = tint.copy(alpha = 0.22f),
            radius = r,
            center = c,
            style = Stroke(width = strokeW)
        )
        drawArc(
            color = tint,
            startAngle = angle - 90f,
            sweepAngle = 220f,
            useCenter = false,
            topLeft = Offset(c.x - r, c.y - r),
            size = Size(r * 2f, r * 2f),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
        drawCircle(
            color = tint.copy(alpha = 0.85f),
            radius = (r * 0.28f).coerceAtLeast(1.5f),
            center = c
        )
    }
}
