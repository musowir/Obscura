package com.obscura.gallery.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obscura.gallery.R
import com.obscura.gallery.ui.designsystem.FloatingToolbarShape
import com.obscura.gallery.ui.designsystem.ObscuraIcons
import kotlin.math.abs

@Composable
fun LiquidFloatingNavBar(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val photosLabel = stringResource(R.string.nav_photos)
    val albumsLabel = stringResource(R.string.nav_albums)
    val searchLabel = stringResource(R.string.nav_search)
    val settingsLabel = stringResource(R.string.nav_settings)
    val navItems = remember(photosLabel, albumsLabel, searchLabel, settingsLabel) {
        listOf(
            ObscuraIcons.Photos to photosLabel,
            ObscuraIcons.Albums to albumsLabel,
            ObscuraIcons.Search to searchLabel,
            ObscuraIcons.Settings to settingsLabel
        )
    }
    var previousIndex by remember { mutableStateOf(selectedIndex) }
    val movingRight = selectedIndex >= previousIndex
    LaunchedEffect(selectedIndex) {
        previousIndex = selectedIndex
    }

    val targetStartFrac = selectedIndex.toFloat() / navItems.size.toFloat()
    val targetEndFrac = (selectedIndex + 1).toFloat() / navItems.size.toFloat()

    val startFrac by animateFloatAsState(
        targetValue = targetStartFrac,
        animationSpec = spring(
            dampingRatio = 0.64f,
            stiffness = if (movingRight) 210f else 560f
        ),
        label = "dropletStartFrac"
    )
    val endFrac by animateFloatAsState(
        targetValue = targetEndFrac,
        animationSpec = spring(
            dampingRatio = 0.64f,
            stiffness = if (movingRight) 560f else 210f
        ),
        label = "dropletEndFrac"
    )

    val dropletFill = MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
    val dropletHighlight = MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)

    Surface(
        shape = FloatingToolbarShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.80f),
        shadowElevation = 12.dp,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.16f),
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                )
            )
        ),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .clip(FloatingToolbarShape)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                if (w <= 4f || h <= 4f) return@Canvas

                val strokeHalf = 0.5.dp.toPx()
                val tabW = (w / navItems.size.toFloat()).coerceAtLeast(1f)
                val bounds = computeLiquidDropletBounds(
                    width = w,
                    startFrac = startFrac,
                    endFrac = endFrac,
                    tabCount = navItems.size
                )
                val l = (bounds.first + strokeHalf).coerceAtLeast(strokeHalf)
                val r = (bounds.second - strokeHalf).coerceAtMost(w - strokeHalf)
                val t = strokeHalf
                val b = h - strokeHalf
                val span = (r - l).coerceAtLeast(2f)
                val boxH = (b - t).coerceAtLeast(2f)
                val stretch = (abs(bounds.second - bounds.first - tabW) / tabW).coerceIn(0f, 1.5f)
                val waistPinch = (boxH * 0.22f * stretch).coerceAtMost(boxH * 0.30f)
                val cornerR = (24.dp.toPx() - strokeHalf).coerceIn(1f, minOf(boxH / 2f, span / 2f))
                val midX = (l + r) / 2f
                val gradRadius = (span * 0.7f).takeIf { it.isFinite() && it > 1f } ?: 1f

                val dropletPath = Path().apply {
                    moveTo(l + cornerR, t)
                    if (waistPinch > 0.5f) {
                        cubicTo(
                            l + span * 0.35f, t + waistPinch,
                            l + span * 0.65f, t + waistPinch,
                            r - cornerR, t
                        )
                    } else {
                        lineTo(r - cornerR, t)
                    }
                    arcTo(
                        rect = Rect(r - 2f * cornerR, t, r, t + 2f * cornerR),
                        startAngleDegrees = -90f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false
                    )
                    lineTo(r, b - cornerR)
                    arcTo(
                        rect = Rect(r - 2f * cornerR, b - 2f * cornerR, r, b),
                        startAngleDegrees = 0f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false
                    )
                    if (waistPinch > 0.5f) {
                        cubicTo(
                            l + span * 0.65f, b - waistPinch,
                            l + span * 0.35f, b - waistPinch,
                            l + cornerR, b
                        )
                    } else {
                        lineTo(l + cornerR, b)
                    }
                    arcTo(
                        rect = Rect(l, b - 2f * cornerR, l + 2f * cornerR, b),
                        startAngleDegrees = 90f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false
                    )
                    lineTo(l, t + cornerR)
                    arcTo(
                        rect = Rect(l, t, l + 2f * cornerR, t + 2f * cornerR),
                        startAngleDegrees = 180f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false
                    )
                    close()
                }

                drawPath(
                    path = dropletPath,
                    brush = Brush.radialGradient(
                        colors = listOf(
                            dropletFill.copy(alpha = 0.30f),
                            dropletFill.copy(alpha = 0.18f)
                        ),
                        center = Offset(midX, h / 2f),
                        radius = gradRadius
                    )
                )
                drawPath(
                    path = dropletPath,
                    color = dropletHighlight,
                    style = Stroke(width = 1.dp.toPx())
                )
            }

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                navItems.forEachIndexed { index, (icon, label) ->
                    val isSelected = index == selectedIndex
                    val contentColor by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = tween(durationMillis = 180),
                        label = "navItemColor"
                    )
                    val iconScale by animateFloatAsState(
                        targetValue = if (isSelected) 1.08f else 0.96f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "navItemScale"
                    )
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(FloatingToolbarShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onSelect(index) }
                            )
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = label,
                            tint = contentColor,
                            modifier = Modifier
                                .size(20.dp)
                                .graphicsLayer {
                                    scaleX = iconScale
                                    scaleY = iconScale
                                }
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = label,
                            fontSize = 10.sp,
                            color = contentColor,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

internal fun computeLiquidDropletBounds(
    width: Float,
    startFrac: Float,
    endFrac: Float,
    tabCount: Int
): Pair<Float, Float> {
    if (!width.isFinite() || width <= 0f || tabCount <= 0) return 0f to 1f
    val tabW = (width / tabCount.toFloat()).coerceAtLeast(1f)
    val minSpan = (tabW * 0.45f).coerceAtMost(width * 0.5f)
    val maxLeft = (width - minSpan).coerceAtLeast(0f)
    val safeStart = if (startFrac.isFinite()) startFrac else 0f
    val safeEnd = if (endFrac.isFinite()) endFrac else safeStart + (1f / tabCount)
    val left = (safeStart * width).coerceIn(0f, maxLeft)
    val minRight = (left + minSpan).coerceAtMost(width)
    val right = (safeEnd * width).coerceIn(minRight, width)
    return left to right
}
