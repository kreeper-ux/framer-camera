package app.rakurs

import app.rakurs.CameraSimulator.Companion.direction
import app.rakurs.CameraSimulator.Companion.tremor
import app.rakurs.CameraSimulator.Pose
import app.rakurs.core.FramingEngine
import app.rakurs.core.GrayImage
import app.rakurs.core.Phase
import app.rakurs.core.ScanFrame
import app.rakurs.core.ScreenRect
import app.rakurs.core.Subject
import app.rakurs.core.SubjectKind
import app.rakurs.core.Vec2
import app.rakurs.core.Vec3
import app.rakurs.core.screenToRay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Рамка не должна плавать. Ошибка измеряется в процентах ширины экрана. */
class FrameLockTest {

    private class Result(val mean: Float, val max: Float, val jitter: Float) {
        override fun toString() = "средняя %.2f%%, наибольшая %.2f%%, дрожание %.2f%%".format(mean * 100, max * 100, jitter * 100)
    }

    /**
     * Гоняет движок как в приложении: датчик 200 Гц, камера 30 к/с, кадр на экране отстаёт
     * от датчика на 60 мс, анализ отстаёт ещё на 40 мс.
     */
    private fun run(
        sim: CameraSimulator,
        seconds: Double,
        engine: FramingEngine = FramingEngine(),
        objectDir: (Double) -> Vec3,
        tracker: Boolean = true,
        skipSeconds: Double = 0.0,
        flatAfter: Double = 1e9,
        gyro: Boolean = true,
        declaredFocal: Float = 1f,
    ): Result {
        engine.camera.focal1x = sim.focal * declaredFocal
        engine.hasRotation = gyro
        val frameNs = 33_333_333L
        val start = 1_000_000_000L
        var sensorT = 0L
        var frame = 0
        var locked = false
        val pending = ArrayDeque<Pair<Long, GrayImage>>()
        var attached: Vec3? = null
        var sum = 0f
        var worst = 0f
        var jitter = 0f
        var last: Vec2? = null
        var n = 0
        while (true) {
            val shot = start + frame * frameNs
            val t = (shot - start) / 1e9
            if (t > seconds) break
            while (sensorT < shot + 60_000_000L) {
                if (gyro) engine.rotations.add(sensorT, sim.sensor(sensorT))
                sensorT += 5_000_000L
            }
            engine.zooms.add(shot, 1f)
            val dir = objectDir(t)
            val img = sim.frame(shot, 1f, dir, flat = t > flatAfter)
            if (!locked) {
                if (engine.currentPhase() == Phase.IDLE) engine.startScan()
                val c = sim.project(dir, shot, 1f)
                val s = Subject(ScreenRect.around(c, 0.28f, 0.28f), SubjectKind.OBJECT)
                locked = engine.onScanFrame(ScanFrame(shot, img, listOf(s)))
            } else {
                pending += shot to img
                if (tracker && pending.size > 1) pending.removeFirst().let { (pt, pi) -> engine.onTrackFrame(pt, pi) }
            }
            if (locked && engine.currentPhase() != Phase.IDLE) {
                val box = engine.render(shot).box!!
                // Где центр рамки был на объекте в момент привязки, там он и должен оставаться.
                val ox = Vec3(0f, 0f, 1f).cross(dir).normalized()
                val oy = dir.cross(ox)
                val a = attached ?: sim.trueRotation(shot).toWorld(screenToRay(box.center, sim.focal))
                    .let { Vec3(it dot ox, it dot oy, it dot dir) }.also { attached = it }
                val truth = sim.project(ox * a.x + oy * a.y + dir * a.z, shot, 1f)
                if (abs(truth.x) < 0.5f && abs(truth.y) < 0.66f && t > skipSeconds) {
                    val e = box.center - truth
                    sum += e.length()
                    worst = max(worst, e.length())
                    last?.let { jitter += (e - it).length() }
                    last = e
                    n++
                }
            }
            frame++
        }
        return Result(sum / n, worst, jitter / n)
    }

    private val still: (Double) -> Pose = { tremor(it) }

    /** Размашистые повороты до 60 градусов в секунду. */
    private val swing: (Double) -> Pose = {
        val t = tremor(it)
        Pose(t.yaw + (14 * sin(it * 4.0)).toFloat(), t.pitch + (9 * sin(it * 2.7)).toFloat(), t.roll + (4 * sin(it * 1.9)).toFloat())
    }

