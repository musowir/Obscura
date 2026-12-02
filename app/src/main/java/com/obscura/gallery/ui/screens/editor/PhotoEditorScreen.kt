package com.obscura.gallery.ui.screens.editor

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateLeft
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.obscura.gallery.crypto.SecureMemory
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.data.repository.VaultRepository
import com.obscura.gallery.ui.designsystem.ControlShape
import com.obscura.gallery.ui.designsystem.TabularFigures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

private enum class EditorTool(val label: String, val icon: ImageVector) {
    CROP("Crop", Icons.Rounded.Crop),
    TRANSFORM("Rotate", Icons.AutoMirrored.Rounded.RotateRight),
    ADJUST("Adjust", Icons.Rounded.Tune),
    REDACT("Redact", Icons.Rounded.Brush)
}

private enum class CropDragHandle {
    NONE,
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    MOVE
}

@Composable
fun PhotoEditorScreen(
    media: EncryptedMedia,
    vaultRepository: VaultRepository,
    onBack: () -> Unit,
    onSaved: (EncryptedMedia) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var decryptedBytes by remember(media.id) { mutableStateOf<ByteArray?>(null) }
    var basePreviewBitmap by remember(media.id) { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember(media.id) { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }

    var activeTool by remember { mutableStateOf(EditorTool.CROP) }
    var editState by remember(media.id) { mutableStateOf(ImageEditState()) }
    var redactBrushFraction by remember { mutableFloatStateOf(0.045f) }
    var activeStrokePoints by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }

    LaunchedEffect(media.id) {
        isLoading = true
        val payload = withContext(Dispatchers.IO) {
            vaultRepository.getFullMedia(media)
        }
        val rawBytes = payload?.fullImageBytes
        if (rawBytes != null) {
            decryptedBytes = rawBytes
            basePreviewBitmap = withContext(Dispatchers.Default) {
                ImageEditEngine.decodePreviewBitmap(rawBytes, maxEdgePx = 1600)
            }
        }
        isLoading = false
    }

    DisposableEffect(media.id) {
        onDispose {
            decryptedBytes?.let { SecureMemory.wipe(it) }
            decryptedBytes = null
            basePreviewBitmap?.recycle()
            basePreviewBitmap = null
        }
    }

    // Build oriented preview bitmap (or oriented + cropped when outside Crop mode so Redact/Adjust reflect crop)
    val displayBitmap = remember(
        basePreviewBitmap,
        editState.rotationDegrees,
        editState.flipHorizontal,
        editState.flipVertical,
        editState.cropRect,
        activeTool
    ) {
        val base = basePreviewBitmap ?: return@remember null
        val matrix = Matrix().apply {
            if (editState.flipHorizontal || editState.flipVertical) {
                postScale(
                    if (editState.flipHorizontal) -1f else 1f,
                    if (editState.flipVertical) -1f else 1f,
                    base.width / 2f,
                    base.height / 2f
                )
            }
            val rot = ImageEditEngine.normalizeRotation(editState.rotationDegrees)
            if (rot != 0) {
                postRotate(rot.toFloat())
            }
        }
        val oriented = if (!matrix.isIdentity) {
            Bitmap.createBitmap(base, 0, 0, base.width, base.height, matrix, true)
        } else {
            base
        }

        if (activeTool == EditorTool.CROP || editState.cropRect.isFullImage()) {
            oriented
        } else {
            val px = ImageEditEngine.computeCropPixelRect(oriented.width, oriented.height, editState.cropRect)
            Bitmap.createBitmap(oriented, px[0], px[1], px[2], px[3])
        }
    }

    val liveColorFilter = remember(editState.brightness, editState.contrast, editState.saturation) {
        ColorFilter.colorMatrix(
            ColorMatrix(
                ImageEditEngine.computeAdjustmentColorMatrix(
                    brightness = editState.brightness,
                    contrast = editState.contrast,
                    saturation = editState.saturation
                )
            )
        )
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = Color(0xFF0A0C0B),
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top Studio Action Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onBack, enabled = !isSaving) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close editor")
                }

                Text(
                    text = "Edit photo",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (editState.hasChanges) {
                        IconButton(
                            onClick = { editState = ImageEditState() },
                            enabled = !isSaving
                        ) {
                            Icon(Icons.Rounded.RestartAlt, contentDescription = "Reset edits")
                        }
                    }
                    Button(
                        onClick = { showSaveDialog = true },
                        enabled = !isLoading && !isSaving && editState.hasChanges && decryptedBytes != null,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Text("Save", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // Center Interactive Canvas
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                val bmp = displayBitmap
                if (isLoading) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                } else if (bmp == null) {
                    Text(
                        text = "Unable to decode photo preview",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                } else {
                    val containerW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                    val containerH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                    val bmpAspect = bmp.width.toFloat() / bmp.height.toFloat().coerceAtLeast(1f)
                    val viewAspect = containerW / containerH

                    val renderedW: Float
                    val renderedH: Float
                    if (bmpAspect > viewAspect) {
                        renderedW = containerW
                        renderedH = containerW / bmpAspect
                    } else {
                        renderedH = containerH
                        renderedW = containerH * bmpAspect
                    }

                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val renderedWdp = with(density) { renderedW.toDp() }
                    val renderedHdp = with(density) { renderedH.toDp() }

                    Box(
                        modifier = Modifier.size(renderedWdp, renderedHdp),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Edited photo preview",
                            contentScale = ContentScale.FillBounds,
                            colorFilter = liveColorFilter,
                            modifier = Modifier.fillMaxSize()
                        )

                        // Render Redact strokes over preview (scaled cleanly to preview rect)
                        if (editState.redactStrokes.isNotEmpty() || activeStrokePoints.isNotEmpty()) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val minEdge = min(size.width, size.height).coerceAtLeast(1f)
                                val allStrokes = if (activeStrokePoints.isNotEmpty()) {
                                    editState.redactStrokes + RedactStroke(activeStrokePoints, redactBrushFraction)
                                } else {
                                    editState.redactStrokes
                                }
                                for (stroke in allStrokes) {
                                    if (stroke.points.isEmpty()) continue
                                    val wPx = (stroke.widthFraction * minEdge).coerceAtLeast(6f)
                                    if (stroke.points.size == 1) {
                                        val pt = stroke.points.first()
                                        drawCircle(
                                            color = Color.Black,
                                            radius = wPx / 2f,
                                            center = Offset(pt.first * size.width, pt.second * size.height)
                                        )
                                    } else {
                                        val path = Path()
                                        stroke.points.forEachIndexed { i, pt ->
                                            val x = pt.first * size.width
                                            val y = pt.second * size.height
                                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                        }
                                        drawPath(
                                            path = path,
                                            color = Color.Black,
                                            style = Stroke(
                                                width = wPx,
                                                cap = StrokeCap.Round,
                                                join = StrokeJoin.Round
                                            )
                                        )
                                    }
                                }
                            }
                        }

                        // Interactive Crop Box Overlay in Crop Mode
                        if (activeTool == EditorTool.CROP) {
                            CropOverlayCanvas(
                                cropRect = editState.cropRect,
                                selectedAspect = editState.selectedAspect,
                                imageWidth = bmp.width,
                                imageHeight = bmp.height,
                                onCropChange = { updated ->
                                    editState = editState.copy(cropRect = updated)
                                }
                            )
                        }

                        // Interactive Redact Touch Input in Redact Mode
                        if (activeTool == EditorTool.REDACT) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(redactBrushFraction, editState.redactStrokes.size) {
                                        detectDragGestures(
                                            onDragStart = { startOffset ->
                                                val nx = (startOffset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                                val ny = (startOffset.y / size.height.toFloat()).coerceIn(0f, 1f)
                                                activeStrokePoints = listOf(nx to ny)
                                            },
                                            onDrag = { change, _ ->
                                                change.consume()
                                                val nx = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                                val ny = (change.position.y / size.height.toFloat()).coerceIn(0f, 1f)
                                                activeStrokePoints = activeStrokePoints + (nx to ny)
                                            },
                                            onDragEnd = {
                                                if (activeStrokePoints.isNotEmpty()) {
                                                    editState = editState.copy(
                                                        redactStrokes = editState.redactStrokes + RedactStroke(
                                                            points = activeStrokePoints,
                                                            widthFraction = redactBrushFraction
                                                        )
                                                    )
                                                }
                                                activeStrokePoints = emptyList()
                                            },
                                            onDragCancel = {
                                                activeStrokePoints = emptyList()
                                            }
                                        )
                                    }
                            )
                        }
                    }
                }
            }

            // Active Tool Controls Panel
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = Color(0xFF141816),
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (activeTool) {
                        EditorTool.CROP -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val (ow, oh) = ImageEditEngine.computeOrientedDimensions(
                                    basePreviewBitmap?.width ?: media.width.coerceAtLeast(1),
                                    basePreviewBitmap?.height ?: media.height.coerceAtLeast(1),
                                    editState.rotationDegrees
                                )
                                CropAspectRatio.entries.forEach { preset ->
                                    val selected = editState.selectedAspect == preset
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            val targetRatio = when (preset) {
                                                CropAspectRatio.FREE -> null
                                                CropAspectRatio.ORIGINAL -> ow.toFloat() / oh.toFloat().coerceAtLeast(1f)
                                                else -> preset.ratio
                                            }
                                            val newRect = if (targetRatio != null) {
                                                editState.cropRect.snapToAspect(targetRatio, ow, oh)
                                            } else {
                                                editState.cropRect
                                            }
                                            editState = editState.copy(
                                                selectedAspect = preset,
                                                cropRect = newRect
                                            )
                                        },
                                        label = { Text(preset.label) }
                                    )
                                }
                                if (!editState.cropRect.isFullImage()) {
                                    TextButton(
                                        onClick = {
                                            editState = editState.copy(
                                                cropRect = NormalizedRect(),
                                                selectedAspect = CropAspectRatio.FREE
                                            )
                                        }
                                    ) {
                                        Text("Reset")
                                    }
                                }
                            }
                        }

                        EditorTool.TRANSFORM -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                TransformActionButton(
                                    icon = Icons.AutoMirrored.Rounded.RotateLeft,
                                    label = "Rotate left",
                                    onClick = {
                                        editState = editState.copy(
                                            rotationDegrees = ImageEditEngine.normalizeRotation(editState.rotationDegrees - 90),
                                            cropRect = NormalizedRect()
                                        )
                                    }
                                )
                                TransformActionButton(
                                    icon = Icons.AutoMirrored.Rounded.RotateRight,
                                    label = "Rotate right",
                                    onClick = {
                                        editState = editState.copy(
                                            rotationDegrees = ImageEditEngine.normalizeRotation(editState.rotationDegrees + 90),
                                            cropRect = NormalizedRect()
                                        )
                                    }
                                )
                                TransformActionButton(
                                    icon = Icons.Rounded.Flip,
                                    label = "Flip horiz",
                                    active = editState.flipHorizontal,
                                    onClick = {
                                        editState = editState.copy(flipHorizontal = !editState.flipHorizontal)
                                    }
                                )
                                TransformActionButton(
                                    icon = Icons.Rounded.Flip,
                                    label = "Flip vert",
                                    active = editState.flipVertical,
                                    onClick = {
                                        editState = editState.copy(flipVertical = !editState.flipVertical)
                                    }
                                )
                            }
                        }

                        EditorTool.ADJUST -> {
                            AdjustmentSliderRow(
                                label = "Brightness",
                                valueText = "${(editState.brightness * 100).roundToInt()}",
                                value = editState.brightness,
                                range = -0.45f..0.45f,
                                onValueChange = { editState = editState.copy(brightness = it) }
                            )
                            AdjustmentSliderRow(
                                label = "Contrast",
                                valueText = "${((editState.contrast - 1f) * 100).roundToInt()}",
                                value = editState.contrast,
                                range = 0.5f..1.8f,
                                onValueChange = { editState = editState.copy(contrast = it) }
                            )
                            AdjustmentSliderRow(
                                label = "Saturation",
                                valueText = "${(editState.saturation * 100).roundToInt()}%",
                                value = editState.saturation,
                                range = 0f..2f,
                                onValueChange = { editState = editState.copy(saturation = it) }
                            )
                        }

                        EditorTool.REDACT -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(
                                        "Thin" to 0.025f,
                                        "Medium" to 0.045f,
                                        "Wide" to 0.08f
                                    ).forEach { (label, frac) ->
                                        FilterChip(
                                            selected = abs(redactBrushFraction - frac) < 0.005f,
                                            onClick = { redactBrushFraction = frac },
                                            label = { Text(label) }
                                        )
                                    }
                                }
                                Row {
                                    IconButton(
                                        onClick = {
                                            if (editState.redactStrokes.isNotEmpty()) {
                                                editState = editState.copy(
                                                    redactStrokes = editState.redactStrokes.dropLast(1)
                                                )
                                            }
                                        },
                                        enabled = editState.redactStrokes.isNotEmpty()
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo redaction")
                                    }
                                    IconButton(
                                        onClick = { editState = editState.copy(redactStrokes = emptyList()) },
                                        enabled = editState.redactStrokes.isNotEmpty()
                                    ) {
                                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear redactions")
                                    }
                                }
                            }
                            Text(
                                text = "Draw over faces, license plates, or IDs to permanently censor pixels inside your vault.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.65f)
                            )
                        }
                    }

                    // Bottom Tool Category Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        EditorTool.entries.forEach { tool ->
                            val selected = activeTool == tool
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clip(ControlShape)
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                        else Color.Transparent
                                    )
                                    .clickable { activeTool = tool }
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    imageVector = tool.icon,
                                    contentDescription = tool.label,
                                    tint = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = tool.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.72f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { if (!isSaving) showSaveDialog = false },
            title = { Text("Save edited photo") },
            text = {
                Text("Edits are rendered and encrypted directly in RAM without creating plaintext cache files.")
            },
            confirmButton = {
                Button(
                    enabled = !isSaving,
                    onClick = {
                        val source = decryptedBytes ?: return@Button
                        isSaving = true
                        scope.launch {
                            val savedItem = withContext(Dispatchers.Default) {
                                val bytes = ImageEditEngine.renderEditedJpegBytes(source, editState)
                                if (bytes != null) {
                                    vaultRepository.saveEditedImage(
                                        original = media,
                                        editedJpegBytes = bytes,
                                        replaceOriginal = false
                                    )
                                } else null
                            }
                            isSaving = false
                            showSaveDialog = false
                            if (savedItem != null) {
                                onSaved(savedItem)
                            }
                        }
                    }
                ) {
                    Text(if (isSaving) "Encrypting..." else "Save a copy")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        enabled = !isSaving,
                        onClick = { showSaveDialog = false }
                    ) {
                        Text("Cancel")
                    }
                    FilledTonalButton(
                        enabled = !isSaving,
                        onClick = {
                            val source = decryptedBytes ?: return@FilledTonalButton
                            isSaving = true
                            scope.launch {
                                val savedItem = withContext(Dispatchers.Default) {
                                    val bytes = ImageEditEngine.renderEditedJpegBytes(source, editState)
                                    if (bytes != null) {
                                        vaultRepository.saveEditedImage(
                                            original = media,
                                            editedJpegBytes = bytes,
                                            replaceOriginal = true
                                        )
                                    } else null
                                }
                                isSaving = false
                                showSaveDialog = false
                                if (savedItem != null) {
                                    onSaved(savedItem)
                                }
                            }
                        }
                    ) {
                        Text("Replace original")
                    }
                }
            }
        )
    }
}

