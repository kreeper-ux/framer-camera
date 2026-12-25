package app.rakurs.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Поправка к гироскопу по картинке.
 *
 * Запоминает опорный кадр с характерными точками объекта. В новом кадре гироскоп подсказывает,
 * где искать каждую точку, а сравнение фрагментов даёт точную ошибку подсказки. Она всегда
 * считается от опорного кадра, поэтому не накапливается.
 */
class VisualTracker {

    /** residual: ошибка предсказания; at: среднее место точек в опорном кадре. */
    class Measurement(val residual: Vec2, val at: Vec2, val inliers: Int, val tried: Int)

    private class Key(val image: GrayImage, val anchor: Anchor, val points: List<Vec2>) {
        val small by lazy { image.quarter() }

        /** Середина точек объекта: вокруг неё идёт грубый поиск. */
        val middle = points.fold(Vec2.Zero, Vec2::plus) * (1f / max(1, points.size))
    }

    private var key: Key? = null

    /** Где в опорном кадре был центр рамки. */
    val keyPoint get() = key?.anchor?.p ?: Vec2.Zero
    val featureCount get() = key?.points?.size ?: 0

    /** Новый опорный кадр. region: область объекта в координатах экрана. */
    fun setKey(img: GrayImage, anchor: Anchor, region: ScreenRect) {
        var points = findCorners(img, region)
        if (points.size < 14) {
            // Объект гладкий: берём точки и вокруг него.
            points = findCorners(img, region.scaled(1.8f))
        }
        key = Key(img, anchor, points.map(img::toScreen))
    }

    /**
     * Ошибка предсказания в кадре t или null, если уверенности нет.
     * drift: насколько объект уже сместился относительно опорного кадра; sigma: ожидаемая ошибка.
     */
    fun measure(img: GrayImage, camera: CameraModel, t: Long, drift: Vec2, sigma: Float): Measurement? {
        val k = key ?: return null
        if (k.points.isEmpty()) return null
        near(k, img, camera, t, drift, sigma, Vec2.Zero)?.let { return it }
        // Телефон дёрнули сильнее, чем видит точный поиск: сначала находим объект грубо, потом уточняем.
        val jump = coarse(k, img, camera, t, drift) ?: return null
        // На повторяющемся узоре легко ошибиться на один шаг, поэтому требуем согласия большинства точек.
        return near(k, img, camera, t, drift, 0.02f, jump)?.takeIf { it.inliers >= it.tried * 0.65f }
    }

    /** Сдвиг картинки целиком по уменьшенным кадрам, до половины ширины экрана в любую сторону. */
    private fun coarse(k: Key, img: GrayImage, camera: CameraModel, t: Long, drift: Vec2): Vec2? {
        val small = img.quarter()
        val from = k.middle + drift
        val pred = camera.project(k.anchor.copy(p = from), t)
        val step = 1f / small.w
        val back = camera.anchorAt(t, pred)
        fun toKey(d: Vec2) = rayToScreen(
            k.anchor.q.toDevice(camera.direction(back.copy(p = pred + d))),
            camera.focal1x * camera.calibration.focalScale * k.anchor.zoom,
        )
        val base = toKey(Vec2.Zero)
        val ax = (toKey(Vec2(step, 0f)) - base) * small.w.toFloat()
        val ay = (toKey(Vec2(0f, step)) - base) * small.w.toFloat()
        val at = k.small.toPixel(k.middle)
        val c = small.toPixel(pred)
        for (half in intArrayOf(11, 7)) {
            val tpl = FloatArray((2 * half + 1) * (2 * half + 1))
            if (!sampleTemplate(k.small, at, ax, ay, tpl, half)) continue
            val hit = search(small, tpl, c.x.roundToInt(), c.y.roundToInt(), small.w / 2, half, 0.7f, unique = true) ?: continue
            return Vec2((hit.x - c.x) * step, (hit.y - c.y) * step)
        }
        return null
    }

