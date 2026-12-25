package app.rakurs

import android.graphics.BitmapFactory
import org.junit.Assert.assertTrue
import java.io.File

/** Картинка с камеры действительно видна на экране: середина превью не залита одним цветом. Ждёт до 20 с. */
fun assertPreviewVisible(screenshot: File, take: () -> Unit) {
    var colors = 0
    for (attempt in 1..20) {
        take()
        val b = BitmapFactory.decodeFile(screenshot.path)
        colors = (1..40).flatMap { y ->
            (1..40).map { x -> b.getPixel(b.width * x / 41, (b.height * (0.16f + 0.4f * y / 41)).toInt()) and 0xF0F0F0 }
        }.toSet().size
        if (colors > 6) return
        Thread.sleep(1_000)
    }
    assertTrue("Превью пустое: $colors цветов", false)
}
