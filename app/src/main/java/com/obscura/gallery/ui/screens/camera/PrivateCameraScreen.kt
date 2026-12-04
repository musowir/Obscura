package com.obscura.gallery.ui.screens.camera

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.media.ImageReader
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Range
import android.util.Size
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.GridOff
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Highlight
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.repository.VaultRepository
import com.obscura.gallery.ui.components.ApertureSpinner
import com.obscura.gallery.ui.components.EncryptedThumbnail
import com.obscura.gallery.ui.designsystem.ObscuraIcons
import com.obscura.gallery.ui.designsystem.TabularFigures
import com.obscura.gallery.ui.designsystem.TrueDarkBackground
import com.obscura.gallery.util.DebugLogger
import com.obscura.gallery.util.ImageOrientationUtil
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt

enum class CameraCaptureMode {
    PHOTO,
    VIDEO
}

enum class CameraFlashMode(val label: String) {
    OFF("Off"),
    AUTO("Auto"),
    ON("On"),
    TORCH("Torch")
}

data class CameraCapabilities(
    val minZoom: Float = 1f,
    val maxZoom: Float = 1f,
    val hasFlash: Boolean = false,
    val exposureRange: Range<Int> = Range(0, 0),
    val supportsTapFocus: Boolean = false
)

/**
 * In-app direct-to-vault private camera conforming to Agent Brief §2 & §8.2:
 * - Photos capture directly via Camera2 ImageReader into RAM and encrypt immediately.
 * - Videos record into app-private temp file under noBackupFilesDir, stream-encrypt, and wipe.
 * - Supports tap-to-focus/AE metering, pinch & pill zoom, flash/torch cycle, EV exposure slider,
 *   rule-of-thirds composition grid, and bottom-left instant shot preview.
 */
