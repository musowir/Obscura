package com.obscura.gallery.ui.screens.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class CropAspectRatio(val label: String, val ratio: Float?) {
    FREE("Free", null),
    ORIGINAL("Original", null),
    SQUARE("1:1", 1f),
    FOUR_THREE("4:3", 4f / 3f),
    SIXTEEN_NINE("16:9", 16f / 9f)
}

data class NormalizedRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)

    fun isFullImage(epsilon: Float = 0.002f): Boolean {
        return left <= epsilon && top <= epsilon && right >= 1f - epsilon && bottom >= 1f - epsilon
    }

    fun clamped(minSpan: Float = 0.08f): NormalizedRect {
        val l = left.coerceIn(0f, 1f - minSpan)
        val t = top.coerceIn(0f, 1f - minSpan)
        val r = right.coerceIn(l + minSpan, 1f)
        val b = bottom.coerceIn(t + minSpan, 1f)
        return NormalizedRect(l, t, r, b)
    }

    fun snapToAspect(aspectWidthOverHeight: Float, imageWidth: Int, imageHeight: Int): NormalizedRect {
        if (imageWidth <= 0 || imageHeight <= 0 || aspectWidthOverHeight <= 0f) return this
        val imgAspect = imageWidth.toFloat() / imageHeight.toFloat()
        // Normalized width/height ratio needed to achieve target physical pixel ratio:
        // (normW * imageWidth) / (normH * imageHeight) = targetRatio => normW / normH = targetRatio / imgAspect
        val normRatio = aspectWidthOverHeight / imgAspect
        val normW: Float
        val normH: Float
        if (normRatio >= 1f) {
            normW = 1f
            normH = (1f / normRatio).coerceIn(0.08f, 1f)
        } else {
            normH = 1f
            normW = normRatio.coerceIn(0.08f, 1f)
        }
        val cx = ((left + right) / 2f).coerceIn(normW / 2f, 1f - normW / 2f)
        val cy = ((top + bottom) / 2f).coerceIn(normH / 2f, 1f - normH / 2f)
        return NormalizedRect(
            left = cx - normW / 2f,
            top = cy - normH / 2f,
            right = cx + normW / 2f,
            bottom = cy + normH / 2f
        ).clamped()
    }
}

data class RedactStroke(
    val points: List<Pair<Float, Float>>,
    val widthFraction: Float = 0.045f
)

data class ImageEditState(
    val rotationDegrees: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val cropRect: NormalizedRect = NormalizedRect(),
    val selectedAspect: CropAspectRatio = CropAspectRatio.FREE,
    val brightness: Float = 0f,      // -0.45f .. +0.45f
    val contrast: Float = 1f,        //  0.5f .. 1.8f
    val saturation: Float = 1f,      //  0.0f .. 2.0f
    val redactStrokes: List<RedactStroke> = emptyList()
) {
    val hasChanges: Boolean
        get() = (rotationDegrees % 360) != 0 ||
            flipHorizontal ||
            flipVertical ||
            !cropRect.isFullImage() ||
            kotlin.math.abs(brightness) > 0.005f ||
            kotlin.math.abs(contrast - 1f) > 0.005f ||
            kotlin.math.abs(saturation - 1f) > 0.005f ||
            redactStrokes.isNotEmpty()
}

/**
 * Pure in-memory image editing math & bitmap renderer.
 * Never creates temp files or touches plaintext disk storage.
 */
object ImageEditEngine {

    fun normalizeRotation(degrees: Int): Int {
        val mod = degrees % 360
        return if (mod < 0) mod + 360 else mod
    }

    fun computeOrientedDimensions(srcWidth: Int, srcHeight: Int, rotationDegrees: Int): Pair<Int, Int> {
        val norm = normalizeRotation(rotationDegrees)
        return if (norm == 90 || norm == 270) {
            srcHeight to srcWidth
        } else {
            srcWidth to srcHeight
        }
    }

    /**
     * Computes clamped pixel crop rectangle [x, y, width, height] inside an already oriented bitmap.
     */
    fun computeCropPixelRect(
        orientedWidth: Int,
        orientedHeight: Int,
        crop: NormalizedRect
    ): IntArray {
        val safeW = max(1, orientedWidth)
        val safeH = max(1, orientedHeight)
        val clamped = crop.clamped(minSpan = 0.05f)
        val x = (clamped.left * safeW).roundToInt().coerceIn(0, safeW - 1)
        val y = (clamped.top * safeH).roundToInt().coerceIn(0, safeH - 1)
        val w = max(1, ((clamped.right - clamped.left) * safeW).roundToInt()).coerceAtMost(safeW - x)
        val h = max(1, ((clamped.bottom - clamped.top) * safeH).roundToInt()).coerceAtMost(safeH - y)
        return intArrayOf(x, y, w, h)
    }

