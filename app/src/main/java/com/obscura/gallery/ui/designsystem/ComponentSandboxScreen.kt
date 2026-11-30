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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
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
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            // Header
            Text(
                text = "Design System Sandbox",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Aperture & Darkroom identity tokens (Section 6)",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Sandbox Controls Panel
            Surface(
                shape = ControlShape,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Sandbox Controls",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    // Theme selector chips
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = themeMode == ThemeMode.LIGHT,
                            onClick = { onThemeModeChange(ThemeMode.LIGHT) },
                            label = { Text("Light") }
                        )
                        FilterChip(
                            selected = themeMode == ThemeMode.DARK,
                            onClick = { onThemeModeChange(ThemeMode.DARK) },
                            label = { Text("Dark") }
                        )
                        FilterChip(
                            selected = themeMode == ThemeMode.TRUE_DARK,
                            onClick = { onThemeModeChange(ThemeMode.TRUE_DARK) },
                            label = { Text("True-Dark") }
                        )
                    }

                    // Toggles for Dynamic Color and Font Size
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Dynamic Color",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Switch(checked = dynamicColor, onCheckedChange = onDynamicColorChange)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Large Font Scale (1.3x)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Switch(checked = isLargeFont, onCheckedChange = onLargeFontChange)
                    }
                }
            }

            // 1. Signature Aperture Iris Unlock Indicator
            SectionTitle(title = "Signature Aperture Iris")
            Surface(
                shape = ControlShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ApertureIrisIndicator(digitsCount = pinDigitCount)
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "Passcode Digits: $pinDigitCount / 6",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { if (pinDigitCount > 0) pinDigitCount-- },
                            enabled = pinDigitCount > 0
                        ) {
                            Text("Remove Digit")
                        }
                        Button(
                            onClick = { if (pinDigitCount < 6) pinDigitCount++ },
                            enabled = pinDigitCount < 6
                        ) {
                            Text("Add Digit")
                        }
                    }
                }
            }

            // 2. Buttons Specimen
            SectionTitle(title = "Buttons & Actions")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {},
                    shape = ControlShape,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Primary Action")
                }
                FilledTonalButton(
                    onClick = {},
                    shape = ControlShape,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Tonal Action")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {},
                    shape = ControlShape,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = {},
                    shape = ControlShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Delete forever")
                }
            }

            // 3. Selection Controls
            SectionTitle(title = "Selection Controls")
            Surface(
                shape = ControlShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Screen Privacy (FLAG_SECURE)", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = switchChecked, onCheckedChange = { switchChecked = it })
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Scrub EXIF on export", style = MaterialTheme.typography.bodyMedium)
                        Checkbox(checked = checkboxChecked, onCheckedChange = { checkboxChecked = it })
                    }
                }
            }

            // 4. Tabular Metadata specimen
            SectionTitle(title = "Tabular Typography")
            Surface(
                shape = ControlShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Vault Item Count", style = MaterialTheme.typography.bodyMedium)
                        Text("14,204 items", style = MaterialTheme.typography.labelMedium)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Decrypted RAM Size", style = MaterialTheme.typography.bodyMedium)
                        Text("12.4 MB", style = MaterialTheme.typography.labelMedium)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Import Timestamp", style = MaterialTheme.typography.bodyMedium)
                        Text("2026-11-30 06:40:12", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            Spacer(modifier = Modifier.height(30.dp))
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onBackground
    )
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
            .size(120.dp)
            .clip(CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(110.dp)) {
            val center = Offset(size.width / 2, size.height / 2)
            val outerRadius = size.width / 2 - 4.dp.toPx()
            val innerRadius = outerRadius * (1f - animatedProgress * 0.45f)

            // Outer ring
            drawCircle(
                color = trackColor,
                radius = outerRadius,
                style = Stroke(width = 2.dp.toPx())
            )

            // 6 Aperture blades
            val bladeCount = 6
            for (i in 0 until bladeCount) {
                val angleDeg = (i * 60f) + (animatedProgress * 30f)
                val angleRad = Math.toRadians(angleDeg.toDouble())
                val startX = center.x + outerRadius * cos(angleRad).toFloat()
                val startY = center.y + outerRadius * sin(angleRad).toFloat()

                val tangentAngleRad = Math.toRadians((angleDeg + 95f).toDouble())
                val endX = center.x + innerRadius * cos(tangentAngleRad).toFloat()
                val endY = center.y + innerRadius * sin(tangentAngleRad).toFloat()

                drawLine(
                    color = strokeColor,
                    start = Offset(startX, startY),
                    end = Offset(endX, endY),
                    strokeWidth = 2.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        // Center state icon
        Icon(
            imageVector = if (digitsCount >= 6) Icons.Default.LockOpen else Icons.Default.Lock,
            contentDescription = null,
            tint = strokeColor,
            modifier = Modifier.size(28.dp)
        )
    }
}
