package com.obscura.gallery.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * Decodes and normalizes EXIF orientation tags in RAM without temp files so
 * portrait photos captured via Camera2 or imported from gallery always render upright.
 */
object ImageOrientationUtil {

    fun readExifOrientation(bytes: ByteArray): Int {
        if (bytes.isEmpty()) return ExifInterface.ORIENTATION_NORMAL
        return try {
            ByteArrayInputStream(bytes).use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        } catch (_: Throwable) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.setRotate(180f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
            else -> return bitmap
        }

        return try {
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap) {
                bitmap.recycle()
            }
            rotated
        } catch (_: OutOfMemoryError) {
            bitmap
        }
    }

    fun decodeOrientedBitmap(bytes: ByteArray, sampleSize: Int = 1): Bitmap? {
        if (bytes.isEmpty()) return null
        val orientation = readExifOrientation(bytes)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize.coerceAtLeast(1)
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        return applyExifOrientation(decoded, orientation)
    }

    /**
     * If [bytes] has a non-normal EXIF orientation (such as Camera2 portrait 90°/270°),
     * physically rotates pixels into upright orientation and strips the orientation offset.
     */
    fun normalizeJpegOrientationIfNeeded(bytes: ByteArray, mimeType: String): ByteArray {
        val orientation = readExifOrientation(bytes)
        if (orientation == ExifInterface.ORIENTATION_NORMAL ||
            orientation == ExifInterface.ORIENTATION_UNDEFINED
        ) {
            return bytes
        }
        if (!mimeType.contains("jpeg", ignoreCase = true) &&
            !mimeType.contains("jpg", ignoreCase = true)
        ) {
            return bytes
        }
        val rotated = decodeOrientedBitmap(bytes, sampleSize = 1) ?: return bytes
        return try {
            val baos = ByteArrayOutputStream()
            rotated.compress(Bitmap.CompressFormat.JPEG, 95, baos)
            baos.toByteArray()
        } catch (_: Throwable) {
            bytes
        } finally {
            rotated.recycle()
        }
    }
}
