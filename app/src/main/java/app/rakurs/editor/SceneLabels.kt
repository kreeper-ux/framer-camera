package app.rakurs.editor

import android.graphics.Bitmap
import app.rakurs.core.ColorStats
import app.rakurs.core.LookAdvisor
import app.rakurs.core.LookId
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** Угадывает сюжет готового снимка и предлагает образ. Работает офлайн. */
class SceneLabels : AutoCloseable {
    private val labeler = ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.45f).build())
    private val faces = FaceDetection.getClient()

    suspend fun suggest(small: Bitmap): LookId = withContext(Dispatchers.Default) {
        val image = InputImage.fromBitmap(small, 0)
        val l = labeler.process(image)
        val f = faces.process(image)
        runCatching { Tasks.await(Tasks.whenAllComplete(l, f), 4, TimeUnit.SECONDS) }
        val labels = if (l.isSuccessful) l.result.associate { it.text to it.confidence } else emptyMap()
        // Мелкие лица в толпе портретом не считаются.
        val portrait = f.isSuccessful && f.result.any { it.boundingBox.width() > minOf(small.width, small.height) * 0.12f }
        val pixels = IntArray(small.width * small.height)
        small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
        LookAdvisor.pick(labels, ColorStats.of(pixels, small.width), portrait)
    }

    override fun close() {
        labeler.close()
        faces.close()
    }
}