@Composable
fun PrivateCameraScreen(
    cameraTempDir: File,
    onPhotoCaptured: (ByteArray) -> Unit,
    onVideoCaptured: (File) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    latestMedia: EncryptedMedia? = null,
    repository: VaultRepository? = null,
    onOpenMedia: (EncryptedMedia) -> Unit = {}
) {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasCameraPermission = results[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        hasAudioPermission = results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission || !hasAudioPermission) {
            permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }
    }

    var captureMode by remember { mutableStateOf(CameraCaptureMode.PHOTO) }
    var useFrontCamera by remember { mutableStateOf(false) }
    var isCapturing by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var recordingSeconds by remember { mutableLongStateOf(0L) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var shutterFlash by remember { mutableStateOf(false) }

    var flashMode by remember { mutableStateOf(CameraFlashMode.OFF) }
    var showGridLines by remember { mutableStateOf(false) }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var exposureComp by remember { mutableIntStateOf(0) }
    var focusTapPoint by remember { mutableStateOf<Offset?>(null) }
    var showExposureSlider by remember { mutableStateOf(false) }
    var capabilities by remember { mutableStateOf(CameraCapabilities()) }

    // Instant in-RAM thumbnail of the photo just snapped during this session
    var instantPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(shutterFlash) {
        if (shutterFlash) {
            delay(95L)
            shutterFlash = false
        }
    }

    LaunchedEffect(focusTapPoint) {
        if (focusTapPoint != null) {
            delay(2600L)
            focusTapPoint = null
            showExposureSlider = false
        }
    }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            recordingSeconds = 0L
            while (isRecording) {
                delay(1000L)
                recordingSeconds += 1L
            }
        }
    }

    val cameraController = remember {
        PrivateCameraController(
            context = context,
            tempDir = cameraTempDir,
            onCapabilitiesChanged = { caps ->
                capabilities = caps
                zoomRatio = zoomRatio.coerceIn(caps.minZoom, caps.maxZoom)
                exposureComp = exposureComp.coerceIn(caps.exposureRange.lower, caps.exposureRange.upper)
            }
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            instantPreviewBitmap?.recycle()
            instantPreviewBitmap = null
            cameraController.release()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TrueDarkBackground)
    ) {
        if (!hasCameraPermission) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "Camera permission needed",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Obscura uses the camera directly so photos and videos never touch the public system gallery.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(24.dp))
                Button(onClick = {
                    permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                }) {
                    Text("Allow camera access")
                }
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.White.copy(alpha = 0.1f),
                    modifier = Modifier.clickable { onClose() }
                ) {
                    Text(
                        text = "Back",
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp)
                    )
                }
            }
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                // Full-width Rectangular Viewfinder:
                // Photo (3:4) sits cleanly between top and bottom bars; Video (9:16) spans full screen width edge-to-edge.
                val targetAspect = if (captureMode == CameraCaptureMode.PHOTO) 3f / 4f else 9f / 16f
                val stageModifier = if (captureMode == CameraCaptureMode.PHOTO) {
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(top = 64.dp, bottom = 192.dp)
                } else {
                    Modifier.fillMaxSize()
                }

                Box(
                    modifier = stageModifier,
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(targetAspect)
                            .clipToBounds()
                            .pointerInput(capabilities.maxZoom, useFrontCamera) {
                                detectTapGestures(
                                    onTap = { tap ->
                                        focusTapPoint = tap
                                        showExposureSlider = capabilities.exposureRange.upper > capabilities.exposureRange.lower
                                        val nx = (tap.x / size.width.toFloat()).coerceIn(0f, 1f)
                                        val ny = (tap.y / size.height.toFloat()).coerceIn(0f, 1f)
                                        cameraController.focusAt(nx, ny)
                                    }
                                )
                            }
                            .pointerInput(capabilities.minZoom, capabilities.maxZoom) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    do {
                                        val event = awaitPointerEvent()
                                        val pressedCount = event.changes.count { it.pressed }
                                        if (pressedCount >= 2 && capabilities.maxZoom > capabilities.minZoom + 0.05f) {
                                            val z = event.calculateZoom()
                                            if (z != 1f) {
                                                val nextZoom = (zoomRatio * z).coerceIn(capabilities.minZoom, capabilities.maxZoom)
                                                zoomRatio = nextZoom
                                                cameraController.setZoomRatio(nextZoom)
                                                event.changes.forEach { it.consume() }
                                            }
                                        }
                                    } while (event.changes.any { it.pressed })
                                }
                            }
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                TextureView(ctx).apply {
                                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                            cameraController.attachSurface(this@apply, useFrontCamera)
                                        }

                                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                                            cameraController.configureTransform(this@apply, w, h)
                                        }

                                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                            cameraController.closeCamera()
                                            return true
                                        }

                                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                                    }
                                }
                            },
                            update = { textureView ->
                                if (textureView.isAvailable && !isRecording) {
                                    cameraController.switchLensIfNeeded(textureView, useFrontCamera)
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )

                        // Rule of thirds 3x3 grid overlay
                        if (showGridLines) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val lineColor = Color.White.copy(alpha = 0.28f)
                                val stroke = 1.dp.toPx()
                                for (i in 1..2) {
                                    val gx = size.width * i / 3f
                                    val gy = size.height * i / 3f
                                    drawLine(lineColor, Offset(gx, 0f), Offset(gx, size.height), strokeWidth = stroke)
                                    drawLine(lineColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = stroke)
                                }
                            }
                        }

                        // Focus Reticle at tap coordinate
                        val tap = focusTapPoint
                        if (tap != null) {
                            val reticleRadius by animateFloatAsState(
                                targetValue = 30f,
                                animationSpec = tween(180),
                                label = "focusReticle"
                            )
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawCircle(
                                    color = Color(0xFFFFD54F),
                                    radius = reticleRadius.dp.toPx(),
                                    center = tap,
                                    style = Stroke(width = 2.dp.toPx())
                                )
                                drawCircle(
                                    color = Color(0xFFFFD54F).copy(alpha = 0.35f),
                                    radius = 4.dp.toPx(),
                                    center = tap
                                )
                            }
                        }

                        // Brief shutter blackout flash on capture
                        if (shutterFlash) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.65f))
                            )
                        }
                    }
                }

                // Pinned Top HUD bar (fixed position regardless of frame mode)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .align(Alignment.TopCenter),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { if (!isRecording) onClose() },
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f))
                    ) {
                        Icon(
                            imageVector = ObscuraIcons.ArrowBack,
                            contentDescription = "Close camera",
                            tint = Color.White,
                            modifier = Modifier.size(21.dp)
                        )
                    }

                    // Direct-to-vault badge or recording timer
                    Surface(
                        color = if (isRecording) Color(0xCCBA1A1A) else Color.Black.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isRecording) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(Color.White)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                val mins = recordingSeconds / 60
                                val secs = recordingSeconds % 60
                                Text(
                                    text = "%02d:%02d".format(mins, secs),
                                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = TabularFigures),
                                    color = Color.White
                                )
                            } else {
                                Icon(
                                    imageVector = ObscuraIcons.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = statusText ?: "Direct to vault",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (capabilities.hasFlash) {
                            IconButton(
                                onClick = {
                                    val next = when (flashMode) {
                                        CameraFlashMode.OFF -> CameraFlashMode.AUTO
                                        CameraFlashMode.AUTO -> CameraFlashMode.ON
                                        CameraFlashMode.ON -> CameraFlashMode.TORCH
                                        CameraFlashMode.TORCH -> CameraFlashMode.OFF
                                    }
                                    flashMode = next
                                    cameraController.setFlashMode(next)
                                },
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.45f))
                            ) {
                                Icon(
                                    imageVector = when (flashMode) {
                                        CameraFlashMode.OFF -> Icons.Rounded.FlashOff
                                        CameraFlashMode.AUTO -> Icons.Rounded.FlashAuto
                                        CameraFlashMode.ON -> Icons.Rounded.FlashOn
                                        CameraFlashMode.TORCH -> Icons.Rounded.Highlight
                                    },
                                    contentDescription = "Flash ${flashMode.label}",
                                    tint = if (flashMode == CameraFlashMode.OFF) Color.White else Color(0xFFFFD54F),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        IconButton(
                            onClick = { showGridLines = !showGridLines },
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.45f))
                        ) {
                            Icon(
                                imageVector = if (showGridLines) Icons.Rounded.GridOn else Icons.Rounded.GridOff,
                                contentDescription = "Toggle grid lines",
                                tint = if (showGridLines) MaterialTheme.colorScheme.primary else Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                // Exposure EV Compensation Strip pinned at CenterEnd
                AnimatedVisibility(
                    visible = showExposureSlider && capabilities.exposureRange.upper > capabilities.exposureRange.lower,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 12.dp)
                ) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.60f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = "EV ${if (exposureComp > 0) "+$exposureComp" else "$exposureComp"}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TabularFigures),
                                color = Color(0xFFFFD54F)
                            )
                            Slider(
                                value = exposureComp.toFloat(),
                                onValueChange = { next ->
                                    val rounded = next.roundToInt().coerceIn(
                                        capabilities.exposureRange.lower,
                                        capabilities.exposureRange.upper
                                    )
                                    exposureComp = rounded
                                    cameraController.setExposureCompensation(rounded)
                                },
                                valueRange = capabilities.exposureRange.lower.toFloat()..capabilities.exposureRange.upper.toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = Color(0xFFFFD54F),
                                    activeTrackColor = Color(0xFFFFD54F)
                                ),
                                modifier = Modifier.width(120.dp)
                            )
                        }
                    }
                }

                // Stationary Bottom Camera Controls Deck (Zoom, Mode Toggle, Shot Preview / Shutter / Flip)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            if (captureMode == CameraCaptureMode.VIDEO) Color.Black.copy(alpha = 0.42f) else Color.Transparent
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (capabilities.maxZoom > 1.2f || capabilities.minZoom < 0.85f) {
                        val quickStops = buildList {
                            if (capabilities.minZoom < 0.85f) add(capabilities.minZoom)
                            add(1.0f)
                            if (capabilities.maxZoom >= 2.0f) add(2.0f)
                            if (capabilities.maxZoom >= 3.0f) add(3.0f)
                            if (capabilities.maxZoom >= 5.0f) add(5.0f)
                        }
                        Surface(
                            color = Color.Black.copy(alpha = 0.56f),
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                quickStops.forEach { stop ->
                                    val isNearStop = abs(zoomRatio - stop) < 0.2f
                                    val label = if (isNearStop) {
                                        String.format(Locale.US, "%.1fx", zoomRatio)
                                    } else if (stop < 1.0f) {
                                        String.format(Locale.US, "%.1fx", stop)
                                    } else {
                                        "${stop.toInt()}x"
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(if (isNearStop) Color.White.copy(alpha = 0.22f) else Color.Transparent)
                                            .clickable {
                                                zoomRatio = stop.coerceIn(capabilities.minZoom, capabilities.maxZoom)
                                                cameraController.setZoomRatio(zoomRatio)
                                            }
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TabularFigures),
                                            color = if (isNearStop) Color(0xFFFFD54F) else Color.White
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    // Mode switcher (Photo / Video)
                    Surface(
                        color = Color.Black.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(24.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
                    ) {
                        Row(modifier = Modifier.padding(4.dp)) {
                            CameraCaptureMode.entries.forEach { mode ->
                                val selected = captureMode == mode
                                val pillBg by animateColorAsState(
                                    targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                    animationSpec = tween(180),
                                    label = "cameraModeBg"
                                )
                                val pillFg by animateColorAsState(
                                    targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else Color.White.copy(alpha = 0.78f),
                                    animationSpec = tween(180),
                                    label = "cameraModeFg"
                                )
                                Surface(
                                    color = pillBg,
                                    shape = RoundedCornerShape(20.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(20.dp))
                                        .clickable(enabled = !isRecording && !isCapturing) {
                                            captureMode = mode
                                        }
                                ) {
                                    Text(
                                        text = if (mode == CameraCaptureMode.PHOTO) "Photo" else "Video",
                                        color = pillFg,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Bottom Bar: [Bottom-Left Live Shot Preview]  [Center Shutter]  [Bottom-Right Flip Lens]
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Bottom-Left Captured Thumbnail Preview (crisp rectangular thumbnail)
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clipToBounds()
                                .background(Color.Black.copy(alpha = 0.5f))
                                .border(1.5.dp, Color.White.copy(alpha = 0.55f))
                                .clickable(enabled = !isRecording && latestMedia != null) {
                                    latestMedia?.let { onOpenMedia(it) }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            val ramBmp = instantPreviewBitmap
                            when {
                                ramBmp != null -> {
                                    Image(
                                        bitmap = ramBmp.asImageBitmap(),
                                        contentDescription = "Inspect last captured shot",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                latestMedia != null && repository != null -> {
                                    EncryptedThumbnail(
                                        media = latestMedia,
                                        repository = repository,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                else -> {
                                    Icon(
                                        imageVector = ObscuraIcons.Photos,
                                        contentDescription = "No recent vault media",
                                        tint = Color.White.copy(alpha = 0.5f),
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }

                        // Shutter Button
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .clip(CircleShape)
                                .border(3.dp, Color.White, CircleShape)
                                .clickable(enabled = !isCapturing) {
                                    if (captureMode == CameraCaptureMode.PHOTO) {
                                        isCapturing = true
                                        shutterFlash = true
                                        statusText = "Encrypting..."
                                        cameraController.capturePhoto { jpegBytes ->
                                            if (jpegBytes != null) {
                                                val thumbBmp = decodePreviewThumbnail(jpegBytes)
                                                if (thumbBmp != null) {
                                                    instantPreviewBitmap?.recycle()
                                                    instantPreviewBitmap = thumbBmp
                                                }
                                                onPhotoCaptured(jpegBytes)
                                                statusText = "Saved to vault"
                                            } else {
                                                statusText = "Capture failed"
                                            }
                                            isCapturing = false
                                        }
                                    } else {
                                        if (!isRecording) {
                                            isRecording = true
                                            cameraController.startVideoRecording(withAudio = hasAudioPermission) { started ->
                                                if (!started) {
                                                    isRecording = false
                                                    statusText = "Could not start recording"
                                                }
                                            }
                                        } else {
                                            isCapturing = true
                                            statusText = "Encrypting video..."
                                            isRecording = false
                                            cameraController.stopVideoRecording { file ->
                                                if (file != null) {
                                                    instantPreviewBitmap?.recycle()
                                                    instantPreviewBitmap = null
                                                    onVideoCaptured(file)
                                                    statusText = "Video saved to vault"
                                                } else {
                                                    statusText = "Video save failed"
                                                }
                                                isCapturing = false
                                            }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            val shutterInnerSize by animateDpAsState(
                                targetValue = when {
                                    isRecording -> 28.dp
                                    captureMode == CameraCaptureMode.VIDEO -> 58.dp
                                    else -> 60.dp
                                },
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMedium
                                ),
                                label = "shutterInnerSize"
                            )
                            val shutterInnerRadius by animateDpAsState(
                                targetValue = if (isRecording) 6.dp else 30.dp,
                                animationSpec = tween(180),
                                label = "shutterInnerRadius"
                            )
                            val shutterInnerColor by animateColorAsState(
                                targetValue = if (captureMode == CameraCaptureMode.PHOTO) Color.White else Color(0xFFDF3B3B),
                                animationSpec = tween(180),
                                label = "shutterInnerColor"
                            )
                            if (isCapturing) {
                                ApertureSpinner(
                                    size = 34.dp,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(shutterInnerSize)
                                        .clip(RoundedCornerShape(shutterInnerRadius))
                                        .background(shutterInnerColor)
                                )
                            }
                        }

                        // Bottom-Right Lens Flip Button
                        val lensRotation by animateFloatAsState(
                            targetValue = if (useFrontCamera) 180f else 0f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            ),
                            label = "lensFlipRotation"
                        )
                        IconButton(
                            onClick = {
                                if (!isRecording && !isCapturing) {
                                    useFrontCamera = !useFrontCamera
                                    zoomRatio = 1f
                                    exposureComp = 0
                                }
                            },
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.5f))
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Cameraswitch,
                                contentDescription = "Switch camera",
                                tint = Color.White,
                                modifier = Modifier
                                    .size(24.dp)
                                    .graphicsLayer { rotationY = lensRotation }
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun decodePreviewThumbnail(jpegBytes: ByteArray): Bitmap? {
    return try {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, opts)
        var sample = 1
        while (opts.outWidth / (sample * 2) >= 240 && opts.outHeight / (sample * 2) >= 240) {
            sample *= 2
        }
        ImageOrientationUtil.decodeOrientedBitmap(jpegBytes, sampleSize = sample)
    } catch (_: Throwable) {
        null
    }
}

private class PrivateCameraController(
    private val context: Context,
    private val tempDir: File,
    private val onCapabilitiesChanged: (CameraCapabilities) -> Unit
) {
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var handlerThread: HandlerThread? = null
    private var bgHandler: Handler? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var mediaRecorder: MediaRecorder? = null
    private var currentTempVideoFile: File? = null

    private var attachedTextureView: TextureView? = null
    private var currentLensFront: Boolean? = null
    private var activeCameraId: String? = null
    private var activeCharacteristics: CameraCharacteristics? = null
    private var previewSize: Size = Size(1280, 720)
    private var sensorOrientation: Int = 90
    private var activePreviewSurface: Surface? = null

    private var currentZoomRatio: Float = 1f
    private var currentFlashMode: CameraFlashMode = CameraFlashMode.OFF
    private var currentExposureComp: Int = 0
    private var currentCapabilities: CameraCapabilities = CameraCapabilities()
    private var activeArraySize: Rect? = null

    private fun ensureBgThread() {
        if (handlerThread == null) {
            handlerThread = HandlerThread("ObscuraCamThread").apply { start() }
            bgHandler = Handler(handlerThread!!.looper)
        }
    }

    fun attachSurface(textureView: TextureView, front: Boolean) {
        attachedTextureView = textureView
        if (currentLensFront != front || cameraDevice == null) {
            currentLensFront = front
            openCamera(textureView, front)
        }
    }

    fun switchLensIfNeeded(textureView: TextureView, front: Boolean) {
        if (currentLensFront != front) {
            currentLensFront = front
            currentZoomRatio = 1f
            currentExposureComp = 0
            closeCamera()
            openCamera(textureView, front)
        }
    }

    @SuppressLint("MissingPermission")
    private fun openCamera(textureView: TextureView, front: Boolean) {
        ensureBgThread()
        val targetFacing = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        val camId = cameraManager.cameraIdList.firstOrNull { id ->
            cameraManager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == targetFacing
        } ?: cameraManager.cameraIdList.firstOrNull() ?: return

        activeCameraId = camId
        val chars = cameraManager.getCameraCharacteristics(camId)
        activeCharacteristics = chars
        sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        activeArraySize = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)

        val minZ: Float
        val maxZ: Float
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val zRange = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            minZ = zRange?.lower ?: 1f
            maxZ = zRange?.upper ?: (chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f)
        } else {
            minZ = 1f
            maxZ = chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f
        }
        val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        val evRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE) ?: Range(0, 0)
        val afRegions = chars.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0
        currentCapabilities = CameraCapabilities(
            minZoom = minZ,
            maxZoom = maxZ.coerceAtLeast(minZ),
            hasFlash = hasFlash,
            exposureRange = evRange,
            supportsTapFocus = afRegions > 0 && activeArraySize != null
        )
        onCapabilitiesChanged(currentCapabilities)

        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val previewChoices = map?.getOutputSizes(SurfaceTexture::class.java)
        // Prefer full 4:3 sensor aspect so 1x does not crop off sides relative to active array
        val fourByThreePreviews = previewChoices?.filter {
            it.width <= 1920 && it.height <= 1440 && abs((it.width.toFloat() / it.height.toFloat()) - (4f / 3f)) < 0.08f
        }
        previewSize = fourByThreePreviews?.maxByOrNull { it.width * it.height }
            ?: previewChoices?.firstOrNull { it.width <= 1920 && it.height <= 1080 }
            ?: Size(1280, 960)

        val jpegSizes = map?.getOutputSizes(ImageFormat.JPEG)
        val fourByThreeJpegs = jpegSizes?.filter {
            it.width <= 4096 && it.height <= 3072 && abs((it.width.toFloat() / it.height.toFloat()) - (4f / 3f)) < 0.08f
        }
        val photoSize = fourByThreeJpegs?.maxByOrNull { it.width * it.height }
            ?: jpegSizes?.firstOrNull { it.width <= 2560 && it.height <= 1920 }
            ?: Size(1920, 1440)
        imageReader?.close()
        imageReader = ImageReader.newInstance(photoSize.width, photoSize.height, ImageFormat.JPEG, 2)

        try {
            cameraManager.openCamera(camId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    startPreviewSession(textureView)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    cameraDevice = null
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    cameraDevice = null
                }
            }, bgHandler)
        } catch (e: Exception) {
            DebugLogger.e("PrivateCamera", "Failed to open camera", e)
        }
    }

    private fun applyCameraControls(builder: CaptureRequest.Builder) {
        builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, currentExposureComp)

        if (currentCapabilities.hasFlash) {
            when (currentFlashMode) {
                CameraFlashMode.OFF -> {
                    builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                    builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
                }
                CameraFlashMode.AUTO -> {
                    builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH)
                    builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
                }
                CameraFlashMode.ON -> {
                    builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH)
                    builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
                }
                CameraFlashMode.TORCH -> {
                    builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                    builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)
                }
            }
        } else {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.set(
                CaptureRequest.CONTROL_ZOOM_RATIO,
                currentZoomRatio.coerceIn(currentCapabilities.minZoom, currentCapabilities.maxZoom)
            )
        } else if (currentZoomRatio > 1.01f) {
            val rect = activeArraySize
            if (rect != null) {
                val cropW = (rect.width() / currentZoomRatio).toInt().coerceAtLeast(1)
                val cropH = (rect.height() / currentZoomRatio).toInt().coerceAtLeast(1)
                val dx = (rect.width() - cropW) / 2
                val dy = (rect.height() - cropH) / 2
                builder.set(
                    CaptureRequest.SCALER_CROP_REGION,
                    Rect(dx, dy, dx + cropW, dy + cropH)
                )
            }
        }
    }

    private fun refreshRepeatingPreview() {
        val camera = cameraDevice ?: return
        val session = captureSession ?: return
        val surface = activePreviewSurface ?: return
        try {
            val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                applyCameraControls(this)
            }.build()
            session.setRepeatingRequest(req, null, bgHandler)
        } catch (_: Exception) {}
    }

    fun setZoomRatio(ratio: Float) {
        currentZoomRatio = ratio.coerceIn(currentCapabilities.minZoom, currentCapabilities.maxZoom)
        refreshRepeatingPreview()
    }

    fun setFlashMode(mode: CameraFlashMode) {
        currentFlashMode = mode
        refreshRepeatingPreview()
    }

    fun setExposureCompensation(ev: Int) {
        currentExposureComp = ev.coerceIn(currentCapabilities.exposureRange.lower, currentCapabilities.exposureRange.upper)
        refreshRepeatingPreview()
    }

    fun focusAt(normX: Float, normY: Float) {
        val camera = cameraDevice ?: return
        val session = captureSession ?: return
        val surface = activePreviewSurface ?: return
        val sensorRect = activeArraySize ?: return
        if (!currentCapabilities.supportsTapFocus) return

        // Transform normalized UI coordinate to sensor coordinates (portrait 90° default orientation)
        val sx = if (sensorOrientation == 90 || sensorOrientation == 270) {
            if (currentLensFront == true) (1f - normY) else normY
        } else normX
        val sy = if (sensorOrientation == 90 || sensorOrientation == 270) {
            (1f - normX)
        } else normY

        val cx = (sx.coerceIn(0.05f, 0.95f) * sensorRect.width()).toInt()
        val cy = (sy.coerceIn(0.05f, 0.95f) * sensorRect.height()).toInt()
        val halfBox = (minOf(sensorRect.width(), sensorRect.height()) * 0.08f).toInt().coerceAtLeast(40)
        val meterRect = MeteringRectangle(
            (cx - halfBox).coerceAtLeast(0),
            (cy - halfBox).coerceAtLeast(0),
            (halfBox * 2).coerceAtMost(sensorRect.width() - (cx - halfBox).coerceAtLeast(0)),
            (halfBox * 2).coerceAtMost(sensorRect.height() - (cy - halfBox).coerceAtLeast(0)),
            MeteringRectangle.METERING_WEIGHT_MAX
        )

        try {
            val triggerBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                applyCameraControls(this)
                set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(meterRect))
                set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(meterRect))
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
                set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
            }
            session.capture(triggerBuilder.build(), null, bgHandler)
            refreshRepeatingPreview()
        } catch (e: Exception) {
            DebugLogger.w("PrivateCamera", "Tap-to-focus failed: ${e.message}")
        }
    }

    private fun startPreviewSession(textureView: TextureView) {
        val camera = cameraDevice ?: return
        val st = textureView.surfaceTexture ?: return
        st.setDefaultBufferSize(previewSize.width, previewSize.height)
        configureTransform(textureView, textureView.width, textureView.height)

        val previewSurface = Surface(st)
        activePreviewSurface = previewSurface
        val readerSurface = imageReader?.surface ?: return

        try {
            @Suppress("DEPRECATION")
            camera.createCaptureSession(
                listOf(previewSurface, readerSurface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        captureSession = session
                        refreshRepeatingPreview()
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {}
                },
                bgHandler
            )
        } catch (e: Exception) {
            DebugLogger.e("PrivateCamera", "Failed starting preview", e)
        }
    }

    fun configureTransform(textureView: TextureView, viewWidth: Int, viewHeight: Int) {
        if (viewWidth == 0 || viewHeight == 0) return
        val matrix = Matrix()
        val bufPortraitW = previewSize.height.toFloat().coerceAtLeast(1f)
        val bufPortraitH = previewSize.width.toFloat().coerceAtLeast(1f)
        val bufAspect = bufPortraitW / bufPortraitH
        val viewAspect = viewWidth.toFloat() / viewHeight.toFloat().coerceAtLeast(1f)

        // TextureView naturally stretches buffer to view bounds; only undo excess aspect stretch!
        val scaleX = if (viewAspect < bufAspect) bufAspect / viewAspect else 1f
        val scaleY = if (viewAspect > bufAspect) viewAspect / bufAspect else 1f
        matrix.setScale(scaleX, scaleY, viewWidth / 2f, viewHeight / 2f)
        textureView.post { textureView.setTransform(matrix) }
    }

    fun capturePhoto(onResult: (ByteArray?) -> Unit) {
        val camera = cameraDevice
        val session = captureSession
        val reader = imageReader
        if (camera == null || session == null || reader == null) {
            onResult(null)
            return
        }

        val captured = AtomicBoolean(false)
        fun fireStillCapture() {
            if (!captured.compareAndSet(false, true)) return
            reader.setOnImageAvailableListener({ r ->
                val img = r.acquireLatestImage()
                if (img != null) {
                    val bytes = try {
                        val buf = img.planes[0].buffer
                        ByteArray(buf.remaining()).also { buf.get(it) }
                    } finally {
                        img.close()
                    }
                    onResult(bytes)
                } else {
                    onResult(null)
                }
            }, bgHandler)

            try {
                val captureBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(reader.surface)
                    applyCameraControls(this)
                    set(CaptureRequest.JPEG_ORIENTATION, sensorOrientation)
                }
                session.capture(captureBuilder.build(), object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(
                        session: CameraCaptureSession,
                        request: CaptureRequest,
                        result: TotalCaptureResult
                    ) {
                        refreshRepeatingPreview()
                    }
                }, bgHandler)
            } catch (e: Exception) {
                DebugLogger.e("PrivateCamera", "Photo capture failed", e)
                onResult(null)
            }
        }

        val needsPrecapture = currentCapabilities.hasFlash &&
            (currentFlashMode == CameraFlashMode.ON || currentFlashMode == CameraFlashMode.AUTO)

        if (!needsPrecapture) {
            fireStillCapture()
            return
        }

        val previewSurface = activePreviewSurface
        if (previewSurface == null) {
            fireStillCapture()
            return
        }

        // Run AOSP Camera2 AE Precapture sequence so hardware LED/pre-flash actually fires
        try {
            val precaptureReq = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(previewSurface)
                applyCameraControls(this)
                set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER, CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER_START)
            }.build()

            session.capture(precaptureReq, object : CameraCaptureSession.CaptureCallback() {
                private fun checkAeState(result: CaptureResult) {
                    val aeState = result.get(CaptureResult.CONTROL_AE_STATE)
                    if (aeState == null ||
                        aeState == CaptureResult.CONTROL_AE_STATE_CONVERGED ||
                        aeState == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED ||
                        aeState == CaptureResult.CONTROL_AE_STATE_LOCKED
                    ) {
                        fireStillCapture()
                    }
                }

                override fun onCaptureProgressed(s: CameraCaptureSession, r: CaptureRequest, pr: CaptureResult) {
                    checkAeState(pr)
                }

                override fun onCaptureCompleted(s: CameraCaptureSession, r: CaptureRequest, tr: TotalCaptureResult) {
                    fireStillCapture()
                }
            }, bgHandler)

            // Safety timeout guarantees still capture fires even on quirky HALs
            bgHandler?.postDelayed({ fireStillCapture() }, 700L)
        } catch (e: Exception) {
            DebugLogger.w("PrivateCamera", "Flash precapture fallback: ${e.message}")
            fireStillCapture()
        }
    }

    fun startVideoRecording(withAudio: Boolean, onStarted: (Boolean) -> Unit) {
        val camera = cameraDevice
        val textureView = attachedTextureView
        val st = textureView?.surfaceTexture
        if (camera == null || textureView == null || st == null) {
            onStarted(false)
            return
        }

        try {
            captureSession?.close()
            captureSession = null

            val tempFile = File(tempDir, "${UUID.randomUUID()}.mp4.tmp")
            currentTempVideoFile = tempFile

            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mediaRecorder = recorder

            if (withAudio) {
                recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            }
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setOutputFile(tempFile.absolutePath)
            recorder.setVideoEncodingBitRate(8_000_000)
            recorder.setVideoFrameRate(30)
            recorder.setVideoSize(1280, 720)
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            if (withAudio) {
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            }
            recorder.setOrientationHint(sensorOrientation)
            recorder.prepare()

            st.setDefaultBufferSize(previewSize.width, previewSize.height)
            val previewSurface = Surface(st)
            activePreviewSurface = previewSurface
            val recorderSurface = recorder.surface

            @Suppress("DEPRECATION")
            camera.createCaptureSession(
                listOf(previewSurface, recorderSurface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        captureSession = session
                        val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                            addTarget(previewSurface)
                            addTarget(recorderSurface)
                            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                            applyCameraControls(this)
                        }.build()
                        session.setRepeatingRequest(req, null, bgHandler)
                        recorder.start()
                        onStarted(true)
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        onStarted(false)
                    }
                },
                bgHandler
            )
        } catch (e: Exception) {
            DebugLogger.e("PrivateCamera", "Failed starting video recording", e)
            onStarted(false)
        }
    }

    fun stopVideoRecording(onVideoFile: (File?) -> Unit) {
        val recorder = mediaRecorder
        val file = currentTempVideoFile
        mediaRecorder = null
        currentTempVideoFile = null

        try {
            recorder?.stop()
            recorder?.reset()
            recorder?.release()
        } catch (e: Exception) {
            DebugLogger.w("PrivateCamera", "Recorder stop error: ${e.message}")
            try { recorder?.release() } catch (_: Exception) {}
        }

        attachedTextureView?.let { startPreviewSession(it) }
        val valid = file != null && file.exists() && file.length() > 0L
        if (!valid && file?.exists() == true) {
            file.delete()
        }
        onVideoFile(if (valid) file else null)
    }

    fun closeCamera() {
        activePreviewSurface = null
        try {
            mediaRecorder?.release()
        } catch (_: Exception) {}
        mediaRecorder = null
        currentTempVideoFile?.let { f ->
            if (f.exists()) f.delete()
        }
        currentTempVideoFile = null
        try {
            captureSession?.close()
        } catch (_: Exception) {}
        captureSession = null
        try {
            cameraDevice?.close()
        } catch (_: Exception) {}
        cameraDevice = null
        try {
            imageReader?.close()
        } catch (_: Exception) {}
        imageReader = null
    }

    fun release() {
        closeCamera()
        handlerThread?.quitSafely()
        handlerThread = null
        bgHandler = null
    }
}
