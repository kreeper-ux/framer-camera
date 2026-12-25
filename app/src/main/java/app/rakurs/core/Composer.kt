package app.rakurs.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class ScreenRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val center get() = Vec2((left + right) / 2, (top + bottom) / 2)
    val area get() = max(0f, width) * max(0f, height)

    fun intersect(o: ScreenRect) = ScreenRect(
        max(left, o.left), max(top, o.top), min(right, o.right), min(bottom, o.bottom),
    )

    fun union(o: ScreenRect) = ScreenRect(
        min(left, o.left), min(top, o.top), max(right, o.right), max(bottom, o.bottom),
    )

    fun iou(o: ScreenRect): Float {
        val i = intersect(o)
        if (i.width <= 0 || i.height <= 0) return 0f
        return i.area / (area + o.area - i.area)
    }

    fun scaled(k: Float): ScreenRect {
        val c = center
        return ScreenRect(c.x - width * k / 2, c.y - height * k / 2, c.x + width * k / 2, c.y + height * k / 2)
    }

    /** Доля прямоугольника, которая не попадает внутрь o. */
    fun outsideOf(o: ScreenRect): Float {
        if (area <= 0f) return 0f
        val i = intersect(o)
        return if (i.width <= 0 || i.height <= 0) 1f else 1f - i.area / area
    }

    companion object {
        fun around(c: Vec2, w: Float, h: Float) = ScreenRect(c.x - w / 2, c.y - h / 2, c.x + w / 2, c.y + h / 2)

        fun bounding(points: List<Vec2>) = ScreenRect(
            points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y },
        )
    }
}

enum class SubjectKind { FACE, PERSON, OBJECT }

/** yaw: поворот головы в градусах, плюс означает взгляд в правую часть картинки. */
data class Subject(val rect: ScreenRect, val kind: SubjectKind, val yaw: Float = 0f)

/** Сцена в выровненных координатах: гравитация направлена строго вниз. */
class Scene(
    /** Видимая область. */
    val view: ScreenRect,
    val subjects: List<Subject>,
    val horizonY: Float?,
    val detail: DetailMap,
    /** Наименьшая ширина рамки (в ширинах кадра), которую ещё можно взять зумом. */
    val minWidth: Float = 0.2f,
) {
    val landscape get() = view.width > view.height
}

/** center в выровненных координатах, width в ширинах кадра. */
data class Composition(val center: Vec2, val width: Float, val penalty: Float, val focus: ScreenRect)

/** Перебирает варианты кадра и выбирает тот, у которого меньше всего штрафов. */
object Composer {

    private class Main(
        /** То, что нельзя обрезать. */
        val rect: ScreenRect,
        /** Точка внимания: глаза человека или центр объекта. */
        val point: Vec2,
        val head: ScreenRect?,
        val person: Boolean,
        val yaw: Float,
        val real: Boolean,
    )

    fun best(scene: Scene): Composition {
        val main = pickMain(scene)
        var best: Composition? = null
        var w = 1f
        while (w >= max(0.18f, scene.minWidth)) {
            val bw = if (scene.landscape) w * FRAME_ASPECT else w
            val bh = if (scene.landscape) w else w * FRAME_ASPECT
            val step = max(0.018f, w * 0.045f)
            // Рамка может немного выйти за край: тогда пользователь довернёт телефон.
            val rx = (scene.view.width - bw) / 2 + bw * 0.22f
            val ry = (scene.view.height - bh) / 2 + bh * 0.22f
            val nx = (rx / step).toInt()
            val ny = (ry / step).toInt()
            for (iy in -ny..ny) for (ix in -nx..nx) {
                val c = Vec2(ix * step, iy * step) + scene.view.center
                val p = penalty(scene, main, ScreenRect.around(c, bw, bh), w)
                if (best == null || p < best.penalty) best = Composition(c, w, p, main.rect)
            }
            w *= 0.94f
        }
        return best ?: Composition(scene.view.center, 1f, 9f, main.rect)
    }

    private fun pickMain(s: Scene): Main {
        val people = s.subjects.filter { it.kind != SubjectKind.OBJECT }
        if (people.isNotEmpty()) {
            val largest = people.maxOf { it.rect.area }
            // Группа: все, кто не сильно меньше самого крупного.
            val faces = people.filter { it.kind == SubjectKind.FACE }
            val bigFace = faces.maxOfOrNull { it.rect.area } ?: 0f
            val groupFaces = faces.filter { it.rect.area > bigFace * 0.3f }
            val bodies = people.filter { it.kind == SubjectKind.PERSON && it.rect.area > largest * 0.3f }
            val rect = (groupFaces.map(::headRect) + bodies.map { it.rect }).reduce(ScreenRect::union)
            val head = groupFaces.map(::headRect).reduceOrNull(ScreenRect::union)
            val eyes = if (groupFaces.isNotEmpty()) {
                val r = groupFaces.map { it.rect }.reduce(ScreenRect::union)
                Vec2(r.center.x, groupFaces.map { it.rect.top + it.rect.height * 0.38f }.average().toFloat())
            } else {
                Vec2(rect.center.x, rect.top + rect.height * 0.1f)
            }
            val yaw = if (groupFaces.size == 1) groupFaces[0].yaw else 0f
            return Main(rect, eyes, head, true, yaw, true)
        }
        val objects = s.subjects.filter { it.kind == SubjectKind.OBJECT }
        val obj = objects.maxByOrNull {
            val d = (it.rect.center - s.view.center).length()
            sqrt(it.rect.area) * (1.2f - min(1f, d))
        }
        if (obj != null) return Main(obj.rect, obj.rect.center, null, false, 0f, true)
        val p = s.detail.hotspot()
        return Main(ScreenRect.around(p, 0.16f, 0.16f), p, null, false, 0f, false)
    }

