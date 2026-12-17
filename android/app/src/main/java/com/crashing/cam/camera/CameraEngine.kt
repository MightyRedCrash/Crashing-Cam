package com.crashing.cam.camera

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.io.ByteArrayOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

enum class CameraFacing(val apiName: String) {
    BACK("back"),
    FRONT("front");

    companion object {
        fun fromString(value: String?): CameraFacing? = when (value?.trim()?.lowercase()) {
            "back", "rear", "trasera" -> BACK
            "front", "frontal" -> FRONT
            else -> null
        }
    }
}

enum class QualityPreset(
    val apiName: String,
    val targetWidth: Int,
    val targetHeight: Int,
    val jpegQuality: Int,
    val minFrameIntervalMs: Long
) {
    LOW("LOW", 480, 360, 65, 90L),
    MEDIUM("MEDIUM", 640, 480, 75, 65L),
    HIGH("HIGH", 960, 720, 80, 55L);

    companion object {
        fun fromString(value: String?): QualityPreset? = when (value?.trim()?.uppercase()) {
            "LOW", "AHORRO" -> LOW
            "MEDIUM", "NORMAL" -> MEDIUM
            "HIGH", "ALTA" -> HIGH
            else -> null
        }
    }
}

/**
 * Manages CameraX lifecycle, hot front/rear switching, night filter LUT processing,
 * torch control, exposure boost, and viewer-aware frame throttling.
 */
