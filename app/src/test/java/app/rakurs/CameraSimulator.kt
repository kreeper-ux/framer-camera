package app.rakurs

import app.rakurs.core.GrayImage
import app.rakurs.core.Quat
import app.rakurs.core.Vec2
import app.rakurs.core.Vec3
import app.rakurs.core.rayToScreen
import app.rakurs.core.screenToRay
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

/**
 * Виртуальный телефон: рисует кадры по настоящему повороту, а приложению отдаёт
 * поворот с шумом, дрейфом и сдвигом часов, как у реального гироскопа.
 */
class CameraSimulator(
    val focal: Float = 0.85f,
    private val clockShiftNs: Long = 0,
    private val driftDegPerSec: Float = 0f,
    private val noiseDeg: Float = 0f,
    private val truth: (Double) -> Pose,
) {
    /** yaw вправо, pitch вверх, roll по часовой стрелке, градусы. */
    data class Pose(val yaw: Float, val pitch: Float, val roll: Float = 0f)

    private val rnd = Random(7)

    fun trueRotation(tNs: Long): Quat = quat(truth(tNs / 1e9))

    /** Замер датчика с меткой времени tNs. */
    fun sensor(tNs: Long): Quat {
        val p = truth((tNs - clockShiftNs) / 1e9)
        val d = (driftDegPerSec * tNs / 1e9).toFloat()
        fun n() = (rnd.nextFloat() - 0.5f) * 2 * noiseDeg
        return quat(Pose(p.yaw + d + n(), p.pitch + n(), p.roll + n()))
    }

    /**
     * Кадр 240x320. objectDir: направление на текстурный объект радиуса objectSize (рад),
     * который может двигаться относительно фона.
     */
    fun frame(tNs: Long, zoom: Float, objectDir: Vec3, objectSize: Float = 0.16f, flat: Boolean = false): GrayImage {
        val q = trueRotation(tNs)
        val img = GrayImage(240, 320)
        val f = focal * zoom
        val ox = Vec3(0f, 0f, 1f).cross(objectDir).normalized()
        val oy = objectDir.cross(ox)
        for (y in 0 until 320) for (x in 0 until 240) {
            val d = q.toWorld(screenToRay(img.toScreen(Vec2(x.toFloat(), y.toFloat())), f))
            val u = d dot ox
            val v = d dot oy
            val inside = (d dot objectDir) > 0 && u * u + v * v < objectSize * objectSize
            val value = when {
                flat -> 128f
                inside -> 60f + 160f * noise(u * 45f + 50f, v * 45f + 50f)
                else -> {
                    val yaw = atan2(d.x, d.y)
                    30f + 130f * noise(yaw * 22f + 100f, d.z * 22f + 100f)
                }
            }
            img.data[y * 240 + x] = (value + rnd.nextFloat() * 4 - 2).toInt().coerceIn(0, 255).toByte()
        }
        return img
    }

    fun project(dir: Vec3, tNs: Long, zoom: Float): Vec2 = rayToScreen(trueRotation(tNs).toDevice(dir), focal * zoom)

    companion object {
        /** Телефон вертикально, камера смотрит на север (ось y мира) при нулевых углах. */
        fun quat(p: Pose): Quat {
            val r = (PI / 180).toFloat()
            val stand = Quat.axisAngle(Vec3(1f, 0f, 0f), (PI / 2).toFloat())
            val yaw = Quat.axisAngle(Vec3(0f, 0f, 1f), -p.yaw * r)
            val pitch = Quat.axisAngle(Vec3(1f, 0f, 0f), p.pitch * r)
            val roll = Quat.axisAngle(Vec3(0f, 0f, 1f), -p.roll * r)
            return (yaw * stand * pitch * roll).normalized()
        }

        fun direction(yawDeg: Float, pitchDeg: Float): Vec3 =
            quat(Pose(yawDeg, pitchDeg)).toWorld(Vec3(0f, 0f, -1f))

        private fun hash(x: Int, y: Int): Float {
            var h = x * 374761393 + y * 668265263
            h = (h xor (h ushr 13)) * 1274126177
            return ((h xor (h ushr 16)) and 0xFFFF) / 65535f
        }

        private fun noise(x: Float, y: Float): Float {
            val ix = floor(x).toInt()
            val iy = floor(y).toInt()
            val fx = (x - ix).let { it * it * (3 - 2 * it) }
            val fy = (y - iy).let { it * it * (3 - 2 * it) }
            val a = hash(ix, iy) * (1 - fx) + hash(ix + 1, iy) * fx
            val b = hash(ix, iy + 1) * (1 - fx) + hash(ix + 1, iy + 1) * fx
            return a * (1 - fy) + b * fy
        }

        /** Дрожь рук: сумма медленного качания и мелкого тремора, градусы. */
        fun tremor(t: Double, k: Float = 1f) = Pose(
            k * (0.35 * sin(t * 5.1) + 0.08 * sin(t * 53)).toFloat(),
            k * (0.3 * sin(t * 6.3 + 1) + 0.08 * sin(t * 61 + 2)).toFloat(),
            k * (0.3 * sin(t * 4.2 + 2)).toFloat(),
        )
    }
}
