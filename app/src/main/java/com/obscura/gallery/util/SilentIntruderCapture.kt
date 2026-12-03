package com.obscura.gallery.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import androidx.core.content.ContextCompat
import com.obscura.gallery.core.crypto.IntruderLogManager
import com.obscura.gallery.crypto.SecureMemory
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Silently captures a front-camera security snapshot on failed unlock attempts
 * and seals it directly via [IntruderLogManager] without touching MediaStore or clear disk storage.
 */
object SilentIntruderCapture {

    private val isCapturing = AtomicBoolean(false)

    /** Returns true when failed unlock attempts should record a break-in capture/event. */
    fun shouldCapture(isEnabled: Boolean, failedCount: Int, threshold: Int): Boolean =
        isEnabled && threshold > 0 && failedCount >= threshold

    @SuppressLint("MissingPermission")
    fun captureAndSeal(
        context: Context,
        sealDir: File,
        eventsDir: File,
        attemptCount: Int
    ) {
        if (!isCapturing.compareAndSet(false, true)) return
        try {
            captureAndSealInternal(
                context = context,
                sealDir = sealDir,
                eventsDir = eventsDir,
                attemptCount = attemptCount
            )
        } finally {
            isCapturing.set(false)
        }
    }

    @SuppressLint("MissingPermission")
    private fun captureAndSealInternal(
        context: Context,
        sealDir: File,
        eventsDir: File,
        attemptCount: Int
    ) {
        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

        if (!hasPerm) {
            // Still record encrypted timestamp/attempt event even without camera permission
            try {
                IntruderLogManager.sealIntruderEvent(sealDir, eventsDir, attemptCount, null)
            } catch (_: Exception) {}
            return
        }

        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        val frontCameraId = cameraManager?.cameraIdList?.firstOrNull { id ->
            val chars = cameraManager.getCameraCharacteristics(id)
            chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
        }

        if (cameraManager == null || frontCameraId == null) {
            try {
                IntruderLogManager.sealIntruderEvent(sealDir, eventsDir, attemptCount, null)
            } catch (_: Exception) {}
            return
        }

        val handlerThread = HandlerThread("ObscuraIntruderCam").apply { start() }
        val handler = Handler(handlerThread.looper)
        val latch = CountDownLatch(1)
        val capturedBytes = AtomicReference<ByteArray?>(null)
        var cameraDevice: CameraDevice? = null
        var imageReader: ImageReader? = null

        try {
            val chars = cameraManager.getCameraCharacteristics(frontCameraId)
            val streamMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val sizes = streamMap?.getOutputSizes(ImageFormat.JPEG)
            val targetSize = sizes?.minByOrNull { kotlin.math.abs(it.width * it.height - 640 * 480) }

            val width = targetSize?.width ?: 640
            val height = targetSize?.height ?: 480

            imageReader = ImageReader.newInstance(width, height, ImageFormat.JPEG, 2)
            imageReader.setOnImageAvailableListener({ reader ->
                val img = reader.acquireLatestImage()
                if (img != null) {
                    try {
                        val buffer = img.planes[0].buffer
                        val bytes = ByteArray(buffer.remaining())
                        buffer.get(bytes)
                        capturedBytes.compareAndSet(null, bytes)
                    } finally {
                        img.close()
                        latch.countDown()
                    }
                }
            }, handler)

            cameraManager.openCamera(frontCameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    try {
                        val surface = imageReader.surface
                        @Suppress("DEPRECATION")
                        camera.createCaptureSession(
                            listOf(surface),
                            object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(session: CameraCaptureSession) {
                                    try {
                                        val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                                            addTarget(surface)
                                            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                                            val sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270
                                            set(CaptureRequest.JPEG_ORIENTATION, sensorOrientation)
                                        }.build()
                                        session.capture(req, null, handler)
                                    } catch (_: Exception) {
                                        latch.countDown()
                                    }
                                }

                                override fun onConfigureFailed(session: CameraCaptureSession) {
                                    latch.countDown()
                                }
                            },
                            handler
                        )
                    } catch (_: Exception) {
                        latch.countDown()
                    }
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    latch.countDown()
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    latch.countDown()
                }
            }, handler)

            latch.await(2500, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            DebugLogger.w("IntruderCam", "Silent capture failed: ${e.message}")
        } finally {
            try { cameraDevice?.close() } catch (_: Exception) {}
            try { imageReader?.close() } catch (_: Exception) {}
            handlerThread.quitSafely()
        }

        val rawBytes = capturedBytes.get()
        val normalizedBytes = rawBytes?.let {
            ImageOrientationUtil.normalizeJpegOrientationIfNeeded(it, "image/jpeg")
        }
        try {
            IntruderLogManager.sealIntruderEvent(sealDir, eventsDir, attemptCount, normalizedBytes)
        } catch (e: Exception) {
            DebugLogger.w("IntruderCam", "Failed sealing intruder event: ${e.message}")
        } finally {
            if (rawBytes != null) {
                SecureMemory.wipe(rawBytes)
            }
            if (normalizedBytes != null && normalizedBytes !== rawBytes) {
                SecureMemory.wipe(normalizedBytes)
            }
        }
    }
}
