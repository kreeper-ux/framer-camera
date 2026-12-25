package app.rakurs.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/** Где много мелких деталей. Суммы по прямоугольникам считаются за постоянное время. */
class DetailMap(private val img: GrayImage) {
    private val w = img.w
    private val h = img.h
    private val sat = FloatArray((w + 1) * (h + 1))
    private val mean: Float

    init {
        for (y in 0 until h) {
            var row = 0f
            for (x in 0 until w) {
                val g = if (x in 1 until w - 1 && y in 1 until h - 1) {
                    abs(img.at(x + 1, y) - img.at(x - 1, y)) + abs(img.at(x, y + 1) - img.at(x, y - 1))
                } else 0
                row += min(g, 120)
                sat[(y + 1) * (w + 1) + x + 1] = sat[y * (w + 1) + x + 1] + row
            }
        }
        mean = max(1f, sum(0, 0, w, h) / (w * h))
    }

    private fun sum(x0: Int, y0: Int, x1: Int, y1: Int): Float {
        val n = w + 1
        return sat[y1 * n + x1] - sat[y0 * n + x1] - sat[y1 * n + x0] + sat[y0 * n + x0]
    }

    private fun avg(r: ScreenRect): Float {
        val a = img.toPixel(Vec2(r.left, r.top))
        val b = img.toPixel(Vec2(r.right, r.bottom))
        val x0 = a.x.roundToInt().coerceIn(0, w)
        val y0 = a.y.roundToInt().coerceIn(0, h)
        val x1 = b.x.roundToInt().coerceIn(0, w)
        val y1 = b.y.roundToInt().coerceIn(0, h)
        val n = (x1 - x0) * (y1 - y0)
        return if (n <= 0) 0f else sum(x0, y0, x1, y1) / n
    }

    /** 0..1: насколько край рамки режет детали по сравнению со средним по кадру. */
    fun borderClutter(b: ScreenRect): Float {
        val t = b.width * 0.03f
        val s = avg(ScreenRect(b.left - t, b.top, b.left + t, b.bottom)) +
            avg(ScreenRect(b.right - t, b.top, b.right + t, b.bottom)) +
            avg(ScreenRect(b.left, b.top - t, b.right, b.top + t)) +
            avg(ScreenRect(b.left, b.bottom - t, b.right, b.bottom + t))
        return (s / 4 / mean / 2.5f).coerceIn(0f, 1f)
    }

    /** Самое заметное место, если детекторы ничего не нашли. */
    fun hotspot(): Vec2 {
        var best = -1f
        var at = Vec2.Zero
        val hw = img.span / 2
        val hh = h * hw / w
        for (iy in -7..7) for (ix in -7..7) {
            val c = Vec2(ix / 8f * hw, iy / 8f * hh)
            val inner = avg(ScreenRect.around(c, 0.22f, 0.22f))
            val outer = avg(ScreenRect.around(c, 0.5f, 0.5f))
            val score = (inner - outer * 0.7f) * (1.15f - 0.5f * c.length())
            if (score > best) {
                best = score
                at = c
            }
        }
        return at
    }
}

