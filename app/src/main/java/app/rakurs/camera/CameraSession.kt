package app.rakurs.camera

import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.Size
import android.view.Display
import android.view.Surface
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.DisplayOrientedMeteringPointFactory
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import app.rakurs.core.FramingEngine
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Подключение к камере: превью, анализ кадров, снимок, зум. */
class CameraSession(private val context: Context, private val engine: FramingEngine) {

    private val main = ContextCompat.getMainExecutor(context)
    private val analysisExecutor = Executors.newSingleThreadExecutor()
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var capture: ImageCapture? = null

    var flashMode: Int = ImageCapture.FLASH_MODE_OFF
        set(value) {
            field = value
            capture?.flashMode = value
        }

    fun bind(
        owner: LifecycleOwner,
        surface: Preview.SurfaceProvider,
        analyzer: ImageAnalysis.Analyzer?,
        onReady: (minZoom: Float, maxZoom: Float, hasFlash: Boolean) -> Unit,
        onError: (Throwable) -> Unit,
    ) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                this.provider = provider
                val preview = buildPreview()
                val shot = ImageCapture.Builder()
                    .setResolutionSelector(ratio43().build())
                    .setTargetRotation(Surface.ROTATION_0)
                    .setFlashMode(flashMode)
                    .build()
                provider.unbindAll()
                val cam = if (analyzer != null) {
                    val analysis = ImageAnalysis.Builder()
                        .setResolutionSelector(
                            ratio43().setResolutionStrategy(
                                ResolutionStrategy(
                                    Size(1280, 960),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
                                ),
                            ).build(),
                        )
                        .setTargetRotation(Surface.ROTATION_0)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis.setAnalyzer(analysisExecutor, analyzer)
                    provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis, shot)
                } else {
                    provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, shot)
                }
                preview.setSurfaceProvider(main, surface)
                camera = cam
                capture = shot
                val zoom = cam.cameraInfo.zoomState.value
                engine.camera.focal1x = focalInWidths(cam.cameraInfo)
                engine.maxZoom = (zoom?.maxZoomRatio ?: 1f).coerceAtMost(MAX_ZOOM)
                onReady(zoom?.minZoomRatio ?: 1f, engine.maxZoom, cam.cameraInfo.hasFlashUnit())
            } catch (e: Exception) {
                onError(e)
            }
        }, main)
    }

    /** Пока открыт редактор, камера выключена и не тратит батарею. */
    fun unbind() {
        provider?.unbindAll()
        camera = null
        capture = null
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun buildPreview(): Preview {
        val builder = Preview.Builder()
            .setResolutionSelector(ratio43().build())
            .setTargetRotation(Surface.ROTATION_0)
        // Узнаём настоящий зум каждого кадра: рамка должна меняться вместе с картинкой.
        Camera2Interop.Extender(builder).setSessionCaptureCallback(
            object : CameraCaptureSession.CaptureCallback() {
                private var active = 0

                override fun onCaptureCompleted(
                    session: CameraCaptureSession,
                    request: CaptureRequest,
                    result: TotalCaptureResult,
                ) {
                    val stamp = result.get(CaptureResult.SENSOR_TIMESTAMP) ?: return
                    val crop = result.get(CaptureResult.SCALER_CROP_REGION)
                    if (active == 0) active = activeWidth
                    var z = if (crop != null && active > 0 && crop.width() > 0) active.toFloat() / crop.width() else 1f
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        val ratio = result.get(CaptureResult.CONTROL_ZOOM_RATIO)
                        if (ratio != null && ratio != 1f) z = ratio
                    }
                    engine.zooms.add(FrameClock.normalize(stamp), z)
                }
            },
        )
        return builder.build()
    }

    @Volatile private var activeWidth = 0

    /** Фокусное расстояние основной камеры в долях ширины портретного кадра. */
    @OptIn(ExperimentalCamera2Interop::class)
    private fun focalInWidths(info: CameraInfo): Float {
        val c2 = Camera2CameraInfo.from(info)
        activeWidth = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)?.width() ?: 0
        val f = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
        val size = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        if (f == null || size == null || size.height <= 0f) return DEFAULT_FOCAL
        val long = maxOf(size.width, size.height)
        val short = minOf(size.width, size.height)
        val value = f / minOf(short, long * 3f / 4f)
        return if (value in 0.45f..2.5f) value else DEFAULT_FOCAL
    }

    fun setZoom(ratio: Float) {
        camera?.cameraControl?.setZoomRatio(ratio)
    }

    /** Фокус и яркость по точке экрана, доли ширины и высоты превью. */
    fun focus(x: Float, y: Float) {
        val cam = camera ?: return
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val point = DisplayOrientedMeteringPointFactory(display, cam.cameraInfo, 1f, 1f).createPoint(x, y)
        cam.cameraControl.startFocusAndMetering(
            FocusMeteringAction.Builder(point).setAutoCancelDuration(4, TimeUnit.SECONDS).build(),
        )
    }

    val zoom: Float get() = camera?.cameraInfo?.zoomState?.value?.zoomRatio ?: 1f

    fun takePhoto(file: File, rotation: Int, onSaved: () -> Unit, onError: (Throwable) -> Unit) {
        val c = capture ?: return onError(IllegalStateException("Камера не готова"))
        c.targetRotation = rotation
        c.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            main,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) = onSaved()
                override fun onError(exception: ImageCaptureException) = onError(exception)
            },
        )
    }

    fun close() {
        analysisExecutor.shutdown()
    }

    private fun ratio43() = ResolutionSelector.Builder().setAspectRatioStrategy(
        AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO),
    )

    private companion object {
        const val DEFAULT_FOCAL = 0.95f
        const val MAX_ZOOM = 8f
    }
}
