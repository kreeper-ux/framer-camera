package app.rakurs.core

import kotlin.math.floor

/** Яркость кадра. span: ширина картинки в координатах экрана (1 для портретного кадра). */
class GrayImage(
    val w: Int,
    val h: Int,
    val data: ByteArray = ByteArray(w * h),
    val span: Float = 1f,
) {

    fun at(x: Int, y: Int): Int = data[y * w + x].toInt() and 0xFF

    /** Билинейная выборка; за краями повторяется крайний пиксель. */
    fun sample(x: Float, y: Float): Float {
        val cx = x.coerceIn(0f, w - 1.001f)
        val cy = y.coerceIn(0f, h - 1.001f)
        val ix = floor(cx).toInt()
        val iy = floor(cy).toInt()
        val fx = cx - ix
        val fy = cy - iy
        val i = iy * w + ix
        val a = data[i].toInt() and 0xFF
        val b = data[i + 1].toInt() and 0xFF
        val c = data[i + w].toInt() and 0xFF
        val d = data[i + w + 1].toInt() and 0xFF
        return (a + (b - a) * fx) * (1 - fy) + (c + (d - c) * fx) * fy
    }

    fun toPixel(p: Vec2) = Vec2((p.x / span + 0.5f) * w - 0.5f, p.y / span * w + h * 0.5f - 0.5f)
    fun toScreen(p: Vec2) = Vec2((p.x + 0.5f - w * 0.5f) * span / w, (p.y + 0.5f - h * 0.5f) * span / w)

    /** Уменьшенная вчетверо копия для грубого поиска. */
    fun quarter(): GrayImage {
        val out = GrayImage(w / 4, h / 4, span = span)
        for (y in 0 until out.h) for (x in 0 until out.w) {
            var s = 0
            for (j in 0..3) for (i in 0..3) s += at(x * 4 + i, y * 4 + j)
            out.data[y * out.w + x] = (s shr 4).toByte()
        }
        return out
    }
}
