package com.obscura.gallery.ui.screens.camera

import android.annotation.SuppressLint
import android.content.Context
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
import com.obscura.gallery.util.DebugLogger
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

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
 * Encapsulates Camera2 preview, tap-to-focus/AE, AE-precapture flash capture,
 * and hardware H.264/AAC recording for [PrivateCameraScreen].
 */
internal class PrivateCameraController(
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
