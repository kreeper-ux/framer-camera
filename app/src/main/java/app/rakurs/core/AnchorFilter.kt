package app.rakurs.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Поправки к паспортным данным телефона, которые приложение находит само.
 * offsetSec: сдвиг часов камеры относительно гироскопа (выдержка, построчное считывание).
 * logFocal: логарифм отношения настоящего фокусного расстояния к заявленному.
 */
data class Calibration(val offsetSec: Float = 0f, val logFocal: Float = 0f) {
    val offsetNs get() = (offsetSec * 1e9f).toLong()
    val focalScale get() = exp(logFocal)
}

/** Точка мира, заданная положением p в опорном кадре. */
data class Anchor(val q: Quat, val zoom: Float, val p: Vec2)

/** Где телефон и куда смотрит камера в любой момент, с учётом калибровки. */
class CameraModel(val rotations: RotationHistory, val zooms: ZoomHistory) {
    /** Заявленное фокусное расстояние при зуме 1x в долях ширины кадра. */
    @Volatile var focal1x = 0.85f
    @Volatile var calibration = Calibration()

    fun rotation(t: Long, c: Calibration = calibration) = rotations.at(t + c.offsetNs)
    fun focal(t: Long, c: Calibration = calibration) = focal1x * c.focalScale * zooms.at(t)

    fun anchorAt(t: Long, p: Vec2) = Anchor(rotation(t), zooms.at(t), p)

    fun direction(a: Anchor, c: Calibration = calibration): Vec3 =
        a.q.toWorld(screenToRay(a.p, focal1x * c.focalScale * a.zoom))

    fun project(a: Anchor, t: Long, c: Calibration = calibration): Vec2 =
        rayToScreen(rotation(t, c).toDevice(direction(a, c)), focal(t, c))
}

/**
 * Расширенный фильтр Калмана на четыре числа: сдвиг часов, масштаб фокусного и место объекта
 * в опорном кадре. Ошибка, пропорциональная скорости поворота, уходит в часы; пропорциональная
 * углу поворота уходит в фокусное; всё остальное значит, что сдвинулся сам объект или пользователь.
 */
class AnchorFilter(private val camera: CameraModel) {
    private val n = 4
    private var cov = Array(n) { DoubleArray(n) }
    private var lastTime = 0L
    private var lastZoom = 1f
    lateinit var anchor: Anchor
        private set

    init {
        cov[0][0] = sq(0.015)
        cov[1][1] = sq(0.35)
    }

    /** Новый опорный кадр. Калибровка сохраняется, место объекта считается точным. */
    fun start(t: Long, a: Anchor) {
        // При другом зуме может включиться другой объектив, у него своя погрешность.
        if (abs(ln(a.zoom / lastZoom)) > 0.2f) cov[1][1] += sq(0.1)
        lastZoom = a.zoom
        anchor = a
        lastTime = t
        for (i in 0 until n) for (j in 2 until n) {
            cov[i][j] = 0.0
            cov[j][i] = 0.0
        }
        cov[2][2] = sq(0.0015)
        cov[3][3] = sq(0.0015)
    }

    /** Насколько может ошибаться предсказание положения в кадре t, в долях ширины. */
    fun uncertainty(t: Long): Float {
        val h = jacobian(t, anchor.p)
        val dt = ((t - lastTime) / 1e9).coerceIn(0.0, 1.0)
        var worst = 0.0
        for (r in 0..1) {
            var v = 0.0
            for (i in 0 until n) for (j in 0 until n) v += h[r][i] * cov[i][j] * h[r][j]
            worst = maxOf(worst, v)
        }
        return sqrt(worst + objectNoise() * dt).toFloat()
    }

