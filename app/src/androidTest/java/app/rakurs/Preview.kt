package app.rakurs

import android.graphics.BitmapFactory
import org.junit.Assert.assertTrue
import java.io.File

/** Картинка с камеры действительно видна на экране: середина превью не залита одним цветом. */
fun assertPreviewVisible(screenshot: File) {
    val b = BitmapFactory.decodeFile(screenshot.path)
    val colors = HashSet<Int>()
    for (y in 1..40) for (x in 1..40) {
        colors += b.getPixel(b.width * x / 41, (b.height * (0.16f + 0.4f * y / 41)).toInt()) and 0xF0F0F0
    }
    assertTrue("Превью пустое: ${colors.size} цветов", colors.size > 6)
}