    /**
     * Builds a 4x5 Android ColorMatrix array applying Saturation, Contrast, and Brightness.
     */
    fun computeAdjustmentColorMatrix(
        brightness: Float,
        contrast: Float,
        saturation: Float
    ): FloatArray {
        // Saturation weights (Rec. 709 luma)
        val s = saturation.coerceIn(0f, 2f)
        val invS = 1f - s
        val rWeight = 0.2126f * invS
        val gWeight = 0.7152f * invS
        val bWeight = 0.0722f * invS

        val c = contrast.coerceIn(0.4f, 2f)
        val bOffset = brightness.coerceIn(-0.6f, 0.6f) * 255f
        val contrastTranslate = 128f * (1f - c) + bOffset

        // Compose saturation matrix followed by contrast scale + brightness translate:
        // result_rgb = c * (satMatrix * src_rgb) + contrastTranslate
        return floatArrayOf(
            c * (rWeight + s), c * gWeight, c * bWeight, 0f, contrastTranslate,
            c * rWeight, c * (gWeight + s), c * bWeight, 0f, contrastTranslate,
            c * rWeight, c * gWeight, c * (bWeight + s), 0f, contrastTranslate,
            0f, 0f, 0f, 1f, 0f
        )
    }

    /**
     * Decodes a preview bitmap bounded to [maxEdgePx] so UI editing remains responsive in RAM.
     */
    fun decodePreviewBitmap(sourceBytes: ByteArray, maxEdgePx: Int = 1800): Bitmap? {
        if (sourceBytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(sourceBytes, 0, sourceBytes.size, bounds)
        var sampleSize = 1
        while (bounds.outWidth / (sampleSize * 2) >= maxEdgePx ||
            bounds.outHeight / (sampleSize * 2) >= maxEdgePx
        ) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return BitmapFactory.decodeByteArray(sourceBytes, 0, sourceBytes.size, opts)
    }

    /**
     * Renders full edits strictly in memory and returns compressed JPEG bytes.
     */
    fun renderEditedJpegBytes(
        sourceBytes: ByteArray,
        state: ImageEditState,
        quality: Int = 92
    ): ByteArray? {
        val original = BitmapFactory.decodeByteArray(sourceBytes, 0, sourceBytes.size) ?: return null
        var oriented: Bitmap? = null
        var cropped: Bitmap? = null
        var output: Bitmap? = null

        return try {
            val matrix = Matrix().apply {
                if (state.flipHorizontal || state.flipVertical) {
                    postScale(
                        if (state.flipHorizontal) -1f else 1f,
                        if (state.flipVertical) -1f else 1f,
                        original.width / 2f,
                        original.height / 2f
                    )
                }
                val rot = normalizeRotation(state.rotationDegrees)
                if (rot != 0) {
                    postRotate(rot.toFloat())
                }
            }

            oriented = if (!matrix.isIdentity) {
                Bitmap.createBitmap(original, 0, 0, original.width, original.height, matrix, true)
            } else {
                original
            }

            val cropPx = computeCropPixelRect(oriented.width, oriented.height, state.cropRect)
            val cx = cropPx[0]
            val cy = cropPx[1]
            val cw = cropPx[2]
            val ch = cropPx[3]

            cropped = if (cx == 0 && cy == 0 && cw == oriented.width && ch == oriented.height) {
                oriented
            } else {
                Bitmap.createBitmap(oriented, cx, cy, cw, ch)
            }

            output = Bitmap.createBitmap(cropped.width, cropped.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            val colorPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val hasColorAdjustments = kotlin.math.abs(state.brightness) > 0.005f ||
                kotlin.math.abs(state.contrast - 1f) > 0.005f ||
                kotlin.math.abs(state.saturation - 1f) > 0.005f
            if (hasColorAdjustments) {
                val cm = ColorMatrix(
                    computeAdjustmentColorMatrix(state.brightness, state.contrast, state.saturation)
                )
                colorPaint.colorFilter = ColorMatrixColorFilter(cm)
            }
            canvas.drawBitmap(cropped, 0f, 0f, colorPaint)

            if (state.redactStrokes.isNotEmpty()) {
                val minDim = min(output.width, output.height).toFloat().coerceAtLeast(1f)
                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                for (stroke in state.redactStrokes) {
                    if (stroke.points.isEmpty()) continue
                    strokePaint.strokeWidth = (stroke.widthFraction * minDim).coerceAtLeast(6f)
                    if (stroke.points.size == 1) {
                        val pt = stroke.points.first()
                        strokePaint.style = Paint.Style.FILL
                        canvas.drawCircle(
                            pt.first * output.width,
                            pt.second * output.height,
                            strokePaint.strokeWidth / 2f,
                            strokePaint
                        )
                        strokePaint.style = Paint.Style.STROKE
                    } else {
                        val path = Path()
                        stroke.points.forEachIndexed { idx, pt ->
                            val px = pt.first * output.width
                            val py = pt.second * output.height
                            if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                        }
                        canvas.drawPath(path, strokePaint)
                    }
                }
            }

            val baos = ByteArrayOutputStream()
            output.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(70, 100), baos)
            baos.toByteArray()
        } catch (_: OutOfMemoryError) {
            null
        } finally {
            if (output != null && output !== cropped && output !== oriented && output !== original) {
                output.recycle()
            }
            if (cropped != null && cropped !== oriented && cropped !== original) {
                cropped.recycle()
            }
            if (oriented != null && oriented !== original) {
                oriented.recycle()
            }
            original.recycle()
        }
    }
}