    /** Лицо из детектора обрезано по лбу и подбородку, голова больше. */
    private fun headRect(f: Subject): ScreenRect {
        val r = f.rect
        return ScreenRect(
            r.left - r.width * 0.12f, r.top - r.height * 0.35f,
            r.right + r.width * 0.12f, r.bottom + r.height * 0.12f,
        )
    }

    private fun penalty(s: Scene, m: Main, b: ScreenRect, w: Float): Float {
        var p = 0f

        // 1. Объект не обрезан, вокруг есть воздух.
        val fill: Float
        if (m.person && m.head != null) {
            val h = m.head
            val headOut = h.outsideOf(b)
            p += headOut * 5f + if (headOut > 0.01f) 0.6f else 0f
            p += short((h.top - b.top) / b.height, 0.05f) * 0.5f
            p += short((h.left - b.left) / b.width, 0.08f) * 0.3f + short((b.right - h.right) / b.width, 0.08f) * 0.3f
            val sideOut = max(0f, b.left - m.rect.left) + max(0f, m.rect.right - b.right)
            p += sideOut / b.width * 0.9f
            if (m.rect.bottom > b.bottom) {
                // Резать фигуру можно по грудь или по пояс, а не по шее и не по ногам.
                val cut = (b.bottom - m.rect.top) / m.rect.height
                val body = m.rect.height > h.height * 1.8f
                p += when {
                    !body -> 0.35f
                    cut in 0.38f..0.62f -> 0.08f
                    else -> 0.3f
                }
            } else {
                p += short((b.bottom - m.rect.bottom) / b.height, 0.03f) * 0.15f
            }
            val headSize = h.height / b.height
            p += outOfRange(headSize, 0.1f, 0.42f) * 2.2f
            fill = max(min(m.rect.height, b.height) / b.height, m.rect.width / b.width)
        } else {
            val out = m.rect.outsideOf(b)
            p += out * 4f + if (out > 0.01f) 0.5f else 0f
            val margin = min(
                min(m.rect.left - b.left, b.right - m.rect.right) / b.width,
                min(m.rect.top - b.top, b.bottom - m.rect.bottom) / b.height,
            )
            p += short(margin, 0.07f) * 0.45f
            fill = max(m.rect.width / b.width, m.rect.height / b.height)
            if (m.real) p += if (m.person) outOfRange(fill, 0.5f, 0.86f) * 1.1f else outOfRange(fill, 0.42f, 0.72f) * 1.1f
        }

        // 2. Правило третей; крупный объект хорош и по центру.
        val fx = (m.point.x - b.left) / b.width
        val fy = (m.point.y - b.top) / b.height
        val left = abs(fx - 1f / 3)
        val right = abs(fx - 2f / 3)
        var dx = min(left, right)
        if (abs(m.yaw) > 14f) {
            // Место в кадре оставляем там, куда человек смотрит.
            dx = if (m.yaw > 0) left else right
        }
        if (fill > 0.55f || m.person) dx = min(dx, abs(fx - 0.5f) + 0.05f)
        val dy = if (m.person) abs(fy - 1f / 3)
        else min(min(abs(fy - 1f / 3), abs(fy - 2f / 3)), if (fill > 0.5f) abs(fy - 0.5f) + 0.04f else 1f)
        p += sqrt(dx * dx + dy * dy) * if (m.real) 1.5f else 0.7f

        // 3. Горизонт на линии трети, а не через середину и не через голову.
        s.horizonY?.let { hy ->
            val h = (hy - b.top) / b.height
            if (h in 0.02f..0.98f) {
                p += min(abs(h - 1f / 3), abs(h - 2f / 3)) * if (m.real) 0.7f else 1.6f
                if (m.head != null && hy > m.head.top && hy < m.head.bottom) p += 0.1f
            } else if (!m.real) {
                p += 0.35f
            }
        }

        // 4. Соседние объекты либо целиком в кадре, либо целиком за ним.
        for (o in s.subjects) {
            if (o.rect.iou(m.rect) > 0.3f || o.rect.outsideOf(m.rect) < 0.3f) continue
            val out = o.rect.outsideOf(b)
            if (out > 0.05f && out < 0.95f) p += 0.14f
        }

        // 5. По краю кадра не должно быть мелких обрезанных деталей.
        p += s.detail.borderClutter(b) * 0.16f

        // 6. Меньше цифрового зума и меньше неизвестного за краем экрана.
        val zoomLoss = 1f - w
        p += zoomLoss * zoomLoss * if (m.real) 0.28f else 0.9f
        p += b.outsideOf(s.view) * 1.3f
        return p
    }

    private fun short(value: Float, want: Float) = ((want - value) / want).coerceIn(0f, 2f)

    private fun outOfRange(v: Float, lo: Float, hi: Float) = when {
        v < lo -> lo - v
        v > hi -> v - hi
        else -> 0f
    }
}