    private fun near(
        k: Key, img: GrayImage, camera: CameraModel, t: Long, drift: Vec2, sigma: Float, jump: Vec2,
    ): Measurement? {
        val c = camera.calibration
        val radius = (5 + 3.5f * sigma * img.w).toInt().coerceIn(8, 26)
        val q = camera.rotation(t, c)
        val focal = camera.focal(t, c)
        val keyFocal = camera.focal1x * c.focalScale * k.anchor.zoom
        fun toNow(p: Vec2) = rayToScreen(q.toDevice(k.anchor.q.toWorld(screenToRay(p, keyFocal))), focal)
        fun toKey(p: Vec2) = rayToScreen(k.anchor.q.toDevice(q.toWorld(screenToRay(p, focal))), keyFocal)

        val step = 1f / img.w
        val size = k.points.size
        val xs = FloatArray(size)
        val ys = FloatArray(size)
        val from = arrayOfNulls<Vec2>(size)
        var found = 0
        var tried = 0
        val tpl = FloatArray(SIDE * SIDE)
        for (f in k.points) {
            val pred = toNow(f + drift)
            val pp = img.toPixel(pred)
            val cx = (pp.x + jump.x * img.w).roundToInt()
            val cy = (pp.y + jump.y * img.w).roundToInt()
            val edge = HALF + 2
            if (cx < edge || cy < edge || cx >= img.w - edge || cy >= img.h - edge) continue
            tried++

            // Наклон и масштаб фрагмента между опорным и текущим кадром.
            val base = toKey(pred)
            val ax = (toKey(pred + Vec2(step, 0f)) - base) * img.w.toFloat()
            val ay = (toKey(pred + Vec2(0f, step)) - base) * img.w.toFloat()
            if (!sampleTemplate(k.image, k.image.toPixel(f), ax, ay, tpl)) continue

            val hit = search(img, tpl, cx, cy, radius) ?: continue
            xs[found] = (hit.x - pp.x) / img.w
            ys[found] = (hit.y - pp.y) / img.w
            from[found] = f + drift
            found++
        }
        val need = max(6, (tried * 0.35f).toInt())
        if (found < need) return null
        val mx = median(xs, found)
        val my = median(ys, found)
        // Пока калибровка неточная, точки расходятся сильнее.
        val tol = (1.6f + 0.12f * sigma * img.w) / img.w
        var sum = Vec2.Zero
        var at = Vec2.Zero
        var n = 0
        for (i in 0 until found) {
            if (abs(xs[i] - mx) < tol && abs(ys[i] - my) < tol) {
                sum += Vec2(xs[i], ys[i])
                at += from[i]!!
                n++
            }
        }
        if (n < need) return null
        return Measurement(sum * (1f / n), at * (1f / n), n, tried)
    }

    /** Фрагмент опорного кадра с нулевым средним и единичной нормой. */
    private fun sampleTemplate(img: GrayImage, c: Vec2, ax: Vec2, ay: Vec2, out: FloatArray, half: Int = HALF): Boolean {
        var sum = 0f
        var i = 0
        for (y in -half..half) for (x in -half..half) {
            val v = img.sample(c.x + ax.x * x + ay.x * y, c.y + ax.y * x + ay.y * y)
            out[i++] = v
            sum += v
        }
        val mean = sum / out.size
        var norm = 0f
        for (j in out.indices) {
            out[j] -= mean
            norm += out[j] * out[j]
        }
        if (norm < 25f * out.size) return false
        val inv = 1f / sqrt(norm)
        for (j in out.indices) out[j] *= inv
        return true
    }