    @Test
    fun handTremor() {
        val sim = CameraSimulator(clockShiftNs = 12_000_000, driftDegPerSec = 0.1f, noiseDeg = 0.03f, truth = still)
        val r = run(sim, 4.0, objectDir = { direction(6f, 2f) })
        println("Дрожь рук:            $r")
        assertTrue(r.toString(), r.max < 0.008f)
        assertTrue(r.toString(), r.jitter < 0.0025f)
    }

    @Test
    fun fastSwing() {
        fun sim() = CameraSimulator(clockShiftNs = 15_000_000, driftDegPerSec = 0.3f, noiseDeg = 0.05f, truth = swing)
        val gyroOnly = run(sim(), 6.0, objectDir = { direction(3f, 1f) }, tracker = false)
        val engine = FramingEngine()
        val full = run(sim(), 6.0, engine, objectDir = { direction(3f, 1f) })
        val settled = run(sim(), 6.0, objectDir = { direction(3f, 1f) }, skipSeconds = 2.0)
        println("Резкие повороты, только гироскоп: $gyroOnly")
        println("Резкие повороты, с трекером:      $full")
        println("  после подстройки часов:         $settled (найдено ${engine.camera.calibration.offsetNs / 1_000_000} мс из 15)")
        assertTrue(full.toString(), full.mean < 0.008f && full.max < 0.025f)
        assertTrue(settled.toString(), settled.max < 0.018f)
        assertTrue(full.mean < gyroOnly.mean)
    }

    /** Телефон сообщил неверный угол обзора: приложение должно найти настоящий само. */
    @Test
    fun wrongFocalIsLearned() {
        for (declared in listOf(0.55f, 1.4f)) {
            fun sim() = CameraSimulator(clockShiftNs = 15_000_000, driftDegPerSec = 0.1f, noiseDeg = 0.04f, truth = swing)
            val engine = FramingEngine()
            val first = run(sim(), 5.0, engine, objectDir = { direction(3f, 1f) }, declaredFocal = declared)
            val found = engine.camera.calibration.focalScale * declared
            val settled = run(sim(), 5.0, objectDir = { direction(3f, 1f) }, declaredFocal = declared, skipSeconds = 1.5)
            println("Заявлен фокус x$declared: $first; после 1.5 с: $settled; найден x" + "%.2f".format(found))
            assertEquals(1f, found, 0.04f)
            assertTrue(settled.toString(), settled.max < 0.012f)
        }
    }

    @Test
    fun sideStep() {
        // Шаг в сторону: объект уезжает относительно фона на 8 градусов, гироскоп этого не видит.
        val sim = CameraSimulator(clockShiftNs = 10_000_000, noiseDeg = 0.03f, truth = still)
        val r = run(sim, 4.0, objectDir = { direction(2f + 8f * smooth(it - 1.0), 0f) })
        println("Шаг в сторону:        $r")
        assertTrue(r.toString(), r.max < 0.02f)
    }

    /** Рывок дальше точного поиска: трекер теряет объект и сам находит его снова. */
    @Test
    fun findsObjectAfterSuddenJump() {
        val sim = CameraSimulator(noiseDeg = 0.03f, truth = still)
        val r = run(sim, 3.0, objectDir = { direction(if (it < 1.0) -4f else 10f, 0f) }, skipSeconds = 1.4)
        println("После рывка на 14 градусов: $r")
        assertTrue(r.toString(), r.max < 0.01f)
    }

    @Test
    fun featurelessSceneKeepsGyroLock() {
        val sim = CameraSimulator(noiseDeg = 0.03f, truth = swing)
        val r = run(sim, 4.0, objectDir = { direction(3f, 1f) }, flatAfter = 1.0)
        println("Без деталей в кадре:  $r")
        assertTrue(r.toString(), r.max < 0.02f)
    }

    @Test
    fun withoutGyroscope() {
        val slow: (Double) -> Pose = { val t = tremor(it); Pose(t.yaw + (8 * sin(it * 1.2)).toFloat(), t.pitch) }
        val sim = CameraSimulator(truth = slow)
        val r = run(sim, 4.0, objectDir = { direction(3f, 1f) }, gyro = false)
        println("Телефон без гироскопа: $r")
        assertTrue(r.toString(), r.max < 0.05f)
    }

