package app.rakurs.core

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Координаты.
 * Экран: доли ширины кадра, начало в центре, x вправо, y вниз. Ширина = 1, высота = FRAME_ASPECT.
 * Телефон: оси датчиков Android (x вправо, y вверх, z из экрана к пользователю), камера смотрит вдоль -z.
 * Мир: z вверх, как у TYPE_GAME_ROTATION_VECTOR.
 */

/** Высота портретного кадра 3:4 в долях ширины. */
const val FRAME_ASPECT = 4f / 3f

data class Vec2(val x: Float, val y: Float) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)
    operator fun times(k: Float) = Vec2(x * k, y * k)
    fun length() = sqrt(x * x + y * y)

    companion object {
        val Zero = Vec2(0f, 0f)
    }
}

data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Float) = Vec3(x * k, y * k, z * k)
    infix fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    infix fun cross(o: Vec3) = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    fun length() = sqrt(this dot this)
    fun normalized(): Vec3 {
        val l = length()
        return if (l < 1e-9f) this else this * (1f / l)
    }
}

/** Единичный кватернион: поворот из осей телефона в мировые. */
data class Quat(val w: Float, val x: Float, val y: Float, val z: Float) {
    fun toWorld(v: Vec3): Vec3 {
        val u = Vec3(x, y, z)
        val t = (u cross v) * 2f
        return v + t * w + (u cross t)
    }

    fun toDevice(v: Vec3): Vec3 = Quat(w, -x, -y, -z).toWorld(v)

    operator fun times(o: Quat) = Quat(
        w * o.w - x * o.x - y * o.y - z * o.z,
        w * o.x + x * o.w + y * o.z - z * o.y,
        w * o.y - x * o.z + y * o.w + z * o.x,
        w * o.z + x * o.y - y * o.x + z * o.w,
    )

    fun normalized(): Quat {
        val l = sqrt(w * w + x * x + y * y + z * z)
        return Quat(w / l, x / l, y / l, z / l)
    }

    companion object {
        val Identity = Quat(1f, 0f, 0f, 0f)

        fun axisAngle(axis: Vec3, rad: Float): Quat {
            val a = axis.normalized()
            val s = sin(rad / 2)
            return Quat(cos(rad / 2), a.x * s, a.y * s, a.z * s)
        }

        fun slerp(a: Quat, b: Quat, t: Float): Quat {
            var d = a.w * b.w + a.x * b.x + a.y * b.y + a.z * b.z
            val s = if (d < 0) -1f else 1f
            d = abs(d)
            val ka: Float
            val kb: Float
            if (d > 0.9995f) {
                ka = 1 - t
                kb = t * s
            } else {
                val th = acos(d)
                ka = sin((1 - t) * th) / sin(th)
                kb = sin(t * th) / sin(th) * s
            }
            return Quat(
                a.w * ka + b.w * kb, a.x * ka + b.x * kb,
                a.y * ka + b.y * kb, a.z * ka + b.z * kb,
            ).normalized()
        }
    }
}

/** Луч из точки экрана в осях телефона. focal в долях ширины кадра. */
fun screenToRay(p: Vec2, focal: Float): Vec3 = Vec3(p.x, -p.y, -focal).normalized()

/** Проекция луча. Для направлений позади камеры точка уводится далеко в ту же сторону. */
fun rayToScreen(d: Vec3, focal: Float): Vec2 {
    val depth = -d.z
    if (depth > 0.08f) return Vec2(focal * d.x / depth, -focal * d.y / depth)
    val l = sqrt(d.x * d.x + d.y * d.y).coerceAtLeast(1e-4f)
    return Vec2(d.x / l * 12f, -d.y / l * 12f)
}

/** Рамка на экране: центр, ширина и наклон в радианах по часовой стрелке. */
data class ScreenBox(val center: Vec2, val width: Float, val roll: Float) {
    val height get() = width * FRAME_ASPECT

    /** Точка экрана в осях рамки, начало в её центре. */
    fun toLocal(p: Vec2): Vec2 {
        val d = p - center
        val c = cos(roll)
        val s = sin(roll)
        return Vec2(d.x * c + d.y * s, -d.x * s + d.y * c)
    }

    fun fromLocal(l: Vec2): Vec2 {
        val c = cos(roll)
        val s = sin(roll)
        return center + Vec2(l.x * c - l.y * s, l.x * s + l.y * c)
    }

    /** За какой угол взялись: знаки (x, y) угла или null, если палец далеко от углов. */
    fun cornerAt(p: Vec2, reach: Float): Vec2? {
        val l = toLocal(p)
        val corner = Vec2(if (l.x < 0) -1f else 1f, if (l.y < 0) -1f else 1f)
        val d = l - Vec2(corner.x * width / 2, corner.y * height / 2)
        return if (d.length() < reach) corner else null
    }

    fun contains(p: Vec2): Boolean {
        val l = toLocal(p)
        return l.x in -width / 2..width / 2 && l.y in -height / 2..height / 2
    }

    /** Тянет угол к точке p; противоположный угол стоит на месте, пропорции 3:4 сохраняются. */
    fun resize(corner: Vec2, p: Vec2, minWidth: Float, maxWidth: Float): ScreenBox {
        val fixed = Vec2(-corner.x * width / 2, -corner.y * height / 2)
        val v = toLocal(p) - fixed
        val k = 1f / (1f + FRAME_ASPECT * FRAME_ASPECT)
        val w = ((v.x * corner.x + v.y * corner.y * FRAME_ASPECT) * k).coerceIn(minWidth, maxWidth)
        val local = fixed + Vec2(corner.x * w / 2, corner.y * w * FRAME_ASPECT / 2)
        return copy(center = fromLocal(local), width = w)
    }
}

/** Рамка, привязанная к миру: направление на центр, желаемый «верх» кадра и угловой размер. */
data class WorldBox(val dir: Vec3, val up: Vec3, val tanWidth: Float) {

    fun project(q: Quat, focal: Float): ScreenBox {
        val c = rayToScreen(q.toDevice(dir), focal)
        val u = rayToScreen(q.toDevice((dir + up * 0.02f).normalized()), focal) - c
        val roll = if (u.length() < 1e-6f || c.length() > 6f) 0f else atan2(u.x, -u.y)
        return ScreenBox(c, tanWidth * focal, roll)
    }

    companion object {
        private val WORLD_UP = Vec3(0f, 0f, 1f)

        /**
         * Привязывает рамку с экрана к миру. Верх кадра берётся по гравитации и выравнивается
         * к ближайшей четверти оборота, поэтому рамка показывает ровный горизонт.
         * Если камера смотрит почти вниз или вверх, горизонта нет и сохраняется текущий наклон.
         */
        fun lock(box: ScreenBox, q: Quat, focal: Float, level: Boolean): WorldBox {
            val dir = q.toWorld(screenToRay(box.center, focal))
            val deviceUp = q.toWorld(Vec3(sin(box.roll), cos(box.roll), 0f))
            var up = perpendicular(deviceUp, dir)
            if (level && abs(dir.z) < 0.85f) {
                val v = perpendicular(WORLD_UP, dir)
                val side = dir cross v
                up = listOf(v, side, v * -1f, side * -1f).maxBy { it dot up }
            }
            return WorldBox(dir, up, box.width / focal)
        }

        private fun perpendicular(v: Vec3, n: Vec3) = (v - n * (v dot n)).normalized()
    }
}