    private fun search(
        img: GrayImage, tpl: FloatArray, cx: Int, cy: Int, r: Int, half: Int = HALF, accept: Float = 0.8f,
        unique: Boolean = false,
    ): Vec2? {
        val x0 = max(half, cx - r)
        val x1 = min(img.w - 1 - half, cx + r)
        val y0 = max(half, cy - r)
        val y1 = min(img.h - 1 - half, cy + r)
        var best = -1f
        var bx = 0
        var by = 0
        for (y in y0..y1) for (x in x0..x1) {
            val s = zncc(img, tpl, x, y, half)
            if (s > best) {
                best = s
                bx = x
                by = y
            }
        }
        if (best < accept || bx <= x0 || bx >= x1 || by <= y0 || by >= y1) return null
        if (unique) {
            // Второе похожее место в стороне значит, что узор повторяется и верить находке нельзя.
            for (y in y0..y1) for (x in x0..x1) {
                if (max(abs(x - bx), abs(y - by)) > 3 && zncc(img, tpl, x, y, half) > best - 0.12f) return null
            }
        }
        val dx = peak(zncc(img, tpl, bx - 1, by, half), best, zncc(img, tpl, bx + 1, by, half))
        val dy = peak(zncc(img, tpl, bx, by - 1, half), best, zncc(img, tpl, bx, by + 1, half))
        return Vec2(bx + dx, by + dy)
    }

    private fun peak(l: Float, c: Float, r: Float): Float {
        val d = l - 2 * c + r
        return if (d >= -1e-6f) 0f else (0.5f * (l - r) / d).coerceIn(-0.5f, 0.5f)
    }

    private fun zncc(img: GrayImage, tpl: FloatArray, cx: Int, cy: Int, half: Int): Float {
        val d = img.data
        var sum = 0
        var sq = 0
        var cross = 0f
        var i = 0
        for (y in cy - half..cy + half) {
            var p = y * img.w + cx - half
            for (x in 0..2 * half) {
                val v = d[p++].toInt() and 0xFF
                sum += v
                sq += v * v
                cross += tpl[i++] * v
            }
        }
        val n = tpl.size
        val variance = sq - sum.toFloat() * sum / n
        return if (variance < 20f * n) 0f else cross / sqrt(variance)
    }

    /** Углы по Ши-Томаси, не больше одного на ячейку сетки, чтобы точки покрывали весь объект. */
    private fun findCorners(img: GrayImage, region: ScreenRect): List<Vec2> {
        val a = img.toPixel(Vec2(region.left, region.top))
        val b = img.toPixel(Vec2(region.right, region.bottom))
        val m = HALF + 3
        val x0 = a.x.toInt().coerceIn(m, img.w - m)
        val y0 = a.y.toInt().coerceIn(m, img.h - m)
        val x1 = b.x.toInt().coerceIn(m, img.w - m)
        val y1 = b.y.toInt().coerceIn(m, img.h - m)
        val out = ArrayList<Pair<Float, Vec2>>()
        val cell = max(6, sqrt((x1 - x0).toFloat() * (y1 - y0) / 48f).toInt())
        for (cy in y0 until y1 step cell) for (cx in x0 until x1 step cell) {
            var best = 0f
            var bp = Vec2.Zero
            for (y in cy until min(cy + cell, y1) step 2) for (x in cx until min(cx + cell, x1) step 2) {
                val s = cornerScore(img, x, y)
                if (s > best) {
                    best = s
                    bp = Vec2(x.toFloat(), y.toFloat())
                }
            }
            if (best > 350f) out += best to bp
        }
        return out.sortedByDescending { it.first }.take(44).map { it.second }
    }

    private fun cornerScore(img: GrayImage, cx: Int, cy: Int): Float {
        var xx = 0f
        var yy = 0f
        var xy = 0f
        for (y in cy - 2..cy + 2) for (x in cx - 2..cx + 2) {
            val gx = (img.at(x + 1, y) - img.at(x - 1, y)).toFloat()
            val gy = (img.at(x, y + 1) - img.at(x, y - 1)).toFloat()
            xx += gx * gx
            yy += gy * gy
            xy += gx * gy
        }
        val t = (xx + yy) / 2
        return t - sqrt(max(0f, (xx - yy) * (xx - yy) / 4 + xy * xy))
    }

    private fun median(v: FloatArray, n: Int): Float {
        val c = v.copyOf(n)
        c.sort()
        return c[n / 2]
    }

    private companion object {
        const val HALF = 4
        const val SIDE = 2 * HALF + 1
    }
}
