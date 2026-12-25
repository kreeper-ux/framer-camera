package app.rakurs.camera

import androidx.annotation.OptIn
import androidx.annotation.VisibleForTesting
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import app.rakurs.core.FramingEngine
import app.rakurs.core.GrayImage
import app.rakurs.core.Phase
import app.rakurs.core.ScanFrame

/** Раздаёт кадры камеры: при сканировании детекторам, при наведении трекеру. */
class FrameAnalyzer(private val engine: FramingEngine) : ImageAnalysis.Analyzer, AutoCloseable {
    private val detector by lazy { SceneDetector() }

    /** Запись кадров для проверки трекера в тестах. */
    @VisibleForTesting
    @Volatile internal var onFrame: ((timeNs: Long, rawNs: Long, image: GrayImage) -> Unit)? = null

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(image: ImageProxy) = image.use {
        val phase = engine.currentPhase()
        if (phase == Phase.IDLE || phase == Phase.ADJUSTING) return@use
        val time = FrameClock.normalize(image.imageInfo.timestamp)
        if (phase == Phase.SCANNING) {
            val media = image.image ?: return@use
            val gray = image.toGray()
            val found = detector.detect(media, image.imageInfo.rotationDegrees, engine.levelAt(time).quarter)
            engine.onScanFrame(ScanFrame(time, gray, found))
        } else {
            val gray = image.toGray()
            onFrame?.invoke(time, image.imageInfo.timestamp, gray)
            engine.onTrackFrame(time, gray)
        }
    }

    override fun close() = detector.close()
}