@Composable
private fun CropOverlayCanvas(
    cropRect: NormalizedRect,
    selectedAspect: CropAspectRatio,
    imageWidth: Int,
    imageHeight: Int,
    onCropChange: (NormalizedRect) -> Unit
) {
    var activeHandle by remember { mutableStateOf(CropDragHandle.NONE) }
    val primaryColor = MaterialTheme.colorScheme.primary

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(cropRect, selectedAspect, imageWidth, imageHeight) {
                detectDragGestures(
                    onDragStart = { start ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val l = cropRect.left * w
                        val t = cropRect.top * h
                        val r = cropRect.right * w
                        val b = cropRect.bottom * h
                        val hitRadius = 44.dp.toPx()

                        activeHandle = when {
                            (start - Offset(l, t)).getDistance() <= hitRadius -> CropDragHandle.TOP_LEFT
                            (start - Offset(r, t)).getDistance() <= hitRadius -> CropDragHandle.TOP_RIGHT
                            (start - Offset(l, b)).getDistance() <= hitRadius -> CropDragHandle.BOTTOM_LEFT
                            (start - Offset(r, b)).getDistance() <= hitRadius -> CropDragHandle.BOTTOM_RIGHT
                            start.x in l..r && start.y in t..b -> CropDragHandle.MOVE
                            else -> CropDragHandle.NONE
                        }
                    },
                    onDrag = { change, dragAmount ->
                        if (activeHandle == CropDragHandle.NONE) return@detectDragGestures
                        change.consume()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val dx = dragAmount.x / w
                        val dy = dragAmount.y / h
                        val minSpan = 0.1f

                        val next = when (activeHandle) {
                            CropDragHandle.MOVE -> {
                                val rectW = cropRect.width
                                val rectH = cropRect.height
                                val nl = (cropRect.left + dx).coerceIn(0f, 1f - rectW)
                                val nt = (cropRect.top + dy).coerceIn(0f, 1f - rectH)
                                NormalizedRect(nl, nt, nl + rectW, nt + rectH)
                            }
                            CropDragHandle.TOP_LEFT -> NormalizedRect(
                                left = (cropRect.left + dx).coerceIn(0f, cropRect.right - minSpan),
                                top = (cropRect.top + dy).coerceIn(0f, cropRect.bottom - minSpan),
                                right = cropRect.right,
                                bottom = cropRect.bottom
                            )
                            CropDragHandle.TOP_RIGHT -> NormalizedRect(
                                left = cropRect.left,
                                top = (cropRect.top + dy).coerceIn(0f, cropRect.bottom - minSpan),
                                right = (cropRect.right + dx).coerceIn(cropRect.left + minSpan, 1f),
                                bottom = cropRect.bottom
                            )
                            CropDragHandle.BOTTOM_LEFT -> NormalizedRect(
                                left = (cropRect.left + dx).coerceIn(0f, cropRect.right - minSpan),
                                top = cropRect.top,
                                right = cropRect.right,
                                bottom = (cropRect.bottom + dy).coerceIn(cropRect.top + minSpan, 1f)
                            )
                            CropDragHandle.BOTTOM_RIGHT -> NormalizedRect(
                                left = cropRect.left,
                                top = cropRect.top,
                                right = (cropRect.right + dx).coerceIn(cropRect.left + minSpan, 1f),
                                bottom = (cropRect.bottom + dy).coerceIn(cropRect.top + minSpan, 1f)
                            )
                            CropDragHandle.NONE -> cropRect
                        }
                        onCropChange(next.clamped(minSpan))
                    },
                    onDragEnd = { activeHandle = CropDragHandle.NONE },
                    onDragCancel = { activeHandle = CropDragHandle.NONE }
                )
            }
    ) {
        val l = cropRect.left * size.width
        val t = cropRect.top * size.height
        val r = cropRect.right * size.width
        val b = cropRect.bottom * size.height
        val cw = r - l
        val ch = b - t

        // Dim exterior region outside active crop
        val scrim = Color.Black.copy(alpha = 0.56f)
        drawRect(scrim, topLeft = Offset.Zero, size = Size(size.width, t))
        drawRect(scrim, topLeft = Offset(0f, b), size = Size(size.width, size.height - b))
        drawRect(scrim, topLeft = Offset(0f, t), size = Size(l, ch))
        drawRect(scrim, topLeft = Offset(r, t), size = Size(size.width - r, ch))

        // Crop outline
        drawRect(
            color = Color.White,
            topLeft = Offset(l, t),
            size = Size(cw, ch),
            style = Stroke(width = 2.dp.toPx())
        )

        // Rule-of-thirds grid lines
        val gridPaint = Color.White.copy(alpha = 0.35f)
        val gridStroke = 1.dp.toPx()
        for (idx in 1..2) {
            val gx = l + cw * idx / 3f
            val gy = t + ch * idx / 3f
            drawLine(gridPaint, Offset(gx, t), Offset(gx, b), strokeWidth = gridStroke)
            drawLine(gridPaint, Offset(l, gy), Offset(r, gy), strokeWidth = gridStroke)
        }

        // Corner handles
        val handleRadius = 8.dp.toPx()
        listOf(
            Offset(l, t),
            Offset(r, t),
            Offset(l, b),
            Offset(r, b)
        ).forEach { corner ->
            drawCircle(color = primaryColor, radius = handleRadius, center = corner)
            drawCircle(color = Color.White, radius = handleRadius * 0.45f, center = corner)
        }
    }
}

@Composable
private fun TransformActionButton(
    icon: ImageVector,
    label: String,
    active: Boolean = false,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(ControlShape)
            .background(
                if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                else Color.White.copy(alpha = 0.07f)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) MaterialTheme.colorScheme.primary else Color.White,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.85f)
        )
    }
}

@Composable
private fun AdjustmentSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.width(84.dp),
            color = Color.White.copy(alpha = 0.88f)
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = valueText,
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = TabularFigures),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(44.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.End
        )
    }
}
