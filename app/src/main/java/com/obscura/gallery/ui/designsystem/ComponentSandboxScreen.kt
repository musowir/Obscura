package com.obscura.gallery.ui.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

/**
 * Debug-only Component Sandbox screen (P0-6).
 * Demonstrates all tokens and components across:
 * - Light, Dark, and True-Dark themes
 * - Dynamic color ON and OFF
 * - Default (1.0x) and Large (1.3x) font scales
 */
@Composable
fun ComponentSandboxScreen(
    onBack: (() -> Unit)? = null
) {
    var themeMode by remember { mutableStateOf(ThemeMode.TRUE_DARK) }
    var dynamicColor by remember { mutableStateOf(false) }
    var isLargeFont by remember { mutableStateOf(false) }

    val currentDensity = LocalDensity.current
    val fontScale = if (isLargeFont) 1.3f else 1.0f
    val customDensity = remember(currentDensity, fontScale) {
        Density(density = currentDensity.density, fontScale = fontScale)
    }

    CompositionLocalProvider(LocalDensity provides customDensity) {
        ObscuraTheme(
            themeMode = themeMode,
            dynamicColor = dynamicColor
        ) {
            SandboxContent(
                themeMode = themeMode,
                onThemeModeChange = { themeMode = it },
                dynamicColor = dynamicColor,
                onDynamicColorChange = { dynamicColor = it },
                isLargeFont = isLargeFont,
                onLargeFontChange = { isLargeFont = it },
                onBack = onBack
            )
        }
    }
}

@Composable
private fun SandboxContent(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    isLargeFont: Boolean,
    onLargeFontChange: (Boolean) -> Unit,
    onBack: (() -> Unit)? = null
) {
    val scrollState = rememberScrollState()
    var pinDigitCount by remember { mutableIntStateOf(3) }
    var switchChecked by remember { mutableStateOf(true) }
    var checkboxChecked by remember { mutableStateOf(true) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(scrollState)
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            // Minimalist Header Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Column {
                    Text(
                        text = "Obscura Component Sandbox",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Aperture & darkroom design tokens • Section 6",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Minimal Segmented Theme Switcher (Quiet, non-carded)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(
                    ThemeMode.TRUE_DARK to "True-Dark",
                    ThemeMode.DARK to "Dark",
                    ThemeMode.LIGHT to "Light"
                ).forEach { (mode, label) ->
                    val isSelected = themeMode == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onThemeModeChange(mode) }
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.surface else Color.Transparent
                            )
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Toggles Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Dynamic color (Wall-paper adaptive)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Switch(checked = dynamicColor, onCheckedChange = onDynamicColorChange)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Large font scale (1.3x)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Switch(checked = isLargeFont, onCheckedChange = onLargeFontChange)
            }

            // 1. Signature Aperture Iris Hero
            SectionDivider(title = "Signature Aperture Iris")
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                ApertureIrisIndicator(digitsCount = pinDigitCount)
                Spacer(modifier = Modifier.height(14.dp))
                // 6 Minimalist Pearl Dots
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (i in 0 until 6) {
                        val isFilled = i < pinDigitCount
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isFilled) MaterialTheme.colorScheme.primary else Color.Transparent
                                )
                                .border(
                                    1.dp,
                                    if (isFilled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    CircleShape
                                )
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Passcode: $pinDigitCount / 6 • Blades tighten on each input",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 2. Timeline Grid & Real Photography Specimen
            SectionDivider(title = "Timeline & Real Photography Specimen")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "October 2026",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "4 photos • 18.2 MB",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 3-column photo grid simulation
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(130.dp)
                        .clip(PhotoTileShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.BottomStart
                ) {
                    Text(
                        text = "portrait.jpg",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(6.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(130.dp)
                        .clip(PhotoTileShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.BottomStart
                ) {
                    Text(
                        text = "★ favorite",
                        style = MaterialTheme.typography.labelSmall,
                        color = FunctionalFavoriteDark,
                        modifier = Modifier.padding(6.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(130.dp)
                        .clip(PhotoTileShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.BottomStart
                ) {
                    Text(
                        text = "night.jpg",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(6.dp)
                    )
                }
            }

            // 3. Actions & Plain Verbs
            SectionDivider(title = "Actions & Plain Verbs")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {},
                    shape = ControlShape,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Move to Obscura")
                }
                OutlinedButton(
                    onClick = {},
                    shape = ControlShape,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cancel")
                }
            }

            Button(
                onClick = {},
                shape = ControlShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Delete forever")
            }

            // 4. Hardware Gate & System Privacy
            SectionDivider(title = "Hardware Gate & System Privacy")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Screen privacy (FLAG_SECURE)", style = MaterialTheme.typography.bodyMedium)
                    Text("Blinds task switcher and blocks capture", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = switchChecked, onCheckedChange = { switchChecked = it })
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Scrub EXIF metadata on export", style = MaterialTheme.typography.bodyMedium)
                    Text("Strips GPS coordinates and hardware tags", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Checkbox(checked = checkboxChecked, onCheckedChange = { checkboxChecked = it })
            }

            // 5. Restrained Glass Specimen (Floating Toolbar)
            SectionDivider(title = "Restrained Glass Specimen (Floating Toolbar)")
            Surface(
                shape = FloatingToolbarShape,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Text("Photos", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        Text("Albums", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        Text("Search", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Settings, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        Text("Settings", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SectionDivider(title: String) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground
        )
    }
}

/**
 * Signature Aperture Iris ring that rotates and tightens blades as digits are entered.
 */
@Composable
fun ApertureIrisIndicator(
    digitsCount: Int,
    modifier: Modifier = Modifier
) {
    val progress = (digitsCount / 6f).coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = ObscuraMotion.ApertureSpring,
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

            // Outer lens bezel
            drawCircle(
                color = trackColor,
                radius = outerRadius,
                style = Stroke(width = 1.5.dp.toPx())
            )

            // Calibration micro-tick marks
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

            // 9 Precision Optical Iris Blades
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

            // Center Dark Pupil Circle
            drawCircle(
                color = strokeColor,
                radius = pupilRadius,
                style = Stroke(width = 1.5.dp.toPx())
            )
        }
    }
}