    @Test
    fun leavesViewAndReturns() {
        // Объект уходит за край экрана и возвращается: рамка должна вернуться на место.
        val away: (Double) -> Pose = { val t = tremor(it); Pose(t.yaw - 60f * bump(it - 1.0), t.pitch) }
        val sim = CameraSimulator(clockShiftNs = 12_000_000, driftDegPerSec = 0.2f, noiseDeg = 0.03f, truth = away)
        val r = run(sim, 6.0, objectDir = { direction(3f, 1f) }, skipSeconds = 4.5)
        println("Объект ушёл и вернулся: $r")
        assertTrue(r.toString(), r.max < 0.01f)
    }

    @Test
    fun guidesUserToTargetAndZooms() {
        // Полный сценарий: пользователь поворачивает телефон к рамке, срабатывает автозум.
        var aim = Pose(0f, 0f)
        val sim = CameraSimulator(noiseDeg = 0.03f, truth = { val t = tremor(it, 0.5f); Pose(t.yaw + aim.yaw, t.pitch + aim.pitch, t.roll) })
        val engine = FramingEngine()
        engine.camera.focal1x = sim.focal
        engine.hasRotation = true
        var wanted = 0f
        val phases = ArrayList<Phase>()
        engine.listener = object : FramingEngine.Listener {
            override fun onPhase(phase: Phase) { phases += phase }
            override fun onAligned(targetZoom: Float) { wanted = targetZoom }
        }
        engine.startScan()
        val dir = direction(9f, 5f)
        var zoom = 1f
        for (i in 0 until 240) {
            val t = 1_000_000_000L + i * 33_333_333L
            for (s in 0 until 7) engine.rotations.add(t + s * 5_000_000L, sim.sensor(t + s * 5_000_000L))
            engine.zooms.add(t, zoom)
            val img = sim.frame(t, zoom, dir)
            if (engine.currentPhase() == Phase.SCANNING) {
                val c = sim.project(dir, t, zoom)
                engine.onScanFrame(ScanFrame(t, img, listOf(Subject(ScreenRect.around(c, 0.27f, 0.27f), SubjectKind.OBJECT))))
                continue
            }
            engine.onTrackFrame(t, img)
            val o = engine.render(t)
            val box = o.box!!
            if (o.phase == Phase.GUIDING) {
                // Рука ведёт телефон к рамке, не быстрее 20 градусов в секунду.
                val k = 180f / PI.toFloat() / sim.focal * 0.1f
                aim = Pose(aim.yaw + (box.center.x * k).coerceIn(-0.6f, 0.6f), aim.pitch - (box.center.y * k).coerceIn(-0.6f, 0.6f))
            }
            if (o.phase == Phase.ZOOMING) {
                zoom = min(wanted, zoom * 1.05f)
                if (zoom >= wanted) {
                    engine.zooms.add(t, zoom)
                    engine.onZoomFinished()
                }
            }
        }
        assertEquals(listOf(Phase.SCANNING, Phase.GUIDING, Phase.ZOOMING, Phase.READY), phases)
        val end = engine.render(1_000_000_000L + 239 * 33_333_333L)
        println("Сценарий: зум %.2fx, ширина рамки %.0f%% экрана, до крестика %.1f%%".format(zoom, end.box!!.width * 100, end.box!!.center.length() * 100))
        assertEquals(1f, end.box!!.width, 0.03f)
        assertTrue(end.aligned)
    }

    @Test
    fun adjustedBoxStaysOnNewPlace() {
        val sim = CameraSimulator(noiseDeg = 0.02f, truth = swing)
        val engine = FramingEngine()
        val dir = direction(3f, 1f)
        run(sim, 1.0, engine, objectDir = { dir })
        val t0 = 2_000_000_000L
        val box = engine.beginAdjust()!!
        engine.adjust(box.copy(width = 0.4f))
        engine.endAdjust()
        val at = engine.render(t0)
        assertEquals(0.4f, at.box!!.width, 0.03f)
        assertEquals(Phase.GUIDING, at.phase)
    }

    private fun smooth(t: Double): Float {
        val x = (t / 1.5).coerceIn(0.0, 1.0)
        return (x * x * (3 - 2 * x)).toFloat()
    }

    private fun bump(t: Double): Float = if (t < 0 || t > 3) 0f else sin(t / 3 * PI).toFloat()
}