    /**
     * residual: средняя ошибка предсказания точек, лежащих в опорном кадре вокруг at.
     * Возвращает обновлённую калибровку.
     */
    fun update(t: Long, at: Vec2, residual: Vec2): Calibration {
        val dt = ((t - lastTime) / 1e9).coerceIn(0.0, 1.0)
        lastTime = t
        cov[0][0] += sq(0.002) * dt
        cov[1][1] += sq(0.01) * dt
        cov[2][2] += objectNoise() * dt
        cov[3][3] += objectNoise() * dt

        val h = jacobian(t, at)
        val z = doubleArrayOf(residual.x.toDouble(), residual.y.toDouble())
        var ph = times(cov, h)
        var s = innovation(h, ph)
        val det = s[0] * s[3] - s[1] * s[2]
        val distance = (z[0] * (s[3] * z[0] - s[1] * z[1]) + z[1] * (s[0] * z[1] - s[2] * z[0])) / det
        if (distance > 16) {
            // Такой скачок калибровкой не объяснить: сдвинулся объект.
            val extra = z[0] * z[0] + z[1] * z[1]
            cov[2][2] += extra
            cov[3][3] += extra
            ph = times(cov, h)
            s = innovation(h, ph)
        }
        val d = s[0] * s[3] - s[1] * s[2]
        val inv = doubleArrayOf(s[3] / d, -s[1] / d, -s[2] / d, s[0] / d)
        val gain = Array(n) { i ->
            doubleArrayOf(ph[i][0] * inv[0] + ph[i][1] * inv[2], ph[i][0] * inv[1] + ph[i][1] * inv[3])
        }
        fun step(i: Int) = (gain[i][0] * z[0] + gain[i][1] * z[1]).toFloat()
        cov = Array(n) { i -> DoubleArray(n) { j -> cov[i][j] - gain[i][0] * ph[j][0] - gain[i][1] * ph[j][1] } }

        val c = camera.calibration
        val next = Calibration(
            (c.offsetSec + step(0)).coerceIn(-0.06f, 0.06f),
            (c.logFocal + step(1)).coerceIn(-0.9f, 0.9f),
        )
        anchor = anchor.copy(p = anchor.p + Vec2(step(2), step(3)))
        return next
    }

    /** Производные положения точки на экране по каждому из четырёх чисел. */
    private fun jacobian(t: Long, at: Vec2): Array<DoubleArray> {
        val c = camera.calibration
        val a = anchor.copy(p = at)
        fun column(lo: Vec2, hi: Vec2, span: Float) = (hi - lo) * (1f / span)
        val time = column(
            camera.project(a, t, c.copy(offsetSec = c.offsetSec - 0.008f)),
            camera.project(a, t, c.copy(offsetSec = c.offsetSec + 0.008f)), 0.016f,
        )
        val focal = column(
            camera.project(a, t, c.copy(logFocal = c.logFocal - 0.02f)),
            camera.project(a, t, c.copy(logFocal = c.logFocal + 0.02f)), 0.04f,
        )
        val e = 0.01f
        val px = column(camera.project(a.copy(p = at - Vec2(e, 0f)), t, c), camera.project(a.copy(p = at + Vec2(e, 0f)), t, c), 2 * e)
        val py = column(camera.project(a.copy(p = at - Vec2(0f, e)), t, c), camera.project(a.copy(p = at + Vec2(0f, e)), t, c), 2 * e)
        val cols = listOf(time, focal, px, py)
        return arrayOf(
            DoubleArray(n) { cols[it].x.toDouble() },
            DoubleArray(n) { cols[it].y.toDouble() },
        )
    }

    private fun times(p: Array<DoubleArray>, h: Array<DoubleArray>) = Array(n) { i ->
        DoubleArray(2) { r ->
            var v = 0.0
            for (j in 0 until n) v += p[i][j] * h[r][j]
            v
        }
    }

    private fun innovation(h: Array<DoubleArray>, ph: Array<DoubleArray>): DoubleArray {
        val s = DoubleArray(4)
        for (a in 0..1) for (b in 0..1) for (i in 0 until n) s[a * 2 + b] += h[a][i] * ph[i][b]
        s[0] += NOISE
        s[3] += NOISE
        return s
    }

    /** Насколько быстро объект может уйти сам. Без гироскопа весь поворот выглядит как движение объекта. */
    private fun objectNoise() = if (camera.rotations.isEmpty) sq(0.3) else sq(0.02)

    private companion object {
        val NOISE = sq(0.0018)
        fun sq(v: Double) = v * v
    }
}