/** Насколько повёрнуты экран и горизонт. */
class Leveling private constructor(
    /** Направление «вверх» на экране, радианы по часовой стрелке от верхнего края. */
    val roll: Float,
    /** Четверть оборота: 0 портрет, ±1 альбомная, 2 вверх ногами. */
    val quarter: Int,
    /** Где в выровненных координатах проходит настоящий горизонт; null, если камера смотрит вниз или вверх. */
    val horizonY: Float?,
) {
    val landscape get() = quarter == 1 || quarter == -1

    /** Наклон относительно ближайшей четверти. */
    val tilt get() = roll - quarter * (PI / 2).toFloat()

    fun toLevel(p: Vec2) = rotate(p, -roll)
    fun toScreen(p: Vec2) = rotate(p, roll)

    fun toLevel(r: ScreenRect) = ScreenRect.bounding(
        listOf(Vec2(r.left, r.top), Vec2(r.right, r.top), Vec2(r.left, r.bottom), Vec2(r.right, r.bottom)).map(::toLevel),
    )

    fun toScreen(r: ScreenRect) = ScreenRect.bounding(
        listOf(Vec2(r.left, r.top), Vec2(r.right, r.top), Vec2(r.left, r.bottom), Vec2(r.right, r.bottom)).map(::toScreen),
    )

    companion object {
        val Flat = Leveling(0f, 0, null)

        fun of(q: Quat, focal: Float): Leveling {
            val up = q.toDevice(Vec3(0f, 0f, 1f))
            if (abs(up.z) > 0.85f) return Flat
            val roll = atan2(up.x, up.y)
            var quarter = (roll / (PI / 2)).roundToInt()
            if (quarter == -2) quarter = 2
            val elevation = asin(q.toWorld(Vec3(0f, 0f, -1f)).z.coerceIn(-1f, 1f))
            val y = focal * tan(elevation)
            return Leveling(roll, quarter, if (abs(y) < 1f) y else null)
        }

        fun rotate(p: Vec2, a: Float): Vec2 {
            val c = cos(a)
            val s = sin(a)
            return Vec2(p.x * c - p.y * s, p.x * s + p.y * c)
        }
    }
}

object SceneAnalysis {

    /** Кадр, повёрнутый так, что гравитация направлена вниз. */
    fun levelImage(src: GrayImage, level: Leveling): GrayImage {
        val w = if (level.landscape) 200 else 150
        val h = if (level.landscape) 150 else 200
        val out = GrayImage(w, h, span = if (level.landscape) FRAME_ASPECT else 1f)
        for (y in 0 until h) for (x in 0 until w) {
            val px = src.toPixel(level.toScreen(out.toScreen(Vec2(x.toFloat(), y.toFloat()))))
            out.data[y * w + x] = src.sample(px.x, px.y).toInt().toByte()
        }
        return out
    }

    /**
     * Ищет линию горизонта: границу, которая идёт через весь кадр и меняет яркость в одну сторону.
     * Гравитация подсказывает, на какой высоте она должна быть.
     */
    fun findHorizon(img: GrayImage, expectedY: Float?): Float? {
        var bestScore = 0f
        var bestY = -1
        for (y in 6 until img.h - 6) {
            var up = 0
            var down = 0
            var diff = 0f
            for (x in 0 until img.w step 2) {
                val d = (img.at(x, y + 3) + img.at(x, y + 5)) - (img.at(x, y - 3) + img.at(x, y - 5))
                if (d > 16) up++ else if (d < -16) down++
                diff += d / 2f
            }
            val n = (img.w + 1) / 2
            val agree = abs(up - down).toFloat() / n
            val contrast = min(1f, abs(diff / n) / 40f)
            val near = when {
                expectedY == null -> 0.8f
                abs(img.toScreen(Vec2(0f, y.toFloat())).y - expectedY) < 0.13f -> 1.25f
                else -> 0.75f
            }
            val score = agree * (0.6f + 0.4f * contrast) * near
            if (score > bestScore) {
                bestScore = score
                bestY = y
            }
        }
        if (bestScore < 0.62f) return null
        return img.toScreen(Vec2(0f, bestY.toFloat())).y
    }

    /** Объединяет находки нескольких кадров, случайные срабатывания отбрасывает. */
    fun fuse(frames: List<List<Subject>>): List<Subject> {
        class Cluster(var last: Subject, val all: MutableList<Subject>)

        val clusters = ArrayList<Cluster>()
        for (frame in frames) for (s in frame) {
            val c = clusters.filter { it.last.kind == s.kind }.maxByOrNull { it.last.rect.iou(s.rect) }
            if (c != null && c.last.rect.iou(s.rect) > 0.35f) {
                c.last = s
                c.all += s
            } else {
                clusters += Cluster(s, mutableListOf(s))
            }
        }
        val need = max(1, (frames.size + 1) / 2)
        return clusters.filter { it.all.size >= need }.map { c ->
            fun med(f: (Subject) -> Float) = c.all.map(f).sorted()[c.all.size / 2]
            Subject(
                ScreenRect(med { it.rect.left }, med { it.rect.top }, med { it.rect.right }, med { it.rect.bottom }),
                c.last.kind, med { it.yaw },
            )
        }
    }
}