class CameraEngine(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    val frameBuffer: FrameBuffer
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "CrashingCam-Analyzer").apply { isDaemon = true }
    }

    private var cameraProvider: ProcessCameraProvider? = null
    private var activeCamera: Camera? = null

    @Volatile
    var facing: CameraFacing = CameraFacing.BACK
        private set

    @Volatile
    var nightMode: NightMode = NightMode.OFF
        private set

    @Volatile
    var quality: QualityPreset = QualityPreset.MEDIUM
        private set

    @Volatile
    var torchEnabled: Boolean = false
        private set

    @Volatile
    var manualRotationDegrees: Int = 0
        private set

    @Volatile
    var lastError: String? = null
        private set

    private val activeViewers = AtomicInteger(0)

    private var lastEncodedAtMs = 0L
    private var yScratch = ByteArray(0)
    private var uScratch = ByteArray(0)
    private var vScratch = ByteArray(0)
    private var nv21Scratch: ByteArray? = null
    private val jpegOutStream = ByteArrayOutputStream(65536)

    fun start() {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                cameraProvider = future.get()
                bindCamera()
            } catch (e: Exception) {
                Log.e(TAG, "Error initializing camera provider", e)
                lastError = e.message ?: "Error al iniciar camara"
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun stop() {
        mainHandler.post {
            try {
                cameraProvider?.unbindAll()
            } catch (_: Exception) {
            }
            activeCamera = null
        }
        analysisExecutor.shutdownNow()
    }

    fun viewerConnected() {
        activeViewers.incrementAndGet()
    }

    fun viewerDisconnected() {
        val current = activeViewers.decrementAndGet()
        if (current < 0) activeViewers.set(0)
    }

    fun getActiveViewerCount(): Int = activeViewers.get().coerceAtLeast(0)

    fun switchCamera() {
        val next = if (facing == CameraFacing.BACK) CameraFacing.FRONT else CameraFacing.BACK
        setCamera(next)
    }

    fun setCamera(newFacing: CameraFacing) {
        if (facing == newFacing && activeCamera != null) return
        facing = newFacing
        if (facing == CameraFacing.FRONT) {
            torchEnabled = false
        }
        mainHandler.post { bindCamera() }
    }

    fun setNightMode(mode: NightMode) {
        nightMode = mode
        mainHandler.post { applyExposureCompensation() }
    }

    fun setQuality(preset: QualityPreset) {
        if (quality == preset) return
        quality = preset
        mainHandler.post { bindCamera() }
    }

    fun setTorch(enabled: Boolean) {
        val canUseTorch = facing == CameraFacing.BACK &&
            (activeCamera?.cameraInfo?.hasFlashUnit() == true)
        val target = enabled && canUseTorch
        torchEnabled = target
        mainHandler.post {
            try {
                activeCamera?.cameraControl?.enableTorch(target)
            } catch (e: Exception) {
                Log.w(TAG, "Torch error", e)
            }
        }
    }

    fun setRotation(degrees: Int) {
        val norm = ((degrees % 360) + 360) % 360
        manualRotationDegrees = if (norm in listOf(0, 90, 180, 270)) norm else 0
    }

    private fun bindCamera() {
        val provider = cameraProvider ?: return
        try {
            provider.unbindAll()

            val selector = if (facing == CameraFacing.FRONT) {
                CameraSelector.DEFAULT_FRONT_CAMERA
            } else {
                CameraSelector.DEFAULT_BACK_CAMERA
            }

            val preset = quality
            val resolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        Size(preset.targetWidth, preset.targetHeight),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                    )
                )
                .build()

            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(resolutionSelector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                .build()

            analysis.setAnalyzer(analysisExecutor) { image ->
                processFrame(image)
            }

            val camera = provider.bindToLifecycle(lifecycleOwner, selector, analysis)
            activeCamera = camera
            lastError = null
            applyExposureCompensation()
            if (facing == CameraFacing.BACK && torchEnabled && camera.cameraInfo.hasFlashUnit()) {
                camera.cameraControl.enableTorch(true)
            } else {
                torchEnabled = false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error binding camera ($facing)", e)
            lastError = e.message ?: "Error al abrir camara $facing"
        }
    }

    private fun applyExposureCompensation() {
        val cam = activeCamera ?: return
        try {
            val state = cam.cameraInfo.exposureState
            if (!state.isExposureCompensationSupported) return
            val range = state.exposureCompensationRange
            val targetIndex = if (nightMode != NightMode.OFF) {
                range.upper.coerceAtMost(6)
            } else {
                0.coerceIn(range.lower, range.upper)
            }
            cam.cameraControl.setExposureCompensationIndex(targetIndex)
        } catch (e: Exception) {
            Log.w(TAG, "Exposure compensation error", e)
        }
    }

    private fun processFrame(image: ImageProxy) {
        try {
            val now = System.currentTimeMillis()
            val preset = quality
            val viewers = activeViewers.get()
            // Smart power saving: when nobody is watching, keep 0.5 fps snapshot updates only
            val minInterval = if (viewers > 0) preset.minFrameIntervalMs else IDLE_FRAME_INTERVAL_MS
            if (now - lastEncodedAtMs < minInterval) {
                return
            }
            lastEncodedAtMs = now

            val width = image.width
            val height = image.height
            if (width <= 0 || height <= 0 || width % 2 != 0 || height % 2 != 0) {
                return
            }

            val planes = image.planes
            if (planes.size < 3) return

            val yBuf = planes[0].buffer
            val uBuf = planes[1].buffer
            val vBuf = planes[2].buffer

            val ySize = yBuf.remaining()
            val uSize = uBuf.remaining()
            val vSize = vBuf.remaining()

            if (yScratch.size < ySize) yScratch = ByteArray(ySize)
            if (uScratch.size < uSize) uScratch = ByteArray(uSize)
            if (vScratch.size < vSize) vScratch = ByteArray(vSize)

            yBuf.get(yScratch, 0, ySize)
            uBuf.get(uScratch, 0, uSize)
            vBuf.get(vScratch, 0, vSize)

            val nv21 = NightFilterProcessor.yuv420ToNv21(
                yBytes = yScratch,
                uBytes = uScratch,
                vBytes = vScratch,
                width = width,
                height = height,
                yRowStride = planes[0].rowStride,
                uvRowStride = planes[1].rowStride,
                uvPixelStride = planes[1].pixelStride,
                nightMode = nightMode,
                reusableOut = nv21Scratch
            )
            nv21Scratch = nv21

            val totalRotation = (image.imageInfo.rotationDegrees + manualRotationDegrees) % 360
            val (rotatedNv21, outWidth, outHeight) = NightFilterProcessor.rotateNv21(
                nv21 = nv21,
                width = width,
                height = height,
                degrees = totalRotation
            )

            jpegOutStream.reset()
            val yuvImage = YuvImage(rotatedNv21, ImageFormat.NV21, outWidth, outHeight, null)
            yuvImage.compressToJpeg(Rect(0, 0, outWidth, outHeight), preset.jpegQuality, jpegOutStream)
            frameBuffer.update(jpegOutStream.toByteArray())
        } catch (e: Exception) {
            Log.w(TAG, "Frame processing error", e)
        } finally {
            image.close()
        }
    }

    companion object {
        private const val TAG = "CameraEngine"
        private const val IDLE_FRAME_INTERVAL_MS = 2000L
    }
}
