package app.rakurs.camera

import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import app.rakurs.core.FramingEngine
import app.rakurs.core.Phase
import app.rakurs.core.ScanFrame
import app.rakurs.core.Subject

/** Раздаёт кадры камеры: при сканировании детекторам, при наведении трекеру. */
class FrameAnalyzer(private val engine: FramingEngine) : ImageAnalysis.Analyzer, AutoCloseable {
    private val detector by lazy { SceneDetector() }

    /** Находки последнего сканирования: по ним редактор угадывает сюжет. */
    @Volatile var lastSubjects: List<Subject> = emptyList()
        private set

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(image: ImageProxy) = image.use {
        val phase = engine.currentPhase()
        if (phase == Phase.IDLE || phase == Phase.ADJUSTING) return@use
        val time = FrameClock.normalize(image.imageInfo.timestamp)
        if (phase == Phase.SCANNING) {
            val media = image.image ?: return@use
            val gray = image.toGray()
            val found = detector.detect(media, image.imageInfo.rotationDegrees, engine.levelAt(time).quarter)
            lastSubjects = found
            engine.onScanFrame(ScanFrame(time, gray, found))
        } else {
            engine.onTrackFrame(time, image.toGray())
        }
    }

    override fun close() = detector.close()
}
