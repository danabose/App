package com.example.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.util.Log
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.example.vision.SharpnessMeter
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class MicroscopeCameraController(private val context: Context) {

    private var cameraProvider: ProcessCameraProvider? = null
    private var boundCamera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private var lastSharpnessTimestampMs = 0L
    @Volatile
    private var activeZoomFactor: Float = 2.5f

    fun updateDigitalZoomFactor(zoomFactor: Float) {
        activeZoomFactor = zoomFactor.coerceIn(1.0f, 10.0f)
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun bindCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        selectedLensId: String?,
        supportsManualFocus: Boolean = true,
        exposureCompIndex: Int,
        onSharpnessUpdate: (Int) -> Unit,
        onCameraReady: (minEv: Int, maxEv: Int, evStep: Float, lensLockedId: String) -> Unit,
        onError: (String) -> Unit
    ) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                cameraProvider = provider
                provider.unbindAll()

                val selector = buildLensLockedSelector(selectedLensId)

                val previewBuilder = Preview.Builder()
                applyManualOpticsConstraints(previewBuilder, supportsManualFocus)
                val preview = previewBuilder.build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }

                val captureBuilder = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                applyManualOpticsConstraints(captureBuilder, supportsManualFocus)
                val capture = captureBuilder.build()
                imageCapture = capture

                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                    val now = System.currentTimeMillis()
                    if (now - lastSharpnessTimestampMs >= 200L) {
                        lastSharpnessTimestampMs = now
                        val sharpness = computeProxySharpness(imageProxy)
                        onSharpnessUpdate(sharpness)
                    }
                    imageProxy.close()
                }

                val camera = provider.bindToLifecycle(
                    lifecycleOwner,
                    selector,
                    preview,
                    capture,
                    analysis
                )
                boundCamera = camera

                // Lock hardware zoom to minimum (1.0x) so physical lens switching cannot occur
                val minZoom = camera.cameraInfo.zoomState.value?.minZoomRatio ?: 1.0f
                camera.cameraControl.setZoomRatio(minZoom)

                val exposureState = camera.cameraInfo.exposureState
                val range = exposureState.exposureCompensationRange
                if (exposureState.isExposureCompensationSupported) {
                    val clampedEv = exposureCompIndex.coerceIn(range.lower, range.upper)
                    camera.cameraControl.setExposureCompensationIndex(clampedEv)
                }

                val activeId = Camera2CameraInfo.from(camera.cameraInfo).cameraId
                onCameraReady(
                    range.lower,
                    range.upper,
                    exposureState.exposureCompensationStep.toFloat(),
                    activeId
                )
            } catch (e: Exception) {
                Log.e("MicroscopeCamera", "Camera bind failed", e)
                onError(e.message ?: "Camera initialization failed")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun updateExposureCompensation(index: Int) {
        val camera = boundCamera ?: return
        val state = camera.cameraInfo.exposureState
        if (state.isExposureCompensationSupported) {
            val range = state.exposureCompensationRange
            camera.cameraControl.setExposureCompensationIndex(index.coerceIn(range.lower, range.upper))
        }
    }

    suspend fun captureBitmap(): Bitmap = suspendCancellableCoroutine { cont ->
        val capture = imageCapture
        if (capture == null) {
            cont.resumeWithException(IllegalStateException("Camera capture not initialized"))
            return@suspendCancellableCoroutine
        }

        capture.takePicture(
            analysisExecutor,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    try {
                        val bitmap = imageProxyToRotatedBitmap(image)
                        image.close()
                        cont.resume(bitmap)
                    } catch (e: Exception) {
                        image.close()
                        cont.resumeWithException(e)
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    cont.resumeWithException(exception)
                }
            }
        )
    }

    fun release() {
        cameraProvider?.unbindAll()
        analysisExecutor.shutdown()
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun buildLensLockedSelector(selectedLensId: String?): CameraSelector {
        if (selectedLensId.isNullOrBlank()) {
            return CameraSelector.DEFAULT_BACK_CAMERA
        }
        return CameraSelector.Builder()
            .requireLensFacing(CameraSelector.LENS_FACING_BACK)
            .addCameraFilter { cameraInfos ->
                val exact = cameraInfos.filter { info ->
                    try {
                        Camera2CameraInfo.from(info).cameraId == selectedLensId
                    } catch (_: Exception) {
                        false
                    }
                }
                exact.ifEmpty { cameraInfos }
            }
            .build()
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun <T> applyManualOpticsConstraints(
        extenderTarget: androidx.camera.core.ExtendableBuilder<T>,
        supportsManualFocus: Boolean
    ) {
        val ext = Camera2Interop.Extender(extenderTarget)
        if (supportsManualFocus) {
            // Lock focus to infinity (0.0f diopters) with AF disabled for fixed-focal salvaged optics
            ext.setCaptureRequestOption(
                CaptureRequest.CONTROL_AF_MODE,
                CaptureRequest.CONTROL_AF_MODE_OFF
            )
            ext.setCaptureRequestOption(
                CaptureRequest.LENS_FOCUS_DISTANCE,
                0.0f
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ext.setCaptureRequestOption(CaptureRequest.CONTROL_ZOOM_RATIO, 1.0f)
        }
    }

    private fun computeProxySharpness(image: ImageProxy): Int {
        val plane = image.planes.firstOrNull() ?: return 0
        val buffer = plane.buffer
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        return SharpnessMeter.computeLaplacianSharpness(
            luma = bytes,
            width = image.width,
            height = image.height,
            rowStride = plane.rowStride,
            digitalZoomFactor = activeZoomFactor
        )
    }

    private fun imageProxyToRotatedBitmap(image: ImageProxy): Bitmap {
        val buffer = image.planes[0].buffer
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: throw IllegalStateException("Failed to decode captured JPEG frame")
        val rotation = image.imageInfo.rotationDegrees
        if (rotation == 0) return raw

        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (rotated != raw) raw.recycle()
        return rotated
    }
}
